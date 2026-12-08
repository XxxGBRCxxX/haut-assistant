package com.haut.assistant.net

import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * 正方教务的最底层 HTTP 封装。
 *
 * 这一层只做三件事，别的什么都不做：
 *   1. 拼 URL（业务请求一律挂上教务域下 `/jwglxt` 的 JSESSIONID）；
 *   2. 带对请求头 —— 正方后端有 referer 校验，Referer 不对会被当成 CSRF 挡掉，
 *      返回的是一个 200 的空 JSON（不是 403），这一点极其容易被误判成「接口改版」；
 *   3. 把 IOException 翻译成中文。
 */
class ZfHttp(private val session: SessionStore.Session) {

    val client: OkHttpClient get() = session.client

    /** 教务域根，如 https://jwglxt.haut.edu.cn */
    val base: String get() = session.baseUrl

    companion object {
        /**
         * 正方自带的登录页（`yhm` / `mm` / `csrftoken`）。
         *
         * ⚠️ **实测（2026-10-13，本机拿真账号直接打过）**：这一页能打开，但
         * **它已经不是能登录的那条路**：同一份请求换成真密码 / 错密码 / 不存在的学号 /
         * 空 body / 乱写 csrftoken，回的都是**同一句**「用户名或密码不正确，请重新输入！」，
         * 连 JSESSIONID 都不换。也就是说这条路对任何输入都只回一句固定文案
         * （它大概已经不准本地登录了，只负责渲染这一页）。
         * 真正能用的是 [SSO_ENTRY_PATH]（统一身份认证）。这条路留着当兜底：
         * 万一学校哪天又把统一认证关了，还会回到这里。
         */
        const val LOGIN_PATH = "/jwglxt/xtgl/login_slogin.html"

        /**
         * 统一身份认证入口 —— **河工大真正能登录的那条路**。
         *
         * 实测链路（2026-10-13，全程 https、手工跟跳转，已用真账号走通并拿到 71KB 教务首页）：
         *   1. `GET https://jwglxt.haut.edu.cn/sso/jhlogin`
         *      → 302 到 `http://mapp.haut.edu.cn/cas/login?service=http%3A%2F%2Fjwglxt.haut.edu.cn%2Fsso%2Fjhlogin`
         *      （`sso.haut.edu.cn` / `cas.haut.edu.cn` 都解析不出来；认证页在 `mapp.haut.edu.cn` 上）
         *   2. 认证页 `form#fm1` 的字段：`username` / `password` / `lt` / `execution` / `_eventId`，
         *      action 是相对地址 `/cas/login;jsessionid=…?service=…`（**必须按页面地址解析成绝对地址**）
         *   3. POST 上去（密码按 `LoginApi.encodePassword` 编成 `{gilight}_` + Base64）
         *      → 302 `http://jwglxt.haut.edu.cn/sso/jhlogin?ticket=ST-…`
         *   4. → 302 `…/sso/jhlogin;jsessionid=…`
         *      → 302 `…/jwglxt/ticketlogin?uid=<学号>&timestamp=…&verify=…`
         *      → 302 `…/jwglxt/xtgl/login_slogin.html`
         *      → 302 `…/jwglxt/xtgl/index_initMenu.html?jsdm=xs&_t=…&echarts=1` → 200（71478 字节首页）
         *
         * 中间那几跳给的都是 `http://`，而 Android 默认禁明文（targetSdk 34，本工程没有
         * network security config）⇒ **必须**用 [followManual] 自己跟跳转、把每一跳升级成 https，
         * 不能交给 OkHttp 的自动重定向（那会在 http 那一跳抛 CLEARTEXT 异常）。
         */
        const val SSO_ENTRY_PATH = "/sso/jhlogin"

        /** 手工跟跳转之后落地的页面：[url] 是最后一跳的地址（相对地址要靠它解析），[hops] 是跳了几次 */
        data class ManualPage(val url: String, val body: String, val hops: Int)

        /**
         * 把 `http://` 升级成 `https://` —— **只对校园域做**。
         *
         * Android 默认禁明文（targetSdk 34，本工程没有 network security config），
         * 而统一身份认证那条链路中间几跳给的 Location 全是 `http://jwglxt.haut.edu.cn/...`。
         * 实测把每一跳都换成 https 之后照样能登录成功（ticket 是教务服务端拿去 CAS 校验的，
         * 与浏览器这一跳用什么协议无关），所以这里直接升级，而不是去放开明文。
         * 别人的域名不碰：跳到别处时 https 未必可用，改了反而更难查。
         */
        fun upgradedToHttps(url: String): String {
            if (!url.startsWith("http://", ignoreCase = true)) return url
            return if (hostOf(url).endsWith("haut.edu.cn")) {
                "https://" + url.substring("http://".length)
            } else {
                url
            }
        }

        /** 把 Location 里的相对地址按当前地址解析成绝对地址 */
        fun resolveUrl(baseUrl: String, location: String): String =
            if (location.startsWith("http", ignoreCase = true)) {
                location
            } else {
                baseUrl.toHttpUrlOrNull()?.resolve(location)?.toString() ?: location
            }

        /** 公钥接口：回 `{"modulus":"...","exponent":"AQAB"}`，两个值都是 Base64 */
        const val PUBLIC_KEY_PATH = "/jwglxt/xtgl/login_getPublicKey.html"

        /**
         * 会话失效的状态码。
         *
         * **实测（2026-10-13，本机直接打教务）**：同一个业务地址（`/jwglxt/xtgl/index_initMenu.html`、
         * `/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html`）在没登录时有两种截然不同的回答：
         *   · 带 `X-Requested-With: XMLHttpRequest`（本类默认就带）→ **901 + 空响应体**（0 字节）
         *   · 不带这个头（浏览器的文档请求）  → 200 + 一整页登录 HTML（19623 字节）
         * 所以 901 这个号在河工大教务这里的含义就是「你这个 AJAX 会话过期了，去重新登录」，
         * 必须判成登录失效。以前没有这一支，界面会把 901 原样念给用户
         * （校历页那句「教务系统返回 HTTP 901」就是这么来的）。
         */
        const val SESSION_EXPIRED_CODE = 901

        /**
         * 判成登录失效时给界面的一句话。
         *
         * 说人话、说得能让人动手：以前这里回的是空串，界面于是回落到「登录已过期，请重新登录」；
         * 而 901 那次连这句话都没有，直接把状态码念给了用户。
         */
        const val SESSION_EXPIRED_HINT = "登录状态已失效，请重新登录一次"

        /**
         * 「这一页当前身份打不开」的状态码。
         *
         * **实测（2026-10-13，真账号）**：POST `/jwglxt/xtgl/index_xgGrxxIndex.html`（个人信息页）
         * 回 **HTTP 911** + 一个 JSON 体 `{"userModel":{"roleCount":0,"usable":false,…}}`，
         * 而同一时刻同一条会话打课表 / 成绩都是 200。也就是说 911 不是「会话过期」，
         * 是「这个功能不给当前这个角色用」。
         *
         * 以前它落到 `!isSuccessful` 那一支，界面把「教务系统返回 HTTP 911」原样念给用户 ——
         * 用户根本不知道该怎么办。这一支必须说人话、并且说清**这不是登录的问题**。
         */
        const val ROLE_REJECTED_CODE = 911

        /**
         * 911 时给界面的一句话（不是登录失效，别让人去重新登录）。
         *
         * **刻意不写状态码**：与 [SESSION_EXPIRED_HINT] 同一条规矩 —— 用户拿着「911」
         * 什么也做不了，只会以为软件坏了。码留在日志与 [ROLE_REJECTED_CODE] 里给开发看。
         */
        const val ROLE_REJECTED_HINT = "教务说这一页当前身份打不开，登录是好的，这一项得去教务网站上自己看"

        /** 正方对非浏览器 UA 比较敏感，用一个正常的移动端 UA */
        const val UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        fun hostOf(url: String): String = url.toHttpUrlOrNull()?.host ?: url

        /** 业务 URL：base + /jwglxt/... 并且**强制带上 route**（正方负载均衡靠它粘住会话） */
        fun businessUrl(base: String, route: String, path: String): String {
            val b = base.trimEnd('/')
            val p = if (path.startsWith("/")) path else "/$path"
            val withJw = if (p.startsWith("/jwglxt")) p else "/jwglxt$p"
            return if (route.isBlank()) "$b$withJw" else "$b$withJw?route=$route"
        }

        /**
         * 把 route 追加到已有查询串的 URL 上（不能简单拼 `?route=`，因为大部分业务 URL 已经带了 `gnmkdm=`）。
         */
        fun withRoute(url: String, route: String): String {
            if (route.isBlank()) return url
            val u = url.toHttpUrlOrNull() ?: return url
            if (u.queryParameter("route") != null) return url
            return u.newBuilder().addQueryParameter("route", route).build().toString()
        }

        fun translate(e: Throwable): String = when (e) {
            is UnknownHostException -> "连不上教务系统（域名解析失败），检查一下网络"
            is SocketTimeoutException -> "教务系统响应超时，可能正在维护"
            is IOException -> "网络出错：${e.message ?: e.javaClass.simpleName}"
            else -> e.message ?: e.javaClass.simpleName
        }
    }

    private fun commonBuilder(url: String, referer: String?): Request.Builder =
        Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.8,*/*;q=0.7")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer ?: "$base/jwglxt/xtgl/index_initMenu.html")
            .header("Connection", "keep-alive")

    /**
     * 手工跟跳转（最多 [maxHops] 跳），每一跳都把 http 升级成 https。
     *
     * 为什么不交给 OkHttp 的 `followRedirects`：它跟着跟着会跟到 `http://` 上，
     * 那时直接抛 `CLEARTEXT communication to … not permitted`，整条登录链路就断在第三跳；
     * 而且登录流程还要看**中间**那几跳的 Location（ticketlogin 那一跳）才能判断会话建没建起来。
     *
     * [post] 不为空时第一跳用 POST（CAS 提交就是这么用的），之后全用 GET ——
     * 这也是浏览器对 302 的行为（到 GET 为止）。
     *
     * 落地页一律按 `expectLoginPage = true` 收口：这一路本来就是「登录途中」，
     * 中间某跳返回的登录页不能当成「会话过期」，那会在成功前一秒把用户踢回登录界面。
     * 「是不是还停在认证页」由 `LoginApi.looksLikeCasPage` 判。
     */
    fun followManual(
        startUrl: String,
        referer: String? = null,
        post: RequestBody? = null,
        maxHops: Int = 8,
        timeoutSeconds: Long = 25
    ): NetResult<ManualPage> {
        var url = upgradedToHttps(startUrl)
        var ref = referer
        var body = post
        var hops = 0
        while (hops < maxHops) {
            hops++
            val resp = try {
                val b = commonBuilder(url, ref)
                if (body != null) b.post(body) else b.get()
                client.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                    .build()
                    .newCall(b.build())
                    .execute()
            } catch (e: Throwable) {
                return NetResult.Failed(translate(e), e)
            }
            val code = resp.code
            val loc = resp.header("Location")
            if (code in 300..399 && !loc.isNullOrBlank()) {
                resp.close()
                ref = url
                url = upgradedToHttps(resolveUrl(url, loc))
                body = null
                continue
            }
            return when (val r = resp.use { classify(it, expectLoginPage = true) }) {
                is NetResult.Ok -> NetResult.ok(ManualPage(url, r.data, hops))
                is NetResult.NeedLogin -> NetResult.needLogin<ManualPage>(r.hint)
                is NetResult.Rejected -> NetResult.Rejected(r.code, r.message)
                is NetResult.Failed -> NetResult.Failed(r.message, r.cause)
            }
        }
        return NetResult.Failed("登录跳转超过 $maxHops 次还没落地，最后停在 $url", null)
    }

    /** GET 一个页面（不跟随重定向时会拿到 302 的 Location，登录流程要用） */
    fun get(
        url: String,
        referer: String? = null,
        followRedirects: Boolean = true,
        timeoutSeconds: Long = 20,
        /** 这次请求**本来要的就是登录页**（取登录表单/提交登录）时传 true，见 classify */
        expectLoginPage: Boolean = false
    ): NetResult<String> = runCatchingResponse(followRedirects, timeoutSeconds, expectLoginPage) {
        client.newBuilder()
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .build()
            .newCall(commonBuilder(withRoute(url, session.route), referer).get().build())
            .execute()
    }

    /** POST 表单 */
    fun postForm(
        url: String,
        form: Map<String, String>,
        referer: String? = null,
        followRedirects: Boolean = true,
        timeoutSeconds: Long = 25,
        expectLoginPage: Boolean = false
    ): NetResult<String> = runCatchingResponse(followRedirects, timeoutSeconds, expectLoginPage) {
        val body: RequestBody = FormBody.Builder().apply {
            for ((k, v) in form) add(k, v)
        }.build()
        client.newBuilder()
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .build()
            .newCall(commonBuilder(withRoute(url, session.route), referer).post(body).build())
            .execute()
    }

    /** POST 一个已经拼好的表单体（有些接口要重复 key，Map 装不下） */
    fun postBody(
        url: String,
        body: RequestBody,
        referer: String? = null,
        ajax: Boolean = true,
        timeoutSeconds: Long = 25,
        expectLoginPage: Boolean = false
    ): NetResult<String> = runCatchingResponse(true, timeoutSeconds, expectLoginPage) {
        val b = commonBuilder(withRoute(url, session.route), referer).post(body)
        // ajax=false 要的是「浏览器地址栏那种文档请求」：这个头必须**真的不存在**。
        // 传空串在 OkHttp 里是「设一个空值」，请求里仍有 `X-Requested-With:`，
        // 正方只看头在不在就按 AJAX 处理（实测：带头回 901，不带头回 200 + 登录页）。
        if (!ajax) b.removeHeader("X-Requested-With")
        client.newBuilder().readTimeout(timeoutSeconds, TimeUnit.SECONDS).build()
            .newCall(b.build()).execute()
    }

    /**
     * 所有请求的收口：读 body、判状态码、判「是不是被踢回登录页」。
     *
     * 判登录失效有两条依据，缺一不可：
     *   1. 响应体里出现登录页的特征串 —— 浏览器的文档请求被踢掉时，正方回的是 200 + 一整页登录 HTML；
     *   2. 状态码 901 —— AJAX 请求（本类默认都带 X-Requested-With）被踢掉时回的是 901 + 空体，
     *      见 [SESSION_EXPIRED_CODE] 里记的实测。
     *
     * `expectLoginPage = true` 表示「我这次就是要取登录页」（登录流程里的取表单、提交登录），
     * 这时**必须跳过**这个判定：否则请求登录页本身会被判成「登录已过期」，
     * 表现就是登录永远失败、错误信息还是「登录入口返回了登录页」这种自我循环的鬼话。
     */
    private fun runCatchingResponse(
        followRedirects: Boolean,
        timeoutSeconds: Long,
        expectLoginPage: Boolean = false,
        call: () -> Response
    ): NetResult<String> {
        return try {
            val resp = call()
            resp.use { classify(it, expectLoginPage) }
        } catch (e: Throwable) {
            NetResult.Failed(translate(e), e)
        }
    }

    /**
     * 把一个已经拿到的响应判成 Ok / NeedLogin / Rejected。
     *
     * `internal`（而不是 private）是给单测留的口子：`ZfHttpSessionTest` 直接造
     * `Response` 对象钉住「901 必须判成登录失效」这一条 —— 这一条以前漏了，
     * 界面上就把「登录过期」说成了「教务系统返回 HTTP 901」。
     */
    internal fun classify(resp: Response, expectLoginPage: Boolean = false): NetResult<String> {
        val text = resp.body?.string().orEmpty()
        val finalUrl = resp.request.url.toString()
        return when {
            !expectLoginPage && looksLikeLoginPage(text, finalUrl) -> NetResult.needLogin(SESSION_EXPIRED_HINT)
            resp.code == SESSION_EXPIRED_CODE -> NetResult.needLogin(SESSION_EXPIRED_HINT)
            resp.code == 401 || resp.code == 403 ->
                NetResult.reject(resp.code, "教务系统拒绝了这次请求（HTTP ${resp.code}）")
            resp.code == ROLE_REJECTED_CODE -> NetResult.reject(resp.code, ROLE_REJECTED_HINT)
            !resp.isSuccessful -> NetResult.reject(resp.code, "教务系统返回 HTTP ${resp.code}")
            else -> NetResult.ok(text)
        }
    }

    /**
     * 取二进制（学生照片是 `image/jpeg` 直出，不是 base64）。
     * 返回的 NetResult 里 data 是字节；失败原因与文本请求一致。
     */
    fun getBytes(url: String, referer: String? = null): NetResult<ByteArray> {
        return try {
            val req = commonBuilder(withRoute(url, session.route), referer).get().build()
            client.newCall(req).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                when {
                    resp.code == SESSION_EXPIRED_CODE -> NetResult.needLogin(SESSION_EXPIRED_HINT)
                    resp.code == 401 || resp.code == 403 ->
                        NetResult.reject(resp.code, "教务系统拒绝了这次请求（HTTP ${resp.code}）")
                    resp.code == ROLE_REJECTED_CODE -> NetResult.reject(resp.code, ROLE_REJECTED_HINT)
                    !resp.isSuccessful -> NetResult.reject(resp.code, "教务系统返回 HTTP ${resp.code}")
                    // 照片接口在没登录时回的是一个 HTML 登录页，字节数不小，必须当头判掉
                    looksLikeLoginPage(String(bytes, Charsets.UTF_8), resp.request.url.toString()) ->
                        NetResult.needLogin()
                    bytes.isEmpty() -> NetResult.reject(200, "教务返回了空内容")
                    else -> NetResult.ok(bytes)
                }
            }
        } catch (e: Throwable) {
            NetResult.Failed(translate(e), e)
        }
    }

    /** 响应里有没有「这是登录页」的特征 */
    fun looksLikeLoginPage(body: String, url: String): Boolean {
        if (url.contains("login_slogin") || url.contains("cas/login") || url.contains("/cas/")) return true
        if (body.isBlank()) return false
        val head = body.take(4000)
        return head.contains("login_slogin") ||
            head.contains("统一身份认证") ||
            head.contains("name=\"execution\"") ||
            head.contains("id=\"loginForm\"") && head.contains("password")
    }

    /** 只用来做一次 URL 合法性校验，避免调用方拼出半截地址 */
    fun validUrl(url: String): Boolean = url.toHttpUrlOrNull() != null

    fun urlOf(base: String, path: String, params: Map<String, String> = emptyMap()): HttpUrl? {
        val raw = if (path.startsWith("http")) path else businessUrl(base, session.route, path)
        val b = raw.toHttpUrlOrNull()?.newBuilder() ?: return null
        for ((k, v) in params) b.addQueryParameter(k, v)
        return b.build()
    }
}
