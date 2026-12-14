package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.xxt.XxtAccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **统一登录**（2026-12-01 用户要求）。
 *
 * ## 为什么要有这一页
 * 教务、学习通、闪动、胖乖、工大 AI 各用一份凭据，过去得一个页面一个页面去登。
 * 这一页把「学号 / 手机号 / 各平台密码 / 胖乖验证码」放在一张表单上，
 * 点一次「一键登录」就按平台逐个登，登完把结果按行写清楚。
 *
 * ## 只交用户填的那几样
 * 每个平台要的东西不同 —— 教务要学号 + 密码，学习通要手机号（或学号）+ 密码，
 * 闪动要手机号 + 密码，胖乖只认短信码。**哪一项没填就跳过那个平台**，并如实写「没填，跳过」，
 * 不去拿别的字段顶替。
 *
 * ## 凭据怎么存
 * 密码进 [SecureStore]（与教务页同一个保险柜），学号与手机号进偏好；
 * 「记住账号密码」勾着才写，取消勾选只影响**下次是否自动带出来**，不删已经存好的。
 */
/** 把一次网络结果翻译成一句人话（四种结局各说各的，不糊成「网络错误」）。 */
private fun whyOf(r: NetResult<*>): String = when (r) {
    is NetResult.Ok -> ""
    is NetResult.NeedLogin -> "要重新登录：" + r.hint
    is NetResult.Rejected -> "服务端拒绝了（" + r.code + "）：" + r.message
    is NetResult.Failed -> r.message
}

@Composable
fun UnifiedLoginScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var studentNo by remember { mutableStateOf(Prefs.studentNo(ctx)) }
    var phone by remember { mutableStateOf(Prefs.loginPhone(ctx)) }
    var jwPwd by remember { mutableStateOf(runCatching { SecureStore.passwordOf(ctx, Prefs.studentNo(ctx)) }.getOrDefault("")) }
    var xxtPwd by remember { mutableStateOf(Prefs.loginXxtPassword(ctx)) }
    var sdPwd by remember { mutableStateOf(Prefs.loginSdPassword(ctx)) }
    // 2026-12-01 用户要求：图书馆 / 智慧空间 / 工大 AI 各给一个密码框，各自单独登一遍。
    // 三个密码**要存**（用户原话「修复统一登录不会保存图书馆 / 智慧空间 / 工大 AI 的密码」）：
    // 存进 SecureStore 的加密偏好里，按学号分份（`<学号>.lib` / `.ws` / `.ai`），下次进来自动带出。
    fun saved(key: String): String =
        runCatching {
            val no = Prefs.studentNo(ctx)
            if (no.isBlank()) "" else SecureStore.passwordOf(ctx, no + "." + key)
        }.getOrDefault("")
    fun byPhone(key: String): String =
        runCatching {
            val ph = Prefs.loginPhone(ctx)
            if (ph.isBlank()) "" else SecureStore.passwordOf(ctx, ph + "." + key)
        }.getOrDefault("")
    var libPwd by remember { mutableStateOf(saved("lib")) }
    var wsPwd by remember { mutableStateOf(saved("ws")) }
    var aiPwd by remember { mutableStateOf(saved("ai")) }
    // 2026-12-14 用户要求：U校园 / ITEST / 学堂在线 账号都是手机号，各给一个密码框。
    // 这三个平台现在只存凭据（还没有公开协议可查进度），所以密码按手机号分份存。
    var uPwd by remember { mutableStateOf(byPhone("u")) }
    var itestPwd by remember { mutableStateOf(byPhone("itest")) }
    var xtPwd by remember { mutableStateOf(byPhone("xt")) }
    var pgCode by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(true) }

    // 胖乖验证码的 60 秒倒计时（与胖乖页同一套口径）
    var cd by remember { mutableStateOf(0) }
    var codeNote by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(cd) {
        if (cd > 0) { kotlinx.coroutines.delay(1000); cd -= 1 }
    }
    var busy by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(listOf<String>()) }
    fun say(s: String) { lines = lines + s }

    GdBackPage(nav = vm.nav, title = "统一登录") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                "每个平台要的东西不一样：教务要学号，学习通、闪动要手机号，胖乖只认短信码。" +
                    "没填的那一项就跳过，不会拿别的字段顶替。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = studentNo, onValueChange = { studentNo = it },
                label = { Text("学号") }, singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = phone, onValueChange = { phone = it },
                label = { Text("手机号") }, singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = jwPwd, onValueChange = { jwPwd = it },
                label = { Text("教务系统密码") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = xxtPwd, onValueChange = { xxtPwd = it },
                label = { Text("学习通密码（没填就跳过学习通）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = sdPwd, onValueChange = { sdPwd = it },
                label = { Text("闪动校园密码（没填就跳过闪动）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = libPwd, onValueChange = { libPwd = it },
                label = { Text("图书馆密码（书目检索 / 借阅，没填就跳过）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = wsPwd, onValueChange = { wsPwd = it },
                label = { Text("智慧空间密码（座位 / 研讨间，没填就跳过）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = aiPwd, onValueChange = { aiPwd = it },
                label = { Text("工大 AI 密码（单独登录，不用教务的票）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            // U校园 / ITEST / 学堂在线：账号都是手机号（2026-12-14 用户要求）。
            OutlinedTextField(
                value = uPwd, onValueChange = { uPwd = it },
                label = { Text("U校园密码（手机号登录，没填就跳过）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = itestPwd, onValueChange = { itestPwd = it },
                label = { Text("ITEST 密码（手机号登录，没填就跳过）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = xtPwd, onValueChange = { xtPwd = it },
                label = { Text("学堂在线密码（手机号登录，没填就跳过）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            LoginDots(
                jw = vm.ui.accountId > 0,
                xxt = XxtAccountStore.list(ctx).isNotEmpty(),
                sd = Prefs.shandongToken(ctx).isNotBlank(),
                lib = libPwd.isNotBlank(),
                ws = wsPwd.isNotBlank(),
                ai = aiPwd.isNotBlank(),
                u = uPwd.isNotBlank(),
                itest = itestPwd.isNotBlank(),
                xt = xtPwd.isNotBlank()
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = pgCode, onValueChange = { pgCode = it },
                    label = { Text("胖乖短信验证码") }, singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = {
                        if (cd > 0) return@OutlinedButton
                        if (phone.isBlank()) { codeNote = "先填手机号"; return@OutlinedButton }
                        codeNote = "正在发送…"
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                runCatching { com.haut.assistant.net.api.PangguaiApi().sendCode(phone) }
                                    .getOrElse { NetResult.Failed(it.message ?: "出错") }
                            }
                            if (r is NetResult.Ok) {
                                cd = 60
                                codeNote = "已发到 " + phone + "，60 秒后可再发"
                            } else {
                                codeNote = "没发出去：" + whyOf(r)
                            }
                        }
                    },
                    enabled = cd == 0
                ) { Text(if (cd > 0) cd.toString() + "s" else "发送验证码") }
            }
            if (codeNote.isNotBlank()) {
                Text(codeNote, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = remember, onCheckedChange = { remember = it })
                Text("保存账号密码", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    if (busy) return@Button
                    busy = true
                    lines = emptyList()
                    scope.launch {
                        // ① 先把填了的东西存起来（学习通/闪动/胖乖各自的页面会用到）
                        if (remember) {
                            if (studentNo.isNotBlank()) Prefs.setStudentNo(ctx, studentNo)
                            if (phone.isNotBlank()) Prefs.setLoginPhone(ctx, phone)
                            if (xxtPwd.isNotBlank()) Prefs.setLoginXxtPassword(ctx, xxtPwd)
                            if (sdPwd.isNotBlank()) Prefs.setLoginSdPassword(ctx, sdPwd)
                            // 图书馆 / 智慧空间 / 工大 AI 这三个密码以前**一个字都没存**
                            // （用户 2026-12-01 点名要修）：存进加密偏好，按学号分份。
                            val no = studentNo.trim()
                            if (no.isNotBlank()) {
                                runCatching {
                                    if (libPwd.isNotBlank()) SecureStore.putPassword(ctx, no + ".lib", libPwd)
                                    if (wsPwd.isNotBlank()) SecureStore.putPassword(ctx, no + ".ws", wsPwd)
                                    if (aiPwd.isNotBlank()) SecureStore.putPassword(ctx, no + ".ai", aiPwd)
                                    // U校园 / ITEST / 学堂在线 按手机号分份（账号就是手机号）
                                    val ph = phone.trim()
                                    if (ph.isNotBlank()) {
                                        if (uPwd.isNotBlank()) SecureStore.putPassword(ctx, ph + ".u", uPwd)
                                        if (itestPwd.isNotBlank()) SecureStore.putPassword(ctx, ph + ".itest", itestPwd)
                                        if (xtPwd.isNotBlank()) SecureStore.putPassword(ctx, ph + ".xt", xtPwd)
                                    }
                                    // 工大 AI 页「重登」读的是「无后缀学号」那一格，顺手也写一份
                                    if (aiPwd.isNotBlank()) SecureStore.putPassword(ctx, no, aiPwd)
                                }
                            }
                        }

                        // ② 教务（要学号 + 密码），走现成的那条登录
                        if (studentNo.isBlank() || jwPwd.isBlank()) {
                            say("教务：没填学号或密码，跳过。")
                        } else {
                            say("教务：正在登录…")
                            val (ok, why) = withContext(Dispatchers.Main) {
                                var res: Pair<Boolean, String> = false to "没等到结果"
                                vm.login(studentNo, jwPwd) { o, w -> res = o to w }
                                // 等它落地
                                var waited = 0
                                while (waited < 200 && res.second == "没等到结果") {
                                    kotlinx.coroutines.delay(100)
                                    waited++
                                }
                                res
                            }
                            say(if (ok) "教务：登录成功。" else "教务：没成功 —— " + why)
                        }

                        // ③ 学习通（要学号/手机号 + 密码）
                        val xxtUser = phone.ifBlank { studentNo }
                        if (xxtPwd.isBlank() || xxtUser.isBlank()) {
                            say("学习通：没填账号或密码，跳过。")
                        } else {
                            val r = withContext(Dispatchers.IO) {
                                runCatching {
                                    val api = XxtApi()
                                    val lr = api.login(xxtUser, xxtPwd)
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
                                        ""
                                    } else whyOf(lr)
                                }.getOrElse { it.message ?: "出错" }
                            }
                            say(if (r.isEmpty()) "学习通：登录成功。" else "学习通：没成功 —— " + r)
                        }

                        // ④ 闪动（要手机号 + 密码）
                        if (phone.isBlank() || sdPwd.isBlank()) {
                            say("闪动：没填手机号或密码，跳过。")
                        } else {
                            // 2026-12-02 修「1002 设备唯一标识不能为空」：
                            // SdApi 的公共参数里 deviceId 是必填，这里以前用了无参构造（空串）。
                            val r = withContext(Dispatchers.IO) {
                                runCatching {
                                    val dev = com.haut.assistant.run.DeviceId.current(ctx)
                                    val api = com.haut.assistant.run.SdApi(deviceId = dev)
                                    val res = api.loginAuto(phone, sdPwd)
                                    if (res is com.haut.assistant.net.NetResult.Ok) {
                                        Prefs.setShandongToken(ctx, res.data.token)
                                        Prefs.setShandongSatoken(ctx, res.data.satoken)
                                        Prefs.setShandongMobile(ctx, phone)
                                        Prefs.setShandongDeviceId(ctx, dev)
                                        Prefs.setShandongDeviceBook(
                                            ctx,
                                            com.haut.assistant.run.DeviceBook.put(
                                                Prefs.shandongDeviceBook(ctx), phone, dev
                                            )
                                        )
                                        ""
                                    } else whyOf(res)
                                }.getOrElse { it.message ?: "出错" }
                            }
                            say(if (r.isEmpty()) "闪动：登录成功。" else "闪动：没成功 —— " + r)
                        }

                        // ⑤ 胖乖（只认短信码）
                        if (phone.isBlank() || pgCode.isBlank()) {
                            say("胖乖：没填手机号或验证码，跳过。")
                        } else {
                            val r = withContext(Dispatchers.IO) {
                                runCatching {
                                    val api = com.haut.assistant.net.api.PangguaiApi()
                                    whyOf(api.loginByCode(phone, pgCode))
                                }.getOrElse { it.message ?: "出错" }
                            }
                            say(if (r.isEmpty()) "胖乖：登录成功。" else "胖乖：没成功 —— " + r)
                        }

            // 图书馆 + 智慧空间（各自独立登录；有密码才跑）
            if (libPwd.isNotBlank() || wsPwd.isNotBlank()) {
                say("图书馆 / 智慧空间：正在登录…")
                val out = withContext(Dispatchers.IO) {
                    runCatching {
                        com.haut.assistant.lib.LibAutoLogin.run(
                            vm.lib, vm.ui.accountId, studentNo,
                            libPwd.ifBlank { wsPwd }
                        )
                    }.getOrNull()
                }
                if (out == null) {
                    say("图书馆 / 智慧空间：调用出错")
                } else {
                    say("图书馆：" + out.line())
                }
            } else {
                say("图书馆 / 智慧空间：没填密码，跳过。")
            }

            // 工大 AI：单独用自己那份密码登（不再借用教务的票）
            if (aiPwd.isBlank()) {
                say("工大 AI：没填密码，跳过。")
            } else {
                say("工大 AI：正在单独登录…")
                val r = withContext(Dispatchers.IO) {
                    com.haut.assistant.ai.AiLogin.login(studentNo, aiPwd)
                }
                if (r.ok) {
                    Prefs.setAiConsoleToken(ctx, r.consoleToken)
                    Prefs.setAiWebToken(ctx, r.token)
                    if (r.appCode.isNotBlank()) Prefs.setAiAppCode(ctx, r.appCode)
                    // 顺手把这份密码记进 SecureStore（2026-12-01）：AI 页「重登」读的就是它，
                    // 不存下来的话下次点重登又会说「本机没存你的密码」。
                    if (remember && studentNo.isNotBlank()) {
                        runCatching {
                            com.haut.assistant.data.prefs.SecureStore.putPassword(ctx, studentNo, aiPwd)
                        }
                    }
                    say("工大 AI：登录成功（Web 票 " + r.token.length + " 字）")
                } else {
                    say("工大 AI：没成功 —— " + r.why)
                }
            }

            // 检测按钮：每一条都打一个真实接口，用状态码说话
            say("—— 检测登录状态 ——")
            val jwOk = vm.ui.loggedIn
            say("教务：" + (if (jwOk) "✅ 已登录" else "❌ 未登录（拉一次课表就会确认）"))
            val libOk = runCatching { vm.lib.hasWebVpnTicket() }.getOrDefault(false)
            say("图书馆：" + (if (libOk) "✅ 有票据" else "❌ 没有票据"))
            val aiWeb = Prefs.aiWebToken(ctx)
            val aiConsole = Prefs.aiConsoleToken(ctx)
            val code = withContext(Dispatchers.IO) { com.haut.assistant.ai.AiChat.ping(aiWeb, aiConsole) }
            say(
                "工大 AI：" + when (code) {
                    200 -> "✅ 票有效（profile 200）"
                    401 -> "❌ 票无效（profile 401）"
                    -1 -> "❌ 还没有票"
                    else -> "⚠️ 探针回 " + code
                }
            )

                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (busy) "正在一个个登…" else "登录")
            }

            if (lines.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                GdSection("结果")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (l in lines) {
                        Text(
                            l, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "工大 AI 不单独列在这里：它用的就是教务那套统一认证 —— 教务登上了，" +
                    "AI 页会自动拿这份会话去换票。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * 各平台登录状态的小圆点（2026-12-14 用户要求）。
 *
 * 绿 = 这一台手机上已经有能用的凭据或会话；红 = 还没有。
 * **「有密码」不等于「登录过」** —— U校园 / ITEST / 学堂在线 目前没有可调用的公开协议，
 * 所以它们的点只代表「凭据已保存」，文案里也这么写，不冒充在线。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoginDots(
    jw: Boolean, xxt: Boolean, sd: Boolean, lib: Boolean, ws: Boolean,
    ai: Boolean, u: Boolean, itest: Boolean, xt: Boolean
) {
    val items = listOf(
        "教务" to jw, "学习通" to xxt, "闪动" to sd,
        "图书馆" to lib, "智慧空间" to ws, "工大 AI" to ai,
        "U校园" to u, "ITEST" to itest, "学堂在线" to xt
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { (name, on) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(7.dp)
                        .background(
                            if (on) androidx.compose.ui.graphics.Color(0xFF2E7D32)
                            else androidx.compose.ui.graphics.Color(0xFFC62828),
                            CircleShape
                        )
                )
                Spacer(Modifier.width(4.dp))
                Text(name, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
