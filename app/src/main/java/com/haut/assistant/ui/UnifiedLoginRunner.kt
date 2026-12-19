package com.haut.assistant.ui

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.platform.ItestApi
import com.haut.assistant.xxt.XxtAccount
import com.haut.assistant.xxt.XxtAccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * 统一登录的并发执行器。
 *
 * 各平台互不依赖，原来的「一个接一个」只会让等待时间累加。这里把每个平台
 * 拆成独立的 async，在同一协程作用域内同时发起，全部结束以后按固定平台顺序
 * 汇总结果，既并发又不会把输出顺序打乱。
 */
internal object UnifiedLoginRunner {

    data class Input(
        val no: String,
        val ph: String,
        val jwPwd: String,
        val xxtPwd: String,
        val sdPwd: String,
        val pgCode: String,
        val libPwd: String,
        val wsPwd: String,
        val itestPwd: String,
        val wanxiaoPwd: String,
        val wanxiaoCode: String,
        val unipusPwd: String,
        val aiPwd: String,
        val remember: Boolean,
        val xxtUser: String
    )

    private fun whyOf(r: NetResult<*>): String = when (r) {
        is NetResult.Ok -> ""
        is NetResult.NeedLogin -> "要重新登录：" + r.hint
        is NetResult.Rejected -> "服务端拒绝了（" + r.code + "）：" + r.message
        is NetResult.Failed -> r.message
    }

    private fun libOpacLine(o: com.haut.assistant.lib.LibCas.Outcome?): String = when (o) {
        null -> "没跑"
        is com.haut.assistant.lib.LibCas.Outcome.Ok -> "✅ 登录成功"
        is com.haut.assistant.lib.LibCas.Outcome.NeedCaptcha -> "⚠️ 平台要图形验证码，请去图书馆页手动处理"
        is com.haut.assistant.lib.LibCas.Outcome.BadCredential -> "❌ 账号或密码不对：" + o.message
        is com.haut.assistant.lib.LibCas.Outcome.Error -> "❌ 调用出错：" + o.message
    }

    suspend fun run(
        ctx: Context,
        vm: RootViewModel,
        input: Input,
        itestApi: ItestApi
    ): List<String> = coroutineScope {
        val no = input.no
        val ph = input.ph
        val xxtUser = input.xxtUser

        val jw = async {
            if (no.isBlank() || input.jwPwd.isBlank()) {
                listOf("教务：没填学号或密码，跳过。")
            } else {
                val (ok, why) = awaitJwLogin(vm, no, input.jwPwd)
                listOf(if (ok) "教务：✅ 登录成功。" else "教务：❌ 没成功 —— " + why)
            }
        }

        val xxt = async(Dispatchers.IO) {
            if (input.xxtPwd.isBlank() || xxtUser.isBlank()) {
                listOf("学习通：没填账号或密码，跳过。")
            } else {
                val r = runCatching {
                    val api = XxtApi()
                    val lr = api.login(xxtUser, input.xxtPwd)
                    if (lr is NetResult.Ok) {
                        val now = System.currentTimeMillis()
                        XxtAccountStore.saveSession(
                            ctx, xxtUser,
                            com.haut.assistant.net.api.XxtSession.Saved(
                                header = api.cookieHeader(),
                                uid = lr.data.uid,
                                fid = lr.data.fid,
                                savedAt = now
                            )
                        )
                        XxtAccountStore.upsert(
                            ctx,
                            XxtAccount.Entry(
                                uname = xxtUser,
                                uid = lr.data.uid,
                                fid = lr.data.fid,
                                loginAt = now
                            )
                        )
                        ""
                    } else whyOf(lr)
                }.getOrElse { it.message ?: "出错" }
                listOf(if (r.isEmpty()) "学习通：✅ 登录成功。" else "学习通：❌ 没成功 —— " + r)
            }
        }

        val sd = async(Dispatchers.IO) {
            if (ph.isBlank() || input.sdPwd.isBlank()) {
                listOf("闪动：没填手机号或密码，跳过。")
            } else {
                val r = runCatching {
                    val dev = com.haut.assistant.run.DeviceId.current(ctx)
                    val api = com.haut.assistant.run.SdApi(deviceId = dev)
                    val res = com.haut.assistant.run.SdAutoLogin.run(api, ph, input.sdPwd)
                    if (res is NetResult.Ok) {
                        Prefs.setShandongToken(ctx, res.data.token)
                        Prefs.setShandongSatoken(ctx, res.data.satoken)
                        Prefs.setShandongMobile(ctx, ph)
                        Prefs.setShandongDeviceId(ctx, dev)
                        Prefs.setShandongDeviceBook(
                            ctx,
                            com.haut.assistant.run.DeviceBook.put(
                                Prefs.shandongDeviceBook(ctx), ph, dev
                            )
                        )
                        ""
                    } else whyOf(res)
                }.getOrElse { it.message ?: "出错" }
                listOf(if (r.isEmpty()) "闪动：✅ 登录成功。" else "闪动：❌ 没成功 —— " + r)
            }
        }

        val pg = async(Dispatchers.IO) {
            if (ph.isBlank() || input.pgCode.isBlank()) {
                listOf("胖乖：没填手机号或验证码，跳过。")
            } else {
                val r = runCatching {
                    val api = com.haut.assistant.net.api.PangguaiApi()
                    val lr = api.loginByCode(ph, input.pgCode)
                    if (lr is NetResult.Ok) {
                        com.haut.assistant.data.crypto.CredentialVault.save(
                            ctx, "pangguai_token", lr.data.token
                        )
                        ""
                    } else whyOf(lr)
                }.getOrElse { it.message ?: "出错" }
                listOf(if (r.isEmpty()) "胖乖：✅ 登录成功（已保存设备预约登录态）" else "胖乖：❌ 没成功 —— " + r)
            }
        }

        val lib = async(Dispatchers.IO) {
            if (no.isBlank() || (input.libPwd.isBlank() && input.wsPwd.isBlank())) {
                listOf("图书馆 / 智慧空间：没填学号或密码，跳过。")
            } else {
                val out = runCatching {
                    com.haut.assistant.lib.LibAutoLogin.run(
                        vm.lib, vm.ui.accountId, no,
                        input.libPwd.ifBlank { input.wsPwd },
                        input.wsPwd.ifBlank { input.libPwd }
                    )
                }.getOrNull()
                if (out == null) {
                    listOf("图书馆 / 智慧空间：调用出错")
                } else {
                    val ws = out.wslib
                    listOf(
                        "图书馆：" + libOpacLine(out.opac),
                        "智慧空间：" + when (ws) {
                            null -> "没跑"
                            is NetResult.Ok -> "✅ 登录成功"
                            is NetResult.NeedLogin -> "❌ 没登上 —— " + ws.hint
                            else -> "❌ 没登上 —— " + whyOf(ws)
                        }
                    )
                }
            }
        }

        val itest = async(Dispatchers.IO) {
            if (ph.isBlank() || input.itestPwd.isBlank()) {
                listOf("ITEST：没填手机号或密码，跳过。")
            } else {
                val r = runCatching { itestApi.login(ph, input.itestPwd) }
                    .getOrElse { NetResult.Failed(it.message ?: "出错") }
                if (r is NetResult.Ok) {
                    val todo = r.data.examTodo
                    listOf("ITEST：✅ 登录成功" + (if (todo != null) "（待考 " + todo + " 场）" else "（已读到概览）"))
                } else {
                    listOf("ITEST：❌ 没成功 —— " + whyOf(r))
                }
            }
        }

        val wanxiao = async(Dispatchers.IO) {
            if (ph.isBlank() || (input.wanxiaoPwd.isBlank() && input.wanxiaoCode.isBlank())) {
                listOf("完美校园：没填手机号，或没填密码/验证码，跳过。")
            } else {
                val bySms = input.wanxiaoCode.isNotBlank()
                val r = runCatching {
                    if (bySms) {
                        val sms = com.haut.assistant.utilities.WanxiaoLogin.loginBySms(ph, input.wanxiaoCode)
                        when (sms) {
                            is NetResult.Ok -> NetResult.ok(com.haut.assistant.utilities.WanxiaoLogin.Session(sms.data))
                            else -> sms.castFailure()
                        }
                    } else {
                        com.haut.assistant.utilities.WanxiaoLogin.loginSession(ph, input.wanxiaoPwd)
                    }
                }.getOrElse { NetResult.Failed(it.message ?: "出错") }
                if (r is NetResult.Ok) {
                    Prefs.setWanxiaoToken(ctx, r.data.token)
                    Prefs.setWanxiaoPhone(ctx, ph)
                    Prefs.setWanxiaoIdentity(ctx, r.data.outid, r.data.openid)
                    listOf("完美校园：✅ 登录成功")
                } else {
                    val why = whyOf(r)
                    val hint = if (!bySms && why.contains("验证码")) " —— 这是新设备验证，请点上方「发送验证码」后填验证码再来。" else ""
                    listOf("完美校园：❌ 没成功 —— " + why + hint)
                }
            }
        }

        val unipus = async(Dispatchers.IO) {
            val upUser = ph.ifBlank { no }
            if (upUser.isBlank() || input.unipusPwd.isBlank()) {
                listOf("U校园：没填手机号/学号或密码，跳过。")
            } else {
                val r = runCatching {
                    com.haut.assistant.platform.UnipusAuth.login(ctx, upUser, input.unipusPwd)
                }.getOrElse { NetResult.Failed(it.message ?: "出错") }
                if (r is NetResult.Ok) {
                    if (input.remember) {
                        runCatching { SecureStore.putPassword(ctx, upUser + ".unipus", input.unipusPwd) }
                    }
                    listOf("U校园：✅ 登录成功（" + r.data.nickname + "），可在课程页选课")
                } else {
                    listOf("U校园：❌ 没成功 —— " + whyOf(r))
                }
            }
        }

        val ai = async(Dispatchers.IO) {
            if (input.aiPwd.isBlank()) {
                listOf("工大 AI：没填密码，跳过。")
            } else {
                val r = com.haut.assistant.ai.AiLogin.login(no, input.aiPwd)
                if (r.ok) {
                    Prefs.setAiConsoleToken(ctx, r.consoleToken)
                    Prefs.setAiWebToken(ctx, r.token)
                    if (r.appCode.isNotBlank()) Prefs.setAiAppCode(ctx, r.appCode)
                    if (input.remember && no.isNotBlank()) {
                        SecureStore.putPassword(ctx, no + ".ai", input.aiPwd)
                    }
                    listOf("工大 AI：✅ 登录成功（Web 票 " + r.token.length + " 字）")
                } else {
                    listOf("工大 AI：❌ 没成功 —— " + r.why)
                }
            }
        }

        val results = awaitAll(jw, xxt, sd, pg, lib, itest, wanxiao, unipus, ai).flatten().toMutableList()

        results += "—— 检测登录状态 ——"
        results += "教务：" + (if (vm.ui.loggedIn) "✅ 已登录" else "❌ 未登录（拉一次课表就会确认）")
        results += "学习通：" + (if (runCatching { xxtUser.isNotBlank() && XxtAccountStore.session(ctx, xxtUser) != null }.getOrDefault(false)) "✅ 会话还在" else "❌ 没有可用会话")
        results += "闪动：" + (if (Prefs.shandongToken(ctx).isNotBlank()) "✅ 已有令牌" else "❌ 没有令牌")
        results += "图书馆：" + (if (runCatching { vm.lib.hasWebVpnTicket() }.getOrDefault(false)) "✅ 有票据" else "❌ 没有票据")
        results += "智慧空间：" + (if (runCatching { vm.lib.wslib.isLoggedIn() }.getOrDefault(false)) "✅ 有令牌" else "❌ 没有令牌")
        val itestNow = withContext(Dispatchers.IO) {
            runCatching { itestApi.summary() }
                .getOrElse { NetResult.Failed(it.message ?: "出错") }
        }
        results += "ITEST：" + when (itestNow) {
            is NetResult.Ok -> "✅ 在线（" + (itestNow.data.examTodo?.let { "待考 " + it + " 场" } ?: "已读到概览") + "）"
            is NetResult.NeedLogin -> "❌ " + itestNow.hint
            else -> "⚠️ 这次没问到 —— " + whyOf(itestNow)
        }
        results += "胖乖：" + (if (runCatching { com.haut.assistant.data.crypto.CredentialVault.load(ctx, "pangguai_token") != null }.getOrDefault(false)) "✅ 有令牌" else "❌ 没有令牌")
        results += "完美校园：" + (if (Prefs.wanxiaoToken(ctx).isNotBlank()) "✅ 有令牌" else "❌ 没有令牌")
        val code = withContext(Dispatchers.IO) {
            com.haut.assistant.ai.AiChat.ping(Prefs.aiWebToken(ctx), Prefs.aiConsoleToken(ctx))
        }
        results += "工大 AI：" + when (code) {
            200 -> "✅ 票有效（profile 200）"
            401 -> "❌ 票无效（profile 401）"
            -1 -> "❌ 还没有票"
            else -> "⚠️ 探针回 " + code
        }
        results
    }
}
