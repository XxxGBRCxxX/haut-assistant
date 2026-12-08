package com.haut.assistant.download

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 下载任务表（进程内存里那一份）。
 *
 * 为什么不用 WorkManager / 前台服务：这一版只在**页面开着时**下载，关掉页面任务就停 ——
 * 这是故意的：后台静默下载大文件在校园网/流量下很容易出事，先把「看得见、可取消」做对。
 * 真要后台下，下一步是套一个前台服务，而不是偷偷在后台跑。
 */
object DownloadStore {

    enum class Status { RUNNING, DONE, FAILED, CANCELLED }

    data class Task(
        val id: String,
        val url: String,
        val name: String,
        val dir: String,
        val target: String,
        val threads: Int,
        var total: Long = -1,
        var done: Long = 0,
        var speed: Long = 0,
        var status: Status = Status.RUNNING,
        var error: String = "",
        val startedAt: Long = System.currentTimeMillis(),
        var finishedAt: Long = 0
    ) {
        val percent: Int
            get() = when {
                total > 0 -> ((done * 100) / total).toInt().coerceIn(0, 100)
                status == Status.DONE -> 100
                else -> 0
            }
    }

    val tasks = mutableStateListOf<Task>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()
    private var seq = 0

    /** 默认保存目录：应用自己的外部目录（**不需要任何存储权限**，卸载时一起清掉）。 */
    fun defaultDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "downloads").apply { mkdirs() }

    fun guessName(url: String): String {
        val raw = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val last = raw.substringAfterLast('/')
        // 只认 %XX，不认 `+`：`URLDecoder` 是按「表单编码」解的，会把 `a+b.zip` 解成 `a b.zip`，
        // 另一半手机上就对不上名字了（`TransferHttp.decodePath` 早就避开了同一个坑）。
        val name = percentDecode(last)
        return sanitize(name).ifBlank { "download-" + stamp() }
    }

    /** 严格的百分号解码：只处理 `%XX`，其余字符（含 `+`）原样保留；解不开就原样返回。 */
    fun percentDecode(s: String): String {
        if (!s.contains('%')) return s
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) {
                    out.write(v)
                    i += 3
                    continue
                }
            }
            val bytes = c.toString().toByteArray(Charsets.UTF_8)
            out.write(bytes, 0, bytes.size)
            i++
        }
        return runCatching { String(out.toByteArray(), Charsets.UTF_8) }.getOrDefault(s)
    }

    /** 文件名消毒：路径分隔符、Windows 保留名、超长名；**不允许**出现 `..`。 */
    fun sanitize(name: String): String {
        var n = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_")
            .replace(Regex("^\\.+"), "")
            .trim()
        if (n.isBlank()) return ""
        if (Regex("^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?$", RegexOption.IGNORE_CASE).matches(n)) n = "_$n"
        if (n.length > 160) {
            val ext = n.substringAfterLast('.', "").take(10)
            n = n.take(160 - ext.length - 1) + if (ext.isNotEmpty()) ".$ext" else ""
        }
        return n
    }

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())

    /** 开一个任务并立刻返回（下载在 IO 线程跑）。 */
    fun start(ctx: Context, url: String, dirText: String, nameText: String, threads: Int): Result<Task> {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("只支持 http/https 的地址"))
        }
        val dir = File(dirText.trim().ifBlank { defaultDir(ctx).path })
        if (!dir.exists() && !dir.mkdirs()) return Result.failure(IllegalStateException("建不了目录：" + dir.path))
        var name = sanitize(nameText.trim()).ifBlank { guessName(cleanUrl) }
        var target = File(dir, name)
        if (target.exists()) {
            val base = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "")
            name = base + "-" + stamp() + if (ext.isNotEmpty()) ".$ext" else ""
            target = File(dir, name)
        }

        val task = Task(
            id = "dl" + (++seq) + "-" + System.currentTimeMillis().toString(36).takeLast(4),
            url = cleanUrl, name = name, dir = dir.path, target = target.path,
            threads = threads.coerceIn(1, 16)
        )
        tasks.add(0, task)
        val job = scope.launch {
            try {
                PclDownloader.download(cleanUrl, target, task.threads) { done, total, speed, _ ->
                    task.done = done
                    if (total > 0) task.total = total
                    task.speed = speed
                }
                task.status = Status.DONE
                task.speed = 0
                task.finishedAt = System.currentTimeMillis()
                // 消息中心（2026-12-08）：下完记一条，点开回下载器
                runCatching {
                    com.haut.assistant.notify.MessageStore.post(
                        ctx,
                        com.haut.assistant.notify.MessageFeed.Kind.DOWNLOAD,
                        "下载完成：" + task.name,
                        "已存到 " + task.target,
                        target = com.haut.assistant.OpenRoute.DOWNLOADER
                    )
                }
            } catch (ce: CancellationException) {
                task.status = Status.CANCELLED
                task.speed = 0
                task.finishedAt = System.currentTimeMillis()
            } catch (e: Exception) {
                task.status = Status.FAILED
                task.error = e.message ?: e.javaClass.simpleName
                task.speed = 0
                task.finishedAt = System.currentTimeMillis()
                runCatching {
                    com.haut.assistant.notify.MessageStore.post(
                        ctx,
                        com.haut.assistant.notify.MessageFeed.Kind.DOWNLOAD,
                        "下载失败：" + task.name,
                        task.error,
                        target = com.haut.assistant.OpenRoute.DOWNLOADER
                    )
                }
            } finally {
                jobs.remove(task.id)
            }
        }
        jobs[task.id] = job
        return Result.success(task)
    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
        jobs.remove(id)
        tasks.firstOrNull { it.id == id }?.let {
            it.status = Status.CANCELLED
            it.speed = 0
            it.finishedAt = System.currentTimeMillis()
        }
    }

    fun clearFinished() {
        tasks.removeAll { it.status != Status.RUNNING }
    }

    fun summary(): Triple<Int, Long, Int> {
        val running = tasks.count { it.status == Status.RUNNING }
        val speed = tasks.filter { it.status == Status.RUNNING }.sumOf { it.speed }
        return Triple(tasks.size, speed, running)
    }
}
