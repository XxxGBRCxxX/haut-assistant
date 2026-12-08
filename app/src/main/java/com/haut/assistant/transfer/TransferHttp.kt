package com.haut.assistant.transfer

import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * 这一小段 HTTP 的**全部**规矩：请求行怎么读、路径怎么编解码、响应头怎么写。
 * **纯逻辑**，零 `android.*`、不开端口 —— 所以每一条都能用普通 JVM 单测钉住。
 *
 * 真正 accept 连接、写字节的那一层在 `TransferServer`，它只调用这里的函数，
 * 自己不判断任何格式（判断全在这一个文件里，改格式只改这一处）。
 *
 * ## 只支持两条路由
 *   - `GET /`        一张极简 HTML 页，列出这次会话可下载的文件
 *   - `GET /f/<名字>` 回那个文件的字节
 *
 * 别的一律有个明确答案：不认识的路径 404、不是 GET 405、请求行不成样子或百分号编码坏了 400。
 * **没有第三种「我先试试看」** —— 这一层是白名单的入口，含糊就意味着能被绕。
 *
 * ## 为什么自己写百分号编解码，而不用 `URLDecoder`
 * `java.net.URLDecoder` 是**表单**用的：它会把 `+` 解成空格。文件名里的 `+` 是真字符
 * （`a+b.txt`），用 URLDecoder 解出来变成 `a b.txt`，于是**明明在名单里也取不到**，
 * 而且攻击者能拿 `%2B` 与 `+` 造出两个不同的请求映射到同一个名字。所以这里按
 * RFC 3986 的路径规则自己解：只认 `%XX`，其余字节原样收，最后**严格**按 UTF-8 解一次，
 * 解不出来（`%FF` 这种）直接当 400，不当一个「差不多的名字」放过去。
 */
object TransferHttp {

    /** HTTP 头的换行。响应头与头之间必须是它，`\n` 会被一部分客户端当成不完整的头。 */
    const val CRLF = "\r\n"

    /** 请求行长度上限。真的 HTTP 客户端不会超过它，超了就是有人在拿长串撞我们。 */
    const val MAX_REQUEST_LINE = 8192

    /** 路由：一个请求行最终落到哪一件事情上。 */
    sealed interface Target {

        /** `GET /` —— 那张列出文件的页面。 */
        data object Root : Target

        /** `GET /f/<名字>` —— [name] 已经是解好的名字，**还没**与名单比对（那是 [ShareList.find] 的事）。 */
        data class File(val name: String) : Target

        /** 路径不认识。 */
        data object NotFound : Target

        /** 请求行不成样子、或者百分号编码坏了。 */
        data object Bad : Target

        /** 不是 GET。 */
        data object NotGet : Target
    }

    /** 用户填进来的那个地址。地址只认这三样，别的一律走 [UrlCheck] 里那几种照实说的失败。 */
    data class RemoteUrl(val host: String, val port: Int, val rawPath: String)

    /** [parseUrl] 的四种结果。**失败分三种**，因为对用户来说该做的事完全不同。 */
    sealed interface UrlCheck {

        data class Ok(val remote: RemoteUrl) : UrlCheck

        /** 根本不是一个地址。 */
        data object Bad : UrlCheck

        /** 是地址，但不是这一套（加密那一套不在我们这儿）。 */
        data object NotPlain : UrlCheck

        /** 没写端口号。 */
        data object NoPort : UrlCheck
    }

    /**
     * 从请求行里读出这次请求要去哪。
     *
     * 三个细节都是故意的
     *   - **只认 `GET`**：别的动词一律 [Target.NotGet]。这个服务没有任何写操作，
     *     不假装支持一个用不上的动词。
     *   - **`?` 后面的查询串整个丢掉**：我们没有任何一个接口读参数，
     *     留着它只会让「名字」里混进一堆不属于名字的字符。
     *   - **路径不是 `/f/` 开头就是 404**：包括 `/f`（少一个斜杠）、`/f/`（名字为空）。
     */
    fun target(requestLine: String): Target {
        val line = requestLine.trim()
        if (line.isEmpty()) return Target.Bad
        val parts = line.split(' ').filter { it.isNotEmpty() }
        if (parts.size < 2) return Target.Bad
        if (parts[0] != "GET") return Target.NotGet

        var path = parts[1]
        val q = path.indexOf('?')
        if (q >= 0) path = path.substring(0, q)
        if (path.isEmpty() || path == "/") return Target.Root
        if (!path.startsWith("/f/")) return Target.NotFound

        val raw = path.substring(3)
        if (raw.isEmpty()) return Target.NotFound
        val name = decodePath(raw) ?: return Target.Bad
        if (name.isEmpty()) return Target.NotFound
        return Target.File(name)
    }

    /**
     * 把一段文本编成能放进 URL 路径的写法（RFC 3986 的 unreserved 之外的字节全部 `%XX`）。
     *
     * ASCII 字母、数字与 `-._~` 原样留着（这样 `photo-2024.jpg` 这种名字在地址里看得懂），
     * 其余按 UTF-8 一个字节一个百分号。**编码与解码是一对**，两边都在这个文件里，
     * 不会出现「一边编了另一边不认」。
     */
    fun encodePath(text: String): String {
        val b = StringBuilder(text.length)
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            val v = byte.toInt() and 0xFF
            val ch = v.toChar()
            val plain = ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                ch == '-' || ch == '.' || ch == '_' || ch == '~'
            if (plain) {
                b.append(ch)
            } else {
                b.append('%')
                b.append(HEX[v ushr 4])
                b.append(HEX[v and 0x0F])
            }
        }
        return b.toString()
    }

    /**
     * [encodePath] 的逆运算。**坏编码回 null**，不回一个「尽力而为」的结果。
     *
     * 需要注意的两件事
     *   - 请求行里的非 ASCII 字节本身就是不合法的（HTTP 要求这里只能是 ASCII），
     *     所以遇到 `> 0x7F` 直接回 null；
     *   - 百分号解出来的字节串必须是一段**合法 UTF-8**，否则回 null
     *     （不用「坏字节换成问号」那种宽松解：那样 `%FF` 会变成一个我们名册里没有的名字，
     *     于是回 404；而它其实是个坏请求，说 400 才是对的）。
     */
    fun decodePath(text: String): String? {
        val out = java.io.ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '%') {
                if (i + 2 >= text.length) return null
                val hi = hexOf(text[i + 1]) ?: return null
                val lo = hexOf(text[i + 2]) ?: return null
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                if (ch.code > 0x7F) return null
                out.write(ch.code)
                i += 1
            }
        }
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching { decoder.decode(ByteBuffer.wrap(out.toByteArray())).toString() }.getOrNull()
    }

    /**
     * 回给浏览器的 `Content-Disposition`。
     *
     * 两段都写，是照顾两种客户端
     *   - `filename=` 只留 ASCII 的字母数字与 `. _ -`，别的一律换成下划线 ——
     *     这样它**一定**是一个合法的 token，不用加引号（本工程的 Kotlin 里也不写半角双引号）；
     *   - `filename*=UTF-8''…` 是 RFC 5987 的写法，中文名在这里原样给出。
     *     认得它的浏览器（现在几乎都是）会用这一段的真名字。
     *
     * `attachment` 是必须的：不加的话，`.html` / `.svg` 这类文件会在浏览器里**直接渲染**，
     * 而不是存下来 —— 别人发来的网页不该在我们的地址上跑起来。
     */
    fun contentDisposition(name: String): String {
        val b = StringBuilder(name.length)
        for (ch in name) {
            val plain = ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                ch == '.' || ch == '_' || ch == '-'
            b.append(if (plain) ch else '_')
        }
        return "attachment; filename=" + b + "; filename*=UTF-8''" + encodePath(name)
    }

    /**
     * 拼一整段响应头（含最后那个空行）。
     *
     * [length] 传负数表示「不知道多大」：这时**不写** `Content-Length`，
     * 让对端读到连接关闭为止（我们每一条连接都带 `Connection: close`，所以有明确的结尾）。
     * 拿 0 冒充不知道是不允许的 —— 那会让对端得到一个空文件还以为下完了。
     */
    fun responseHead(status: Int, contentType: String, length: Long, disposition: String?): String {
        val b = StringBuilder(192)
        b.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append(CRLF)
        b.append("Content-Type: ").append(contentType).append(CRLF)
        if (length >= 0L) b.append("Content-Length: ").append(length).append(CRLF)
        if (disposition != null) b.append("Content-Disposition: ").append(disposition).append(CRLF)
        b.append("Cache-Control: no-store").append(CRLF)
        b.append("Connection: close").append(CRLF)
        b.append(CRLF)
        return b.toString()
    }

    /**
     * 用户在「接收」那一半填进来的地址 → 拆成主机、端口、路径。
     *
     * 只认三样东西：http、有主机名、**有明确写的端口号**。
     * 端口那一条是硬的：我们这个服务每次起都是随机端口，地址里一定有端口；
     * 一个没写端口的地址（浏览器会当成 80）指向的多半是路由器管理页之类的别的东西，
     * 认了它就是骗用户。
     *
     * IPv6 字面量（`[fe80::1]`）一律当认不出：本服务发出去的地址永远是 IPv4 的，
     * 收一个带方括号的地址进来只会在连接那一步以一句看不懂的英文失败。
     */
    fun parseUrl(raw: String?): UrlCheck {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return UrlCheck.Bad
        val uri = runCatching { URI(text) }.getOrNull() ?: return UrlCheck.Bad
        // 没有 scheme（用户只打了 192.168.1.5 这一串）是「这不是一个地址」，不是「这是别的协议」——
        // 两句人话不一样，不能混（见 TransferText.badAddress / encryptedAddress）。
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return UrlCheck.Bad
        if (scheme != "http") return UrlCheck.NotPlain
        val host = uri.host ?: return UrlCheck.Bad
        if (host.isBlank() || host.contains(':')) return UrlCheck.Bad
        if (uri.port == -1) return UrlCheck.NoPort
        // 端口必须落在 1..65535：`URI` 对 `:0` / `:70000` 也照解析，以前只判 `!= -1`，
        // 于是界面会把这种串当合格地址念给用户、`reachable()` 白探一次，
        // 最后死在 HTTP 客户端那一步（报出来的是一句看不懂的英文）。这里就当「认不出」。
        if (uri.port !in 1..65535) return UrlCheck.Bad
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        return UrlCheck.Ok(RemoteUrl(host, uri.port, path))
    }

    /** 把 [RemoteUrl] 拼回一个能交给 HTTP 客户端去取的地址（路径保持原样的百分号编码）。 */
    fun urlOf(remote: RemoteUrl): String =
        "http://" + remote.host + ":" + remote.port + remote.rawPath

    /**
     * 从地址的路径段里取一个**能落盘的文件名**。
     *
     * 两步：解百分号编码，再过一遍 [ShareList.sanitize]（取尾巴、换非法字符、防空防超长）。
     * 取不到名字（地址以斜杠结尾）时回 [ShareList.FALLBACK_NAME]，**不猜**。
     */
    fun fileNameOf(rawPath: String): String {
        val last = rawPath.substringAfterLast('/')
        return ShareList.sanitize(decodePath(last).orEmpty())
    }

    private const val HEX = "0123456789ABCDEF"

    private fun hexOf(ch: Char): Int? = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> null
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        else -> "Unknown"
    }
}
