package com.haut.assistant.lib

import com.haut.assistant.net.api.ZfJson
import org.json.JSONArray
import org.json.JSONObject

/**
 * 图书馆书目检索（汇文 Space）的回包 → 界面模型（纯逻辑，零 Android import）。
 *
 * ## 全部字段都是从真回包上抄下来的
 * 2026-10-15 匿名打真接口验过，样本存在 `_work/lib/search_title.json`、
 * `_work/lib/detail_infos.json`（书目详情）。这里只记两件容易踩的事：
 *
 * **① `holdings` / `eholdings` 是「JSON 字符串」不是数组** ——
 * 回包里它们是 `"[{\"callNo\":…}]"` 这种二次编码的字符串，直接 `optJSONArray`
 * 拿不到东西，会静默变成「这本书没有馆藏」。所以解析要两步走，见 [holdings]。
 *
 * **② 字段顺序不能信 JSON** —— 详情的 `detailInfo.map` 是一个**键是中文栏目名**的对象，
 * Android 自带的 org.json 用 LinkedHashMap（顺序=服务器给的），JVM 上的参考实现用
 * HashMap（顺序随机）。同一份数据在单测里与手机上排版不同，且随 JVM 版本变。
 * 所以：[Detail.detail] 的顺序由 [DETAIL_ORDER] 决定，认不出的栏目排在后面按名字排序
 * （与 `net/api/ExamTable.columnOrder` 同一条规矩）。
 */
object OpacJson {

    // ---------------------------------------------------------------- 模型

    /** 一条纸本馆藏（`holdings` 数组里的一项） */
    data class Holding(
        val callNo: String,
        val barCode: String,
        /**
         * 馆藏地代码（如 `X62`）。
         *
         * 原来那条委托预约要它（**那条老路 2026-10-16 起已无调用者**，书名旁边那颗「预约」
         * 改成去智慧空间约座位了，见 [OpacApi.preg]）—— 前端脚本里 `itemBeans[].locaCode`
         * 就是这个值。服务器真回的是这个字段（实测样本里有），所以照抄不算猜。
         */
        val locaCode: String,
        val library: String,
        /** 永久馆藏地，如「总馆 - X62 六楼东书库」 */
        val location: String,
        /** 临时馆藏地（在架状态变化时给），如「总馆 - 01 嵩山路流通库」 */
        val tempLocation: String,
        /** 「可借」这类人话状态 */
        val status: String,
        val itemsAvailable: Int,
        val itemsCount: Int,
        val totalCircTimes: Int,
        val vol: String
    ) {
        /** 这本书在这一处能不能借：状态里写着可借，或可用册数大于 0 */
        val canBorrow: Boolean get() = status.contains("可借") || itemsAvailable > 0

        /** 界面上显示的「在哪」：优先临时馆藏地（它才是当前真实位置） */
        val where: String get() = tempLocation.ifBlank { location }
    }

    /** 检索结果里的一条书目 */
    data class Book(
        val bibId: String,
        val title: String,
        val author: String,
        val publisher: String,
        val year: String,
        val isbn: String,
        val classno: String,
        val callnos: List<String>,
        val abstractText: String,
        val docType: String,
        val itemCount: Int,
        val circCount: Int,
        /** 封面图地址（实测多为空串 —— 图书馆那张封面图要登录后才给，界面上要能没有封面） */
        val thumb: String,
        val holdingTypes: List<String>,
        val holdings: List<Holding>
    ) {
        /** 索书号：一本书可能有好几个（不同馆藏地），显示时用「 / 」连起来 */
        val callnoText: String get() = callnos.joinToString(" / ")

        /** 有没有纸本 */
        val hasPrint: Boolean get() = holdingTypes.contains("print") || holdings.isNotEmpty()

        /** 可借的那几条 */
        val borrowable: List<Holding> get() = holdings.filter { it.canBorrow }

        /**
         * 「智能图书馆」列表上那一行位置。
         *
         * 优先说**能借的**那一处（用户要的是「我现在能不能拿到」），
         * 一条能借的都没有时说第一处的馆藏地（并带上它自己的状态原文）。
         */
        val locationText: String
            get() {
                val best = borrowable.firstOrNull() ?: holdings.firstOrNull() ?: return ""
                val where = best.where.ifBlank { "馆藏地没写" }
                val tail = if (best.canBorrow) "可借" else best.status.ifBlank { "状态未知" }
                return where + " · " + tail
            }
    }

    data class FacetItem(val code: String, val name: String, val count: Int)
    data class Facet(val code: String, val name: String, val items: List<FacetItem>)

    /** 一页检索结果 */
    data class Page(
        val total: Int,
        val actualTotal: Int,
        val books: List<Book>,
        val facets: List<Facet>
    )

    /** 书目详情：基本信息 + 编目详情（中文栏目名→内容） */
    data class Detail(
        val base: List<Pair<String, String>>,
        val detail: List<Pair<String, String>>,
        val score: String,
        val clickCount: Int,
        val isElectric: Boolean,
        /** 是否已收藏（未登录时是 false，不要拿它说「你没收藏过」） */
        val collected: Boolean
    )

    // ---------------------------------------------------------------- 解析

    /**
     * 读一页检索结果。
     *
     * **认不出回 null**（不是 JSON、没有 data、没有 dataList、`code != 0`），
     * 空结果回 `books` 为空的 [Page] —— 「图书馆说没有」与「我们没看懂」必须分开，
     * 两者在界面上一句是「没有找到」、一句是「图书馆这次回的东西认不出」。
     */
    fun page(text: String): Page? {
        val root = ZfJson.parse(text) ?: return null
        if (root.opt("code") != null && root.optInt("code", 0) != 0) return null
        val data = ZfJson.obj(root, "data") ?: return null
        // 实测（2026-10-15，真接口）：**一条都没搜到的时候 `dataList` 是 JSON null，不是 `[]`**
        // —— `{"total":0,"actualTotal":0,"dataList":null,"facetList":[…]}`。
        // 以前这里跟着一起 `?: return null`，于是「图书馆说没有」被界面说成了
        // 「图书馆回的格式看不懂（可能改版了）」：这就是用户报的「检索书目报错」的根因
        // （随便搜一个库里的词都能复现，见 `_work/lib/edge_probe.js`）。
        // 只把「键在、值就是 null」当成空结果；键压根没有、或者给了个不是数组的东西，
        // 仍然算「格式变了」。
        //
        // ⚠️ 别用 `isNull("dataList")` 区分这两种：`JSONObject.NULL.equals(null)` 是 true，
        // 所以**键不存在时 `isNull` 也回 true**（Android 与 JVM 两套实现都这样），
        // 那样「格式变了」会被悄悄当成「没有结果」。这里一律先看 `has`，再看值本身。
        if (!data.has("dataList")) return null
        val raw = data.opt("dataList")
        val list = when {
            raw is JSONArray -> raw
            raw == JSONObject.NULL -> JSONArray()
            else -> return null
        }
        return Page(
            total = ZfJson.int(data, "total"),
            actualTotal = ZfJson.int(data, "actualTotal"),
            books = ZfJson.rows(list).map { book(it) },
            facets = facets(data.optJSONArray("facetList"))
        )
    }

    /** 相关资源那个接口的回包与检索一样，只要书 */
    fun books(text: String): List<Book>? = page(text)?.books

    /**
     * 这份正文看起来像**统一身份认证 / 登录页**吗？
     *
     * 只在「明显是一整页网页」时才认：正文去掉开头空白以 `<` 开头，并且命中 [LOGIN_MARKS]
     * 里某一条**硬特征**（真正的密码输入框、CAS 表单自己的隐藏字段、统一认证门户的名字）。
     *
     * ## 2026-10-16 的教训（判据在这一天被收紧）
     * 老口径是「整页里出现 cas / login / password 任一个字样就算登录页」。用户那天早上搜
     * 「高等数学」，服务器回的是**图书馆前端的网页外壳**（SPA 的 index.html），里面
     * 本来就有 `login` 这种字（前端路由与接口路径里带着），于是被认成登录页，界面对用户
     * 说了一句错话「图书馆那边的登录过期了」，把他往登录上引 —— 而那一支根本不是登录问题。
     * 所以现在：**不许拿整页里随便一个 `login` 字样当判据**（`cas` 单独出现也不行，
     * 它常常只是 `cas/rosetta` 这类登录**地址**的一部分）。外壳另由 [looksLikeHtmlShell] 认，
     * 两边都不许再回到「见字就判」那条老路。
     *
     * 认不出就回 false：宁可走 [whyUnreadable] 那条「不认识的网页」，也不冒充「我们知道这是登录页」。
     */
    fun looksLikeLoginPage(text: String): Boolean {
        val t = text.trimStart()
        if (t.isEmpty() || !t.startsWith("<")) return false
        val low = t.lowercase()
        return LOGIN_MARKS.any { low.contains(it) }
    }

    /**
     * 登录页的判据表（一律小写比较，[looksLikeLoginPage] 会先 lowercase）。
     *
     * 每一条都是**登录表单自己的东西**，业务页面与前端外壳都不会平白带上：
     * - `统一身份认证`：认证门户自己写在标题里的名字；
     * - `type=password` / `name=password`（三种引号写法都要列）：真正的密码输入框，
     *   一个只是「提到了登录」的页面不会有它；
     * - `name=execution`（同样三种写法）：CAS 表单那个隐藏字段（Apereo CAS 的登录页逐字有它），
     *   这是「CAS 特征」里最硬的一条。
     *
     * **故意不收**：`login` / `cas` / `password` 这些单词单独出现。用户 2026-10-16 报的那一页
     * 前端外壳里就有它们，拿单词判就是那次误判的根源。
     */
    private val LOGIN_MARKS = listOf(
        "统一身份认证",
        // 2026-12-11（用户真机网络日志 #1/#3/#7）：未登录时 libspace 的检索接口
        // 回的不是 JSON，而是这张只有一行字的跳转页，原文逐字是「统一认证中心跳转中...」。
        // 不带它就会被当成「网页外壳」→ 报「格式不对」，用户看不出是没登录。
        "统一认证中心跳转中",
        "type=\u0022password\u0022",
        "type='password'",
        "type=password",
        "name=\u0022password\u0022",
        "name='password'",
        "name=password",
        "name=\u0022execution\u0022",
        "name='execution'",
        "name=execution"
    )

    /**
     * 这份正文是不是**图书馆前端的网页外壳**（SPA 打包出来的那一页 index.html）？
     *
     * 用户 2026-10-16 早上真机截图：搜「高等数学」时服务器回的既不是 JSON、也不是登录页，
     * 而是图书馆前端的网页外壳 —— 正文开头逐字是
     * `<html><head><script type="text/javascript"> if ('serviceWorker' in navigator) { …`。
     * 那是**这条网络到不了它的接口**（同一个请求在开发机上打真接口是 200 JSON、2806 条），
     * 不是登录过期、更不是图书馆改版了 —— 三件事必须分开说。
     *
     * 判据：[HTML_SHELL_MARKS] 里命中任意一条，且正文去掉开头空白以 `<` 开头。
     * 一条都命中不了就回 false（认不出就是认不出，交给 [whyUnreadable] 的「不认识的网页」那一支）。
     *
     * ## 与 [looksLikeLoginPage] 的顺序
     * **先判登录页、再判网页外壳**（两个调用点 [whyUnreadable] 与 `OpacApi.parsed` 都按这个顺序）。
     * 登录页有密码输入框那种硬特征，外壳没有；反过来外壳有的特征（打包器留下的字）登录页也可能有，
     * 所以只能这个顺序。两边的判据都不许是「整页里随便出现一个 `login` 字样」—— 见那条教训。
     */
    fun looksLikeHtmlShell(text: String): Boolean {
        val t = text.trimStart()
        if (t.isEmpty() || !t.startsWith("<")) return false
        val low = t.lowercase()
        return HTML_SHELL_MARKS.any { low.contains(it) }
    }

    /**
     * 网页外壳的判据表（一律小写比较，[looksLikeHtmlShell] 会先 lowercase）。
     *
     * 六条**逐条的理由** —— 每一条都是「打包器或 SPA 框架自己写进 index.html 的」，
     * 一次正常的 JSON 回包、一页登录表单都不会带上它：
     * - `serviceworker`：用户 2026-10-16 截图那一页里原样的字（`if ('serviceWorker' in navigator)`），
     *   SPA 注册离线缓存用的，业务页面不需要它；
     * - `<div id="app"`：Vue 系（汇文 Space 前端也是这一套）的挂载点，页面主容器；
     * - `<div id="root"`：React 系的挂载点，同上；
     * - `<script type="module"`：现代打包产物的入口写法（老式 `type="text/javascript"` 不算 ——
     *   截图那一页里两种都有，所以光靠这一条认不出来，它是用来兜住别的框架的）；
     * - `vite`：Vite 打包留下的名字（`/@vite/client`、vite 的模块预加载）；
     * - `webpack`：Webpack 打包留下的名字（`webpackChunk…` 这类运行时）。
     *
     * **加新的一条之前先问一句**：它在正常的业务 JSON 回包里会不会出现？
     * 会，就不许加 —— [looksLikeLoginPage] 就是栽在「收了太松的词」这一跤上。
     */
    private val HTML_SHELL_MARKS = listOf(
        "serviceworker",
        "<div id=\u0022app\u0022",
        "<div id=\u0022root\u0022",
        "<script type=\u0022module\u0022",
        "vite",
        "webpack"
    )

    /**
     * 「这份回包为什么认不出」的一句话。
     *
     * 用户 2026-10-15 报的那张截图上，界面对三种完全不同的原因说的是同一句话
     * （「图书馆回的格式看不懂（可能改版了）」）：会话过期被带到登录页、对面回了一页网页、
     * 服务端 `code != 0`，用户拿着那句话什么也做不了。这里把原因分开说，
     * **能说具体就不说「格式看不懂」**，并且把原文前 120 字照实贴出来（便于事后对账）。
     *
     * 说明句里不写冒号（工程硬约定），所以引用原文一律用「」。
     *
     * **顺序是硬的**（2026-10-16 明确）：① 登录页（[looksLikeLoginPage]）→ ② 网页外壳
     * （[looksLikeHtmlShell]，走 [htmlShellText]）→ ③ 原来那些分支。第②条是纠错加的：
     * 它以前被第①条误吞（外壳里也有 `login` 字样），于是「这条网络到不了接口」被说成了
     * 「登录过期」。两支的话**必须不一样**，各写一句就等于这次误判又回来了。
     *
     * 「被带到登录页」那一支说的是 [loginExpiredText] —— 那句话后面**照样贴一小段原文**：
     * 用户 2026-10-16 报的那张截图上，只看到「登录过期了」这一句时谁也说不清对面到底是哪一页
     * （CAS 登录页、校园网关、还是别的认证系统），贴出来才能对账。
     */
    fun whyUnreadable(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return "图书馆这次回了个空响应，一个字都没有"
        if (looksLikeLoginPage(t)) return loginExpiredText(t)
        if (looksLikeHtmlShell(t)) return htmlShellText(t)
        val root = ZfJson.parse(t)
        if (root == null) {
            val head = rawSnippet(t)
            return if (t.startsWith("<")) {
                "图书馆这次回的不是 JSON，是一页网页（可能是校园网关或错误页）。原文前 120 字是「$head」"
            } else {
                "图书馆这次回的不是 JSON。原文前 120 字是「$head」"
            }
        }
        val code = root.optInt("code", 0)
        if (root.has("code") && code != 0) {
            val msg = ZfJson.message(root).trim()
            return if (msg.isBlank()) {
                "图书馆回了错误码 $code，它没写原因"
            } else {
                "图书馆说「$msg」（错误码 $code）"
            }
        }
        if (!root.has("data")) return "图书馆的回包里没有 data 这一段（可能改版了）"
        val data = ZfJson.obj(root, "data") ?: return "图书馆的 data 不是一个对象（可能改版了）"
        if (!data.has("dataList")) return "图书馆的回包里没有结果列表 dataList（可能改版了）"
        return BAD_FORMAT_TEXT
    }

    /** 会话过期时给用户的那句话（[loginExpiredText] 在它后面补原文，所以这里**不带句号**） */
    const val LOGIN_EXPIRED_TEXT = "图书馆那边的登录过期了，去图书馆那一页重新登录一次再搜"

    /**
     * 会话过期那一句 + **服务器这次回的那一页的开头一小段** + [siteHint] 那两条线索。
     *
     * 用户 2026-10-16 报的截图里只有 [LOGIN_EXPIRED_TEXT] 一句，看不出对面回的是哪一页 ——
     * 把原文照实贴出来，用户截图给别人看就能一眼认出是 CAS、校园网关还是别的认证系统。
     * 说明句里**不写冒号**（工程硬约定），引用原文一律用「」。
     *
     * 正文压完是空串（理论上走不到，[whyUnreadable] 已经在更前面挡了空正文）时只回那一句话，
     * 不留一个空引号 —— 这一支也**不带** [siteHint] 那一截（连正文都没有，标题与地址更不会有）。
     */
    fun loginExpiredText(text: String): String {
        val head = rawSnippet(text)
        if (head.isEmpty()) return LOGIN_EXPIRED_TEXT
        return LOGIN_EXPIRED_TEXT + "。服务器这次回的是网页，开头一段是「" + head + "」" + hintTail(text)
    }

    /**
     * 网页外壳那一句（[htmlShellText] 在它后面补原文与 [siteHint]，所以这里**不带句号**）。
     *
     * 2026-10-16 用真机在两种网络下各搜了一次，**把话说到能照做**：
     * 5G（校外）搜不到、校园网 WiFi（过了 STU_HAUT 网络准入认证）搜得到 —— 所以这里点明了
     * 「只在校园网里开放」与那两个名字（STU_HAUT 与「网络准入认证」），用户在手机上一看就知道该做什么。
     *
     * 同一天补上了第二条路（**也是能照做的**）：软件里有「校外走 WebVPN」这一条
     * （学校的 WebVPN 是服务端代取，经它打接口回的是原样 JSON，见 `lib/WebVpn.kt`）。
     * 真机那张截图上，用户的开关是**开着**的、票据也在，可他还是只看到这一句 ——
     * 于是他会以为「这条路根本没用」，而实际原因是**票据过期**、那一趟回来的也是网页
     * （现在这一支末尾会如实补上「（也试过经学校 WebVPN 转发一次）」，见 `OpacApi.parsed`）。
     * 所以这一句里把「打开 WebVPN 并登一次」也写清楚：它不是安慰话，是**另一条真能走的路**。
     */
    const val HTML_SHELL_TEXT =
        "图书馆这次回的是它的网页外壳，不是数据。图书馆的接口只在校园网里开放，流量或者校外网会被转到学校的" +
            "网络准入认证（STU_HAUT），连上校园网 WiFi 并过认证之后再搜就能出来；也可以把「校外走 WebVPN」" +
            "打开并登一次，让学校的 WebVPN 代取"

    /**
     * 「服务器回的是它的网页外壳」那一句 + 开头一小段原文 + [siteHint] 那两条线索。
     *
     * ## 为什么与 [LOGIN_EXPIRED_TEXT] 是**两句不同的话**
     * 用户 2026-10-16 早上那一页网页外壳被老口径判成了登录页，界面说的是「图书馆那边的登录过期了」
     * —— 那句错话会把用户骗去登录（登录一次也没用，接口这条路还是到不了）。外壳这一支的
     * 根因是**这条网络到不了它的接口**，所以要指路「换个网络或者开一次校园网」，
     * 而不是指路去登录。两支的话**必须是两句**，合并就等于这次误判又回来了。
     *
     * 说明句里不写冒号，引用原文一律用「」；正文压完是空串时只回 [HTML_SHELL_TEXT]。
     */
    fun htmlShellText(text: String): String {
        val head = rawSnippet(text)
        if (head.isEmpty()) return HTML_SHELL_TEXT
        return HTML_SHELL_TEXT + "。服务器这次回的开头一段是「" + head + "」" + hintTail(text)
    }

    /**
     * [siteHint] 那一句接在正文后面用的那半截（**带前导句号**，没有线索时是空串）。
     *
     * 抽成一个私有函数只为一件事：两个出口（[loginExpiredText] / [htmlShellText]）的接法
     * 必须逐字一样 —— 各写一遍迟早会一边改了另一边没改。
     */
    private fun hintTail(text: String): String {
        val hint = siteHint(text)
        return if (hint.isEmpty()) "" else "。" + hint
    }

    /**
     * 从这一页网页里抠两条线索 —— `<title>` 的内容、正文里出现的第一个绝对地址的**域名**。
     *
     * 用户 2026-10-16 的要求：光贴正文开头 120 字，能看出「这是一页网页外壳」，
     * 但看不出**是哪台机器的网页**（学校好几个站：图书馆、统一认证、校园网关）。
     * 有了这两条，用户截图给别人看就能一眼认出对面是谁家的页。
     *
     * 规则（两条都要，能给几条给几条）：
     * - 标题：**大小写不敏感**地找 `<title>…</title>`，取中间那段 → 空白压成一个空格并去首尾 →
     *   截到 40 字；找不到回空串。
     * - 地址：正则找正文里**第一个** `https://` 或 `http://` 开头的地址，**只取域名那一段**：
     *   路径、查询串、用户信息（`user:pass@`）与端口（`:3000`）**一律不要** ——
     *   路径里可能带 token、端口是个冒号，这两样都不该出现在给用户看的句子里。
     * - 两条都空就回空串（界面那边于是什么也不加）。
     *
     * 拼出来的形状逐字是
     * `它那一页的标题是「xxx」，正文里出现的第一个地址是 libspace.haut.edu.cn`
     * —— 只有一个时只说那一个；**句子里一个冒号都没有**（域名只留主机名、不带 `https://`）。
     */
    fun siteHint(text: String): String {
        val title = titleOf(text)
        val host = firstHost(text)
        if (title.isEmpty() && host.isEmpty()) return ""
        val parts = ArrayList<String>(2)
        if (title.isNotEmpty()) parts.add("它那一页的标题是「" + title + "」")
        if (host.isNotEmpty()) parts.add("正文里出现的第一个地址是 " + host)
        return parts.joinToString("，")
    }

    /** `<title>` 里那一截文字；找不到 / 是空的回空串 */
    private fun titleOf(text: String): String {
        val m = TITLE_RE.find(text) ?: return ""
        // 复用 rawSnippet：它做的就是「空白压成一个空格 + 去首尾 + 截断」
        return rawSnippet(m.groupValues[1], TITLE_LIMIT)
    }

    /**
     * 正文里第一个绝对地址的**主机名**（小写，去端口）。
     *
     * 认不出、或者地址是 IPv6 字面量（`[::1]` 里面就是冒号，截半截只会更莫名其妙）时回空串
     * —— **宁可一个字都不说，也不往给用户看的句子里塞冒号**。
     */
    private fun firstHost(text: String): String {
        val m = ABS_URL_RE.find(text) ?: return ""
        val authority = m.groupValues[1].substringAfterLast('@')
        if (authority.startsWith("[")) return ""
        return authority.substringBefore(':').trim().lowercase()
    }

    /**
     * 把一段正文压成一小段**可以照实念给人听**的原文。
     *
     * 三件事，缺一不可：
     * - 空白一律并成一个空格（HTML 回包里换行与缩进成堆，原样贴出来要占半屏）；
     * - 首尾空白去掉，**整段都是空白就回空串**（不许回一个全是空格的引号）；
     * - 超过 [limit] 就截断（默认 120 字，与界面上的「原文前 120 字」逐字对得上）。
     *
     * **不做任何别的加工**：不剥标签、不替换引号、不加省略号 —— 这是给用户看的原文，
     * 我们改一个字它就不可信了。
     */
    fun rawSnippet(text: String, limit: Int = 120): String {
        if (text.isEmpty()) return ""
        val flat = text.replace(Regex("\\s+"), " ").trim()
        if (flat.isEmpty()) return ""
        return flat.take(limit.coerceAtLeast(0))
    }

    /**
     * 「真的改版了」那一句。
     *
     * 这份原文放在这里（而不是 `OpacApi` 的 companion）：[whyUnreadable] 要用它，
     * 而 `OpacJson` 是纯解析层、不该反过来依赖网络层。`OpacApi.BAD_FORMAT_TEXT`
     * 现在指向这一份，两处永远同一句话。
     */
    const val BAD_FORMAT_TEXT = "图书馆回的格式看不懂（可能改版了），先不把这些内容当成结果"

    /**
     * 封面（批量）。`POST /meta-local/opac/search/extend3` 的回包 →
     * `bibId` 到**绝对地址**的映射。
     *
     * 实测（2026-10-15）：回包是 `{"code":0,"data":{"<bibId>":[{"_id":"<isbn>","imageUrl":"//host/x.jpg"}]}}`，
     * 地址是**协议相对**的（`//` 开头），这里补 `https:` 再交给界面。
     * 认不出回包结构回 null（「格式变了」与「这本书没封面」是两件事）；
     * 个别书没有 `imageUrl` 就不放进表里，界面画占位。
     */
    fun covers(text: String, bibIds: List<String>): Map<String, String>? {
        val root = ZfJson.parse(text) ?: return null
        if (root.opt("code") != null && root.optInt("code", 0) != 0) return null
        // 与 [page] 同一个教训（2026-10-15 实测 40 本里 12 本）：**这批书一本都没封面时
        // `data` 是 JSON null**。没有封面要回空表（界面画占位），不能回 null
        // —— 那会被说成「图书馆回的格式看不懂」。同样**不能拿 `isNull` 判**（键不存在时它也回 true）。
        val data = ZfJson.obj(root, "data")
        if (data == null) {
            if (!root.has("data")) return null
            return if (root.opt("data") == JSONObject.NULL) emptyMap() else null
        }
        val out = LinkedHashMap<String, String>()
        for (id in bibIds) {
            val arr = data.optJSONArray(id) ?: continue
            for (i in 0 until arr.length()) {
                val one = arr.optJSONObject(i) ?: continue
                val url = absolute(ZfJson.str(one, "imageUrl", "coverUrl", "thumb"))
                if (url.isNotBlank()) {
                    out[id] = url
                    break
                }
            }
        }
        return out
    }

    /** `//host/x.jpg` → `https://host/x.jpg`；已经是绝对地址的原样回；空回空 */
    fun absolute(url: String): String {
        val u = url.trim()
        return when {
            u.isBlank() -> ""
            u.startsWith("//") -> "https:$u"
            u.startsWith("http://") -> "https://" + u.removePrefix("http://")
            else -> u
        }
    }

    fun book(o: JSONObject): Book = Book(
        bibId = ZfJson.str(o, "bibId"),
        title = ZfJson.str(o, "title"),
        author = ZfJson.str(o, "author"),
        publisher = ZfJson.str(o, "publisher"),
        year = ZfJson.str(o, "pub_year", "pubYear"),
        isbn = ZfJson.str(o, "isbn"),
        classno = ZfJson.str(o, "classno"),
        callnos = strList(o.optJSONArray("callno")),
        abstractText = plain(ZfJson.str(o, "abstract")),
        docType = ZfJson.str(o, "docTypeDesc", "docType"),
        itemCount = ZfJson.int(o, "itemCount"),
        circCount = ZfJson.int(o, "circCount"),
        thumb = ZfJson.str(o, "thumb"),
        holdingTypes = strList(o.optJSONArray("holdingTypes")),
        holdings = holdings(ZfJson.str(o, "holdings"))
    )

    /**
     * `holdings` 是**二次编码的 JSON 字符串**，见类注释。
     *
     * 空串 / `"[]"` / 坏 JSON 一律回空表（真的没有馆藏，或图书馆没给），不抛异常。
     */
    fun holdings(raw: String): List<Holding> {
        val t = raw.trim()
        if (t.isEmpty() || t == "[]") return emptyList()
        val arr = runCatching { JSONArray(t) }.getOrNull() ?: return emptyList()
        return ZfJson.rows(arr).map { h ->
            Holding(
                callNo = ZfJson.str(h, "callNo"),
                barCode = ZfJson.str(h, "barCode"),
                locaCode = ZfJson.str(h, "locaCode"),
                library = ZfJson.str(h, "library"),
                location = ZfJson.str(h, "location"),
                tempLocation = ZfJson.str(h, "tempLocation"),
                status = ZfJson.str(h, "status"),
                itemsAvailable = ZfJson.int(h, "itemsAvailable"),
                itemsCount = ZfJson.int(h, "itemsCount"),
                totalCircTimes = ZfJson.int(h, "totalCircTimes"),
                vol = ZfJson.str(h, "vol")
            )
        }
    }

    private fun facets(a: JSONArray?): List<Facet> {
        if (a == null) return emptyList()
        return ZfJson.rows(a).mapNotNull { f ->
            val code = ZfJson.str(f, "code")
            val items = ZfJson.rows(f.optJSONArray("facetFields")).map {
                FacetItem(ZfJson.str(it, "code"), ZfJson.str(it, "name"), ZfJson.int(it, "count"))
            }
            // 一个选项都没有的分面（实测 coreKpi 与 packages 常是空的）不占位
            if (items.isEmpty()) null else Facet(code, ZfJson.str(f, "name").ifBlank { code }, items)
        }
    }

    /**
     * 书目详情（`GET /opac/bibs/{bibId}/infos?detail=true`）。
     *
     * 回包形状是 `data.map.{baseInfo,detailInfo,extraInfo}`，每一层都叫 `map`。
     */
    fun detail(text: String): Detail? {
        val root = ZfJson.parse(text) ?: return null
        val map = ZfJson.obj(root, "data")?.let { ZfJson.obj(it, "map") } ?: return null
        val base = ZfJson.obj(map, "baseInfo")?.let { ZfJson.obj(it, "map") }
        val det = ZfJson.obj(map, "detailInfo")?.let { ZfJson.obj(it, "map") }
        val extra = ZfJson.obj(map, "extraInfo")?.let { ZfJson.obj(it, "map") }
        if (base == null && det == null) return null
        return Detail(
            base = pairs(base, BASE_ORDER),
            detail = pairs(det, DETAIL_ORDER),
            score = ZfJson.str(extra, "score"),
            clickCount = ZfJson.int(extra, "_clickCount", "clickCount"),
            isElectric = ZfJson.str(extra, "isElectric") == "true" || ZfJson.str(extra, "isElectric") == "1",
            collected = ZfJson.str(extra, "collected") == "true" || ZfJson.str(extra, "collected") == "1"
        )
    }

    /** 「借阅趋势」：`{月: 次数}`，按月字符串排序（`2025-11` 这种格式按字典序就是时间序） */
    fun trend(text: String): List<Pair<String, Int>>? {
        val root = ZfJson.parse(text) ?: return null
        val data = ZfJson.obj(root, "data") ?: return null
        return data.keys().asSequence().toList().sorted().map { it to ZfJson.int(data, it) }
    }

    private fun pairs(o: JSONObject?, order: List<String>): List<Pair<String, String>> {
        if (o == null) return emptyList()
        val keys = o.keys().asSequence().toList()
        val known = order.filter { k -> keys.contains(k) }
        val other = keys.filter { k -> !order.contains(k) }.sorted()
        return (known + other).mapNotNull { k ->
            val v = plain(ZfJson.str(o, k))
            if (v.isBlank()) null else k to v
        }
    }

    /** 二维码那一页的原始文本（`GET /opac/bibs/{bibId}/qr` 回的是纯文本，不是图片！） */
    fun qrText(text: String): String {
        val root = ZfJson.parse(text) ?: return ""
        return ZfJson.str(root, "data")
    }

    /** 检索词建议：`{code:0,data:[「数学分析」,…]}` */
    fun suggest(text: String): List<String> {
        val root = ZfJson.parse(text) ?: return emptyList()
        return strList(root.optJSONArray("data"))
    }

    /**
     * 电子版资源（`GET /link/res/search?isbn=`）。
     *
     * 实测那本书回的是空数组 —— **空数组就老实说「图书馆没有这本的电子版」**，
     * 不要因为「没拿到」就说「没有」（这里只回列表，判断在调用方）。
     */
    fun linkRes(text: String): List<Pair<String, String>> {
        val root = ZfJson.parse(text) ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        return ZfJson.rows(arr).map { o ->
            ZfJson.str(o, "title", "name", "dbName") to ZfJson.str(o, "url", "link", "href")
        }.filter { it.second.isNotBlank() }
    }

    /**
     * 原来那条委托（预约）路「挑哪一册、在哪儿取书」的形状。
     *
     * ⚠️ **这条老路 2026-10-16 起已无调用者**（书名旁边那颗「预约」改成去智慧空间约座位了，
     * 见 [OpacApi.preg]），下面这几个字段留着只为记录回包形状。
     *
     * ⚠️ **回包形状未实证**（这条接口要登录才调得动，匿名一律 HTTP 401，见 [OpacApi.itemCopies]）。
     * 字段名是从前端脚本里读出来的那套（`bibItemCopies[].items[]` 与 `locaCode` /
     * `serviceLocaCode`），认不出的一律留空 —— 界面上宁可说「服务器没给取书点」，
     * 也不猜一个出来。
     */
    data class PregCandidate(
        val callNo: String,
        val locaCode: String,
        val serviceLocaCode: String,
        val place: String,
        val available: Int,
        /**
         * 图书馆说这一册**现在能不能**请求。
         *
         * 真回包里是 `canRequest`（0 = 不可请求，非 0 = 可请求 —— 图书馆前端脚本逐字写着
         * `0 === o.canRequest ? 不可请求 : 可请求`）；不可请求时它会在 [remark] 里写原因，
         * 例如 `META-403254: 系统未开通预约服务`（2026-10-15 在真账号上拿到的原话）。
         *
         * 没有这个键时**当能请求**：能不能最终是服务器说了算，别拿「回包里没这个键」当「不能」。
         */
        val canRequest: Boolean = true,
        /** [canRequest] 为假时图书馆给的原因（原话照抄，可能带它的错误码） */
        val remark: String = ""
    )

    /**
     * `POST /opac/requests/item_copies` 的回包 → 候选；**认不出回 null（不是空表）**。
     *
     * 回包里没有 `bibItemCopies` 这个键，是「我们没看懂这份回包」，不是「这本书没有取书点」
     * —— 两者在界面上是两句话（前者要用户先别指望预约，后者是平台真有话要说）。
     * 所以这里**先看数组在不在**再看里面有几条：`ZfJson.rows` 对 null 回的也是空表，
     * 不能拿它的结果当「有没有这个键」用（子代理写测试时抓到过这条）。
     */
    fun pregCandidates(text: String): List<PregCandidate>? {
        val root = ZfJson.parse(text) ?: return null
        val data = ZfJson.obj(root, "data") ?: root
        val arr = data.optJSONArray("bibItemCopies") ?: return null
        val groups = ZfJson.rows(arr)
        val out = ArrayList<PregCandidate>()
        for (g in groups) {
            val callNo = ZfJson.str(g, "callNo", "callno")
            for (o in ZfJson.rows(g.optJSONArray("items"))) {
                val loca = ZfJson.str(o, "locaCode", "locationCode")
                if (loca.isBlank()) continue
                val service = ZfJson.str(o, "serviceLocaCode", "takeServiceLocaCode", "locaValue", "requestLocaCode")
                out.add(
                    PregCandidate(
                        callNo = callNo,
                        locaCode = loca,
                        serviceLocaCode = service.ifBlank { loca },
                        place = ZfJson.str(o, "locaCodeDesc", "locaName", "locationName", "serviceLocaCodeDesc"),
                        available = ZfJson.int(o, "availableCopies", "itemsAvailable"),
                        // 前端脚本的口径：0 = 不可请求，其余（含没有这个键）= 可请求
                        canRequest = o.optInt("canRequest", 1) != 0,
                        remark = ZfJson.str(o, "remark", "canRequestRemark")
                    )
                )
            }
        }
        return out
    }

    private fun strList(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        val out = ArrayList<String>(a.length())
        for (i in 0 until a.length()) {
            val v = a.opt(i) ?: continue
            if (v == JSONObject.NULL) continue
            val s = v.toString().trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    /**
     * 详情里的字段值带 HTML（学科主题那一条是一段 `<a href='…/#/search?query=subjects,*,…'>高等数学</a>`），
     * 界面上念不出来。这里只**去掉标签、保留文字**，并把实体最小限度地还原。
     *
     * 注意 `&quot;` 的还原写成 `\u0022`：工程硬约定里 Kotlin 字符串不许出现半角双引号
     * （`tools/check-quotes.ps1` 会红），要放双引号只能用转义。
     */
    fun plain(s: String): String {
        if (s.isEmpty() || s.indexOf('<') < 0) return s.trim()
        return s.replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#39;", "'")
            .replace("&quot;", "\u0022")
            .replace(Regex("[ \\t]+"), " ")
            .trim()
    }

    /**
     * 基本信息里那几个栏目在页面上的顺序（与图书馆详情页一致）。
     *
     * 认不出的排后面按名字排 —— 顺序必须确定，原因见类注释②。
     */
    private val BASE_ORDER = listOf("title", "author", "publisher", "pubYear", "isbn", "callno", "docType", "classno", "tags")

    /** 编目详情（中文栏目名）的优先顺序 */
    private val DETAIL_ORDER = listOf(
        "题名/责任者",
        "版本说明",
        "出版发行项",
        "ISBN及定价",
        "载体形态项",
        "团体责任者",
        "学科主题",
        "中图法分类号",
        "提要文摘附注",
        "使用对象附注",
        "一般附注",
        "丛编项",
        "个人责任者"
    )

    /**
     * `<title>…</title>` 中间那一段。
     *
     * 两个开关缺一不可：`IGNORE_CASE`（真页面里 `<TITLE>` 这种大小写混写见过）、
     * `DOT_MATCHES_ALL`（标题里带换行的页面不少，默认 `.` 不匹配换行会漏掉整条）。
     * 非贪婪是为了取**第一个** `</title>`，别一口吞到页面末尾。
     */
    private val TITLE_RE = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** [siteHint] 里标题留下的字数上限（40 字，够认出「统一身份认证」这种名字，又不占半屏） */
    private const val TITLE_LIMIT = 40

    /**
     * 正文里第一个绝对地址的**主机那一段**（`https?://` 后面到第一个 `/` 之前）。
     *
     * - 协议这一段大小写不敏感（`HTTPS://` 也认）；
     * - 主机那一段故意**不排除 `:` 与 `@`** —— 端口（`:3000`）与用户信息（`user:pass@`）
     *   要能被正则一起吃进来，再由 [firstHost] 逐样剥掉（剥掉是为了文案里一个冒号都没有）；
     * - 遇到 `/`、空白、尖括号、引号、`?`、`#` 就停，所以路径与查询串一个字符都不会带出来。
     */
    private val ABS_URL_RE = Regex("https?://([^/\\s<>\\u0022'?#]+)", RegexOption.IGNORE_CASE)
}
