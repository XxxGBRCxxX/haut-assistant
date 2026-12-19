package com.haut.assistant.lib

import android.content.Context
import com.haut.assistant.data.prefs.Prefs

/**
 * 图书馆这一套的门面：两个站点各自的客户端 + 它们的登录态。
 *
 * ## 为什么不塞进教务那套 [com.haut.assistant.net.SessionStore]
 * 那边的 `SessionStore.Session` 一个账号只有一份，里面装着教务的 CookieJar 与
 * OkHttpClient。图书馆是**另外两个域**（libspace / wslib），Cookie 与教务毫无关系；
 * 同一个账号再要一份「别的域」的会话，就得改 `SessionStore` 的键（那是全工程共用的
 * 热文件），而且改完两边都不清楚哪份 Cookie 属于谁。这里自成一份最干净。
 *
 * ## 这里不存密码
 * 需要登录时由界面用 [com.haut.assistant.data.crypto.CredentialVault] 里那把
 * 统一认证密码**现登现用**；落盘的只有登录换来的 token 与 Cookie
 * （[LibSession]，按账号分份）。
 *
 * ## 校外走 WebVPN（2026-10-15 新增，实测记录见 `_work/lib/WEBVPN_NOTES.md`）
 * 校外的直连请求到不了这两个站的接口（会被学校的网络准入页截住，回一页 HTML）。
 * 学校 WebVPN 是**服务端代取**，经它发出去的检索 POST 回的是**原样 JSON**，
 * POST body 一个字不改。这里管三件事：
 * 1. **票据**（`my_client_ticket`）与两个站的 Cookie 一样**按账号落盘**（[LibSession.SITE_WEBVPN]），
 *    两个站**共用同一张**（它不是任何一个站发的）；
 * 2. **开关**（设置页那颗「校外走 WebVPN」，存在 [Prefs]，默认开）—— 它只管
 *    「直连确实没走通时允不允许改走代理」，**不是**强制走代理；
 * 3. **登录**（[loginWebVpn]）：拿保险柜里那把统一认证密码去登一次。
 *    **一次调用只提交一次密码**，CAS 说不对就停手（撞多了会锁号，本工程老规矩），
 *    票据过期之后由界面提示再登一次。
 *
 * ## 票据过期时的**一次**自愈（2026-10-16 新增）
 * 票据寿命约 59 分钟，过了之后代理请求会被弹回 WebVPN 自己的登录页。这一段现在会：
 * 1. **在线上认出来**（`LibHttp` 看到的是 WebVPN 的登录页，不是图书馆的数据）；
 * 2. 允许**补登一次**再原样重发一次 —— 补登就是 [loginWebVpn]，密码由
 *    [webVpnCredentials] 那个回调现取（`LibClients` 自己不存密码）；
 * 3. **只试一次**：CAS 说密码不对、或者要验证码，就把 [webVpnReloginBlocked] 立起来再也不自动补登
 *    （拿存下来的密码反复撞会锁号）；补登之后仍不是数据也到此为止，**绝不循环**。
 *
 * 这一段的判据与闸门都没有松：仍然是**只在直连确实没走到服务器时**才经代理，
 * 写接口不会在两条路上各提交一遍（见 `LibHttp.sendWithVpnFallback` 的 KDoc）。
 */
class LibClients(private val ctx: Context) {

    /** 书目检索（libspace，汇文 OPAC） */
    val opac = OpacApi()

    /** 智慧空间（wslib，座位/空间预约） */
    val wslib = WslibApi()

    /** 读者服务（libspace 读者中心，与 OPAC 共用同一套会话 Cookie） */
    val reader = LibReaderApi(opac.http)

    private var loadedFor: Long = Long.MIN_VALUE

    /**
     * 补登 WebVPN 时用的「学号 + 统一认证密码」从哪儿取（顺序就是 学号 → 密码）。
     *
     * 为什么做成回调：[LibClients] **自己不存密码**（类注释那条），密码只在
     * `CredentialVault` 那份密文里，而它的键是按账号算的 —— 那套算法在上层
     * （`RootViewModel.credentialKey`），不该在这里抄第二份。
     * 回调回 null ＝「这一次拿不到密码」⇒ **不补登、直接停手**（绝不拿空密码去撞统一认证）。
     */
    @Volatile
    var webVpnCredentials: (() -> Pair<String, String>?)? = null

    /**
     * 补登被统一认证拒过就**再也不自动补登**（直到用户手动登成功一次）。
     *
     * 与 `RootViewModel.autoReloginBlocked` 是同一条老口径：拿存下来的密码反复撞会**锁号**，
     * 所以「被拒即停」；要验证码时也算停手（那件事只能由用户看着图填）。
     */
    @Volatile
    private var webVpnReloginBlocked = false

    /**
     * 上一次真的去补登的时刻（毫秒）。
     *
     * 为什么还要一个**间隔**而不只靠 [webVpnReloginBlocked]：一次取数里可能连发好几次请求
     * （`OpacApi.read` 那几种变体），而每一次「回的是 WebVPN 登录页」都会来问一遍钩子。
     * 没有间隔的话，票据坏掉那一次搜索就可能连着提交好几次密码 —— 那是撞锁号的形状。
     * 现在**同一分钟内只补登一次**（两个客户端共用这一位，见 [init] 里装的是同一个钩子）。
     */
    @Volatile
    private var webVpnReloginAt = 0L

    init {
        // 票据过期时的补登钩子：两个客户端各装一份（它们各有自己的 Cookie 罐与票据）
        val hook: () -> Boolean = { reloginWebVpnOnce() }
        opac.http.webVpnRelogin = hook
        wslib.http.webVpnRelogin = hook
    }

    /** 把盘上的 token、Cookie 与 WebVPN 票据装回来（每个账号一次），并把开关推给两个客户端 */
    fun restore(accountId: Long) {
        if (accountId == loadedFor) return
        loadedFor = accountId
        opac.restoreCookies(LibSession.cookies(ctx, accountId, LibSession.SITE_OPAC))
        wslib.http.restore(LibSession.cookies(ctx, accountId, LibSession.SITE_WSLIB))
        wslib.useToken(LibSession.token(ctx, accountId))
        val vpn = LibSession.cookies(ctx, accountId, LibSession.SITE_WEBVPN)
        opac.http.restoreWebVpn(vpn)
        wslib.http.restoreWebVpn(vpn)
        applyWebVpnSwitch()
    }

    /** 把现在的登录态落盘（登录成功、刷新到新 Cookie 之后都该调一次） */
    fun persist(accountId: Long) {
        LibSession.saveCookies(ctx, accountId, LibSession.SITE_OPAC, opac.cookies())
        LibSession.saveCookies(ctx, accountId, LibSession.SITE_WSLIB, wslib.http.snapshot())
        LibSession.saveCookies(ctx, accountId, LibSession.SITE_WEBVPN, webVpnCookies())
        LibSession.saveToken(ctx, accountId, wslib.token)
    }

    /**
     * 退出图书馆这一侧的登录：清掉 token 与 Cookie（含 WebVPN 那张票据）。
     *
     * **只动图书馆的东西** —— 教务的会话、保险柜里的密码、Cookie 页里那 7 条教务
     * Cookie 都不受影响（那是「退出登录」整件事，入口在设置页）。
     */
    fun forget(accountId: Long) {
        opac.forget()
        wslib.forget()
        opac.http.clearWebVpnCookies()
        wslib.http.clearWebVpnCookies()
        // 下次是全新的一次登（可能还换了账号）：把「不再自动补登」与「上次被弹回登录页」都清掉
        webVpnReloginBlocked = false
        // 补登的间隔也一起清：用户自己点了「退出图书馆登录」，下一次请求该允许再补登
        webVpnReloginAt = 0L
        opac.http.clearWebVpnBounce()
        wslib.http.clearWebVpnBounce()
        LibSession.clear(ctx, accountId)
        loadedFor = Long.MIN_VALUE
    }

    // ------------------------------------------------------------ 校外走 WebVPN

    /** 设置页那颗开关现在是开还是关（默认开：校外直连本来就不通） */
    fun webVpnEnabled(): Boolean = Prefs.webVpnEnabled(ctx)

    /** 拨开关：存进偏好，并立刻推给两个客户端（不用重启页面） */
    fun setWebVpnEnabled(on: Boolean) {
        Prefs.setWebVpnEnabled(ctx, on)
        applyWebVpnSwitch()
    }

    private fun applyWebVpnSwitch() {
        val on = Prefs.webVpnEnabled(ctx)
        opac.http.webVpn(on)
        wslib.http.webVpn(on)
    }

    /** WebVPN 的票据在不在（两个站共用一个罐，问哪个都一样） */
    fun hasWebVpnTicket(): Boolean = opac.http.hasWebVpnTicket() || wslib.http.hasWebVpnTicket()

    /** WebVPN 那份 Cookie（落盘用；两个站是一份，哪边有就用哪边） */
    fun webVpnCookies(): List<String> =
        opac.http.webVpnCookies().ifEmpty { wslib.http.webVpnCookies() }

    /**
     * 用学号 + 统一认证密码登录**学校 WebVPN**（校外走代理那条路的入场券）。
     *
     * 密码由调用方给（必须是**当场输入**的那一次，或保险柜里那份；
     * 与教务/图书馆同一套待遇，**这里不落盘、不打印、不进日志**）。
     *
     * 一次调用**只提交一次**密码：CAS 回「用户名或密码不正确」就直接回 [LibCas.Outcome.BadCredential]，
     * **绝不循环重试**。要验证码就回 [LibCas.Outcome.NeedCaptcha]，由界面引导用户去浏览器里登一次。
     *
     * 成功之后票据同时写进两个客户端的罐里，调用方接着 `persist(accountId)` 落盘即可；
     * 这里顺手把「不再自动补登」与「上次被弹回登录页」两位清掉 —— **拿到新票据之后，
     * 旧的那次弹回不再是证据**，不清的话界面会一直叫用户去重登一次。
     */
    fun loginWebVpn(studentNo: String, password: String): LibCas.Outcome {
        // 走 WebVPN 那个罐：不切过来的话 my_client_ticket 会落进直连那个罐，代理请求反而带不上
        val r = opac.http.inWebVpnJar { LibCas.loginWebVpn(opac.http, studentNo, password) }
        if (r is LibCas.Outcome.Ok) {
            wslib.http.restoreWebVpn(opac.http.webVpnCookies())
            webVpnReloginBlocked = false
            opac.http.clearWebVpnBounce()
            wslib.http.clearWebVpnBounce()
        }
        return r
    }

    /**
     * 票据过期时的**一次**自动补登（装在 `LibHttp.webVpnRelogin` 上的钩子）。
     *
     * 返回 true ＝「新票据到手了，可以再原样发一次」。四条硬约束：
     * 1. **只提交一次密码**（[loginWebVpn] 自己就是不重试的，这里也不再包一层循环）；
     * 2. **被拒即停**：`BadCredential`（密码不对）或 `NeedCaptcha`（要验证码）都会把
     *    [webVpnReloginBlocked] 立起来，**这次使用里再也不自动补登** —— 撞多了会锁号；
     * 3. **拿不到密码就不试**（回调回 null、或学号为空）：绝不拿空密码去撞统一认证；
     * 4. **同一分钟内只补登一次**（[webVpnReloginAt]）：一次取数会连着问好几遍钩子，
     *    没有这道时间闸就成了一次搜索连撞好几遍密码。
     *
     * `Error`（网络不通、CAS 页面变了）**不**立 [webVpnReloginBlocked]：那一种不是「密码不对」，
     * 下一次请求还有机会（但**同一分钟内只补登一次**，见 [webVpnReloginAt]）。
     *
     * ⚠️ 这一段是在 **LibHttp 发请求的那条线程**上被**同步**调用的（`webVpnRelogin` 那个钩子
     * 就在回退逻辑里调用它）。所以取密码、走 CAS 都是阻塞式的，**绝不能**在这里碰界面、
     * 也不能切协程等异步结果 —— 钩子必须当场给出 true/false。
     */
    private fun reloginWebVpnOnce(): Boolean {
        if (webVpnReloginBlocked) return false
        val now = System.currentTimeMillis()
        // 同一分钟内只补登一次：票据坏掉那一次搜索会连着问好几遍钩子（读接口那几种变体），
        // 不挡的话就成了「一次搜索提交好几次密码」——那是撞锁号的形状。
        if (now - webVpnReloginAt < RELOGIN_MIN_GAP_MS) return false
        val c = webVpnCredentials?.invoke() ?: return false
        val no = c.first.trim()
        val pwd = c.second
        if (no.isEmpty() || pwd.isEmpty()) return false
        // 记在**真的要去登**的那一刻（拿不到密码、没学号的那些分支不算「试过」）
        webVpnReloginAt = now
        return when (val r = loginWebVpn(no, pwd)) {
            is LibCas.Outcome.Ok -> {
                // 新票据要落盘，否则下一次冷启动还是旧的那张
                val id = loadedFor
                if (id > 0L) persist(id)
                true
            }
            is LibCas.Outcome.BadCredential -> {
                webVpnReloginBlocked = true
                false
            }
            is LibCas.Outcome.NeedCaptcha -> {
                webVpnReloginBlocked = true
                false
            }
            is LibCas.Outcome.Error -> false
        }
    }

    /**
     * 最近一次经代理的请求**是不是被弹回了 WebVPN 自己的登录页**（两个站任一都算）。
     *
     * 界面拿它说「去重新登一次」（[webVpnStatusText] 的第三档）。
     * 口径见 `LibHttp.lastWebVpnNeedsRelogin`：说的是**「上次用的时候」**，不是「一定过期了」。
     */
    fun webVpnNeedsRelogin(): Boolean =
        opac.http.lastWebVpnNeedsRelogin() || wslib.http.lastWebVpnNeedsRelogin()

    /**
     * 这一句实话给界面直接用（说明句不带冒号、不出现网址），见 [WebVpn.statusText]。
     *
     * 第三档（[webVpnNeedsRelogin]）说的是「上次用的时候被弹回了登录页，去重登一次」——
     * 它是**用过一次之后才知道**的那件事，界面必须照实说（2026-10-16 之前只写「票据还在」，
     * 那句承诺在票据过期时是假话，见 [WebVpn.statusText] 的 KDoc）。
     */
    fun webVpnStatusText(): String =
        WebVpn.statusText(webVpnEnabled(), hasWebVpnTicket(), webVpnNeedsRelogin())
}

/**
 * 两次**自动补登 WebVPN** 之间至少要隔这么久（毫秒）。
 *
 * 一次取数里可能连着问好几遍钩子（`OpacApi.read` 那几种变体各自都会走一遍回退），
 * 所以光有「被拒即停」还不够 —— 得再加一道时间闸，否则票据坏掉那一次搜索会连着提交好几次密码，
 * 那正是「拿存下来的密码反复撞」的形状（本工程为了不锁号一直在躲它）。
 *
 * 取 1 分钟：票据寿命约 59 分钟，正常过期之后用户点一次搜索就补登一次，够用；
 * 而「补登没成功」的那些情形（CAS 不通、页面变了）一分钟内也不会再撞第二遍。
 */
private const val RELOGIN_MIN_GAP_MS = 60_000L
