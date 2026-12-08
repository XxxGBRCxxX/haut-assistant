package com.haut.assistant.lib

import java.util.Base64

/**
 * 学校 WebVPN（深信服 rump，`webvpn.haut.edu.cn`）的**地址编码**与几句实话。
 *
 * 本文件**零 android import、不发任何请求** —— 所有东西都能在 JVM 单测里钉住
 * （真打过的地址当夹具，见 `WebVpnTest`）。真正发请求的是 [LibHttp] 的代理模式。
 *
 * ## 一、校外为什么要经过它
 * 校外的直连请求到不了 `libspace` / `wslib` 的接口（会被学校的网络准入页截住，回一页 HTML）。
 * 学校的 WebVPN 是**服务端代取**：App 把请求交给 `webvpn.haut.edu.cn`，由它去访问目标站点。
 * 2026-10-15 实测：经它的那个地址发 OPAC 的检索 POST，回的是**原样 JSON**
 * （`200 / application/json;charset=utf-8 / 6580 字节 / total 2806`，与校内直连逐字相同），
 * POST body **没有被改写**。原始记录在 `_work/lib/WEBVPN_NOTES.md`。
 *
 * ## 二、地址长什么样（**不是** `/http/<编码>/` 那种）
 * ```
 * https://webvpn.haut.edu.cn/webvpn/<scheme 段>/<host 段>/<原始 path?query>
 * ```
 * 两段都是 **Base64**，解出来是「`.` 开头的一串点分十进制」。实测（2026-10-15，真打过、回 200 JSON）：
 * ```
 * https://webvpn.haut.edu.cn/webvpn/LjE1Mi4yMTQuMTY1LjIxMS4yMTM=
 *   /LjE1Ni4yMDMuMTQ3LjIxNC4yMTAuMTQ4LjE0OC4xNTguOTYuMTYwLjE1MC4yMTkuMjE4LjE0OC4yMDAuMTUyLjIxNS4xNDQuMTUxLjE2NQ==
 *   /meta-local/opac/search/
 * ```
 * （上面为了看得清断成三行，真正拼起来时中间**没有**换行。）
 *
 * ## 三、编码算法（照着这段就能实现，不用看脚本）
 * 密钥串**是全局常量、不随账号与会话变**（用两个不同的会话比对过，两段编码逐字节相同）：
 * ```
 * KEY = "0b1cb319285fffc4bb476a5a035af054"      // 32 个字符，循环使用
 * ```
 * 对要编码的明文 `s`（第 1 段是 scheme，第 2 段是 `host[:端口]`）：
 * ```
 * 1) n[i] = s[i].code + KEY[i % 32].code            // 就是「加」，不是异或、不是查表
 * 2) 拼成 "." + n[0] + "." + n[1] + ... + "." + n[最后]   // 开头就有一个点，点分十进制，末尾没有点
 * 3) 对这一串 ASCII 做**标准 Base64**（带 "=" 补位），原样放进路径里
 * ```
 * 几个必须知道的后果：
 * - `encode("http")` 与 `encode("https")` 只差末尾一位 —— 因为前者是后者的前缀，
 *   `https` 多出来的那个 `s` 按 `KEY[4]` 加成 `115+98=213`。实测两段分别是
 *   `LjE1Mi4yMTQuMTY1LjIxMQ==` 与 `LjE1Mi4yMTQuMTY1LjIxMS4yMTM=`。
 * - **大小写、数字、`-`、`.` 一律按 charCode 原值加，没有特判。**
 * - base64 结果里**不会出现 `+` 与 `/`**（输入全是数字与点，实测 20 万个随机 host 零命中），
 *   所以直接拼进 URL 路径是安全的；`=` 补位**必须保留**，不要再编码一次、也不要 strip。
 * - **`&` `?` `=` 属于外层 URL，不属于编码**：把原始 path 与 query **原样**接在两段后面就行。
 * - path/query 里的中文由**调用方**自己按常规 `URLEncoder.encode(x, "UTF-8")` 处理
 *   （host 段永远是 ASCII，不涉及）。
 *
 * ## 四、本文件**没验到**的（如实列出，别当已验）
 * 1. **没能模拟真正的校外网络**：探测这台机器本身在校园网侧。经代理的请求都只发到
 *    `webvpn.haut.edu.cn`，由它在服务端去取目标站，而且两段编码里**不含客户端 IP**
 *    —— 原理上客户端在哪一侧不该有影响，但「从 5G 真的能不能用」**没实测**。
 * 2. **CAS 连续输错之后会不会加验证码/滑块**：没验（只提交过 1 次密码，成功即止，不去撞锁号）。
 *    真遇上验证码必须老实退回「让用户在浏览器里登一次」。
 * 3. **`wslib`（智慧空间）的写接口经代理的行为**：没验（预约/取消/签到要真令牌 + 开馆时段）。
 *    只验到 `Authorization` 头**原样透传**（带假令牌经代理回 94 字节、不带回 116 字节，
 *    与直连的两种回包逐字节一致）。
 * 4. **非 443 端口**只验了编码（`a.cn:8443` 的 host 段能被正确写出来），没真打通一个非 443 的服务。
 * 5. **票据过期后的自愈**（代理被弹回登录页 → 补登一次 → 原样重发一次，见 `LibHttp.sendWithVpnFallback`）
 *    **没有在真机上验过**：形状是照 2026-10-15 的实测写的（票据过期时 302 到
 *    `/rump_frontend/login/`、那张 CAS 表单能直接 POST、`Max-Age` 约 3540 秒），
 *    但「过期那一刻真的被弹回登录页、补登完那一次真的能拿回 JSON」这一步只有用户在流量下能验。
 */
object WebVpn {

    /** WebVPN 的主机名 */
    const val DOMAIN = "webvpn.haut.edu.cn"

    /** WebVPN 的站点根（不带尾斜杠） */
    const val BASE = "https://webvpn.haut.edu.cn"

    /**
     * 会话票据那张 Cookie 的**名字**。
     *
     * ⚠️ 判断「登没登上 WebVPN」必须认**名字**，不许用「罐里有没有 `haut.edu.cn` 的 Cookie」
     * 那种粗判据 —— CAS 那几步会往同一个罐里放 `CASTGC` / `CASPRIVACY`，
     * 粗判据会把「只有 CAS 的票据、没有 WebVPN 票据」说成已登录。
     */
    const val COOKIE = "my_client_ticket"

    /** 票据的域。实测它是 `Domain=haut.edu.cn; Path=/; HttpOnly`，所以 `webvpn.haut.edu.cn` 也带得上。 */
    const val COOKIE_DOMAIN = "haut.edu.cn"

    /** 代理路径的前缀（后面紧跟 scheme 段） */
    const val PROXY = "/webvpn/"

    /** 第 1 段（scheme）固定用这个：实测用 `http` 会被 301 改写成 `https` 那一版，直接用 `https` 一次到位。 */
    const val SCHEME = "https"

    /**
     * 编码密钥。**全局常量**（两个不同会话比对过，逐字节相同），所以地址可以**离线拼**，
     * 不必每次都去问 `/rump_frontend/connect/`。
     */
    const val KEY = "0b1cb319285fffc4bb476a5a035af054"

    /** 用户自己打开的那一页（`/rump_frontend/nav/` 未登录时会弹到 CAS 登录页） */
    val NAV_URL: String get() = BASE + "/rump_frontend/nav/"

    /**
     * WebVPN 这条路要进的 CAS 地址（`service` 指向 `loginFromCas`）。
     *
     * 它**不是** 302 自动跳过去的：`/rump_frontend/login/` 那一页是用
     * `onload` 去点一个 `<a>`（浏览器里才动），所以这个地址得自己拼。
     */
    const val CAS_ENTRY =
        "https://mapp.haut.edu.cn/cas/login" +
            "?service=https%3A%2F%2Fwebvpn.haut.edu.cn%2Frump_frontend%2FloginFromCas%2F"

    /** 登录之后拿来探「票据还有效没」的那条接口（门户自己用的第一条请求） */
    const val PROBE_PATH = "/rump_frontend/getHomeParam/"

    // ------------------------------------------------------------ 编码（纯逻辑）

    /**
     * 把一段明文编成 WebVPN 路径里的那一段 base64（算法见类注释第三节）。
     *
     * 传 `"https"` 得到 scheme 段，传 `"libspace.haut.edu.cn"` 得到 host 段。
     * 空串会编成 `"."` 的 base64（`Lg==`）—— 调用方不该这么用，但也不许抛异常：
     * 拼地址这件事失败时应该由 [url] 那边回一个能一眼看出的坏地址，而不是让界面崩。
     */
    fun encode(host: String): String {
        val sb = StringBuilder(host.length * 4 + 1)
        sb.append('.')
        for (i in host.indices) {
            if (i > 0) sb.append('.')
            sb.append(host[i].code + KEY[i % KEY.length].code)
        }
        return Base64.getEncoder().encodeToString(sb.toString().toByteArray(Charsets.UTF_8))
    }

    /**
     * 目标站点的 host 段该写什么：**默认端口 443 不写端口，非默认端口写成 `host:端口`**。
     *
     * 实测 `a.cn:8443` 编出来的明文正好是那九个字符 `a.cn:8443`，
     * 而 `libspace.haut.edu.cn`（443）就是不写端口的那个。
     */
    fun hostSegment(host: String, port: Int): String {
        val h = host.trim()
        if (h.isEmpty()) return h
        return if (port <= 0 || port == 443) h else h + ":" + port
    }

    /**
     * 拼出**代理路径**（以 `/webvpn/` 开头，给 OkHttp 当相对地址用）。
     *
     * [pathAndQuery] 要**原样**传目标的路径与查询串（含结尾那个斜杠，含 `?a=1&b=2`）。
     * 不以 `/` 开头时会自动补一个 —— 工程里两个站的调用点都带 `/`，补这一下只是别拼出坏地址。
     */
    fun path(host: String, pathAndQuery: String): String {
        val h = host.trim()
        val tail = pathAndQuery.trim()
        val slash = if (tail.isEmpty()) "/" else if (tail.startsWith("/")) tail else "/" + tail
        return PROXY + encode(SCHEME) + "/" + encode(h) + slash
    }

    /** 拼出**完整地址**（`https://webvpn.haut.edu.cn` + [path]） */
    fun url(host: String, pathAndQuery: String): String = BASE + path(host, pathAndQuery)

    // ------------------------------------------------------------ 判页（纯逻辑）

    /** WebVPN 自己那页登录页上会出现的字样（命中一个就算） */
    private val LOGIN_WORDS = listOf(
        "/rump_frontend/login",
        "loginFromCas",
        "统一认证中心跳转中",
        "资源导航登录"
    )

    /**
     * 这一份正文是不是 **WebVPN 自己的登录页**。
     *
     * 用法：代理请求一旦被判定「没登录」，服务器回的是 302（`Location` 里有
     * `/rump_frontend/login/`）或者这一页 HTML —— 认出来就该去重新登录，
     * 而不是把这一页当成「图书馆回的格式看不懂」。
     *
     * 口径取**硬特征**（路径、专有跳转名、页面上那两句话），
     * 不许用「整页里随便一个 login 字样」那种松判据。
     */
    fun looksLikeLoginBody(text: String): Boolean {
        if (text.isBlank()) return false
        return LOGIN_WORDS.any { text.contains(it) }
    }

    /**
     * 这一份正文是不是**一页网页**（而不是接口该回的 JSON）。
     *
     * 校外的直连被学校的网络准入页截住时，回的就是一页 HTML（HTTP 状态还是 200），
     * 这时请求**根本没到图书馆的接口**，所以改走 WebVPN 重试一次是安全的。
     *
     * 判据只有一条：去掉前导空白之后**第一个字符是 `<`**。
     * JSON 正文永远不可能以 `<` 开头，所以这一条既够用、又不会把正常回包误判成网关页。
     */
    fun looksLikeGatewayShell(text: String): Boolean {
        val t = text.trimStart()
        return t.isNotEmpty() && t[0] == '<'
    }

    /**
     * **经代理回来的这一份正文，算不算「真的拿到数据了」**（`LibHttp` 拿它判代理那一趟成没成）。
     *
     * ## 为什么必须有这一条（这是 2026-10-16 那个 bug 的第二个根因）
     * `LibHttp.call` 早先只写了 `if (second is NetResult.Ok)` 就算「代理成功」。
     * 可是 **HTTP 200 不等于拿到数据**：票据一过期，WebVPN 会 302 到它自己的登录页
     * （`/rump_frontend/login/`），OkHttp 跟完跳转回来正好是 **200 + 一页 HTML**
     * ——于是这一页 HTML 被当成了「代理成功」的成果交回上层，
     * 用户看到的就是那一页网页里的字（真机截图里那句「图书馆的接口只在校园网里开放」就是这么来的，
     * 而且**补登的机会被这一句「成功」吞掉了**）。
     *
     * 判据三条，都是硬的：
     * - 正文空白 ⇒ 什么都没拿到；
     * - 命中 [looksLikeLoginBody]（WebVPN 自己的登录页）⇒ 那一趟被 WebVPN 截住了，**没到图书馆**；
     * - 命中 [looksLikeGatewayShell]（一整页网页）⇒ 同上，接口不会回网页。
     *
     * ⚠️ **故意不要求「正文必须是 JSON」**：图书馆这两个站现在回的都是 JSON，但把
     * 「必须是 JSON」当判据，将来接一个非 JSON 的接口（纯文本、图片流）就会误判成失败；
     * 「不是登录页、也不是一页网页」已经够把「被 WebVPN 自己截住」这一种挡掉了。
     */
    fun proxyBodyUsable(text: String): Boolean {
        if (text.isBlank()) return false
        if (looksLikeLoginBody(text)) return false
        return !looksLikeGatewayShell(text)
    }

    // ------------------------------------------------------------ 给用户看的话

    /**
     * 状态那一行的一句实话（**说明句不写冒号**，也不出现网址）。
     *
     * [enabled] = 设置里那颗开关，[ticket] = 现在罐里有没有那张票据，
     * [ticketStale] = **上一次经代理的请求被弹回了 WebVPN 自己的登录页**
     * （＝「用了才知道」的那件事已经有答案了，见 `LibHttp.lastWebVpnNeedsRelogin`）。
     *
     * ## 为什么这里**不判「票据过期没过期」**（2026-10-16 定案，二选一选了改措辞）
     * 早先这一档写的是「票据还在」—— 那是一句**承诺**，而我们其实判不了它，因为到期时间
     * 落盘就丢了：
     * - 票据的寿命在 `my_client_ticket` 那个 JWT 的 `Max-Age` 里（实测约 3540 秒 ≈ 59 分钟）。
     *   OkHttp 收到它时**算得出**到期时刻，可是 `LibHttp.snapshot` 落盘的格式只有
     *   「域 / 路径 / 名 / 值」四列，`restore` 建出来的是一个**没有到期时间**的 Cookie
     *   （`Cookie.Builder()` 不设 `expiresAt` 就是永不过期）⇒ 冷启动之后再也判不出来；
     * - 「自己记拿到票据的时刻」也一样要跟着票据一起落盘才有意义，而 `LibSession` 存的
     *   是一条条 Cookie 文本、没有给时间留位置。为它多加一个偏好键、再处理
     *   「换账号 / 退出图书馆登录 / 票据过期」这些岔路，是**为一个本来就说不准的判据**
     *   添一层会出错的状态 —— 收益不抵风险。
     *
     * 真正靠得住的判据在线上：**票据一旦不能用，代理回来的就是 WebVPN 自己的登录页**
     * （实测 302 到 `/rump_frontend/login/`，那一页带「统一认证中心跳转中」）。
     * 所以这里只说本机能说清的 —— 有没有那张票据；过没过期交给 [ticketStale]
     * 与「真用一次」说了算，[ticketStale] 为真时直接指路去重登一次。
     */
    fun statusText(enabled: Boolean, ticket: Boolean, ticketStale: Boolean = false): String = when {
        !enabled -> "校外走 WebVPN 关着"
        ticketStale ->
            "校外走 WebVPN 开着，本机那张票据上次用的时候被弹回了登录页，去「图书馆登录」那一页把 WebVPN 重新登一次"
        ticket -> "校外走 WebVPN 开着，本机存着一张票据（过没过期要真用一次才知道）"
        else -> "校外走 WebVPN 开着，还没登录过（校外第一次用要先登一次）"
    }

    /**
     * 「这次到底是走了直连还是代理」的一句实话，给「我的」那一页用。
     *
     * [viaProxy] = 刚才那一次请求**真的是经代理发出去的**（[LibHttp] 会在回退时记下这件事）。
     */
    fun routeText(viaProxy: Boolean, enabled: Boolean, ticket: Boolean): String = when {
        viaProxy -> "现在这一条经学校的 WebVPN 转发"
        enabled && !ticket -> "现在是直连（WebVPN 还没登录，校外可能要登一次）"
        enabled -> "现在是直连（直连不通才会改走 WebVPN）"
        else -> "现在是直连"
    }
}
