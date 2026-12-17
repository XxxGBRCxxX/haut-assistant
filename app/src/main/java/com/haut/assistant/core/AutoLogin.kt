package com.haut.assistant.core

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.net.api.XxtSession
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore
import com.haut.assistant.run.SdApi
import com.haut.assistant.run.SdSlider
import com.haut.assistant.xxt.XxtAccount
import com.haut.assistant.xxt.XxtAccountStore

/**
 * 进入软件后自动登录一次（2026-12-08 用户要求）。
 *
 * ## 只做「本机已经存过凭据」的那几项
 * - 学习通：`SecureStore` 里按学号存的密码（登录页勾了「记住密码」才有）；
 * - 闪动校园：偏好里的手机号 + 密码（`Prefs.shandongMobile` / `loginSdPassword`）。
 *
 * 没存过密码的账号**不猜、不弹窗要密码**，只在结果里写「没存密码，跳过」——
 * 启动时突然弹一个登录框是打扰，不是帮忙。
 *
 * ## 为什么每个进程只跑一次
 * `ranThisProcess` 是进程内闸门：转屏、返回桌面再进来都不重跑；
 * 真的想再登一次，去设置里把开关关一下再开（或重启应用）。
 *
 * ## 失败也不会挡路
 * 每个账号、每个平台各自 `runCatching`，一个失败不影响下一个；
 * 全都不成时也只发一条消息中心记录，绝不弹阻塞对话框。
 */
object AutoLogin {

    @Volatile
    private var ranThisProcess = false

    /** 记录上一次跑完的时刻（毫秒），排查「到底跑没跑」用。 */
    @Volatile
    var lastRunAt: Long = 0L
        private set

    /** 这一进程里还该不该跑。 */
    fun shouldRun(ctx: Context): Boolean =
        Prefs.autoLoginOnce(ctx) && !ranThisProcess

    /**
     * 跑一轮。**是阻塞调用**，必须在 IO 线程上调（MainActivity 用 lifecycleScope + Dispatchers.IO）。
     *
     * @return 给消息中心/调试看的人话摘要，一行一件事
     */
    fun run(ctx: Context): List<String> {
        if (!Prefs.autoLoginOnce(ctx)) return listOf("自动登录是关着的")
        if (ranThisProcess) return listOf("这次启动已经登录过了")
        ranThisProcess = true
        lastRunAt = System.currentTimeMillis()

        val notes = ArrayList<String>()

        // ① 学习通：只补「会话已经不可用」的账号
        val accounts = runCatching { XxtAccountStore.list(ctx) }.getOrDefault(emptyList())
        for (a in accounts) {
            val uname = a.uname.trim()
            if (uname.isEmpty()) continue
            val alive = runCatching { XxtAccountStore.session(ctx, uname) != null }.getOrDefault(false)
            if (alive) {
                notes.add("学习通 " + XxtAccount.maskPhone(uname) + "：会话还有效，没重复登")
                continue
            }
            val pwd = runCatching { SecureStore.passwordOf(ctx, uname) }.getOrDefault("")
            if (pwd.isBlank()) {
                notes.add("学习通 " + XxtAccount.maskPhone(uname) + "：本机没存密码，跳过")
                continue
            }
            val r = runCatching { loginXxt(ctx, uname, pwd) }.getOrElse { "出错了：" + it.message }
            notes.add("学习通 " + XxtAccount.maskPhone(uname) + "：" + r)
        }
        if (accounts.isEmpty()) notes.add("学习通：本机还没有账号")

        // ② 闪动校园：有手机号 + 密码才试（要过滑块，慢一点）
        val mobile = runCatching { Prefs.shandongMobile(ctx) }.getOrDefault("")
        val sdPwd = runCatching { Prefs.loginSdPassword(ctx) }.getOrDefault("")
        if (mobile.isNotBlank() && sdPwd.isNotBlank()) {
            val r = runCatching { loginShandong(ctx, mobile, sdPwd) }.getOrElse { "出错了：" + it.message }
            notes.add("闪动校园 " + mask(mobile) + "：" + r)
        } else {
            notes.add("闪动校园：没存手机号或密码，跳过")
        }

        // ②b 图书馆 / 智慧空间：账号仍是教务学号，密码分别存在 .lib / .ws
        runCatching { loginLibraries(ctx, notes) }.onFailure { notes.add("图书馆/智慧空间：自动登录出错 —— " + it.message) }

        // ②c ITEST：用统一登录里保存的手机号和密码；会话仍在就不重复登录
        runCatching { loginItest(ctx, notes) }.onFailure { notes.add("ITEST：自动登录出错 —— " + it.message) }

        // ②d 工大 AI：只在本机存过 AI 专用密码时尝试；失败不影响其他平台
        runCatching { loginAi(ctx, notes) }.onFailure { notes.add("工大 AI：自动登录出错 —— " + it.message) }

        // ③ 教务（多账号）：密码在保险柜里才登，没存就跳过
        runCatching { loginJw(ctx, notes) }.onFailure { notes.add("教务：自动登录出错 —— " + it.message) }

        // ③ 落一条消息中心记录：成功也记，用户才知道「它替我登过了」
        runCatching {
            val okCount = notes.count { it.contains("成功") }
            MessageStore.post(
                ctx,
                MessageFeed.Kind.SYSTEM,
                "自动登录已执行（成功 " + okCount + " 项）",
                notes.joinToString("；"),
                target = "settings",
                push = false
            )
        }
        return notes
    }



    /**
     * 图书馆（OPAC）与智慧空间共用教务学号，密码在统一登录里分别记在
     * `<学号>.lib` / `<学号>.ws`。两项都尝试一次，结果按平台分别说清楚。
     */
    private fun loginLibraries(ctx: Context, notes: MutableList<String>) {
        val no = runCatching { Prefs.studentNo(ctx) }.getOrDefault("").trim()
        if (no.isBlank()) {
            notes.add("图书馆/智慧空间：还没有学号，跳过")
            return
        }
        val libPwd = runCatching { SecureStore.passwordOf(ctx, no + ".lib") }.getOrDefault("")
        val wsPwd = runCatching { SecureStore.passwordOf(ctx, no + ".ws") }.getOrDefault("")
        if (libPwd.isBlank() && wsPwd.isBlank()) {
            notes.add("图书馆/智慧空间：本机没存密码，跳过")
            return
        }
        val outcome = kotlinx.coroutines.runBlocking {
            com.haut.assistant.lib.LibAutoLogin.run(
                com.haut.assistant.lib.LibClients(ctx),
                0L,
                no,
                libPwd.ifBlank { wsPwd },
                wsPwd.ifBlank { libPwd }
            )
        }
        notes.add("图书馆/智慧空间：" + outcome.line())
    }

    /** ITEST 只读：已有会话就不重复登，登录只用于刷新考试提醒。 */
    private fun loginItest(ctx: Context, notes: MutableList<String>) {
        val ph = runCatching { Prefs.loginPhone(ctx) }.getOrDefault("").trim()
        if (ph.isBlank()) {
            notes.add("ITEST：没存手机号，跳过")
            return
        }
        val api = com.haut.assistant.platform.ItestApi(ctx)
        if (runCatching { api.hasSession() }.getOrDefault(false)) {
            notes.add("ITEST：会话还在，没重复登")
            return
        }
        val pwd = runCatching { SecureStore.passwordOf(ctx, ph + ".itest") }.getOrDefault("")
        if (pwd.isBlank()) {
            notes.add("ITEST：本机没存密码，跳过")
            return
        }
        val call = runCatching { api.login(ph, pwd) }
        val r = call.getOrNull()
        when {
            r is NetResult.Ok -> notes.add("ITEST：登录成功，考试提醒已刷新")
            r is NetResult.NeedLogin -> notes.add("ITEST：没登上 —— " + r.hint)
            r != null -> notes.add("ITEST：这次没登上 —— " + r.message("未知原因"))
            else -> notes.add("ITEST：这次没登上 —— " + (call.exceptionOrNull()?.message ?: "未知原因"))
        }
    }

    /** 工大 AI 使用独立密码，不能拿教务密码去试。 */
    private fun loginAi(ctx: Context, notes: MutableList<String>) {
        val no = runCatching { Prefs.studentNo(ctx) }.getOrDefault("").trim()
        if (no.isBlank()) {
            notes.add("工大 AI：还没有学号，跳过")
            return
        }
        val pwd = runCatching { SecureStore.passwordOf(ctx, no + ".ai") }.getOrDefault("")
        if (pwd.isBlank()) {
            notes.add("工大 AI：本机没存专用密码，跳过")
            return
        }
        val r = runCatching { com.haut.assistant.ai.AiLogin.login(no, pwd) }
        val e = r.exceptionOrNull()
        notes.add(if (r.isSuccess) "工大 AI：登录成功" else "工大 AI：没登上 —— " + (e?.message ?: "未知原因"))
    }

    /**
     * ③ 教务（多账号）：盘上还有 Cookie 就算「会话还在」；没有才用保险柜里的密码重登。
     *
     * 与 `GrabEngine.sessionFor` 同一套顺序：内存 → 盘上 Cookie → 密码重登。
     * 密码错就如实说密码错 —— 不重试、不改写、不拿别的凭据顶。
     * 会话建在**本地一份新 SessionStore** 里，不碰当前界面那个 VM 的会话表。
     */
    private fun loginJw(ctx: Context, notes: MutableList<String>) {
        val db = com.haut.assistant.data.db.AppDb.get(ctx)
        val accounts = runCatching {
            kotlinx.coroutines.runBlocking { com.haut.assistant.data.repo.AccountRepo(db).all() }
        }.getOrDefault(emptyList())
        if (accounts.isEmpty()) {
            notes.add("教务：本机还没有账号")
            return
        }
        val store = com.haut.assistant.net.SessionStore()
        for (a in accounts) {
            val jar = runCatching { com.haut.assistant.net.AccountCookieJar() }.getOrNull() ?: continue
            val s = store.open(a.id, a.studentNo, a.host, jar)
            s.route = runCatching { com.haut.assistant.data.prefs.Prefs.route(ctx, a.id) }.getOrDefault("")
            val restored = runCatching {
                com.haut.assistant.data.prefs.SessionRepo.load(ctx, a.id, jar)
            }.getOrDefault(0)
            if (restored > 0) {
                s.loggedIn = true
                notes.add("教务 " + a.studentNo + "：本地会话还在，没重复登")
                continue
            }
            val key = a.credentialKey.ifBlank { "pwd_" + a.id }
            val pwd = runCatching { com.haut.assistant.data.crypto.CredentialVault.load(ctx, key) }
                .getOrNull().orEmpty()
            if (pwd.isBlank()) {
                notes.add("教务 " + a.studentNo + "：本机没存密码，跳过")
                continue
            }
            when (val r = runCatching {
                com.haut.assistant.net.LoginApi(s).login(
                    com.haut.assistant.net.LoginApi.Input(studentNo = a.studentNo, password = pwd)
                )
            }.getOrNull()) {
                is com.haut.assistant.net.LoginApi.Outcome.Ok -> {
                    s.loggedIn = true
                    s.loginAt = System.currentTimeMillis()
                    runCatching { com.haut.assistant.data.prefs.SessionRepo.save(ctx, a.id, jar) }
                    notes.add("教务 " + a.studentNo + "：登录成功")
                }
                is com.haut.assistant.net.LoginApi.Outcome.BadCredential ->
                    notes.add("教务 " + a.studentNo + "：学号或密码不对（" + r.message + "）")
                is com.haut.assistant.net.LoginApi.Outcome.Error ->
                    notes.add("教务 " + a.studentNo + "：没登上 —— " + r.message)
                else -> notes.add("教务 " + a.studentNo + "：没等到结果")
            }
        }
    }

    private fun loginXxt(ctx: Context, uname: String, pwd: String): String {
        val api = XxtApi()
        val r = api.login(uname, pwd)
        if (r !is NetResult.Ok) return "登录没成功：" + r.message("未知原因")
        val header = api.cookieHeader()
        if (header.isBlank()) return "登录接口通过了，但没拿到 cookie"
        val p = r.data
        val now = System.currentTimeMillis()
        XxtAccountStore.saveSession(ctx, uname, XxtSession.Saved(header, p.uid, p.fid, now))
        XxtAccountStore.upsert(
            ctx,
            XxtAccount.Entry(
                uname = uname,
                uid = p.uid,
                fid = p.fid.ifBlank { "0" },
                name = p.name,
                loginAt = now
            )
        )
        Prefs.setXxtUname(ctx, uname)
        return "登录成功（" + (p.name.ifBlank { p.uid }) + "）"
    }

    private fun loginShandong(ctx: Context, mobile: String, pwd: String): String {
        val deviceId = runCatching { com.haut.assistant.run.DeviceId.current(ctx) }.getOrDefault("")
        val api = SdApi(token = "", deviceId = deviceId)
        // 自动过滑块：两次机会，认不出就把原因说清楚（不瞎猜位置）
        var lastWhy = "滑块没认出来"
        for (attempt in 1..2) {
            val got = api.captchaGet()
            val view = got.valueOrNull() ?: return "拉的滑块图打不开：" + got.message("未知原因")
            val hit = with(view) {
                if (bgUrl.isNotBlank()) SdSlider.solveUrls(bgUrl, pieceUrl)
                else SdSlider.solveX(bgBase64, pieceBase64)
            }
            if (hit == null) return lastWhy + "（自动识别不确定位置，去「校园跑」页手动拖一次）"
            Thread.sleep(400)
            val point = api.captchaCheck(view.token, hit.x.toDouble()).valueOrNull()
            if (point == null) {
                lastWhy = "滑块位置对不上"
                continue
            }
            val r = api.loginPassword(mobile, pwd, point)
            if (r !is NetResult.Ok) return "登录没成功：" + r.message("未知原因")
            val d = r.data
            runCatching {
                Prefs.setShandongToken(ctx, d.token)
                Prefs.setShandongSatoken(ctx, d.satoken)
                Prefs.setShandongMobile(ctx, mobile)
                if (deviceId.isNotBlank()) Prefs.setShandongDeviceId(ctx, deviceId)
                if (d.schoolCode.isNotBlank()) Prefs.setShandongSchoolCode(ctx, d.schoolCode)
            }
            return "登录成功" + (if (d.userName.isBlank()) "" else "（" + d.userName + "）")
        }
        return lastWhy + "（已试两次）"
    }

    private fun mask(p: String): String =
        if (p.length < 7) p else p.substring(0, 3) + "****" + p.substring(p.length - 4)
}
