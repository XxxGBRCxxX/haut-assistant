package com.haut.assistant.lib

import com.haut.assistant.net.NetResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「一次把三个平台都登上」（用户 2026-10-15 的要求：**第一次登录时自动一次登录三个平台**）。
 *
 * ## 三个平台各走哪条路
 * - **教务系统**：它自己那套 `LoginApi`（统一身份认证 CAS），是登录页在做的第一步，
 *   这一步成功之后才轮到这里；
 * - **图书馆书目系统**：`LibCas.login(...)` —— 与教务**同一套统一身份认证**，
 *   所以刚在教务那边验过的学号 + 密码可以直接拿来再走一遍 CAS；
 * - **智慧空间**：它的 `/stage-api/login` 要 `{username, password, code, uuid}`。
 *   `code` 是验证码，**实测这台服务器不校验**（2026-10-15 拿 `999` 也回「成功」），
 *   所以这里先取一张验证码拿 `uuid`、再随便填一个数提交。**万一哪天开始校验**，
 *   这条路会失败，界面会照实说「验证码错误」并让人去图书馆那一页手填 —— 不装作登上了。
 *
 * ## 为什么不让它挡住教务登录
 * 调用方（`RootViewModel.login`）是**不等**这两个平台的：教务会话已经拿到了，
 * 图书馆那两个慢一点、失败一两个，都不该让用户卡在登录页上。所以：
 * 这里的失败只体现在「主页那三行状态」与图书馆页自己的登录入口上，不抛给用户。
 *
 * ## 密码只活在这一次调用里
 * 传进来的明文密码**不落盘**、不缓存、不打印；这条链要用的那份密文一直归
 * `CredentialVault`（`LibClients` 的 KDoc 也写着这条规矩）。
 */
object LibAutoLogin {

    /**
     * 智慧空间验证码那一栏填的值。
     *
     * 实测（2026-10-15）服务器不校验它，`999` 照样登录成功；**这不是「我们猜对了答案」**，
     * 是这台服务器压根没验。真开始校验时这条路会回「验证码错误」，我们照实转述。
     */
    const val CAPTCHA_PLACEHOLDER = "999"

    /** 一次「两个平台一起登」的结果：两个平台各自的回话都在，认不出一律照实说 */
    data class Outcome(val opac: LibCas.Outcome?, val wslib: NetResult<String>?) {
        val opacOk: Boolean get() = opac is LibCas.Outcome.Ok
        val wslibOk: Boolean get() = wslib is NetResult.Ok

        /**
         * 补登之后给用户看的那一句话。
         *
         * ## 「登录流程走完了」不等于「接口能用」（用户 2026-10-16 截出来的矛盾）
         * 用户那张截图上，上面那一行写着「图书馆 ？」（探针说这次没问到），下面却有一句
         * 「书目系统 · 登上了；智慧空间 · 登上了」—— 两句并排就是自相矛盾。根因是这两件事
         * 在**网络被挡**的时候会分叉：那台手机上 CAS 登成功了（登录流程真走完了），
         * 可接口回的仍是前端的网页外壳（`OpacJson.looksLikeHtmlShell`），
         * 所以「能不能用」只能由上面那一行（[probe] 现场问服务器的结果）说了算。
         * 两个平台都走完时这一句**只陈述「登录流程走完了」**，结论交给那一行（[BOTH_DONE_TEXT]）。
         *
         * 有失败的就**照实说失败原话**（[opacText] / [wslibText] 一个字不编）：
         * 那种时候用户要知道具体卡在哪一步，不能拿一句笼统的「走完了」盖过去。
         */
        fun line(): String = if (opacOk && wslibOk) {
            BOTH_DONE_TEXT
        } else {
            opacText(opac) + "；" + wslibText(wslib)
        }
    }

    /**
     * 两个平台都走完时那一句（[Outcome.line]）。
     *
     * **只说流程走完了，不说能用**：用户 2026-10-16 那台手机上「CAS 登上」与「接口能用」
     * 分叉了（接口回的是网页外壳），这句话把结论让给主页那一行现场探针的状态。
     * 末尾那个句号与用户看到的那句一致（那句话是一整句给用户看的提示，不是分号串里的一段）。
     */
    const val BOTH_DONE_TEXT = "图书馆这两个平台的登录流程都走完了，能不能用看上头那一行。"

    /**
     * 真去把图书馆那两个平台登一遍。**在 IO 上跑，调用方负责别在帧上等它。**
     *
     * 每成功一个就 `persist` 一次：图书馆的登录态是 token 与 Cookie，落盘之后
     * 冷启动不用再登（`LibClients.persist` 的 KDoc）。
     */
    suspend fun run(
        lib: LibClients,
        accountId: Long,
        studentNo: String,
        password: String,
        wslibPassword: String = password
    ): Outcome {
        val no = studentNo.trim()
        if (no.isBlank() || password.isEmpty()) {
            return Outcome(null, NetResult.Rejected(0, "没有学号或密码，这次没登图书馆那两个平台"))
        }

        val opac = withContext(Dispatchers.IO) {
            runCatching { LibCas.login(lib.opac.http, lib.opac.casLoginUrl(), no, password) }
                .getOrElse { LibCas.Outcome.Error(it.message ?: it.javaClass.simpleName) }
        }
        if (opac is LibCas.Outcome.Ok) withContext(Dispatchers.IO) { lib.persist(accountId) }

        // 智慧空间允许使用它自己那一份密码；留空时沿用旧行为，回退到图书馆密码。
        val wsPass = wslibPassword.ifBlank { password }
        val wslib = withContext(Dispatchers.IO) { loginWslib(lib, no, wsPass) }
        if (wslib is NetResult.Ok) withContext(Dispatchers.IO) { lib.persist(accountId) }

        return Outcome(opac, wslib)
    }

    /**
     * 智慧空间登录：先取验证码（只要它的 `uuid`），再用占位值提交。
     *
     * 取验证码失败就**直接回那个失败**（不拿空 uuid 去撞，那只会得到一句更难懂的话）。
     */
    private fun loginWslib(lib: LibClients, studentNo: String, password: String): NetResult<String> =
        when (val cap = lib.wslib.captcha()) {
            is NetResult.Ok -> lib.wslib.login(studentNo, password, CAPTCHA_PLACEHOLDER, cap.data.uuid)
            is NetResult.NeedLogin -> cap
            is NetResult.Rejected -> cap
            is NetResult.Failed -> cap
        }

    // ---------------------------------------------------------------- 探针（问服务器，不看本机罐）

    /** 两个平台各探一次的结果（[PlatformLoginText.Level] 就是「能用 / 没登录 / 登录过期 / 这次没问到」那四档） */
    data class Status(val opac: PlatformLoginText.Level, val wslib: PlatformLoginText.Level)

    /** 探针用的检索词：只要一条结果，**内容不重要，重要的是服务器认不认这次请求** */
    const val PROBE_KEYWORD = "zzz"

    /**
     * 现场问服务器「这两处现在认不认我们」。**在 IO 上跑，调用方负责别在帧上等它。**
     *
     * ## 为什么要有这个探针
     * 2026-10-16 用户手机上的实况：「一键搜索」说图书馆登录过期，个人主页那张「登录状态」卡
     * 却说三个平台都好着。根因是那张卡看的是 `OpacApi.hasSession()` / `WslibApi.isLoggedIn()` ——
     * **本机罐里有没有 Cookie / token**，而服务器认不认是另一回事。那是谎话，所以改成现场问。
     *
     * ## 两个平台的判据（严格照工程口径）
     * - **书目系统**：`opac.search("zzz", pageSize = 1)`。这是只读、最便宜的检索，
     *   而且 [OpacApi.read] 里那条「第一次带 Cookie 回的不是 JSON 就匿名再来一次」的重试
     *   仍然在 —— 服务端只是把我们带去登录页时，匿名那一次也可能成功，那就该算「能用」。
     * - **智慧空间**：`mySeatBookings(status = 0, page = 1, limit = 1)`。挑它是因为它
     *   **只读且便宜**（一条我的预约），而且**必须带 token**（`Authorization`）——
     *   拿它当探针才问得出「token 服务器认不认」。签到、取消、预约这些**写接口一律不用**：
     *   探一次就会改用户的东西，那不是「看一眼状态」。
     *
     * 三档的判据两边一致（[levelOf]）：请求被接受 = 能用；`NeedLogin` = 登录过期；
     * **其它失败（网络不通、服务器报错、回包认不出）一律是「这次没问到」** ——
     * 不许说成没登录，也不许说成过期。
     *
     * ## 一个炸了不许影响另一个
     * 两个探针各自 `runCatching`，各自回落到「这次没问到」；哪一个抛异常都不会带崩另一个，
     * 更不会带崩个人主页。
     */
    suspend fun probe(lib: LibClients): Status = withContext(Dispatchers.IO) {
        val opac = runCatching { levelOf(lib.opac.search(PROBE_KEYWORD, pageSize = 1)) }
            .getOrElse { PlatformLoginText.Level.UNKNOWN }
        val wslib = runCatching { levelOf(lib.wslib.mySeatBookings(status = 0, page = 1, limit = 1)) }
            .getOrElse { PlatformLoginText.Level.UNKNOWN }
        Status(opac, wslib)
    }

    /**
     * 一次只读请求的成败 → 四档里的三档。
     *
     * 探针**给不出** [PlatformLoginText.Level.OUT]：它只知道「服务器这次认了 / 说过期了 /
     * 没问到」，说不出「这台手机上压根没登过」这件本机的事实 —— 那一档留给教务与本机记录。
     *
     * **[NetResult.Rejected] 一律是「这次没问到」**（用户 2026-10-16 明确的口径）：
     * 服务器回了不认识的东西（网页外壳、错误码、改版后的回包）时，我们**不知道**它认不认这次请求，
     * 那就只能说不知道。这一支里最要紧的是**网页外壳**：图书馆那条线路回前端 index.html 时，
     * `OpacApi.parsed` 给的是 `Rejected`（不是 `NeedLogin`，见那一支的 KDoc），
     * 于是主页那一行显示的是「？」而不是「登录过期」—— 用户上一张截图里
     * 「图书馆 × 登录过期」就是错的，它会把用户骗去登录，而登录一百次也救不回那条线路。
     *
     * 参数写成 `NetResult<Any?>`（不是星号投影）：`NetResult` 是协变的，任何回包都能传进来，
     * 而 `is NetResult.Ok` 这一支不用再跟编译器解释类型参数是什么。
     */
    fun levelOf(r: NetResult<Any?>): PlatformLoginText.Level = when (r) {
        is NetResult.Ok -> PlatformLoginText.Level.IN
        is NetResult.NeedLogin -> PlatformLoginText.Level.EXPIRED
        is NetResult.Rejected -> PlatformLoginText.Level.UNKNOWN
        is NetResult.Failed -> PlatformLoginText.Level.UNKNOWN
    }

    /**
     * 书目系统那一登的人话（原文照抄 `LibCas` 给的原因，一个字不编）。
     *
     * 成功了说**「登录流程走完了」**而不是「登上了」：这两件事在网络被挡时会分叉
     * （用户 2026-10-16 截到的矛盾，见 [Outcome.line] 的 KDoc）——
     * 「能不能用」以主页那一行现场探针为准。
     */
    fun opacText(o: LibCas.Outcome?): String = when (o) {
        null -> "书目系统 · 这次没试"
        is LibCas.Outcome.Ok -> "书目系统 · 登录流程走完了"
        is LibCas.Outcome.NeedCaptcha -> "书目系统 · 统一认证这次要验证码（多次输错密码后会开），要去图书馆那一页手动登一次"
        is LibCas.Outcome.BadCredential -> "书目系统 · " + o.message
        is LibCas.Outcome.Error -> "书目系统 · " + o.message
    }

    /** 智慧空间那一登的人话（`message(...)` 给的是服务器/网络的原文）；成功口径同 [opacText] */
    fun wslibText(r: NetResult<String>?): String = when (r) {
        null -> "智慧空间 · 这次没试"
        is NetResult.Ok -> "智慧空间 · 登录流程走完了"
        is NetResult.NeedLogin -> "智慧空间 · " + r.message("需要重新登录智慧空间")
        is NetResult.Rejected -> "智慧空间 · " + r.message("智慧空间没接受这次登录")
        is NetResult.Failed -> "智慧空间 · " + r.message("连不上智慧空间")
    }
}
