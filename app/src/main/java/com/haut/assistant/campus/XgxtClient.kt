package com.haut.assistant.campus

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 学工系统（`xgxt.haut.edu.cn`）的**协议层**（2026-12-08 用户要求：不要只套网页）。
 *
 * ## 这一层到底做了什么
 *
 * 学工系统的请假页与违纪页是同一套「金智」后端：页面本身是个前端壳，
 * 数据由 `*.do` 的 JSON 接口给。所以这里不是去背几个写死的地址，而是
 * **照着它自己前端的做法走一遍**：
 *
 * 1. 带上教务那套 CAS Cookie 请求 `…/xsqjapp/＊default/index.do`（`＊` 是学校自己那个通配段）（`mapp.haut.edu.cn`
 *    的 CASTGC 在 `.haut.edu.cn` 下是共用的，同一套统一身份认证）；
 * 2. 跟着 CAS 的 302 落地到学工系统，拿到它自己的 `JSESSIONID`；
 * 3. 从落地页里把前端脚本（`.js`）抓下来，**从脚本源码里认接口** —— 找
 *    `/xsxt/sys/….do` 这种路径，按这一页该有的业务片段（请假 `xsqj` / 违纪 `wjcf`）排序；
 * 4. 用同一个会话请求这些接口，把回包当 JSON 读，**有什么字段就画什么字段**。
 *
 * ## 为什么第 3、4 步是「认」而不是「写死」
 *
 * 这三个地址是用户给的一份快照（`enc` / `fidEnc` 这类票会过期），学校那边接口名
 * 也随版本换过。写死一份接口清单，等于把「哪天学校升级了就全错」写进代码；
 * 而**从它自己的脚本里认**，升级后大概率还认得出。认不出就如实回
 * [Outcome.NoEndpoint]，界面切回官方网页 —— 不猜、不编。
 *
 * ## 读得到什么、读不到什么
 *
 * 只做**读**：请假记录、违纪记录、自己的预约。提交动作（请假申请、违纪申诉、
 * 占场地）全部留在官方网页里完成 —— 用户 m04427 的原话是「不要真实请假请求」，
 * 所以这一层连一个写请求都没有，[Outcome] 里也没有「已提交」这种状态。
 *
 * ## 一条没验到的
 *
 * 2026-12-08 手上没有可用的统一认证口令（现成那组是闪动/跑步的），所以
 * **接口回包的真实字段名没实证过**：第 4 步用的是通用读法（对象的每个标量字段
 * 都当成一行），字段名照原样显示。等真机上的账号登过一次，这里应该能直接出表格；
 * 出不来只会停在 [Outcome.NoEndpoint] 或 [Outcome.NeedLogin]，不会显示假数据。
 */
object XgxtClient {

    /** 学工系统的域名 */
    const val HOST = "xgxt.haut.edu.cn"

    /** 学工系统根地址 */
    const val ORIGIN = "https://$HOST"

    /** 一次最多拉几个脚本找接口（页面自己就引十几个，全拉一遍太慢） */
    private const val MAX_SCRIPTS = 8

    /** 一个接口最多取多少条记录，界面不画无穷列表 */
    private const val MAX_RECORDS = 200

    /** 一条记录最多画几行字段 */
    private const val MAX_FIELDS = 12

    /** 协议跑完的结果。**没有「成功提交」这一档**：这一层只读。 */
    sealed class Outcome {
        /** 拿到数据了。`path` 是认出来的接口，界面上如实标出来（便于对账）。 */
        data class Ok(val records: List<Record>, val path: String) : Outcome()

        /** 需要登录：CAS 没放行，或者落到认证页上停住了。 */
        data class NeedLogin(val why: String) : Outcome()

        /** 登进去了，但这页没露出可读的接口。 */
        data class NoEndpoint(val why: String) : Outcome()

        /** 网络/解析出了别的岔子，照实说。 */
        data class Failed(val why: String) : Outcome()
    }

    /**
     * 一条记录：**字段名照后端给的写**，不翻译、不改名。
     *
     * 之所以不映射成「开始时间/状态」这类好听的名字：这一层没见过真实回包，
     * 硬映射等于替学校编字段。等真实回包拿到了，再在界面上加一层别名也不迟。
     */
    data class Record(val fields: List<Pair<String, String>>) {
        /** 列表标题：优先挑看起来像「事由/类型/标题」的字段，都没有就用第一条。 */
        val title: String
            get() {
                val keys = listOf("sqsy", "qjlx", "qjsy", "wjlx", "wjms", "bt", "title", "name", "lx")
                for (k in keys) {
                    fields.firstOrNull { it.first.equals(k, true) }?.let {
                        if (it.second.isNotBlank()) return it.second
                    }
                }
                return fields.firstOrNull()?.second?.ifBlank { "记录" } ?: "记录"
            }
    }

    // ---------------------------------------------------------------- 纯逻辑（可单测）

    /**
     * 从脚本源码里认接口路径。
     *
     * 认法：抓 `"…/xxx.do"` 与 `'…/xxx.do'` 这两种引号里的相对路径，只留
     * `/xsxt/sys/...` 下的（学工系统自己的接口都在这一层），去重保序。
     * 绝对地址（`https://…do`）也收，但会被归一成「从 xsxt/sys 开始」的相对路径。
     */
    fun endpointPaths(source: String): List<String> {
        val out = LinkedHashSet<String>()
        val rx = Regex("""["']([^"'\s]{0,180}?/xsxt/sys/[A-Za-z0-9_*/\-.]+\.do)["']""")
        for (m in rx.findAll(source)) {
            val raw = m.groupValues[1]
            val cut = raw.indexOf("/xsxt/sys/")
            if (cut < 0) continue
            out += raw.substring(cut + 1) // 去掉前导 '/'
        }
        return out.toList()
    }

    /**
     * 页面里引了哪些脚本（只留同域的 `.js`，去掉 `?v=` 后面的版本号）。
     *
     * `base` 用来把相对地址还原成绝对地址；协议相对的 `//host/x.js` 也认。
     */
    fun scriptUrls(html: String, base: String = ORIGIN): List<String> {
        val out = LinkedHashSet<String>()
        val rx = Regex("""(?:src|href)\s*=\s*["']([^"']+\.js)(?:\?[^"']*)?["']""")
        for (m in rx.findAll(html)) {
            val raw = m.groupValues[1].trim()
            if (raw.startsWith("data:")) continue
            val abs = when {
                raw.startsWith("http://") || raw.startsWith("https://") -> raw
                raw.startsWith("//") -> "https:$raw"
                raw.startsWith("/") -> ORIGIN + raw
                else -> base.trimEnd('/') + "/" + raw
            }
            if (abs.contains(HOST)) out += abs
        }
        return out.toList()
    }

    /**
     * 这一页该先试哪个接口。
     *
     * 排序规则：路径里带 [hint] 的排前面（请假页 `xsqj`、违纪页 `wjcf`），
     * 其次是名字里带 `list` / `query` / `page` 的（多半是列表接口），其余按原序。
     * **不删任何一条** —— 认不出来还可以逐个试。
     */
    fun rankPaths(paths: List<String>, hint: List<String>): List<String> {
        fun score(p: String): Int {
            val low = p.lowercase()
            var s = 0
            if (hint.any { low.contains(it) }) s -= 100
            if (low.contains("list")) s -= 20
            if (low.contains("query")) s -= 10
            if (low.contains("page")) s -= 5
            if (low.contains("save") || low.contains("submit") || low.contains("add")) s += 50
            return s
        }
        return paths.sortedBy { score(it) }
    }

    /**
     * 把任意形状的 JSON 读成记录表。
     *
     * 读法（故意宽松）：先找**第一个「对象数组」**；没有就找对象的某个字段是对象数组；
     * 再没有就把整个对象当一条记录。每条记录取标量字段（字符串/数字/布尔），
     * 嵌套的对象/数组跳过 —— 这一层不猜嵌套语义。
     */
    fun records(json: String): List<Record> {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: runCatching { JSONArray(json) }.getOrNull()
            ?: return emptyList()
        val arr = firstObjectArray(root) ?: return emptyList()
        val out = ArrayList<Record>(minOf(arr.length(), MAX_RECORDS))
        for (i in 0 until minOf(arr.length(), MAX_RECORDS)) {
            val o = arr.optJSONObject(i) ?: continue
            val fields = ArrayList<Pair<String, String>>()
            val keys = o.keys()
            while (keys.hasNext() && fields.size < MAX_FIELDS) {
                val k = keys.next()
                val v = o.opt(k)
                val text = when (v) {
                    is String -> v
                    is Number, is Boolean -> v.toString()
                    JSONObject.NULL -> ""
                    else -> null
                } ?: continue
                if (text.isBlank()) continue
                fields += k to text
            }
            if (fields.isNotEmpty()) out += Record(fields)
        }
        return out
    }

    /** 深度优先找第一个「元素大多是对象」的数组。 */
    private fun firstObjectArray(node: Any?): JSONArray? {
        when (node) {
            is JSONArray -> {
                var objects = 0
                for (i in 0 until minOf(node.length(), 20)) if (node.optJSONObject(i) != null) objects++
                if (objects > 0) return node
                for (i in 0 until minOf(node.length(), 20)) {
                    firstObjectArray(node.opt(i))?.let { return it }
                }
            }
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    firstObjectArray(node.opt(keys.next()))?.let { return it }
                }
            }
        }
        return null
    }

    /**
     * Cookie 头 → `Cookie` 列表，域写成 `.haut.edu.cn`（学工与认证同域）。
     *
     * 只在内存里用，不落盘：这一层拿的是**调用方已经持有的**会话 Cookie。
     */
    fun cookiesOf(header: String): List<Cookie> {
        if (header.isBlank()) return emptyList()
        val host = "https://$HOST".toHttpUrlOrNull() ?: return emptyList()
        // host 只用来判域，没用上也得读一次，免得被当成未使用变量
        if (host.scheme.isEmpty()) return emptyList()
        return header.split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) return@mapNotNull null
            val name = part.substring(0, i).trim()
            val value = part.substring(i + 1).trim()
            if (name.isEmpty()) return@mapNotNull null
            Cookie.Builder()
                .domain("haut.edu.cn")
                .path("/")
                .name(name)
                .value(value)
                .build()
        }
    }

    // ---------------------------------------------------------------- 网络（阻塞，调用方放到 IO 线程）

    /**
     * 一次读数据用的会话（2026-12-14 重写）。
     *
     * 一个 [Session] 共用**同一个 Cookie 罐**：角色切换（changeAppRole）会往罐里
     * 写新 Cookie，后面的业务接口必须带着它；每次请求各建一个罐子的话，角色
     * 切完就丢，业务接口回 403（2026-12-14 实测）。
     */
    class Session(cookieHeader: String) {
        /** 当前请求属于哪个页面；学校接口会看 Referer 判断是不是页面自己发的。 */
        private var referer: String = ORIGIN + "/"

        fun setReferer(url: String) {
            if (url.isNotBlank()) referer = url
        }

        private val jar = object : CookieJar {
            private val store = LinkedHashMap<String, Cookie>()
            init {
                for (c in cookiesOf(cookieHeader)) {
                    store[c.name + "\u0000" + c.domain + "\u0000" + c.path] = c
                }
            }
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                for (c in cookies) {
                    // 同名 Cookie 只留最新的一份：WebView 抄来的那条通常是域级旧票，
                    // 角色切换后服务端新发的 JSESSIONID 路径更具体；两条一起发给对面
                    // 会让服务器读到旧的那条，表现为业务接口回空包或 403。
                    val stale = store.entries.filter { it.value.name == c.name && it.value.matches(url) }
                    for (e in stale) store.remove(e.key)
                    store[c.name + "\u0000" + c.domain + "\u0000" + c.path] = c
                }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val picked = LinkedHashMap<String, Cookie>()
                for (c in store.values.filter { it.matches(url) }) {
                    val old = picked[c.name]
                    val better = old == null || c.path.length > old.path.length ||
                        (c.path.length == old.path.length && c.hostOnly && !old.hostOnly)
                    if (better) picked[c.name] = c
                }
                return picked.values.toList()
            }
        }
        private val http = OkHttpClient.Builder()
            .cookieJar(jar)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()

        fun get(url: String): String? {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) GongdaAssistant")
                .header("Accept", "application/json, text/html;q=0.9,*/*;q=0.8")
                .header("Referer", referer)
                .header("Origin", ORIGIN)
                .build()
            return runCatching {
                http.newCall(req).execute().use { r -> if (!r.isSuccessful) null else r.body?.string() }
            }.getOrNull()
        }

        /** 发 POST（表单体原样）。[body] 为空串就是带空体的 POST（切角色那条就是这样）。 */
        fun post(url: String, body: String): String? {
            val form = body.toRequestBody("application/x-www-form-urlencoded".toMediaTypeOrNull())
            val req = Request.Builder()
                .url(url)
                .post(form)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) GongdaAssistant")
                .header("Accept", "application/json, text/html;q=0.9,*/*;q=0.8")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", referer)
                .header("Origin", ORIGIN)
                .build()
            return runCatching {
                http.newCall(req).execute().use { r -> if (!r.isSuccessful) null else r.body?.string() }
            }.getOrNull()
        }
    }

    /**
     * 针对已经**实证过**的接口发一次 POST（2026-12-14）。
     *
     * 学工系统的接口不认 GET 参数：它自己前端把参数拼成
     * `requestParamStr=<JSON 原文>` 塞进表单体，所以这里也只发这一种。
     * [body] 必须是已经拼好的表单体，**不要**再套一层 `data=` ——
     * 那样对面回的是 `参数字符串解析失败`（实测）。
     *
     * 不保留 Cookie 罐，只给不需要切角色的一步调用；要切角色请直接用 [Session]。
     */
    fun post(url: String, body: String, cookieHeader: String): String? =
        Session(cookieHeader).post(url, body)


    /**
     * 跑一遍协议：落地 → 找脚本 → 认接口 → 取数据。
     *
     * 这个函数**不做任何写操作**，参数里也没有可以改成 POST 的开关。
     */
    fun load(page: XgxtPages.Page, cookieHeader: String): Outcome {
        if (cookieHeader.isBlank()) return Outcome.NeedLogin("本机没有教务的登录凭据，先登录一次教务")
        val session = Session(cookieHeader)
        val html = session.get(page.url)
            ?: return Outcome.Failed("打不开 ${page.title} 那一页（可能没网，或者学校那边改地址了）")
        if (html.contains("cas/login") && html.contains("fm1")) {
            return Outcome.NeedLogin("统一身份认证没放行：先在应用里登录一次教务，再回来")
        }

        val hints = when (page.key) {
            "leave" -> listOf("xsqj", "qj")
            "discipline" -> listOf("wjcf", "wj", "cf")
            else -> listOf("reserve", "order", "booking")
        }
        val paths = LinkedHashSet<String>()
        paths += endpointPaths(html)
        for (js in scriptUrls(html).take(MAX_SCRIPTS)) {
            val src = session.get(js) ?: continue
            paths += endpointPaths(src)
            if (paths.size >= 40) break
        }
        if (paths.isEmpty()) {
            return Outcome.NoEndpoint("这一页的脚本里没认出接口（学校可能换了前端），已切回官方网页")
        }
        for (p in rankPaths(paths.toList(), hints).take(6)) {
            val body = session.get("$ORIGIN/$p") ?: continue
            val recs = records(body)
            if (recs.isNotEmpty()) return Outcome.Ok(recs, p)
        }
        return Outcome.NoEndpoint("接口都试过了，但都没有记录（也可能是这一学期本来就没有）")
    }
}
