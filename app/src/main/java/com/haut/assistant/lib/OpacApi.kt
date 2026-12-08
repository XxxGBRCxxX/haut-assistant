package com.haut.assistant.lib

import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.ZfJson
import org.json.JSONArray
import org.json.JSONObject

/**
 * 书目检索（libspace.haut.edu.cn，汇文 Space 4.2.47）。
 *
 * ## 实测结论（2026-10-15 全部真打过，记录见 `_work/lib/API_NOTES.md`）
 * 查书这条路**不需要登录**：检索、详情、馆藏、借阅趋势、二维码文本、相关资源都是
 * 普通 200 JSON。需要登录的是 `/opac/requests/` 下面那几个写接口与「我的借阅」，
 * 那部分要 CAS（与教务同一套统一身份认证）。**那几个写接口现在已无调用者** ——
 * 2026-10-16 起「预约」改成去智慧空间约座位，它们留着只为记录接口形状（见 [preg]）。
 *
 * ## 三条不许忘的规矩
 * 1. 筛选值只能用 facet 的 `code`（用显示名筛会回 `total=0` **而不是报错**，很难查）。
 * 2. 解析不出来一律回 [Rejected]，**不要**回「没有结果」——「格式变了」与「真的没有」
 *    是两件事（工程惯例，见 `_work/lib/notes_ui.md` 第 6 条）。
 * 3. 详情里的值是**带 HTML 的串**（`北京:<a href=…>高等教育出版社</a>,2023.06`），
 *    显示前过 [OpacJson.plain] 剥标签。
 */
class OpacApi(
    val http: LibHttp = LibHttp(LibHttp.HOST_OPAC, REFERER)
) {

    // ------------------------------------------------------------ 查书（不需要登录）

    /** 检索（请求体用 [OpacQuery.body] / [OpacQuery.simpleBody] 造） */
    fun search(body: String): NetResult<OpacJson.Page> =
        parsed(read(Send.JSON, SEARCH, body)) { OpacJson.page(it) }

    /** 只要一行关键词的简单检索 */
    fun search(keyword: String, page: Int = 1, pageSize: Int = OpacQuery.DEFAULT_PAGE_SIZE, sortField: String = "relevance"): NetResult<OpacJson.Page> =
        search(OpacQuery.simpleBody(keyword, page, pageSize, sortField))

    /** 书目详情（`detailInfo` 里是中文栏目名 → 带标签的值） */
    fun detail(bibId: String): NetResult<OpacJson.Detail> =
        parsed(read(Send.GET, "/meta-local/opac/bibs/$bibId/infos?detail=true&isMobile=0")) { OpacJson.detail(it) }

    /** 纸本馆藏（馆藏地、索书号、条码、可借状态） */
    fun holdings(bibId: String): NetResult<List<OpacJson.Holding>> =
        parsed(read(Send.GET, "/meta-local/opac/bibs/$bibId/holdings?isMobile=0&relateStat=1")) { text ->
            val root = ZfJson.parse(text) ?: return@parsed null
            val data = ZfJson.obj(root, "data") ?: return@parsed null
            val raw = ZfJson.str(data, "holdings")
            // 注意：这里是**一定**要回的（空数组也是合法结果），所以用 List 包一层
            OpacJson.holdings(raw)
        }

    /** 借阅趋势（近 12 个月的「月 → 次数」） */
    fun trend(bibId: String): NetResult<List<Pair<String, Int>>> =
        parsed(read(Send.GET, "/meta-local/opac/bibs/$bibId/trend")) { OpacJson.trend(it) }

    /** 电子版二维码的**内容文本**（服务器不给图片，图要 App 自己画） */
    fun qrText(bibId: String): NetResult<String> =
        parsed(read(Send.GET, "/meta-local/opac/bibs/$bibId/qr")) { text ->
            OpacJson.qrText(text).ifBlank { null }
        }

    /** 相关资源（同主题/同分类的其它书） */
    fun related(bibId: String, title: String, isJournal: Boolean = false): NetResult<List<OpacJson.Book>> =
        parsed(read(Send.EMPTY, OpacQuery.relatedUrl(bibId, title, isJournal))) { OpacJson.books(it) }

    /**
     * 封面（批量）。
     *
     * 检索回包里的 `thumb` 实测是空串（三本书都没有），真正的封面在
     * `POST /meta-local/opac/search/extend3`：body `{"bibIds":[…]}`（一次可多本），
     * 回 `data[<bibId>][0].imageUrl`。`?coversOnly=true` 加不加一样。
     * 查书**不用登录**，所以封面也不用。
     */
    fun covers(bibIds: List<String>): NetResult<Map<String, String>> {
        if (bibIds.isEmpty()) return NetResult.Ok(emptyMap())
        return parsed(read(Send.JSON, EXTEND3, coversBody(bibIds))) { OpacJson.covers(it, bibIds) }
    }

    /** 检索词建议（输入时的下拉提示） */
    fun suggest(query: String, field: String = "all", size: Int = 7): NetResult<List<String>> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        return parsed(read(Send.GET, "/meta-local/opac/search/_suggest?fieldName=$field&query=$q&size=$size")) { OpacJson.suggest(it) }
    }

    /** 电子资源链接（有电子版才有内容，没有回空数组） */
    fun linkRes(isbn: String): NetResult<List<Pair<String, String>>> =
        parsed(read(Send.GET, OpacQuery.linkResUrl(isbn))) { OpacJson.linkRes(it) }

    // ------------------------------------------------------------ 登录（那几个写接口才需要）

    /**
     * 读者登录入口：`GET /meta-local/opac/cas/rosetta` 会 302 到统一身份认证。
     *
     * **返回的是要用户自己打开的网页地址**：这条链要经过 `http://mapp.haut.edu.cn` 的 CAS，
     * 中间一跳是明文 http（`targetSdk 34` 下 OkHttp 会抛 CLEARTEXT not permitted），
     * 而且 CAS 表单与验证码都该由浏览器/系统 WebView 完成 —— 与教务那套 `LoginApi` 同一条经验。
     */
    fun casLoginUrl(): String = "$USER_SIDE/cas/rosetta"

    /**
     * 拿到 OPAC 侧会话没有。
     *
     * 判据是**图书馆域自己的 Cookie**（真登录之后服务器会发 `meta-opac.session`），
     * 不是「罐里有没有 Cookie」：`LibCas.adoptCasCookies` 会把统一身份认证 `mapp` 的
     * Cookie 搬进同一个罐，粗判据会让界面把「没登上」说成「已登录」（2026-10-15 实测错过）。
     */
    fun hasSession(): Boolean = http.hasHostCookies(LibHttp.DOMAIN_OPAC)

    fun cookies(): List<String> = http.snapshot()

    fun restoreCookies(lines: List<String>) = http.restore(lines)

    /** 退出登录：清掉内存里的 OPAC Cookie（盘上的由 [LibSession] 清） */
    fun forget() = http.clearCookies()

    // ------------------------------------------------------------ 委托（预约，需要登录；2026-10-16 起已无调用者）

    /**
     * 委托前先问「这一册在哪儿取」。
     *
     * ⚠️ 与 [preg] 一样，这条**也已无调用者**（2026-10-16 起书名旁边那颗「预约」改成
     * 去智慧空间约座位），留着是为了记录接口形状。
     *
     * ⚠️ 这条**要登录**（匿名单测过：HTTP 401、正文 0 字节），所以它的回包形状是照前端脚本
     * 推的（见 [OpacJson.pregCandidates] 的注释）。前端也是先调它：`requestType` 用
     * `req.cs.preg` 区分「预约」与「取消预约」。
     *
     * 「认不出」那一支也接 [LibHttp.lastProxyNote]：这一趟如果走过代理，得如实说出来
     * （那一句说的是**这一轮**的事，所以先 [LibHttp.beginRequestRound] 划一轮）。
     */
    fun itemCopies(bibId: String): NetResult<List<OpacJson.PregCandidate>> {
        http.beginRequestRound()
        val body = JSONObject()
        body.put("uid", "")
        body.put("bibId", bibId)
        body.put("requestType", REQUEST_TYPE_PREG)
        val raw = http.postJson(ITEM_COPIES, body.toString(), jsonHeaders())
        return when (raw) {
            is NetResult.Ok -> OpacJson.pregCandidates(raw.data)?.let { NetResult.Ok(it) }
                ?: NetResult.Rejected(BAD_FORMAT, BAD_FORMAT_TEXT + http.lastProxyNote())
            is NetResult.NeedLogin -> raw
            is NetResult.Rejected -> raw
            is NetResult.Failed -> raw
        }
    }

    /**
     * 真的提交一次委托。
     *
     * ⚠️ 这条现在**已无调用者**（2026-10-16 起书名旁边那颗「预约」改成去智慧空间约座位，
     * 见 `ui/lib/LibBookSeatDialog.kt`），留着是为了记录接口形状 —— 别拿它去接新的界面。
     *
     * 请求体照前端脚本逐字拼（`itemBeans` + 那九个字段，认不出的填空串**而不是省掉** ——
     * 前端也是这么发的），`source` 固定 0（网页端）。
     */
    fun preg(pick: OpacJson.PregCandidate): NetResult<String> {
        val raw = http.postJson(PREG, pregBody(pick), jsonHeaders())
        if (raw !is NetResult.Ok) return raw
        val root = ZfJson.parse(raw.data)
        val code = if (root == null) -1 else ZfJson.int(root, "code")
        val msg = if (root == null) "" else ZfJson.message(root)
        return if (code == 0) {
            NetResult.Ok(msg.ifBlank { "委托提交了" })
        } else {
            NetResult.Rejected(code, msg.ifBlank { "图书馆没接受这次委托（回包码 $code）" })
        }
    }

    // ------------------------------------------------------------ 内部

    /** 读接口的三种发法（见 [read]） */
    private enum class Send { GET, JSON, EMPTY }

    /**
     * **读接口的统一入口**：先按现在这套（带库里的 Cookie）发一次，**回的不是 JSON 就按 [VARIANTS]
     * 那张变体矩阵逐个再试，第一个能解析成 JSON 的就当成功**。
     *
     * ## 为什么要多试几条路（这是尽力找数据，不是安慰性重试）
     * 查书、馆藏、趋势、二维码、相关资源、封面、检索词建议**都不需要登录**，而库里的会话一旦过期，
     * 服务器可能把请求带去统一身份认证页（回一页 HTML），于是界面说「图书馆回的格式看不懂」
     * —— 用户 2026-10-15 报的就是这个，去掉 Cookie 重试一次就能拿到结果。
     * 用户 2026-10-16 那台手机上更麻烦：同一条请求回的是**图书馆前端的网页外壳**
     * （见 [OpacJson.looksLikeHtmlShell]），那多半是**这条网络/这个节点**到不了它的接口。
     * 这就不是我们请求体哪里写错了，而是「换一条路也许能过」的事，所以值得多试几种：
     * 去掉 Cookie、去掉地址尾斜杠、按 ajax 请求（很多 WAF 与 SPA 后端靠这个头区分 ajax 与页面导航）、
     * 只接受 JSON。**这几条都是只动这一次请求的形状**，不碰 OkHttp 的全局行为
     * （`followRedirects` 一个字不改 —— 教务那边的 CAS 跳转依赖现在的行为）。
     *
     * ## 三条不许忘的口径
     * 1. 只在**第一次回的确实不是 JSON** 时才逐个试：正常回包（含零结果的 `dataList:null`）一次就够，
     *    别浪费请求；
     * 2. 每个变体各自 `try/catch`（一个炸了继续下一个，`runCatching` 就是干这个的）；
     * 3. 全都不是 JSON 时**回第一次那一份正文**：界面要贴的就是「服务器这次到底回了什么」，
     *    多试了几条**不许**把「服务器不回数据」这件事说得好听一点 —— 正文照旧、原因照旧
     *    （由 [parsed] 按 [OpacJson.whyUnreadable] 逐种说清）。
     *
     * ## 这几条变体**也走 WebVPN**（2026-10-16 修的那一处）
     * 变体是「换一条路也许能过」，而校外的直连压根到不了接口（回的是一页 HTML），
     * 所以它们和第一次一样走 `LibHttp` 那条「先直连、确实没走到服务器才改走代理」的路
     * （`getAnon` / `postJsonAnon` / `postEmptyAnon` 三条现在都接了代理回退）。
     * 2026-10-16 之前这三条是**直连专用**的 —— 于是校外那几种变体一次都没试过代理，
     * 「换一条路」在校外等于没换。
     *
     * 写接口（预约 / 取消 / 签到那几条）**不走这里** —— 那些本来就要登录，匿名重试只会白挨一次 401。
     */
    private fun read(mode: Send, path: String, json: String = ""): NetResult<String> {
        // 划清「这一轮」：代理到底试没试过那句话是**按轮**记的（见 LibHttp.beginRequestRound）
        http.beginRequestRound()
        val first = send(mode, path, json, anon = false, extra = emptyMap())
        if (first !is NetResult.Ok) return first
        if (ZfJson.parse(first.data) != null) return first
        // ★ 2026-10-28 网络日志实证：第一次回的是「统一认证中心跳转中」那种 WebVPN 拦截页时，
        //   后面 4 个匿名变体**一次也救不回来**（日志 #2~#6：同一个 body 连打 5 次，5 次都是那页 HTML）。
        //   拦截发生在网络层，换 Cookie / 换尾斜杠 / 换 Accept 都没用，只是白打 4 个请求、还可能触发风控。
        //   所以这里直接返回第一份原文，让 `parsed()` 去说「需要重新登录 / 换网络」。
        if (OpacJson.looksLikeLoginPage(first.data) || OpacJson.looksLikeHtmlShell(first.data)) return first
        for (v in VARIANTS) {
            val p = if (v.stripSlash) dropTrailingSlash(path) else path
            // 一个变体炸了继续下一个：这里只关心「有没有拿到能解析的正文」
            val r = runCatching { send(mode, p, json, anon = true, extra = v.headers) }.getOrNull()
            if (r is NetResult.Ok && ZfJson.parse(r.data) != null) return r
            // 变体之间留一点间隔：连发在日志里就是「同一请求 160ms 一次」，容易被 WAF 当脚本
            try {
                Thread.sleep(VARIANT_GAP_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        return first
    }

    /** 去掉路径末尾那一个斜杠（`/meta-local/opac/search/` → `/meta-local/opac/search`） */
    private fun dropTrailingSlash(path: String): String {
        // 带查询串的地址（`…?q=1`）不去尾斜杠：那种地址末尾真有一个斜杠时，它多半是**参数值**的一部分
        if (path.contains('?')) return path
        return if (path.length > 1 && path.endsWith("/")) path.dropLast(1) else path
    }

    private fun send(
        mode: Send,
        path: String,
        json: String,
        anon: Boolean,
        extra: Map<String, String>
    ): NetResult<String> {
        // JSON / 空体那两种本来就要 Content-Type 之外的那套头；GET 只带变体自己给的
        // （第一次发 GET 时 extra 是空的，与老行为逐字一致）
        val headers = when (mode) {
            Send.GET -> extra
            Send.JSON, Send.EMPTY -> jsonHeaders() + extra
        }
        return when (mode) {
            Send.GET -> if (anon) http.getAnon(path, headers) else http.get(path, headers)
            Send.JSON -> if (anon) http.postJsonAnon(path, json, headers) else http.postJson(path, json, headers)
            Send.EMPTY -> if (anon) http.postEmptyAnon(path, headers) else http.postEmpty(path, headers)
        }
    }

    /**
     * 解析失败时说清是**哪一种**失败（第九批用户报错后补的；第十一批又分出一支）。
     *
     * 四种原因在用户眼里完全不一样，以前被揉成同一句「格式看不懂」：
     *   · 会话过期被带到登录页 → 说成「要重新登录」并**贴一小段原文**（[OpacJson.loginExpiredText]），
     *     同时给 [NetResult.NeedLogin]（界面会带人去登录，`ui/lib/LibCommon.kt` 的 LibAsync 见这个类型才画那颗按钮）；
     *   · **对面回的是图书馆前端的网页外壳** → [NetResult.Rejected] + [OpacJson.htmlShellText]：
     *     这一支**故意不是 NeedLogin** —— 用户 2026-10-16 早上那张截图就是它被误判成登录页，
     *     界面对他说了句「图书馆那边的登录过期了」，那会骗他去登录（登一次也没用，
     *     这条路还是到不了它的接口）。根因是这条网络，所以话要指向换网络而不是去登录；
     *   · 对面回了一页别的网页 / 回了空 / `code != 0` → 由 [OpacJson.whyUnreadable] 逐种说清，原文照贴；
     *   · 真的改版了 → 才回那句「格式看不懂」。
     *
     * **顺序是硬的**：登录页（有密码输入框那种硬特征）→ 网页外壳 → 其它。
     * 两条判据都不许是「整页里随便一个 login 字样」，见 [OpacJson.looksLikeLoginPage] 的教训。
     *
     * ## 末尾那一句「（也试过经学校 WebVPN 转发一次）」
     * 三条「认不出」的话后面都接 [LibHttp.lastProxyNote]：这一轮取数**如果走过代理**，
     * 就得如实说出来。用户 2026-10-16 那张截图上只有「图书馆的接口只在校园网里开放」一句，
     * 而他的「校外走 WebVPN」是开着的 —— 于是他很自然地以为**根本没走代理**（其实走了，
     * 只是那一趟回来的也是网页）。这一句**不承诺代理通不通**，只说「试过」。
     * 接在**拼出来的文案**后面，不往服务器原文里塞字（原文是要照实贴给用户看的证据）。
     *
     * **重试逻辑与本函数无关**：多试几条路那件事在 [read] 里。
     */
    private fun <T> parsed(raw: NetResult<String>, parse: (String) -> T?): NetResult<T> = when (raw) {
        is NetResult.Ok -> {
            val v = parse(raw.data)
            when {
                v != null -> NetResult.Ok(v)
                OpacJson.looksLikeLoginPage(raw.data) ->
                    NetResult.NeedLogin(OpacJson.loginExpiredText(raw.data) + http.lastProxyNote())
                OpacJson.looksLikeHtmlShell(raw.data) ->
                    NetResult.Rejected(BAD_FORMAT, OpacJson.htmlShellText(raw.data) + http.lastProxyNote())
                else -> NetResult.Rejected(BAD_FORMAT, OpacJson.whyUnreadable(raw.data) + http.lastProxyNote())
            }
        }
        is NetResult.NeedLogin -> raw
        is NetResult.Rejected -> raw
        is NetResult.Failed -> raw
    }

    companion object {
        /** 检索页地址：Referer 必须是它（不带 Referer 时服务器回的是空 JSON，不是 403） */
        const val REFERER = "https://libspace.haut.edu.cn/space/searchList"

        /** 用户自己打开的那一侧（浏览器/WebView 用） */
        const val USER_SIDE = "https://libspace.haut.edu.cn/meta-local/opac"

        /**
         * 图书馆**首页**的地址（「在浏览器里打开图书馆」那颗逃生按钮用的，界面里 `libOpen` 就是打开它）。
         *
         * 取现成的 [LibHttp.HOST_OPAC]（同一个站）再加一个尾斜杠：**地址里不新写一个 `https://`**，
         * 域名真换了也只有一处要改。它**不是** [USER_SIDE] —— 那是要走登录的 OPAC 侧路径，
         * 这一颗按钮要的恰恰是「换个网络、不登录也先看一眼这个站通不通」。
         */
        val HOME_URL: String get() = LibHttp.HOST_OPAC + "/"

        const val SEARCH = "/meta-local/opac/search/"

        /** 封面（批量）：body `{bibIds:[…]}` */
        const val EXTEND3 = "/meta-local/opac/search/extend3"

        /** 封面请求体（纯逻辑、可单测） */
        fun coversBody(bibIds: List<String>): String {
            val arr = JSONArray()
            for (id in bibIds) if (id.isNotBlank()) arr.put(id)
            val body = JSONObject()
            body.put("bibIds", arr)
            return body.toString()
        }

        /**
         * 委托：先问「这一册在哪儿取」，再提交。
         *
         * 这两条地址只由已经无调用者的 [itemCopies] / [preg] 用着（2026-10-16 起
         * 书名旁边那颗「预约」改成去智慧空间约座位）。
         */
        const val ITEM_COPIES = "/meta-local/opac/requests/item_copies"
        const val PREG = "/meta-local/opac/requests/preg"

        /** 前端脚本里区分「预约 / 取消预约 / 借阅申请」的那个字段值 */
        const val REQUEST_TYPE_PREG = "req.cs.preg"

        /**
         * 委托的请求体。
         *
         * 字段名与顺序都照前端脚本抄（那九个字段**一个都不省**，认不出的填空串，
         * 前端也是这么发的）；`source` 固定 0 = 网页端。纯逻辑、可单测。
         */
        fun pregBody(pick: OpacJson.PregCandidate): String {
            val item = JSONObject()
            item.put("callNo", pick.callNo)
            item.put("locaCode", pick.locaCode)
            item.put("serviceLocaCode", pick.serviceLocaCode)
            item.put("remark", "")
            item.put("email", "")
            item.put("mobile", "")
            item.put("deliveryAddr", "")
            item.put("deliveryTime", "")
            item.put("deliveryFlag", "")
            val beans = JSONArray()
            beans.put(item)
            val body = JSONObject()
            body.put("itemBeans", beans)
            body.put("source", 0)
            return body.toString()
        }

        /** 「回的不是我们认识的东西」——与「成功但为空」分开 */
        const val BAD_FORMAT = -1001

        /**
         * [read] 的变体矩阵里的一条变体（**每一条都是匿名**：第①条带 Cookie 的现状单列在 [read] 里）。
         *
         * @param stripSlash 把地址末尾那一个斜杠去掉（`/meta-local/opac/search/` → `…/search`）。
         *   有的网关/前端把「带尾斜杠」与「不带尾斜杠」当成两个不同的路由，前者直接给你 index.html。
         * @param headers 这一次额外带的请求头（会盖掉 [LibHttp] 的同名默认头，见 `LibHttp.builder`）。
         */
        private data class Variant(
            val stripSlash: Boolean = false,
            val headers: Map<String, String> = emptyMap()
        )

        /**
         * [read] 里那条「多试几条路」的矩阵，**按顺序从上往下试**，第一个能解析成 JSON 的就算成功。
         *
         * 顺序与理由（第①条是带 Cookie 的现状，不在这张表里）：
         * ② **匿名** —— 最可能救回来的那一条：库里那份过期会话可能让服务器把我们带去登录页；
         * ③ **匿名 + 地址去掉尾斜杠** —— 网关/前端把两种写法当两个路由时，带尾斜杠的那条回 index.html；
         * ④ **匿名 + `X-Requested-With: XMLHttpRequest`** —— 很多 WAF 与 SPA 后端拿它区分
         *    「ajax 请求」与「浏览器在导航页面」，前者才回数据；
         * ⑤ **匿名 + `Accept` 只要 `application/json`** —— 有的节点按 Accept 决定回页面还是回数据。
         *
         * 这五条**只改这一次请求的形状**：不加参数、不改方法、不动 OkHttp 的全局行为
         * （重定向照旧跟着走 —— 教务那边的 CAS 跳转依赖它）。找不到数据时也不美化结论：
         * 界面拿到的还是第一次那一份正文（见 [read]）。
         */
        /** 变体之间至少等这么久（毫秒）：连发在真机日志里就是同一请求 160ms 一次，容易被 WAF 当脚本。 */
        private const val VARIANT_GAP_MS = 250L

        private val VARIANTS = listOf(
            Variant(),
            Variant(stripSlash = true),
            Variant(headers = mapOf("X-Requested-With" to "XMLHttpRequest")),
            Variant(headers = mapOf("Accept" to "application/json"))
        )

        /**
         * 「真的改版了」那句。**原文现在归 [OpacJson.BAD_FORMAT_TEXT]**（解析层要用它），
         * 这里只是转发一次，两处永远同一句话。
         */
        const val BAD_FORMAT_TEXT = OpacJson.BAD_FORMAT_TEXT

        /** 检索请求头：`POST` 走 JSON（[LibHttp.postJson] 已带 Content-Type） */
        fun jsonHeaders(): Map<String, String> = mapOf("Accept" to "application/json, text/plain, */*")

        /** 组织一次检索（给界面直接用，省得每页都写一遍） */
        fun searchBody(
            keyword: String,
            terms: List<OpacQuery.Term> = emptyList(),
            filters: Map<String, List<String>> = emptyMap(),
            page: Int = 1,
            pageSize: Int = OpacQuery.DEFAULT_PAGE_SIZE,
            sortField: String = "relevance"
        ): String {
            val ts = if (terms.any { !it.isBlank }) terms else listOf(OpacQuery.Term("all", keyword))
            return OpacQuery.body(ts, OpacQuery.filtersOf(filters), page, pageSize, sortField)
        }


    }
}
