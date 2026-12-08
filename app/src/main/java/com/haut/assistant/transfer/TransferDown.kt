package com.haut.assistant.transfer

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * 下载的结果。**失败只说一种话不算数**，所以这里把「为什么没成」的那句话一起带出来
 * （[Bad.note] 就是界面上要写的那一整句，由 [TransferText] 拼好）。
 */
sealed interface DownResult {

    /** [size] 是真的落盘字节数，不是对面报的那个数。 */
    data class Ok(val file: File, val size: Long) : DownResult

    data class Bad(val note: String) : DownResult
}

/**
 * 「接收」那一半：把另一台手机上的文件下到这台手机。**平台层**（要 `Context` 落盘、要 OkHttp）。
 *
 * ## 存在哪儿、为什么存这儿
 * 存进**这台手机的应用下载目录**（`Android/data/com.haut.assistant/files/Download`，
 * 由 `getExternalFilesDir(DIRECTORY_DOWNLOADS)` 给出）。挑它而不是系统那个公共「下载」目录，
 * 是因为公共目录在 Android 10 以下要 `WRITE_EXTERNAL_STORAGE`，而本工程**不许动清单**
 * （加权限=动清单）；应用自己的目录一个权限都不要，而且文件管理器照样进得去、路径界面上照写。
 *
 * ## 落盘先写 `.part` 再改名
 * 中途断线、没空间、对面把服务关了 —— 任何一种中途失败都不该在下载目录里留下一个
 * 看起来正常、打开却是半截的文件。所以先写 `名字.part`，全部写完才改名成正式名字。
 *
 * ## 进度回调在 IO 线程上
 * [download] 是 `suspend`，回调**在 IO 线程里被调用**（省掉每 32KB 一次线程切换），
 * 而且节流到大约每 200 毫秒一次。调用方负责把状态挪回主线程（界面用
 * `scope.launch { ... }`），这一层不认识 Compose。
 */
object TransferDown {

    /** 两次进度回调之间至少隔这么久。 */
    private const val PROGRESS_MIN_MS = 200L

    /** 读写缓冲。 */
    private const val COPY_BUFFER = 32 * 1024

    /** 未写完时的临时后缀。 */
    private const val PART_SUFFIX = ".part"

    /**
     * 连不上的握手超时：局域网里是毫秒级的，4 秒还没握手就是没通。
     * 读超时给 15 秒：一次读指的是「两个数据包之间」的间隔，不是整个文件的时间 ——
     * 大文件可以传几分钟，只要它一直在往外吐字节就不该被掐。
     */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(com.haut.assistant.net.NetLogInterceptor("文件传输"))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 下载 [raw] 这个地址上的文件。[onProgress] 收到「已下字节数」与「总字节数」
     * （总数为 -1 表示对面没说多大）。
     *
     * **顺序是刻意的**：先把地址认清楚（认不出就直接给一句照实说的失败，连试都不试），
     * 再落盘。地址不是这一套的（加密那一套）、没写端口的，各有各的一句话。
     */
    suspend fun download(
        ctx: Context,
        raw: String,
        onProgress: (Long, Long) -> Unit
    ): DownResult = withContext(Dispatchers.IO) {
        val remote = when (val check = TransferHttp.parseUrl(raw)) {
            is TransferHttp.UrlCheck.Ok -> check.remote
            TransferHttp.UrlCheck.NotPlain -> return@withContext DownResult.Bad(TransferText.encryptedAddress())
            TransferHttp.UrlCheck.NoPort -> return@withContext DownResult.Bad(TransferText.noPortAddress())
            TransferHttp.UrlCheck.Bad -> return@withContext DownResult.Bad(TransferText.badAddress())
        }

        val request = runCatching { Request.Builder().url(TransferHttp.urlOf(remote)).build() }.getOrNull()
            ?: return@withContext DownResult.Bad(TransferText.badAddress())

        val dir = downloadDir(ctx)
        val target = freeFile(dir, TransferHttp.fileNameOf(remote.rawPath))
        val part = File(dir, target.name + PART_SUFFIX)
        part.delete()

        val response = try {
            client.newCall(request).execute()
        } catch (e: Exception) {
            return@withContext DownResult.Bad(TransferText.downloadFailed(reasonOf(e)))
        }
        response.use { resp ->
            if (!resp.isSuccessful) {
                return@withContext DownResult.Bad(TransferText.downloadFailed("对面回的是 " + resp.code))
            }
            val body = resp.body ?: return@withContext DownResult.Bad(TransferText.downloadFailed("对面回了空的东西"))
            val total = body.contentLength()
            var written = 0L
            var lastAt = 0L
            var lastReported = 0L
            try {
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(COPY_BUFFER)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            output.write(buffer, 0, n)
                            written += n
                            val now = System.currentTimeMillis()
                            if (now - lastAt >= PROGRESS_MIN_MS) {
                                lastAt = now
                                lastReported = written
                                onProgress(written, total)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                part.delete()
                return@withContext DownResult.Bad(TransferText.downloadFailed(reasonOf(e)))
            }
            if (written != lastReported) onProgress(written, total)
            if (!part.renameTo(target)) {
                part.delete()
                return@withContext DownResult.Bad(TransferText.downloadFailed("这台手机的下载目录写不进去"))
            }
            DownResult.Ok(target, written)
        }
    }

    /**
     * 下载目录。外置存储挂着的时候用 `Android/data/.../files/Download`；
     * 拿不到（个别机型存储不可用）就退到应用内部目录，**不让下载这件事直接失败**，
     * 因为界面上会把真实路径原样写出来，用户照着找得到。
     */
    private fun downloadDir(ctx: Context): File {
        val app = ctx.applicationContext
        val dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(app.filesDir, "download")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * 重名不覆盖：`a.zip` 已存在就叫 `a (2).zip`，再下第二个是 `a (3).zip`。
     *
     * 与 [ShareList] 的去重是同一个道理，但**判据在这里必须问文件系统** ——
     * 名单那一层只知道这次会话里的名字，不知道下载目录里已经躺着什么。
     */
    private fun freeFile(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = File(dir, stem + " (" + n + ")" + ext)
            if (!candidate.exists()) return candidate
            n += 1
        }
    }

    /**
     * 把异常换成一句人话。
     *
     * **不把英文原文扔给用户**（OkHttp 那一句 `failed to connect to /192.168.1.5 …` 对用户
     * 等于没说），但也不许含糊成「下载失败」—— 四种常见情形各有各的说法，
     * 因为用户该做的事完全不同（对面关了服务 / 地址不对 / 网断了）。
     */
    private fun reasonOf(e: Exception): String = when (e) {
        is SocketTimeoutException -> "对面一直没有回话，可能那台手机上的服务已经关掉了"
        is ConnectException -> "那个地址上没有服务在听，可能对面已经点过「停止」"
        is UnknownHostException -> "这个地址里的主机名解析不出来"
        is IOException -> "传到一半断了，可能对面把服务关了，或者 WiFi 换了一个"
        else -> e.javaClass.simpleName
    }
}
