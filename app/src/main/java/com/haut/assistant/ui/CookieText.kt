package com.haut.assistant.ui

/**
 * 「登录凭据」页的全部判据与文案（纯逻辑，零 `android.*` 依赖）。
 *
 * ## 为什么把这一页的逻辑单独拎出来
 * 这一页显示的是**等同于账号的东西**：谁拿到这几个 Cookie，谁就能以你的身份进教务。
 * 所以「哪些算登录凭据」「掩码多长」「复制出去的是原文还是掩码」这些判断不能散在
 * Composable 里靠肉眼盯 —— 一旦手滑把原文拼进复制内容，用户是察觉不到的。
 * 放在这里可以被单测逐条钉住。
 *
 * 2026-10-15 第二批起这一页上还有**图书馆那两个平台**（书目检索与智慧空间）的登录：
 * 它们的判据、两行摘要与「清掉图书馆登录」那几句文案也归这里，见 [Facts] / [Site] / [sites]。
 *
 * ## 三条不许松动的规矩
 * 1. **掩码长度与原值无关**：[mask] 永远回固定个数的圆点。真正的密码条不泄露长度；
 *    如果按原值长度画点，「8 位还是 200 位」这种信息就白白送出去了。
 * 2. **认不出的行直接丢**：列数不足、域名为空的行一律不进列表，不猜、不补默认值。
 * 3. **复制默认只给掩码**：未展开时复制出去的内容里**不含任何原值**。
 */
object CookieText {

    /** CookieJar 里的一条 Cookie（`expiresAt` 不显示，故不进这个模型）。 */
    data class Row(
        val domain: String,
        val path: String,
        val name: String,
        val value: String,
        val sensitive: Boolean
    )

    /**
     * 明确算「登录凭据」的名字。**忽略大小写与首尾空白**。
     *
     * `route` 是正方按负载均衡节点发的路由标记，丢了会掉到别的节点上表现为「没登录」；
     * `CASTGC` 是 CAS 的票据；`SERVERID` 是服务端会话粘性标记 —— 这几个都不是内容数据，
     * 而是**身份本身**，所以按凭据对待。
     */
    private val CREDENTIAL_NAMES = listOf(
        "JSESSIONID",
        "route",
        "CASTGC",
        "JSESSIONID_JWGLXT",
        "SERVERID",
        "rememberMe"
    )

    /**
     * 名字里含这两个子串的一律按凭据对待（各家教务/网关会自造 `XSESSION`、`access_token` 之类）。
     */
    private val CREDENTIAL_PARTS = listOf("session", "token")

    /**
     * 解析 [com.haut.assistant.net.AccountCookieJar.dump] 的文本。
     *
     * 每行格式：`domain \t path \t name \t value \t expiresAt`（第五列可能为空）。
     * **列数不足五列、域名为空、名字为空的行一律丢掉**；保持原顺序（用户对顺序有记忆，
     * 跳序会让人以为少了东西）。
     *
     * 为什么第五列只是「不显示」也要求它在：五列是 `dump()` 的固定形状，少了列说明手里
     * 这段文本不是一份完整的 dump（可能是被截断的日志、也可能是别的什么东西），
     * 那就整行丢掉 —— 与 `AccountCookieJar.restore()` 的判据保持一致，宁可少显示也不猜。
     * 但**不校验第五列能不能读成长整数**：这一页不显示过期时间，格式怪不影响显示，
     * 而 `restore()` 那边读不出来是要丢的（它得据此重建 Cookie）。
     */
    fun rows(dump: String): List<Row> {
        if (dump.isBlank()) return emptyList()
        val out = ArrayList<Row>()
        for (line in dump.split('\n')) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 5) continue
            val domain = parts[0].trim()
            val name = parts[2].trim()
            if (domain.isEmpty() || name.isEmpty()) continue
            out += Row(
                domain = domain,
                path = parts[1].trim(),
                name = name,
                value = parts[3],
                sensitive = isCredential(name)
            )
        }
        return out
    }

    /**
     * 这个名字算不算登录凭据。
     *
     * **统计用的 Cookie 不算**：`_ga` / `_gid` 这类是访问统计，显示成「登录凭据」会让
     * 用户以为「清掉它就相当于退出登录」，而实际上清掉它登录照样有效 —— 把两者混在一起，
     * 用户对「哪个才是命根子」的判断就废了。
     */
    fun isCredential(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        if (CREDENTIAL_NAMES.any { it.equals(trimmed, ignoreCase = true) }) return true
        val lower = trimmed.lowercase()
        return CREDENTIAL_PARTS.any { lower.contains(it) }
    }

    /** 圆点个数固定，与原值长度无关。空值不加点（空就是空，画十个点会让人以为有内容）。 */
    private const val MASK_DOTS = 10

    fun mask(value: String): String = if (value.isEmpty()) "" else "•".repeat(MASK_DOTS)

    /**
     * 这一条当前该显示什么。
     *
     * @param reveal true 回原值；原值为空时回「（空值）」—— 直接回空串会让人以为界面坏了。
     */
    fun shownValue(row: Row, reveal: Boolean): String {
        if (!reveal) return mask(row.value)
        return if (row.value.isEmpty()) "（空值）" else row.value
    }

    /** 按域分组，**保持各域首次出现的顺序**（LinkedHashMap 语义，不用排序）。 */
    fun group(rows: List<Row>): List<Pair<String, List<Row>>> {
        val map = LinkedHashMap<String, MutableList<Row>>()
        for (r in rows) {
            val list = map.getOrPut(r.domain) { ArrayList() }
            list += r
        }
        return map.map { (domain, list) -> domain to list.toList() }
    }

    /** 一句话说清本机存了多少。空表也要说人话，不回空串。 */
    fun summary(rows: List<Row>): String {
        if (rows.isEmpty()) return "本机现在没有保存任何 Cookie"
        val domains = group(rows).size
        val cred = rows.count { it.sensitive }
        val credText = if (cred == 0) "其中没有登录凭据" else "其中 $cred 条是登录凭据"
        return "本机保存了 $domains 个域的 ${rows.size} 条 Cookie，$credText"
    }

    /** 红色提示卡的正文。一句话说完：等于身份、别外传、别截图、别粘到聊天工具。 */
    fun sensitiveHint(): String =
        "这些 Cookie 等同于你的登录状态：谁拿到，谁就能以你的身份登录教务系统，" +
            "看到你的课表、成绩和个人信息。请不要截图、不要发给别人、不要粘到聊天工具里。"

    /**
     * 「复制」按钮的内容。
     *
     * **未展开时只拷掩码**，并且末尾明说当前拷的是哪一种 —— 用户点完「复制」之后
     * 手上拿的是什么，必须在界面上说清楚，不能靠他回忆刚才有没有点过「全部显示」。
     */
    fun copyBlock(rows: List<Row>, reveal: Boolean): String {
        if (rows.isEmpty()) return "本机现在没有保存任何 Cookie"
        val body = rows.joinToString("\n") { r ->
            "${r.domain}${r.path} ${r.name} = ${shownValue(r, reveal)}"
        }
        val tail = if (reveal) "（值已显示，注意不要泄露）" else "（值已隐藏）"
        return "$body\n$tail"
    }

    /**
     * 说清这一页与导出功能的边界：**这一页的东西不进 PDF、不进图片、不进日志**。
     * 导出功能会把页面内容写成文件，而文件会被分享出去 —— 这两件事必须分开。
     */
    fun exportNote(): String =
        "这一页只在屏幕上显示：它不会进导出文件（PDF / 图片），也不会写进日志。" +
            "只有你点右上角的复制按钮，内容才会进剪贴板。"

    // ============================================================ 图书馆与智慧空间
    //
    // 这一块是 2026-10-15 第二批加的：登录凭据页以前只有教务那几条 Cookie，而图书馆
    // 那两个平台（书目检索与智慧空间）是另外两条登录，用户在这一页看不到它们，
    // 「到底登上了没有」只能靠猜。三条取舍写在这里，改动前先看一眼：
    //
    //   1. 「登没登上」只认现成的那两个方法（OpacApi.hasSession / WslibApi.isLoggedIn），
    //      **不看罐里有没有 Cookie**。LibCas 的 KDoc 记着那次误判：统一身份认证 mapp 的
    //      Cookie 与书目系统的 Cookie 落在**同一个罐**里，粗判据会把「没登上」说成「已登录」，
    //      而拿那个会话去调需要登录的接口还是 401（当时点的是「委托预约」，那条老路
    //      2026-10-16 已经改成去智慧空间约座位了）。
    //   2. 内容（列出哪几条 Cookie）与判据**用同一个域口径**：只列属于这个站点自己域的
    //      Cookie，所以永远不会出现「状态说没登录、下面却列着三条」这种自相矛盾的画面。
    //   3. token 只露前 8 位。它是 bearer 凭据（谁拿到谁就能替你约座位），全文显示既没人
    //      会照着念、又让一次截图外传就是灾难 —— 只露一小截反而把「这是把凭据」说得更清楚。

    /** 图书馆那两个站点在界面上的名字（与 `lib/PlatformLoginText` 的那两行同名，口径一致）。 */
    const val SITE_OPAC_NAME = "图书馆书目系统"
    const val SITE_WSLIB_NAME = "智慧空间"

    /** token 只露前这么多个字符。 */
    private const val TOKEN_HEAD = 8

    /**
     * 一个站点的原始事实（界面从 `LibClients` 读一眼就有的那几样）。
     *
     * [lines] 是 `LibHttp.snapshot()` 那个形状，一行一条、四列、制表符分隔。
     */
    data class Facts(
        /** 这个站点自己的域，传 `LibHttp.DOMAIN_OPAC` 或 `LibHttp.DOMAIN_WSLIB` */
        val domain: String,
        /**
         * 判据给的结果：书目系统用 `OpacApi.hasSession()`、智慧空间用 `WslibApi.isLoggedIn()`。
         * **不许拿「罐里有没有 Cookie」充当它**（见上面第 1 条）。
         */
        val loggedIn: Boolean,
        val lines: List<String>,
        /** 智慧空间那把 bearer token；书目系统没有这一项，传空串（这里也确实不看它） */
        val token: String = ""
    )

    /**
     * 界面上一个站点要显示的东西。
     *
     * [cookies] 只含**属于这个站点自己域**的 Cookie（见上面第 2 条）。空列表就是这一行
     * 底下一条明细都不画 —— **不补一行假的**（补一行「暂无」会让人以为罐里真有那么一条）。
     */
    data class Site(
        val name: String,
        val loggedIn: Boolean,
        val cookies: List<Row>,
        /** 内容摘要：书目系统一行，智慧空间两行（Cookie 一行 + token 一行） */
        val summaryLines: List<String>
    ) {
        /** 状态那三个字，与 `lib/PlatformLoginText` 里那套说法逐字一致。 */
        val statusText: String get() = if (loggedIn) "已登录" else "没登录"
    }

    /**
     * 两行站点，**顺序固定**：先书目系统、后智慧空间（与个人主页那张登录状态卡同一个顺序，
     * 按状态排的话用户刚登录完一行就会换位置）。
     */
    fun sites(opac: Facts, wslib: Facts): List<Site> {
        val a = cookiesOf(opac)
        val b = cookiesOf(wslib)
        return listOf(
            Site(
                name = SITE_OPAC_NAME,
                loggedIn = opac.loggedIn,
                cookies = a,
                summaryLines = listOf(cookiesSummary(a))
            ),
            Site(
                name = SITE_WSLIB_NAME,
                loggedIn = wslib.loggedIn,
                cookies = b,
                summaryLines = listOf(cookiesSummary(b), tokenSummary(wslib.token))
            )
        )
    }

    /** 属于这个站点自己域的那些 Cookie（域口径与 `LibHttp.hasHostCookies` 一致）。 */
    private fun cookiesOf(facts: Facts): List<Row> =
        libRows(facts.lines).filter { within(it.domain, facts.domain) }

    /**
     * 解析 `LibHttp.snapshot()` / `LibSession.cookies()` 的文本（一行一条，四列）。
     *
     * 列数不足四列、域名或名字为空的行一律丢掉 —— 与教务那条 [rows] 同一个态度：
     * 认不出的东西不猜、不补默认值。**不校验路径**：这一页只是显示，路径长得怪不影响看，
     * 而 `LibHttp.restore` 那边读不出来是要丢的（它得据此重建 Cookie）。
     */
    fun libRows(lines: List<String>): List<Row> {
        val out = ArrayList<Row>()
        for (line in lines) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 4) continue
            val domain = parts[0].trim()
            val name = parts[2].trim()
            if (domain.isEmpty() || name.isEmpty()) continue
            out += Row(
                domain = domain,
                path = parts[1].trim(),
                name = name,
                value = parts[3],
                sensitive = isCredential(name)
            )
        }
        // **排一次序**：`LibHttp.snapshot()` 走的是 `ConcurrentHashMap.values`，
        // 同一份凭据两次读出来顺序可能不一样 —— 不排的话摘要里那几个名字会自己换位置、
        // 明细里的行也会跳。按「域 → 路径 → 名字」排，同一份数据永远同一个样子。
        return out.sortedWith(compareBy({ it.domain }, { it.path }, { it.name }))
    }

    /**
     * 这个域能不能用在这条 Cookie 上：去掉前导点、**必须卡在点的边界上**。
     *
     * 与 `LibHttp` 内部那份判据同一套。早先写成单纯的 `endsWith` 会让
     * `evil-haut.edu.cn` 命中 `haut.edu.cn` 这条 Cookie（等于把会话发给名字里带后缀的别的域）。
     */
    private fun within(host: String, domain: String): Boolean {
        val d = domain.trim().removePrefix(".").lowercase()
        val h = host.trim().removePrefix(".").lowercase()
        if (d.isEmpty()) return false
        return h == d || h.endsWith(".$d")
    }

    /**
     * 内容摘要：几条 + 名字。空的时候只说「没有」，**不说「0 条」** ——
     * 「0 条会话 Cookie」读起来像罐里真有那么一条计数，而这里是「一条都没有」。
     *
     * 名字按罐里的顺序一条一条列（不做去重）：条数与名字个数一一对应，
     * 去重之后数就对不上了。
     */
    fun cookiesSummary(cookies: List<Row>): String {
        if (cookies.isEmpty()) return "没有会话 Cookie"
        return cookies.size.toString() + " 条会话 Cookie · " + cookies.joinToString("、") { it.name }
    }

    /**
     * token 露出来的那一截：前 [TOKEN_HEAD] 个字符 + 省略号。
     *
     * **不足 8 位时原样回、不补省略号**：那一位省略号会让一段短 token 看着像被截过，
     * 而它其实一个字符都没少。空值回空串。
     */
    fun tokenHead(token: String): String {
        val t = token.trim()
        if (t.isEmpty()) return ""
        return if (t.length <= TOKEN_HEAD) t else t.substring(0, TOKEN_HEAD) + "…"
    }

    /**
     * token 那一行：**只说长度与前 8 位，全文一个字都不给**（理由见上面第 3 条）。
     *
     * 长度是真的（数的是 token 自己的字符数），不是估的 —— 用户拿它跟别处对得上。
     */
    fun tokenSummary(token: String): String {
        val t = token.trim()
        if (t.isEmpty()) return "没有 token"
        val show = if (t.length <= TOKEN_HEAD) t.length else TOKEN_HEAD
        return "有 token（" + t.length + " 字符）· 只露前 " + show + " 位 " + tokenHead(t)
    }

    /**
     * 「三件独立」那句实话。
     *
     * 与关于页 `ui/AboutScreen.kt` 那段**同一个口径**（那里写的是「是三件独立的东西，
     * 一份过期不会带着另外两份一起掉」）—— 同一件事在两个页面上说法不一致，
     * 用户就会以为其中一处说错了。
     */
    fun independenceNote(): String =
        "图书馆的书目系统与智慧空间各有一条自己的登录状态，也按账号分开存在本机；" +
            "它与教务那份是三件独立的东西，一份过期不会带着另外两份一起掉。"

    /** 按钮旁那句必须说清的边界：清掉的只是图书馆这两套，教务的会话与保险柜里的密码都不动。 */
    fun forgetNote(): String =
        "「清掉图书馆登录」只清图书馆这两套凭据，不动教务的会话，也不动本机保险柜里的密码。"

    fun forgetButton(): String = "清掉图书馆登录"

    fun forgetTitle(): String = "清掉图书馆登录"

    /** 确认弹窗的正文：说清清掉之后**什么还能用、什么要重新登**。 */
    fun forgetConfirm(): String =
        "清掉之后，查书（书目检索、馆藏、借阅趋势、电子版二维码）照样能用，因为它本来就不需要登录；" +
            "约座位与约研讨间是在智慧空间里做的，要重新登一次才能用。"

    /** 清完那一句实话（挂在按钮下面，与清之前那句并排的是同一件事的两种时态）。 */
    fun forgetDone(): String =
        "图书馆这两套凭据已经清掉了。查书照样能用，约座位与约研讨间要重新登。"

    /** 连账号都没有的时候点那颗按钮：说明为什么什么都没清，并指一条真能走的路。 */
    fun noAccountNote(): String =
        "这台手机上还没有登录过的账号。图书馆的登录是按账号分开存的，先在登录页登录一次教务。"
}
