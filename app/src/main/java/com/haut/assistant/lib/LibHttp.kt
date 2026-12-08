package com.haut.assistant.lib

import com.haut.assistant.net.NetResult
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 图书馆两个站点（`libspace.haut.edu.cn` 与 `wslib.haut.edu.cn`）用的轻量 HTTP 客户端。
 *
 * ## 为什么不复用教务那套
 * `net/ZfHttp.kt` 的每个方法都会把地址强补 `/jwglxt`、带上教务的 `Referer` 与
 * `X-Requested-With`；`net/SessionStore.kt` 又是**每个账号只留一套会话**
 * （同一个 accountId 再 `open` 一个新 host，会把教务的 Cookie 顶掉）。
 * 图书馆是**另外两个域、另一套登录**，所以这里自带 CookieJar 与 OkHttpClient，
 * 与教务会话完全不相干（`_work/lib/notes_net.md` 里那条坑）。
 *
 * ## 与用户无关的取舍
 * - Cookie 只放内存，[snapshot] / [restore] 给上层自己落盘（图书馆的登录态不是教务凭据，
 *   丢了重登一次即可，所以不放进教务的 `gongda_sessions`）。
 * - 不做自动重定向以外的花活：这两个站点的读接口都是**普通 200 JSON**（已实证）。
 * - `401/403` 一律当**要登录**（RuoYi 未登录回 `{code:401,msg:请登录}` 或 401 状态码）。
 */
open class LibHttp(
    /** 站点根，例如 `https://libspace.haut.edu.cn` */
    private val origin: String,
    /** 请求头 Referer：这两个站点都看它（不对会回空 JSON 而不是报错） */
    private val referer: String
) {

    private val jar = MemoryCookieJar()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(com.haut.assistant.net.NetLogInterceptor("图书馆"))
        .cookieJar(jar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        // 交给 OkHttp 自己跟跳转：图书馆这两个站点全程 https（与教务的 CAS 链不同）
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** 站点根地址（不带尾斜杠），给上层拼可点的网页地址用 */
    val web: String get() = origin

    /**
     * **不带任何 Cookie** 的同款客户端。
     *
     * 只有一个用途：书目检索那几个**读接口本来就不需要登录**，而库里的会话一旦过期，
     * 服务器可能把请求带去统一身份认证页（回一页 HTML）—— 这时去掉 Cookie 重试一次
     * 就能正常拿到结果。用户 2026-10-15 报的「检索书目报错（格式看不懂）」就是这么来的：
     * 同一份请求在真接口上（带不带乱写的 Cookie）都是 200 JSON，所以问题出在
     * **库里的那份过期会话**，不是我们的请求体。
     */
    private val anonClient: OkHttpClient = client.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()

    // ------------------------------------------------------------ 校外走 WebVPN

    /**
     * WebVPN 那一份 Cookie 的罐子。**与直连那个罐分开**：
     * `my_client_ticket` 属于 `haut.edu.cn`，混进直连那个罐只会让
     * [hasHostCookies] 那种判据（「图书馆登没登上」）说出假话。
     */
    private val webVpnJar = MemoryCookieJar()

    /** 走代理的那一个客户端：除了 CookieJar 其它一切都与直连那个逐字相同（同一个 [client.newBuilder]） */
    private val webVpnClient: OkHttpClient = client.newBuilder().cookieJar(webVpnJar).build()

    /** 设置里那颗「校外走 WebVPN」；关着时[call]不会去碰代理 */
    @Volatile
    private var webVpnAllowed = false

    /** 最近一次 [call] 是不是**真的经代理发出去的**（「我的」那一页要照实说这件事） */
    @Volatile
    private var lastViaProxy = false

    /**
     * 最近一次经代理发出去的那一份，回来的是不是 **WebVPN 自己的登录页**。
     *
     * 为真只有一种情形：代理那一趟回来的正文命中了 [WebVpn.looksLikeLoginBody]
     * ——票据过期时 WebVPN 会 302 到 `/rump_frontend/login/`，跟完跳转就是**200 + 那一页 HTML**。
     * 每一次 [call] 开头都会把它清掉，所以它说的永远是**最近这一次**。
     */
    @Volatile
    private var lastVpnLoginPage = false

    /**
     * 票据过期时的**补登钩子**：由 `LibClients` 装上（只有它那一层知道学号与密码从哪儿取，
     * 见 `LibClients.webVpnCredentials`）。返回 true ＝「新票据到手了，可以再发一次」。
     *
     * 不装（null）时这一段就整个关着 —— [LibHttp] 自己**绝不**去碰密码。
     */
    @Volatile
    var webVpnRelogin: (() -> Boolean)? = null

    /**
     * 「这一次请求的路上，代理也试过一次」那一句。
     *
     * ## 为什么用**线程本地**而不是一个普通字段
     * 说这句话的是「**刚才那一次**请求」，而同一个 [LibHttp] 实例被图书馆两个站的页面与
     * 状态探针共用，可能被两个协程同时用。写成普通字段会被另一次请求覆盖，
     * 读出来的就不是这一次的 —— 那就成了一句没根据的话。
     * 一次取数从发出去到上层（`OpacApi.parsed`）拼文案**都在同一个线程上同步跑完**
     * （调用方在 IO 上执行），所以线程本地恰好圈住「这一次请求」；
     * 轮与轮之间由 [beginRequestRound] 划清（见那一支的说明）。
     */
    private val proxyNoteLocal = ThreadLocal<String>()

    /** 最近一次请求到底走了哪条路（[LibHttp] 不许美化它，界面照实说） */
    fun lastWentViaProxy(): Boolean = lastViaProxy

    /**
     * 最近一次经代理的请求**是不是被弹回了 WebVPN 自己的登录页**。
     *
     * 界面拿它说「去重新登一次」（[WebVpn.statusText] 的第三档）。措辞刻意是
     * **「上次用的时候被弹回了登录页」**而不是「票据已经过期」——我们见过的是那一次被弹回，
     * 过期是最合理的解释，但**没有**看过票据本身，不许把推测说成事实。
     *
     * 补登成功（或用户手动重登成功）之后由 [clearWebVpnBounce] 清掉。
     */
    fun lastWebVpnNeedsRelogin(): Boolean = lastVpnLoginPage

    /**
     * 把「上次被弹回登录页」这一位清掉。
     *
     * 什么时候清：**拿到一张新票据之后**（手动登、补登都算）—— 旧的那次弹回对新票据
     * 不再是证据，留着只会让界面继续叫用户去登一次。
     */
    fun clearWebVpnBounce() {
        lastVpnLoginPage = false
    }

    /**
     * 开一轮新的取数（上层在**一次取数的最前面**调一次，`OpacApi.read` 就是这么用的）。
     *
     * 一句「代理也试过」说的是**这一轮**的事；而一轮里可能连发好几次请求
     * （`OpacApi.read` 那几种变体），所以这一位按「轮」记：轮首清空，轮内只要有任何一次
     * 真的走了代理失败，[lastProxyNote] 就一直有那一句。
     * 不清会有**跨请求的假话**（同一个线程被下一个请求复用时，捡到上一轮的痕迹）。
     */
    fun beginRequestRound() {
        proxyNoteLocal.set("")
    }

    /**
     * 刚才那一轮取数该补在失败文案后面的那一句（没有就是空串）。
     *
     * 只给「回的是正文」那一支用（`Ok` 的正文是服务器给的原文，**一个字节都不能改**，
     * 所以那句实话只能由上层接在**拼出来的文案**后面，见 `OpacApi.parsed`）。
     * 另外三种带 message 的结果由 [withProxyNote] 当场接好，上层不用管。
     */
    fun lastProxyNote(): String = proxyNoteLocal.get().orEmpty()

    /**
     * 这一段代码里的请求**只走 WebVPN 那个 Cookie 罐**（[inWebVpnJar] 期间为真）。
     *
     * 登录 WebVPN 时必须用它：CAS 那几步会回 `my_client_ticket`，
     * 不切过来的话它会落进**直连**那个罐，代理请求反而带不上这张票据。
     *
     * ## 为什么是**线程本地**而不是一个 `@Volatile` 的字段（2026-10-16 改）
     * 它描述的是「**这一段代码**」的范围，而不是整个实例的状态。原来是全局一位，
     * 于是补登（它在**一条正在发请求的线程上**跑，见 `LibClients.reloginWebVpnOnce`）
     * 把这一位立起来的那几百毫秒里，**另一个线程**正在发的那个请求会被当成「在登 WebVPN」，
     * 于是带着代理那个罐去打直连地址（自己那份 Cookie 反而丢了）。
     * 线程本地让这一位只影响装着它的那条线程 —— 与 KDoc 说的范围一致。
     */
    private val jarOnlyLocal = ThreadLocal<Boolean>()

    private fun jarOnlyHere(): Boolean = jarOnlyLocal.get() == true

    /**
     * 打开/关掉「校外走 WebVPN」。
     *
     * ⚠️ 它**不是**「强制所有请求都走代理」：打开之后仍然是**先直连**，
     * 只有直连**确实没走到服务器**（见 [neverReachedServer]）时才自动改走代理再发一次。
     * 校内直连本来就是好的，所以先直连这一条路一个字都不能改。
     */
    fun webVpn(on: Boolean) {
        webVpnAllowed = on
    }

    fun isWebVpnAllowed(): Boolean = webVpnAllowed

    /** WebVPN 的票据在不在（认 Cookie 的**名字**，不能用「罐里有没有这个域的东西」那种粗判据） */
    fun hasWebVpnTicket(): Boolean = webVpnJar.hasCookie(WebVpn.DOMAIN, WebVpn.COOKIE)

    /**
     * 在这段代码里跑请求时改用 **WebVPN 那个 Cookie 罐**（登录 WebVPN 专用，见 [jarOnlyLocal]）。
     *
     * 返回值什么类型都行（登录那一步回的是 `LibCas.Outcome`，不是 `NetResult`）。
     */
    fun <T> inWebVpnJar(block: () -> T): T {
        val was = jarOnlyHere()
        jarOnlyLocal.set(true)
        try {
            return block()
        } finally {
            // 恢复原样；原来是「不在这一段里」的话就把这一格删掉（线程池里的线程别留着东西）
            if (was) jarOnlyLocal.set(true) else jarOnlyLocal.remove()
        }
    }

    /** WebVPN 那一份 Cookie（给上层落盘用，格式与 [snapshot] 一样） */
    fun webVpnCookies(): List<String> = webVpnJar.snapshot()

    /** 还原 WebVPN 的 Cookie；读不出来的行**丢掉不猜** */
    fun restoreWebVpn(lines: List<String>) = webVpnJar.restore(lines)

    /** 清掉 WebVPN 的 Cookie（退出图书馆那一侧登录时用） */
    fun clearWebVpnCookies() = webVpnJar.clear()

    /**
     * 罐里有没有**这个名字**、且属于这个域的 Cookie。
     *
     * 比 [hasHostCookies] 精确：CAS 那几步会往同一个罐里放 `CASTGC` / `CASPRIVACY`，
     * 只按域判会把「只有 CAS 的票据」说成「WebVPN 登上了」。
     */
    fun hasCookie(domain: String, name: String): Boolean = jar.hasCookie(domain, name)

    // ------------------------------------------------------------ 请求

    /** GET；[path] 可以是相对路径，也可以是完整地址 */
    fun get(path: String, headers: Map<String, String> = emptyMap()): NetResult<String> =
        call(builder(path, headers).get().build())

    /**
     * [get] 的**不带 Cookie** 版（只有 `OpacApi` 的读接口重试用它，见 `OpacApi.read`）。
     *
     * 刻意做成单独的方法而不是参数：调用点一眼能看出「这一次请求是匿名的」，
     * 免得有人顺手把它用在需要登录的写接口上（那会变成「永远 401」）。
     *
     * ⚠️ 匿名**不等于**不走代理：校外的直连压根到不了接口（回的是一页 HTML），
     * 所以它和 [get] 走同一条「先直连、确实没走到服务器才改走 WebVPN」的路
     * （见 [sendWithVpnFallback]）。2026-10-16 之前这一支是直接 `run(anonClient, …)`，
     * 于是 `OpacApi.read` 那几种匿名变体在校外**一次都没试过代理**。
     */
    fun getAnon(path: String, headers: Map<String, String> = emptyMap()): NetResult<String> =
        callAnon(builder(path, headers).get().build())

    /** POST 表单（`application/x-www-form-urlencoded`） */
    fun postForm(
        path: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap()
    ): NetResult<String> {
        val fb = okhttp3.FormBody.Builder()
        for ((k, v) in form) fb.add(k, v)
        return call(builder(path, headers).post(fb.build()).build())
    }

    /** POST JSON（调用方用 `org.json` 造串，工程里不许手拼带半角引号的 JSON） */
    fun postJson(
        path: String,
        json: String,
        headers: Map<String, String> = emptyMap()
    ): NetResult<String> {
        val body = json.toRequestBody(JSON_MEDIA)
        return call(builder(path, headers).post(body).build())
    }

    /** [postJson] 的**不带 Cookie** 版（用途与 [getAnon] 一样，见 `OpacApi.read`） */
    fun postJsonAnon(
        path: String,
        json: String,
        headers: Map<String, String> = emptyMap()
    ): NetResult<String> {
        val body = json.toRequestBody(JSON_MEDIA)
        return callAnon(builder(path, headers).post(body).build())
    }

    /**
     * 跟完跳转之后**停在哪个地址**（[url]）以及页面正文（[body]）。
     *
     * 统一身份认证那条链必须知道终点：`GET /meta-local/opac/cas/rosetta` 会一路 302 到
     * `mapp.haut.edu.cn/cas/login`，登录表单的 `action` 是**相对地址**，得对着终点解析；
     * 提交完还要看**最终落回哪个域**才能判断到底登上了没有（落在 `cas/login` 就是没登上）。
     */
    data class Page(val url: String, val body: String)

    /**
     * [get] 的带终点地址版本（跳转跟完之后的地址）。
     *
     * `open` 是为了单测：`lib/LibCasTest.kt` 用一个子类把联网那一步换掉
     * （工程里没有 mockk/mockito，这层只能这么替身）。
     */
    open fun getPage(path: String, headers: Map<String, String> = emptyMap()): NetResult<Page> =
        callPage(builder(path, headers).get().build())

    /** [postForm] 的带终点地址版本 */
    fun postFormPage(
        path: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap()
    ): NetResult<Page> {
        val fb = okhttp3.FormBody.Builder()
        for ((k, v) in form) fb.add(k, v)
        return callPage(builder(path, headers).post(fb.build()).build())
    }

    /** POST 空体（有几个 RuoYi 接口用 PUT/POST 但不带参数） */
    fun postEmpty(path: String, headers: Map<String, String> = emptyMap()): NetResult<String> {
        val body = ByteArray(0).toRequestBody(null)
        return call(builder(path, headers).post(body).build())
    }

    /** [postEmpty] 的**不带 Cookie** 版（用途同 [getAnon]） */
    fun postEmptyAnon(path: String, headers: Map<String, String> = emptyMap()): NetResult<String> {
        val body = ByteArray(0).toRequestBody(null)
        return callAnon(builder(path, headers).post(body).build())
    }

    private fun builder(path: String, headers: Map<String, String>): Request.Builder {
        val url = if (path.startsWith("http")) path else origin + path
        val b = Request.Builder().url(url).header("User-Agent", UA).header("Accept", ACCEPT)
        if (referer.isNotBlank()) b.header("Referer", referer)
        for ((k, v) in headers) b.header(k, v)
        return b
    }

    /** 带 Cookie 的那种发法（[get] / [postForm] / [postJson] / [postEmpty] 都走它） */
    private fun call(req: Request): NetResult<String> = sendWithVpnFallback(req, client)

    /**
     * **不带 Cookie** 的那种发法（[getAnon] / [postJsonAnon] / [postEmptyAnon]）。
     *
     * 与 [call] 是同一条回退路，只把「直连那一次」换成不带 Cookie 的客户端：
     * 代理那一次本来就不该带图书馆的会话 Cookie（它属于另一个域），
     * 而 `my_client_ticket` 在代理那个罐里，照旧带得上。
     */
    private fun callAnon(req: Request): NetResult<String> = sendWithVpnFallback(req, anonClient)

    /**
     * 真正发一次请求：**先直连；只在直连「确实没走到服务器」时，才把同一份请求经学校 WebVPN 再发一次。**
     *
     * ## 判据（[neverReachedServer]，这一条是硬的）
     * 只有下面两种情形算「直连没走到服务器」，其余一律**不回退**：
     * - **一个字节都没收到**：域名解析不出来（校外拿不到校内地址）、连接被拒；
     * - **对面回的是一页网页**（校外被学校的网络准入页/网关截住时就是这样，HTTP 状态还可能是 200）。
     *
     * ## 为什么这样就**不会把同一次写操作提交两遍**
     * 上面两条都**证明对面那个业务接口没跑**：一条是请求根本没发出去，
     * 另一条是请求被网关/准入页截在了接口之前（那些接口只回 JSON，回 HTML 就说明没进业务）。
     * 反过来，凡是**服务器答了话**的情形（401 要登录、业务码不是成功、5xx 业务错、
     * **读超时**）一律**不重试** —— 那些时候对面可能已经把预约落库了，
     * 再发一次就是拿同一个动作提交两遍。分不清就**不发**，宁可让用户看到直连的失败原文。
     *
     * ## 「代理成功了没」怎么判（2026-10-16 修的那一处）
     * 判据是 [WebVpn.proxyBodyUsable]，**不是** `is NetResult.Ok`：
     * 票据过期时 WebVPN 会 302 到它自己的登录页，OkHttp 跟完跳转回来是 **200 + 一页 HTML**
     * ——只看状态码就会把这一页 HTML 当成「代理成功」交回上层（真机截图里那句
     * 「图书馆的接口只在校园网里开放」就是这么来的），而且**补登的机会被吞掉了**。
     *
     * ## 票据过期时的**一次**自愈（只一次，不许循环）
     * 代理那一次**回的是 WebVPN 自己的登录页**（＝票据多半过期）并且装了 [webVpnRelogin] 钩子时，
     * 补登一次再原样重发一次；补登这一步由钩子负责，它**只提交一次密码**、
     * CAS 说不对就停手（工程老规矩，撞多了会锁号）。补登失败、或补登之后仍不是数据，就到此为止。
     * 这里**不会**因为别的失败（502、超时、401）去补登 —— 那些时候补登没有意义。
     *
     * 补登重发的那一份**仍然是同一份请求**（方法、头、body 都不动，只换地址），
     * 所以「写接口不在两条路上各提交一遍」这条口径没有被松开：能走到代理这一趟，
     * 已经证明直连那一次**根本没进业务**；而代理这一趟回的是 WebVPN 自己的登录页，
     * 同样证明它**没有到图书馆**（WebVPN 是在转发之前就把它截住了）。
     *
     * ## 代理也失败时回哪一份
     * 回**直连**那一份失败原文，并把这句实话补上（[PROXY_TRIED_NOTE]，见 [withProxyNote]）。
     * 校内直连本来就是好的，代理只是校外的一条备用路；把代理的 502 / 登录页当成最终结论，
     * 会让本来能用的校内请求说出一句假话。
     */
    private fun sendWithVpnFallback(req: Request, direct: OkHttpClient): NetResult<String> {
        if (jarOnlyHere()) {
            lastViaProxy = true
            lastVpnLoginPage = false
            return run(webVpnClient, req)
        }
        lastViaProxy = false
        lastVpnLoginPage = false
        val first = run(direct, req)
        if (!webVpnAllowed || !hasWebVpnTicket() || !neverReachedServer(first)) return first
        val second = run(webVpnClient, proxyOf(req))
        if (second is NetResult.Ok && WebVpn.proxyBodyUsable(second.data)) {
            lastViaProxy = true
            return second
        }
        // 代理回的是 WebVPN 自己的登录页 ⇒ 票据多半过期了：补登一次，再原样发一次（只一次）
        val bounced = second is NetResult.Ok && WebVpn.looksLikeLoginBody(second.data)
        var reloggedIn = false
        if (bounced) {
            reloggedIn = webVpnRelogin?.invoke() ?: false
            if (reloggedIn) {
                val third = run(webVpnClient, proxyOf(req))
                if (third is NetResult.Ok && WebVpn.proxyBodyUsable(third.data)) {
                    lastViaProxy = true
                    return third
                }
            }
        }
        // 到这里＝代理也试过了、也没拿回数据。回直连那一份，并把这句实话接上去。
        lastVpnLoginPage = bounced && !reloggedIn
        noteProxyTried()
        return withProxyNote(first)
    }

    /**
     * 把「代理也试过一次」记进**这一轮**（[beginRequestRound] 划的那一轮）。
     *
     * 为什么只记不返回：`Ok` 那一支要回的是**服务器的原文**，一个字节都不能加，
     * 所以那句实话由上层接在拼出来的文案后面（[lastProxyNote]）。
     */
    private fun noteProxyTried() {
        proxyNoteLocal.set(PROXY_TRIED_NOTE)
    }

    /**
     * 把「代理也试过一次」接在直连那份失败原文后面。
     *
     * 只接在**带 message 的那三种**上（[NetResult.Failed] / [NetResult.Rejected] /
     * [NetResult.NeedLogin]）：它们的 `message` 就是界面上要显示的那句话。
     * `Ok` 那一支不走这里（正文不能改字）。
     */
    private fun withProxyNote(r: NetResult<String>): NetResult<String> = when (r) {
        is NetResult.Ok -> r
        is NetResult.NeedLogin -> NetResult.NeedLogin(r.hint + PROXY_TRIED_NOTE)
        is NetResult.Rejected -> NetResult.Rejected(r.code, r.message + PROXY_TRIED_NOTE)
        is NetResult.Failed -> NetResult.Failed(r.message + PROXY_TRIED_NOTE, r.cause)
    }

    /**
     * 把一份直连请求换成「经 WebVPN 的同一份请求」：**方法、头、body 一个字不改，只换地址**。
     *
     * 目标 host 与端口从**这一条请求自己**的 URL 上取（不是从 [origin] 取）：
     * 这样万一将来有调用点直接传了完整地址，也不会把 A 站的路径拼到 B 站的 host 段上。
     * 端口交给 [WebVpn.hostSegment] 判（443 不写，非默认才写 `host:端口`）。
     */
    private fun proxyOf(req: Request): Request {
        val u = req.url
        val pathAndQuery = u.encodedPath + (u.encodedQuery?.let { "?" + it } ?: "")
        val host = WebVpn.hostSegment(u.host, u.port)
        return req.newBuilder().url(WebVpn.url(host, pathAndQuery)).build()
    }

    /** 真正发一次请求；[c] 决定带不带 Cookie（[anonClient] 那个是不带的） */
    private fun run(c: OkHttpClient, req: Request): NetResult<String> = try {
        c.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            when {
                resp.code == 401 || resp.code == 403 -> NetResult.NeedLogin(hintFor(text))
                resp.code !in 200..299 -> NetResult.Rejected(
                    resp.code,
                    "图书馆的服务器回了 ${resp.code}${if (text.isBlank()) "" else "：" + snippet(text)}"
                )
                else -> NetResult.Ok(text)
            }
        }
    } catch (e: Exception) {
        NetResult.Failed(describe(e), e)
    }

    private fun callPage(req: Request): NetResult<Page> = try {
        // jarOnlyLocal（登录 WebVPN 那一段）走代理那个罐；平时就是直连那个客户端，一个字没变
        val c = if (jarOnlyHere()) webVpnClient else client
        c.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            when {
                resp.code == 401 || resp.code == 403 -> NetResult.NeedLogin(hintFor(text))
                resp.code !in 200..299 -> NetResult.Rejected(
                    resp.code,
                    "图书馆的服务器回了 ${resp.code}${if (text.isBlank()) "" else "：" + snippet(text)}"
                )
                else -> NetResult.Ok(Page(resp.request.url.toString(), text))
            }
        }
    } catch (e: Exception) {
        NetResult.Failed(describe(e), e)
    }

    // ------------------------------------------------------------ Cookie

    /** 把当前 Cookie 导成一行一条（`域\t路径\t名\t值`），给上层落盘用 */
    fun snapshot(): List<String> = jar.snapshot()

    /** 还原（格式同 [snapshot]）；读不出来的行**丢掉不猜** */
    /** `open` 的理由同 [getPage]：单测要能盯着「往罐里塞了哪几行」 */
    open fun restore(lines: List<String>) = jar.restore(lines)

    /**
     * 有没有属于**这个域**的 Cookie（判断「图书馆登录过没有」的判据）。
     *
     * ⚠️ 不能用「罐里有没有 Cookie」那种粗判据：`libspace` 与统一身份认证 `mapp` 的 Cookie
     * 会落在**同一个罐**里（`LibCas.adoptCasCookies` 就是把 mapp 那几条搬进来的），
     * 「罐里有东西」于是会变成一句假话——界面上写着「书目系统 现在：已登录」，
     * 一点「委托预约」还是 401（2026-10-15 在模拟器上真这么错过一次）。
     */
    fun hasHostCookies(domain: String): Boolean = jar.hasDomain(domain)

    /** 清掉内存里的 Cookie（退出登录用）。**盘上的由上层清**，这里不动偏好。 */
    fun clearCookies() = jar.clear()

    private class MemoryCookieJar : CookieJar {
        // 键 = 域|路径|名（与教务的 AccountCookieJar 同一套口径：同名不同路径的 Cookie 都要留）
        private val store = ConcurrentHashMap<String, Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (c in cookies) store[keyOf(c.domain, c.path, c.name)] = c
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store.values.filter { c ->
                matches(url.host, c.domain) && url.encodedPath.startsWith(c.path)
            }

        /**
         * 罐里有没有属于这个域的 Cookie。
         *
         * 域比较与 [loadForRequest] 同一套（见 [matches]）—— 判「登录过没有」与「这条 Cookie
         * 发不发出去」必须是同一个口径，否则界面说的和实际发的会不是一回事。
         */
        fun hasDomain(domain: String): Boolean = store.values.any { matches(domain, it.domain) }

        /**
         * 罐里有没有**这个名字**、且能用在 [domain] 上的 Cookie。
         *
         * 与 [hasDomain] 的分工：判「能不能走 WebVPN」必须认名字（同域还会有 CAS 那几条），
         * 判「图书馆登没登上」才用 [hasDomain]。
         */
        fun hasCookie(domain: String, name: String): Boolean =
            store.values.any { matches(domain, it.domain) && it.name == name }

        /**
         * Cookie 的域能不能用在 [host] 上。
         *
         * 比较前去掉前导点，并且**必须卡在点的边界上**：早先写的是
         * `host.endsWith(domain.removePrefix("."))`，那会让 `evil-haut.edu.cn` 也命中
         * `haut.edu.cn` 这条 Cookie（等于把会话发给名字里带后缀的别的域名）。
         */
        private fun matches(host: String, domain: String): Boolean {
            val d = domain.removePrefix(".").lowercase()
            val h = host.lowercase()
            return h == d || h.endsWith(".$d")
        }

        fun size(): Int = store.size

        fun clear() = store.clear()

        fun snapshot(): List<String> = store.values.map { c ->
            listOf(c.domain, c.path, c.name, c.value).joinToString(TAB)
        }

        fun restore(lines: List<String>) {
            for (line in lines) {
                val p = line.split(TAB)
                // 认不出的行一律丢掉，不猜（工程惯例：解析失败不许编内容）
                if (p.size < 4 || p[0].isBlank() || !p[1].startsWith("/")) continue
                val c = Cookie.Builder()
                    .domain(p[0])
                    .path(p[1])
                    .name(p[2])
                    .value(p[3])
                    .build()
                store[keyOf(c.domain, c.path, c.name)] = c
            }
        }

        private fun keyOf(domain: String, path: String, name: String) = "$domain|$path|$name"
    }

    /** 前 120 个字符，去掉换行 —— 只用来给用户看「服务器到底说了什么」 */
    private fun snippet(text: String): String =
        text.replace(Regex("\\s+"), " ").trim().take(120)

    private fun hintFor(text: String): String {
        val msg = snippet(text)
        return if (msg.isBlank() || msg.startsWith("<")) {
            "需要先登录图书馆"
        } else {
            "需要先登录图书馆（服务器说：$msg）"
        }
    }

    companion object {
        private const val TAB = "\t"

        /** 桌面 Chrome 的 UA：这两个站点的前端都是按浏览器写的，带移动 UA 会回不一样的页面 */
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        const val ACCEPT = "application/json, text/plain, */*"

        private val JSON_MEDIA = "application/json;charset=UTF-8".toMediaType()

        /** 书目检索站（OPAC）：查书、馆藏与借阅趋势（「委托预约」那条老路 2026-10-16 起已无调用者，改成去智慧空间约座位） */
        const val DOMAIN_OPAC = "libspace.haut.edu.cn"

        /** 智慧空间站：座位、研讨间 */
        const val DOMAIN_WSLIB = "wslib.haut.edu.cn"

        const val HOST_OPAC = "https://$DOMAIN_OPAC"
        const val HOST_WSLIB = "https://$DOMAIN_WSLIB"

        /** 把 OkHttp 的异常说成人话（与 `ZfHttp.translate` 同一套口径） */
        fun describe(e: Throwable): String = when (e) {
            is UnknownHostException -> "连不上图书馆的服务器（可能没联网）"
            is SocketTimeoutException -> "图书馆的服务器没在等的时间内回话"
            is IOException -> "网络断了：${e.message ?: e.javaClass.simpleName}"
            else -> "出错了：${e.message ?: e.javaClass.simpleName}"
        }

        /**
         * 代理那一趟也没拿回数据时，接在失败文案后面的那一句（用户 2026-10-16 的截图里正是缺了它）。
         *
         * 那句话的由来：截图里「校外走 WebVPN」开着、状态行写着有票据，检索却还是回一页网页外壳，
         * 用户于是以为**根本没走代理**。其实走了 —— 只是走的那一趟回来的也是 WebVPN 自己的登录页
         * （票据过期），而老代码把它当成「代理成功」，所以既没告诉他代理试过、也没去补登。
         * 措辞里**只说「也试过一次」**：不承诺代理一定被用过两次、也不说代理通不通。
         *
         * 说明句里不写冒号、不出现网址（工程硬约定），所以用括号收在句尾。
         */
        const val PROXY_TRIED_NOTE = "（也试过经学校 WebVPN 转发一次）"

        /**
         * 这一条结果能不能证明「直连**确实没走到服务器**」（[sendWithVpnFallback] 只在它为真时才改走 WebVPN）。
         *
         * 只有两种情形为真，别的一律为假：
         * 1. **一个字节都没收到**：`UnknownHostException`（域名压根没解析出来）或
         *    `ConnectException`（连接被拒）。请求**没有**到达对面。
         *    ⚠️ **读超时故意不算**：`SocketTimeoutException` 分不清「连不上」还是
         *    「发出去了没等到回话」，分不清就不重试 —— 那种时候对面可能已经落库了。
         * 2. **对面回的是一页网页**（[WebVpn.looksLikeGatewayShell]）：校外的直连被学校的
         *    网络准入页/网关截住时就是这一种（状态码还可能是 200）。这些接口只回 JSON，
         *    回 HTML 就说明业务逻辑没跑。
         *
         * 反过来，`NeedLogin`（服务器答了「要登录」）、业务码失败、5xx、
         * [NetResult.Rejected] 全都**不算** —— 那些都是「到了服务器」，再走代理毫无意义，
         * 对写接口还会变成拿同一个动作提交两遍。
         *
         * ⚠️ 这一条**只管「能不能去试代理」**，不管「代理那一次成没成」——
         * 后者是 [WebVpn.proxyBodyUsable]。2026-10-16 那个 bug 就出在把这两件事混成了一件：
         * 去试的判据是对的（网页外壳确实算「没走到服务器」），但回来之后**只看状态码**，
         * 于是「200 + WebVPN 自己的登录页」被算成了成功。两条判据**必须分开**。
         */
        fun neverReachedServer(r: NetResult<String>): Boolean = when (r) {
            is NetResult.Failed -> {
                val c = r.cause
                c is UnknownHostException || c is ConnectException
            }
            is NetResult.Ok -> WebVpn.looksLikeGatewayShell(r.data)
            else -> false
        }
    }
}
