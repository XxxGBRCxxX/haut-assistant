package com.haut.assistant.ai

import com.haut.assistant.net.NetLogInterceptor
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * **工大 AI（chat.haut.edu.cn）的登录**（2026-11-30 起，2026-12-01 按真因重写）。
 *
 * ## 链路（与电脑端 Node 探针 / QQBot 插件逐字一致）
 * ```
 * 0) 预热   GET  {AI}/                                   ← 网关种站点 Cookie
 * 1) A     GET  {CAS}/cas/login?service=encode(webvpn)
 *          POST 同一地址（form: username / password / lt / execution / _eventId）
 *          password = "{gilight}_" + Base64(明文)
 * 2) B     GET  {CAS}/cas/login?service=encode(callback?current=b64(quote(目标页)))
 *          → 302 到 callback?ticket=…&current=… → Dify 认票 → 302 目标页?access_token=<console 票>
 * 3) profile GET {AI}/console/api/account/profile   Bearer <console> → user_id
 * 4) app    GET {AI}/console/api/apps…              → site.code（换账号也不会失效）
 * 5) passport GET {AI}/api/passport?access_token=&user_id=   X-App-Code: <app code> → Web 票
 * ```
 *
 * ## 这一版为什么是「重构」而不是打补丁（2026-12-01）
 * 之前手机端在 B 那一步恒定 500，怀疑过 Cookie、请求头、`current` 的两种目标页、
 * `B:chat` 重投、HTTP/1.1 ……于是代码里堆了四条互相覆盖的兜底分支。
 * 真因其实只有一个：**[AiText.loginUrl] 把 `current` 多编码了一层**，
 * Dify 因此不认票（先 302 跳回登录页），第二跳的票里没有 `current`，callback 解码空值 → 500。
 * 复现方式：在同一台电脑上用 OkHttp 跑同一条链，`current` 预先编码 ⇒ 500、不预先编码 ⇒ 200；
 * Node / curl / QQBot 一直 200，就是因为它们只编码一次。
 *
 * 所以这里**删掉全部猜测性兜底**，换成一条能看清每一跳的链：
 * - `followRedirects(false)`，自己跟跳转，每一跳都记进 [Result.diag]（落点已脱敏，不含票）；
 * - 失败时**说清是哪一种失败**（CAS 没认、Dify 不认票、callback 500、换 Web 票失败）；
 * - 目标页只留两个候选（`/ai-capability-center`、`/chat/<app_code>`），按顺序试，
 *   每个候选都重新走一遍 CAS（票是一次性的，不能复用）。
 *
 * ## 两个不假装
 * 1. **拿不到凭据就说拿不到**：回包里没有 `access_token`、Cookie 里也没有带 token 的项，
 *    就回「没拿到凭据」并附 Cookie 名列表（**只有名字、没有值**）。
 * 2. 密码**不落任何日志**：只在内存里编码一次就提交。
 */
object AiLogin {

    /** 登录结果。 */
    data class Result(
        /** 用哪个当 Bearer（这里是 Web 票）。 */
        val token: String = "",
        /** Console 票：`/console/api/…` 那几个接口与 `authorization` 头用它。 */
        val consoleToken: String = "",
        /** Cookie 头（有些版本认 cookie 不认 bearer）。 */
        val cookieHeader: String = "",
        /** 失败原因（成功空串）。 */
        val why: String = "",
        /** Cookie 名列表（只用于诊断，不含值）。 */
        val cookieNames: List<String> = emptyList(),
        /** 逐跳记录（已脱敏）：哪一跳回了多少、跳到哪。失败时整段贴给用户看。 */
        val diag: List<String> = emptyList(),
        /** 站点默认应用码（预热时 `/` 301 到 `/chat/<code>` 那几个字）。发消息要用同一个。 */
        val appCode: String = "",
        /**
         * WebVPN 网关那一段 Cookie（2026-12-01「非校园网也能用」）。
         *
         * 登录第一步 A 就是拿 `service=webvpn…` 去 CAS，所以罐里本来就有 webvpn 的会话；
         * 直连被 WAF 拦时，把请求改走 `webvpn.haut.edu.cn/webvpn/<编码>/…` 并带上这一份。
         */
        val webVpnCookie: String = ""
    ) {
        val ok: Boolean get() = why.isBlank() && (token.isNotBlank() || cookieHeader.isNotBlank())
    }

    /** 一次跳转的现场。 */
    private class Hop(
        val code: Int,
        val url: String,
        val location: String = "",
        val body: String = "",
        /** 还没发出请求就挂了（连不上之类）。 */
        val error: String = ""
    )

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    /** 一次登录最多跟多少跳（正常 6 跳内：CAS→callback→目标页）。 */
    private const val MAX_HOP = 8

    private val HTML = mapOf(
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "zh-CN,zh;q=0.9"
    )

    private val JSON = mapOf("Accept" to "application/json", "Accept-Language" to "zh-CN,zh;q=0.9")

    /**
     * 跑一次登录。
     *
     * @param studentNo 学号
     * @param password 明文密码（内部按 `{gilight}_` + Base64 编码）
     */
    fun login(studentNo: String, password: String): Result {
        if (studentNo.isBlank() || password.isEmpty()) return Result(why = "学号和密码都要填")
        val jar = MemoryCookieJar()
        val http = client(jar)
        val diag = ArrayList<String>()

        // ⓪ 预热站点：参考实现（Node 探针 / QQBot）第一步都是先 GET 一次 chat 首页。
        // 少这一步不会立刻出错，但网关会把 callback 当成陌生会话 —— 留着，成本一次 GET。
        // 顺带把**站点默认应用码**问出来：`/` 会 301 到 `/chat/<app_code>`，比控制台列表可靠
        // （控制台 `/console/api/apps` 的第一项是另一个应用，拿它换票会让 chat-messages 回 400）。
        val warm = follow(http, AiText.AI_HOST + "/", headers = HTML, diag = diag)
        val appCode = AiText.appCodeOfUrl(warm.url).ifBlank { AiText.APP_CODE }

        // ① 打开统一认证页，抠隐藏域
        val entry = AiText.webvpnLoginUrl()
        val page = follow(http, entry, headers = HTML, diag = diag)
        if (page.error.isNotBlank()) return Result(why = "连不上统一身份认证（" + page.error + "）", diag = diag)
        if (!page.body.contains("name=\"password\"") && !page.body.contains("id=\"fm1\"")) {
            return Result(
                why = "统一认证页没解析出表单（学校认证页可能改版了，HTTP " + page.code + "）",
                diag = diag
            )
        }
        // 验证码闸门：出现验证码就别空转，如实让用户走网页登录（协议文档 3.x 那条）
        if (page.body.contains("验证码") || page.body.contains("captcha", ignoreCase = true)) {
            return Result(
                why = "统一认证这次要验证码，自动登录过不去（协议文档里写明：有验证码只能人工登一次）。" +
                    "请到 AI 设置里点「网页登录工大 AI」登一次，或者用「粘贴凭证」。",
                diag = diag
            )
        }
        val fields = AiText.hiddenFields(page.body)
        val lt = fields["lt"].orEmpty()
        val execution = fields["execution"] ?: lt.ifBlank { "e1s1" }
        val postUrl = AiText.formAction(page.body)?.let { a ->
            if (a.startsWith("http")) a else java.net.URI(entry).resolve(a).toString()
        }
            // 表单 action 里带 ;jsessionid=xxx（URL 重写），**整段删掉**。
            // 只删 ";jsessionid=" 会留下 ID 拼进路径（…/cas/loginAE5D…），CAS 直接把登录页再吐回来。
            ?.replace(Regex(";jsessionid=[^?]*"), "") ?: entry

        // ② 提交凭据（FormBody 本体交给 post：`body.toString()` 得到的是 okhttp3.FormBody@hash）
        val form = FormBody.Builder()
            .add("username", studentNo.trim())
            .add("password", encodePassword(password))
            .add("execution", execution)
            .add("_eventId", fields["_eventId"] ?: "submit")
            .apply { if (lt.isNotBlank()) add("lt", lt) }
            .build()
        val posted = follow(http, postUrl, method = "POST", form = form, headers = HTML + ("Referer" to entry), diag = diag)
        if (posted.error.isNotBlank()) return Result(why = "提交登录时出错：" + posted.error, diag = diag)
        if (AiText.looksLikeLoginPage(posted.body) && AiText.errorTextOf(posted.body).isNotBlank()) {
            return Result(why = "登录没通过：" + AiText.errorTextOf(posted.body), diag = diag)
        }
        if (!jar.has("CASTGC")) {
            // 没有 TGC 也别急着判死：有的账号走的是另一条会话（cookie 名不同），
            // 让后面的「要票」去证伪 —— 但这句话必须留在诊断里，否则又变成瞎猜。
            diag.add("注意：这次 Cookie 里没有 CASTGC（" + jar.names().joinToString("、") + "）")
        }

        // ③ 凭 TGC 要票（票是一次性的：每个候选目标都要重新走一遍 CAS）
        var console = ""
        var lastWhy = ""
        for (target in targets(appCode)) {
            val hop = follow(http, AiText.loginUrl(target), headers = HTML, diag = diag)
            val tk = AiText.tokenFromUrl(hop.url)
            if (tk.isNotBlank()) {
                console = tk
                break
            }
            lastWhy = when {
                hop.error.isNotBlank() -> "要票时连不上：" + hop.error
                hop.code == 500 -> "Dify 的 callback 直接 500（" + AiText.jsonMessageOf(hop.body) + "）"
                hop.url.contains("/cas/login") -> "Dify 不认这张票，跳回了统一认证登录页"
                else -> "落点不是带票的页面（HTTP " + hop.code + "）"
            }
            // 换目标前把 chat 域 Cookie 清一遍：上一轮失败可能已经种下一个坏会话
            jar.dropHost("chat.haut.edu.cn")
        }

        // ④ 收凭据：落点 URL 的票 > 回包 JSON 里的 token > Cookie 里带 token 的那一项
        val cookieHeader = jar.header()
        val names = jar.names()
        val token = console
            .ifBlank { AiText.tokenFromUrl(posted.url) }
            .ifBlank { AiText.tokenOf(posted.body) }
            .ifBlank { AiText.tokenFromCookies(cookieHeader) }
        if (token.isBlank()) {
            return Result(
                why = "没拿到工大 AI 的票：" + (lastWhy.ifBlank { "CAS 没给出票" }) +
                    "（Cookie 名：" + (if (names.isEmpty()) "一个都没有" else names.joinToString("、")) + "）",
                cookieNames = names,
                diag = diag
            )
        }

        // ⑤ 拿 Console 票换 Web 票（聊天只认 Web 票，放在 authorizationother 头里）
        val web = passport(http, token, appCode, diag)
        if (web.isBlank()) {
            return Result(
                why = "登录通了，但没换到 Web 票（/api/passport 没给 access_token）；这次拿到的还是 console 票，聊天会被服务端拒。",
                consoleToken = token,
                cookieHeader = cookieHeader,
                cookieNames = names,
                diag = diag
            )
        }
        return Result(
            token = web, consoleToken = token, cookieHeader = cookieHeader,
            cookieNames = names, diag = diag, appCode = appCode,
            // 网关那一段 Cookie：优先取 webvpn 域的；拿不到就退回**整罐**（实测电脑端
            // 经网关成功的那次，Cookie 头里就是整罐 —— 网关认的是 CAS 那套会话）
            webVpnCookie = jar.headerFor("webvpn.haut.edu.cn").ifBlank { cookieHeader }
        )
    }

    /**
     * 目标页候选：主应用那一页在前，站点默认应用的聊天页在后（app code 是预热时问出来的）。
     *
     * ## 为什么不用 `/console/api/apps` 那条动态取码
     * 那个列表的第一项**不是**站点默认应用（2026-12-01 实测：列表第一项是 `njksO0DCoUuTui5F`，
     * 而 `/` 会 301 到 `/chat/8CwKb6wDWZvP5NzQ`）。用列表里那个码换 Web 票，
     * 票确实能换到（`/api/passport` 200），但随后 `chat-messages` 回 **400** ——
     * 因为票绑的是另一个应用。所以真相源只有一个：**站点自己 301 过去的那个 code**
     * （[AiText.appCodeOfUrl]）。
     */
    private fun targets(appCode: String): List<String> = listOf(
        AiText.TARGET_PAGE,
        AiText.AI_HOST + "/chat/" + appCode.ifBlank { AiText.APP_CODE }
    )

    /**
     * 用浏览器会话（WebView 里登录拿到的 Cookie）要票（2026-11-30）。
     *
     * 浏览器登录完之后，`access_token` 常常直接就是 chat 域的一个 Cookie：
     * 有就直接用，没有才凭里面的 CASTGC 再走一遍 CAS 要票。
     */
    fun loginByCookies(cookieHeader: String): Result {
        if (cookieHeader.isBlank()) return Result(why = "没拿到浏览器的 Cookie")
        val cookieToken = Regex("access_token=([A-Za-z0-9_.\\-]+)")
            .find(cookieHeader)?.groupValues?.get(1).orEmpty()
        val jar = MemoryCookieJar()
        val http = client(jar)
        val diag = ArrayList<String>()
        if (cookieToken.isNotBlank()) {
            com.haut.assistant.core.AppLog.event("AI登录", "Cookie 里就有 access_token（" + cookieToken.length + " 字），跳过 CAS")
            val web = passport(http, cookieToken, AiText.APP_CODE, diag)
            if (web.isBlank()) return Result(why = "Cookie 里的票没换成 Web 票", consoleToken = cookieToken, diag = diag)
            return Result(token = web, consoleToken = cookieToken, diag = diag)
        }
        var console = ""
        var lastWhy = ""
        // 浏览器那份 Cookie 种进罐里，后面照样用 [follow] 走跳转：票在**落点的 Location** 里，
        // 只发一次请求不跟跳转是看不到它的（这一条以前写错过，真机上表现为「CASTGC 没换到票」）。
        jar.seed(cookieHeader)
        for (target in targets(AiText.APP_CODE)) {
            val hop = follow(http, AiText.loginUrl(target), headers = HTML, diag = diag)
            console = AiText.tokenFromUrl(hop.url)
            if (console.isNotBlank()) break
            lastWhy = if (hop.code == 500) {
                "Dify 的 callback 500（" + AiText.jsonMessageOf(hop.body) + "）"
            } else if (hop.url.contains("/cas/login")) {
                "Dify 不认这张票"
            } else {
                "落点不是带票的页面（HTTP " + hop.code + "）"
            }
        }
        if (console.isBlank()) {
            return Result(why = "浏览器会话也没换到票：" + lastWhy, diag = diag)
        }
        val web = passport(http, console, AiText.APP_CODE, diag)
        if (web.isBlank()) return Result(why = "拿到了 Console 票，但没换成 Web 票", consoleToken = console, diag = diag)
        return Result(token = web, consoleToken = console, diag = diag)
    }

    /** 用现成的 Console 票换 Web 票（外部粘票 / 网页登录用）。 */
    fun webTokenFromConsole(console: String): String {
        if (console.isBlank()) return ""
        val diag = ArrayList<String>()
        return passport(client(MemoryCookieJar()), console, AiText.APP_CODE, diag)
    }

    /**
     * 一只「自己跟跳转」的客户端。
     *
     * `followRedirects(false)` 是有意的：CAS → callback → 目标页这条链里，
     * 有一跳失败（Dify 不认票）时会**静默 302 回登录页**，再由登录页发一张没有 `current` 的票，
     * 最后才 500 —— 跟着看的人（或日志）只看到 500，根本看不出前因。
     * 关掉自动跟跳转、每一跳都记一笔，才能一眼看出「是 Dify 不认票」还是「网关 500」。
     */
    private fun client(jar: CookieJar): OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(NetLogInterceptor("工大AI"))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        // 学校这条链会 302 到 http://，网关只认 https
        .addInterceptor { chain ->
            val req = chain.request()
            val u = req.url
            if (u.scheme == "http" && u.host.endsWith("haut.edu.cn")) {
                chain.proceed(req.newBuilder().url(u.newBuilder().scheme("https").build()).build())
            } else {
                chain.proceed(req)
            }
        }
        .build()

    /** 手动跟完一条链（最多 [MAX_HOP] 跳），把每一跳记进 `diag`，回最后一跳。 */
    private fun follow(
        http: OkHttpClient,
        start: String,
        method: String = "GET",
        form: FormBody? = null,
        headers: Map<String, String> = emptyMap(),
        diag: MutableList<String>? = null
    ): Hop {
        var url = start
        var m = method
        var f = form
        var last = Hop(0, start, error = "没发出请求")
        for (hop in 0 until MAX_HOP) {
            val b = Request.Builder().url(url).header("User-Agent", UA)
            for ((k, v) in headers) b.header(k, v)
            val req = if (m == "POST") b.post(f ?: FormBody.Builder().build()).build() else b.get().build()
            val res = try {
                http.newCall(req).execute()
            } catch (e: Exception) {
                diag?.add(m + " " + AiText.maskUrl(url, 100) + " → 挂了：" + (e.message ?: e.javaClass.simpleName))
                return Hop(0, url, error = e.message ?: e.javaClass.simpleName)
            }
            val code = res.code
            val reqUrl = res.request.url.toString()
            val location = res.header("Location").orEmpty()
            // 500 的正文里是 Dify 的错误信封（{"message":…,"status":500}），留着说人话用
            val body = if (code == 500 || code == 200) {
                runCatching { res.body?.string().orEmpty() }.getOrDefault("")
            } else ""
            res.close()
            last = Hop(code, reqUrl, location, body)
            diag?.add(m + " " + AiText.maskUrl(url, 100) + " → " + code +
                (if (location.isBlank()) "" else " → " + AiText.maskUrl(location, 110)))
            if (code in 300..399 && location.isNotBlank()) {
                val next = runCatching { java.net.URI(url).resolve(location).toString() }.getOrDefault(location)
                url = if (next.startsWith("http://")) "https://" + next.removePrefix("http://") else next
                m = "GET"
                f = null
                continue
            }
            return last
        }
        return last
    }

    /**
     * Console 票 → Web 票：GET /api/passport?access_token=&user_id=，头里带 X-App-Code。
     *
     * `appCode` 必须是**站点默认应用**那个（见 [targets]），换错应用的票换到也没用：
     * `chat-messages` 会回 400。
     *
     * 换不到回空串（调用方如实说「没换到」），不拿 console 票冒充 Web 票。
     */
    private fun passport(http: OkHttpClient, console: String, appCode: String, diag: MutableList<String>): String {
        val prof = follow(
            http, AiText.AI_HOST + AiText.PROFILE_PATH,
            headers = JSON + ("Authorization" to "Bearer " + console), diag = diag
        )
        val uid = runCatching { org.json.JSONObject(prof.body).optString("id") }.getOrDefault("")
        if (uid.isBlank()) {
            diag.add("profile HTTP " + prof.code + " 里没有 user_id")
            return ""
        }
        val code = appCode.ifBlank { AiText.APP_CODE }
        val url = AiText.AI_HOST + AiText.PASSPORT_PATH +
            "?access_token=" + java.net.URLEncoder.encode(console, "UTF-8") +
            "&user_id=" + java.net.URLEncoder.encode(uid, "UTF-8")
        val hop = follow(http, url, headers = mapOf("Accept" to "application/json", "X-App-Code" to code), diag = diag)
        return runCatching { org.json.JSONObject(hop.body).optString("access_token") }.getOrDefault("")
    }

    /**
     * 密码编码：`{gilight}_` + Base64(UTF-8 明文)。
     *
     * 与 `LoginApi.encodePassword` 逐字一致（同一个 CAS）。这里再写一份是因为那个是
     * 实例方法、要传一个 `Session`；为了编码一个字符串去造一整套教务会话不值得。
     */
    fun encodePassword(plain: String): String {
        val b64 = java.util.Base64.getEncoder()
            .encodeToString(plain.toByteArray(Charsets.UTF_8))
        return "{gilight}_" + b64
    }

    /** 内存 CookieJar：登录期间攒、之后由 [AiChat] 复用。 */
    class MemoryCookieJar : CookieJar {
        private val store = LinkedHashMap<String, Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (c in cookies) store[c.name] = c
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store.values.filter { it.matches(url) }

        fun header(): String = store.values.joinToString("; ") { it.name + "=" + it.value }

        /** 只取某个域名下的 Cookie（webvpn 网关要的那一份，与 chat 的分开发）。 */
        fun headerFor(host: String): String =
            store.values.filter { it.domain.contains(host, ignoreCase = true) }
                .joinToString("; ") { it.name + "=" + it.value }

        /** 有这个 Cookie 名吗（不区分大小写）。 */
        fun has(name: String): Boolean = store.keys.any { it.equals(name, ignoreCase = true) }

        /**
         * 把一段 `a=1; b=2` 种进罐里（网页登录拿回来的那份）。
         *
         * 域名给 `.haut.edu.cn`：CAS（mapp）与 chat 两个域共享，与浏览器的实际行为一致。
         * 解析不出来的项直接跳过，不猜。
         */
        fun seed(cookieHeader: String, domain: String = "haut.edu.cn") {
            for (part in cookieHeader.split(";")) {
                val kv = part.trim()
                val i = kv.indexOf('=')
                if (i <= 0) continue
                val name = kv.substring(0, i).trim()
                val value = kv.substring(i + 1).trim()
                if (name.isEmpty()) continue
                runCatching {
                    store[name] = Cookie.Builder()
                        .name(name).value(value).domain(domain).path("/").build()
                }
            }
        }

        /** 丢掉某个域名下的 Cookie（换目标页重新要票之前清一遍，别带着上一轮的坏会话）。 */
        fun dropHost(host: String) {
            val keys = store.entries
                .filter { it.value.domain.contains(host, ignoreCase = true) }
                .map { it.key }
            for (k in keys) store.remove(k)
        }

        /** 只有名字，没有值。 */
        fun names(): List<String> = store.keys.toList()
    }
}
