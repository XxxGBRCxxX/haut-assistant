package com.haut.assistant.transfer

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * 那个**临时**的 HTTP 服务。**平台层**：它会真的绑一个端口、真的接连接。
 *
 * ## 只做两条路由
 *   - `GET /` 回 [TransferHtml.page] 生成的那张极简页面；
 *   - `GET /f/<名字>` 回文件字节，带 `Content-Length`（知道多大时）与 `Content-Disposition`。
 *
 * 别的请求一律有一个明确的状态码：认不出的路径 404、不是 `GET` 405、请求行坏了 400。
 * 判断全在 [TransferHttp] 里，这里只负责把结果写出去。
 *
 * ## 白名单是唯一能拿到文件的门
 * 请求里的名字先由 [TransferHttp] 解百分号，再交给 [ShareList.find] 与**这次会话**的名单
 * 整串比对；对不上就 404，**根本走不到打开文件那一步**。这个类里没有任何一处
 * 把请求里的字符串拼进一个路径 —— 目录穿越在这一层没有落点可谈。
 *
 * ## 它只在这台手机上开着，不进不出
 *   - 它**只监听**（一个 [ServerSocket]，绑在这一台手机当前的那个内网地址上），
 *     自己不向任何地方发起连接、不中继、不转发、不上传；
 *   - 只服务**这次会话里用户亲手挑的那几个文件**，别的一概取不到；
 *   - 它是**临时的**：页面一走（`ui/TransferScreen.kt` 的 `onDispose`）或者用户点「停止」，
 *     [stop] 就关掉监听、并把正在传的那一条连接也掐掉。
 *   - 它不申请任何权限，`AndroidManifest.xml` 一个字都没动（不需要前台服务：
 *     这个服务只在页面上活着，页面关掉它就该没）。
 *
 * ## 一次只伺候一条连接
 * 一个接收线程顺序处理连接（同局域网里传文件，第二条连接等一下完全够用），
 * 这样代码里不需要线程池，也不会有「两个人同时下同一个文件」时的两套状态。
 * 代价写在明面上：一个人正在下大文件时，另一个人要等一等。
 *
 * @param sourceProvider 每次请求现取一次名单（用户可能刚又挑了一个文件）。
 * @param bindAddressProvider 每次起服务时现读一次本机内网地址；null = 绑通配地址。
 */
class TransferServer(
    private val sourceProvider: () -> ShareSource,
    private val bindAddressProvider: () -> String?
) {

    /** 已经有多少个请求真的把文件发出去了（界面拿它判断「有没有人来取过」）。 */
    private val hitCount = AtomicInteger(0)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var activeClient: Socket? = null

    /** 监听成功之后才非 0。 */
    @Volatile
    var port: Int = 0
        private set

    /** 现在是不是开着（关掉之后 [stop] 会把它清掉）。 */
    val running: Boolean get() = serverSocket?.isClosed == false

    /** 有人成功取走一个文件的次数。**只统计真的发出去了的**，探活的空连接不算。 */
    val visits: Int get() = hitCount.get()

    /**
     * 起服务。回监听端口；起不来（端口被占、这个地址绑不上）回 null。
     *
     * 起不来的话界面照实说 [TransferText.START_FAILED]，**不假装在听**。
     */
    fun start(): Int? {
        if (running) return port
        val socket = runCatching {
            val ss = ServerSocket()
            ss.reuseAddress = true
            val host = bindAddressProvider()?.trim().orEmpty()
            val addr = if (host.isEmpty()) null else runCatching { InetAddress.getByName(host) }.getOrNull()
            if (addr != null) {
                ss.bind(InetSocketAddress(addr, 0), BACKLOG)
            } else {
                // 读不到内网地址时**只绑回环**（127.0.0.1）。
                //
                // 以前这里是 `InetSocketAddress(0)`（= 0.0.0.0），注释写的是「插上网线就能用」；
                // 实际效果是**移动数据、热点、VPN 的所有网卡一起监听** —— 这个 HTTP 服务又没有
                // 任何令牌（见审计 P1），暴露面会从「同一个 WiFi」变成「任何能路由到这台设备的网络」。
                // 现在绑回环：地址给不出来时界面照实说「现在只有本机能打开」，读到内网地址再起服务。
                ss.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), BACKLOG)
            }
            ss
        }.getOrNull() ?: return null

        serverSocket = socket
        port = socket.localPort
        val worker = Thread { loop(socket) }
        worker.name = "gongda-lan-share"
        worker.isDaemon = true
        worker.start()
        return port
    }

    /**
     * 关掉监听，并把正在传的那一条连接也掐掉。
     *
     * 不 join 线程：这个方法会在主线程（页面离开）被调用，等一个正在下大文件的连接
     * 把 32KB 的缓冲读完再返回，界面就会卡住。关 socket 之后对端立刻收到断开，
     * 工作线程下一次读/写就抛出来，自己收摊。
     */
    fun stop() {
        val ss = serverSocket
        serverSocket = null
        port = 0
        runCatching { ss?.close() }
        runCatching { activeClient?.close() }
        activeClient = null
    }

    private fun loop(ss: ServerSocket) {
        while (!ss.isClosed) {
            val client = runCatching { ss.accept() }.getOrNull() ?: break
            activeClient = client
            // 一条连接出任何问题都不许把整个服务带下去（对端可能半路走了、也可能是探活的空连接）
            runCatching { serve(client) }
            runCatching { client.close() }
            activeClient = null
        }
    }

    private fun serve(client: Socket) {
        client.soTimeout = READ_TIMEOUT_MS
        val ins = client.getInputStream()
        val line = readLine(ins) ?: return
        // 请求头读掉再回：不读就关，有些客户端会把响应当成不完整的（它还在往里写）
        drainHeaders(ins)
        val out = client.getOutputStream()
        when (val target = TransferHttp.target(line)) {
            TransferHttp.Target.Root -> {
                val body = TransferHtml.page(sourceProvider().entries).toByteArray(Charsets.UTF_8)
                writeHead(out, 200, PAGE_TYPE, body.size.toLong(), null)
                out.write(body)
            }
            is TransferHttp.Target.File -> sendFile(out, target.name)
            TransferHttp.Target.NotFound -> sendText(out, 404, NOT_FOUND)
            TransferHttp.Target.NotGet -> sendText(out, 405, ONLY_GET)
            TransferHttp.Target.Bad -> sendText(out, 400, BAD_REQUEST)
        }
        out.flush()
    }

    /**
     * 把某一个名字的文件发出去。
     *
     * 名字先过白名单（[ShareList.find]），命中之后才去问 [ShareSource] 要字节。
     * 大小以**名单里记的**为准；名单里不知道（-1）时再问一次 source，
     * 还是不知道就不写 `Content-Length`，由 `Connection: close` 给出结尾。
     */
    private fun sendFile(out: OutputStream, requested: String) {
        val source = sourceProvider()
        val entry = ShareList.find(source.entries, requested)
        if (entry == null) {
            sendText(out, 404, NOT_FOUND)
            return
        }
        val stream = source.open(entry.name)
        if (stream == null) {
            sendText(out, 404, OPEN_FAILED)
            return
        }
        stream.use { input ->
            val known = if (entry.size >= 0L) entry.size else source.sizeOf(entry.name)
            writeHead(out, 200, TransferMime.of(entry.name), known, TransferHttp.contentDisposition(entry.name))
            copy(input, out)
        }
        hitCount.incrementAndGet()
    }

    private fun copy(input: InputStream, out: OutputStream) {
        val buffer = ByteArray(COPY_BUFFER)
        while (true) {
            val n = input.read(buffer)
            if (n <= 0) break
            out.write(buffer, 0, n)
        }
    }

    private fun writeHead(out: OutputStream, status: Int, type: String, length: Long, disposition: String?) {
        val head = TransferHttp.responseHead(status, type, length, disposition)
        // 头一律是 ASCII（中文文件名在 Content-Disposition 里是百分号编码的），
        // 用 Latin-1 写出去不会丢字节，也不会被平台按别的编码改掉。
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun sendText(out: OutputStream, status: Int, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        writeHead(out, status, TEXT_TYPE, body.size.toLong(), null)
        out.write(body)
    }

    /**
     * 读一行（到 `\n` 为止，丢掉 `\r`），字节按 Latin-1 一对一当成字符 ——
     * 请求行在这一步必须是 ASCII，百分号编码也在这一步保持原样，解码是 [TransferHttp] 的事。
     *
     * 读不到任何东西（对端连上就关了，比如我们自己的自检探活）回 null；
     * 超过 [TransferHttp.MAX_REQUEST_LINE] 也回 null（有人拿长串撞我们，不奉陪）。
     */
    private fun readLine(ins: InputStream): String? {
        val b = StringBuilder(96)
        while (true) {
            val v = ins.read()
            if (v < 0) return if (b.isEmpty()) null else b.toString()
            if (v == '\n'.code) break
            if (b.length >= TransferHttp.MAX_REQUEST_LINE) return null
            if (v != '\r'.code) b.append(v.toChar())
        }
        return b.toString()
    }

    /** 把剩下的请求头读到空行为止（有上限）。读不完就不管了 —— 反正这一条连接马上就关。 */
    private fun drainHeaders(ins: InputStream) {
        var lines = 0
        while (lines < MAX_HEADER_LINES) {
            val line = readLine(ins) ?: return
            lines += 1
            if (line.isEmpty()) return
        }
    }

    private companion object {

        /** 页面与纯文本各自的类型。只有这张页面是我们自己写的，所以只有它写死 charset。 */
        const val PAGE_TYPE = "text/html; charset=utf-8"
        const val TEXT_TYPE = "text/plain; charset=utf-8"

        const val NOT_FOUND = "没有这个名字的文件。这里只放得下刚才那台手机挑中的那几个文件。"
        const val OPEN_FAILED = "这个文件这会儿读不出来，回到那台手机上重新挑一次。"
        const val ONLY_GET = "这个地址只接受 GET。"
        const val BAD_REQUEST = "这个请求看不懂。"

        /** 排队的连接数。手机上就几个人用，给 4 个足够，多了只是白占内存。 */
        const val BACKLOG = 4

        /** 一次读写 32KB：小了碎、大了白占内存。 */
        const val COPY_BUFFER = 32 * 1024

        /** 等对端把请求行送来最多 5 秒。真浏览器是毫秒级的。 */
        const val READ_TIMEOUT_MS = 5000

        /** 请求头最多读这么多行（防有人灌垃圾）。 */
        const val MAX_HEADER_LINES = 32
    }
}
