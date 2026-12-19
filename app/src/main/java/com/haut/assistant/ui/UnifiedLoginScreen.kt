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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.XxtApi
import com.haut.assistant.platform.ItestApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.xxt.XxtAccount
import com.haut.assistant.xxt.XxtAccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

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

/**
 * 等教务登录回调真正回来。
 *
 * 以前这里是「每 100ms 看一次 res.second 有没有变」，只要服务端或网络给的失败原因恰好也是
 * 「没等到结果」，就会白等到 20 秒。这里改用挂起回调：成功、密码错、网络错、超时各是一条
 * 明确的路径，而且不再占用主线程空转。
 */
internal suspend fun awaitJwLogin(vm: RootViewModel, studentNo: String, password: String): Pair<Boolean, String> =
    withTimeoutOrNull(60_000L) {
        suspendCancellableCoroutine { cont ->
            vm.login(studentNo.trim(), password) { ok, why ->
                if (cont.isActive) cont.resume(ok to why)
            }
        }
    } ?: (false to "等教务登录结果超时，请到教务页看当前状态")

private fun libOpacLine(o: com.haut.assistant.lib.LibCas.Outcome?): String = when (o) {
    null -> "没跑"
    is com.haut.assistant.lib.LibCas.Outcome.Ok -> "✅ 登录成功"
    is com.haut.assistant.lib.LibCas.Outcome.NeedCaptcha -> "⚠️ 平台要图形验证码，请去图书馆页手动处理"
    is com.haut.assistant.lib.LibCas.Outcome.BadCredential -> "❌ 账号或密码不对：" + o.message
    is com.haut.assistant.lib.LibCas.Outcome.Error -> "❌ 调用出错：" + o.message
}

private enum class DotState { ON, SAVED, OFF }

private data class LoginDot(val name: String, val state: DotState)

@Composable
fun UnifiedLoginScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var studentNo by remember { mutableStateOf(Prefs.studentNo(ctx)) }
    var phone by remember { mutableStateOf(Prefs.loginPhone(ctx)) }
    var jwPwd by remember { mutableStateOf(runCatching { SecureStore.passwordOf(ctx, Prefs.studentNo(ctx)) }.getOrDefault("")) }
    var xxtPwd by remember { mutableStateOf(Prefs.loginXxtPassword(ctx)) }
    var sdPwd by remember { mutableStateOf(Prefs.loginSdPassword(ctx)) }
    // 图书馆 / 智慧空间 / 工大 AI 各一份密码，按学号存在加密保险柜里。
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
    // ITEST 账号是手机号。
    var itestPwd by remember { mutableStateOf(byPhone("itest")) }
    // 完美校园单独一份密码，账号固定用手机号。
    var wanxiaoPwd by remember { mutableStateOf(byPhone("wanxiao")) }
    var unipusPwd by remember { mutableStateOf(byPhone("unipus").ifBlank { saved("unipus") }) }
    var wanxiaoCode by remember { mutableStateOf("") }
    var wanxiaoNote by remember { mutableStateOf("") }
    var wanxiaoSending by remember { mutableStateOf(false) }
    var pgCode by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(true) }
    val itestApi = remember(ctx) { ItestApi(ctx) }

    // 胖乖验证码的 60 秒倒计时（与胖乖页同一套口径）
    var cd by remember { mutableStateOf(0) }
    var codeNote by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(cd) {
        if (cd > 0) { kotlinx.coroutines.delay(1000); cd -= 1 }
    }
    var busy by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(listOf<String>()) }
    fun say(s: String) { lines = lines + s }

    val xxtUser = phone.trim().ifBlank { studentNo.trim() }
    val xxtSession = runCatching {
        xxtUser.isNotBlank() && XxtAccountStore.session(ctx, xxtUser) != null
    }.getOrDefault(false)
    val itestSession = runCatching { itestApi.hasSession() }.getOrDefault(false)
    val libSession = runCatching { vm.lib.hasWebVpnTicket() }.getOrDefault(false)
    val wsSession = runCatching { vm.lib.wslib.isLoggedIn() }.getOrDefault(false)
    val unipusSession = runCatching {
        com.haut.assistant.platform.UnipusApi(ctx).savedCookie().isNotBlank()
    }.getOrDefault(false)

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
            OutlinedTextField(
                value = itestPwd, onValueChange = { itestPwd = it },
                label = { Text("ITEST 密码（手机号登录，没填就跳过）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = wanxiaoPwd, onValueChange = { wanxiaoPwd = it },
                label = { Text("完美校园密码（账号用上面的手机号，单独密码框）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = unipusPwd, onValueChange = { unipusPwd = it },
                label = { Text("U校园密码（账号用上面的手机号/学号，原生登录）") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = wanxiaoCode, onValueChange = { wanxiaoCode = it.filter { c -> c.isDigit() }.take(8) },
                    label = { Text("完美校园新设备验证码（可选）") }, singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = {
                        if (wanxiaoSending) return@OutlinedButton
                        val ph = phone.trim()
                        if (ph.length != 11) { wanxiaoNote = "先填 11 位手机号"; return@OutlinedButton }
                        wanxiaoSending = true
                        wanxiaoNote = "正在发送验证码…"
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                runCatching { com.haut.assistant.utilities.WanxiaoLogin.sendCode(ph) }
                                    .getOrElse { NetResult.Failed(it.message ?: "出错") }
                            }
                            wanxiaoNote = if (r is NetResult.Ok) "已发送：" + r.data else "没发出去：" + whyOf(r)
                            wanxiaoSending = false
                        }
                    },
                    enabled = !wanxiaoSending
                ) { Text(if (wanxiaoSending) "发送中" else "发送验证码") }
            }
            if (wanxiaoNote.isNotBlank()) {
                Text(wanxiaoNote, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "登录新设备时完美校园会要求验证码：先点「发送验证码」，填好后点「一键登录」，会优先用验证码登录。密码登录也可能挤掉官方 App 的会话。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.nav.push(Route.WebEmbed("platform-unipus")) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (unipusSession) "U校园已登录（点此打开网页）" else "去 U校园网页登录（备用）") }
            Text(
                "U校园已接入原生 USSO 密码登录：填入上面的手机号/学号和 U校园密码，点「一键登录」会换票，课程页从「我的书架」读取课程和班级供你选择。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            LoginDots(
                listOf(
                    LoginDot("教务", if (vm.ui.accountId > 0) DotState.ON else DotState.OFF),
                    LoginDot("学习通", if (xxtSession) DotState.ON else DotState.OFF),
                    LoginDot("闪动", if (Prefs.shandongToken(ctx).isNotBlank()) DotState.ON else DotState.OFF),
                    LoginDot("图书馆", if (libSession) DotState.ON else DotState.OFF),
                    LoginDot("智慧空间", if (wsSession) DotState.ON else DotState.OFF),
                    LoginDot("工大 AI", if (Prefs.aiWebToken(ctx).isNotBlank()) DotState.ON else DotState.OFF),
                    LoginDot("ITEST", if (itestSession) DotState.ON else DotState.OFF),
                    LoginDot("完美校园", if (Prefs.wanxiaoToken(ctx).isNotBlank()) DotState.ON else DotState.OFF),
                    LoginDot("U校园", if (unipusSession) DotState.ON else DotState.OFF)
                )
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "绿点 = 本机已有会话或票据；黄点 = 只保存了凭据，还没接入登录协议；红点 = 还没有。会话是否真的有效，以点「一键登录」后的逐项检测为准。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        try {
                            val no = studentNo.trim()
                            val ph = phone.trim()
                            val xxtUser = ph.ifBlank { no }

                            // 先把填了的东西存起来（各平台自己的页面会用到）
                            if (remember) {
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        if (no.isNotBlank()) {
                                            Prefs.setStudentNo(ctx, no)
                                            if (jwPwd.isNotBlank()) SecureStore.putPassword(ctx, no, jwPwd)
                                            if (libPwd.isNotBlank()) SecureStore.putPassword(ctx, no + ".lib", libPwd)
                                            if (wsPwd.isNotBlank()) SecureStore.putPassword(ctx, no + ".ws", wsPwd)
                                            if (aiPwd.isNotBlank()) SecureStore.putPassword(ctx, no + ".ai", aiPwd)
                                        }
                                        if (ph.isNotBlank()) {
                                            Prefs.setLoginPhone(ctx, ph)
                                            if (itestPwd.isNotBlank()) SecureStore.putPassword(ctx, ph + ".itest", itestPwd)
                                            if (wanxiaoPwd.isNotBlank()) SecureStore.putPassword(ctx, ph + ".wanxiao", wanxiaoPwd)
                                        }
                                        if (xxtPwd.isNotBlank()) Prefs.setLoginXxtPassword(ctx, xxtPwd)
                                        if (sdPwd.isNotBlank()) Prefs.setLoginSdPassword(ctx, sdPwd)
                                    }
                                }
                            }

                            lines = listOf("正在并发登录各平台…")
                            val out = UnifiedLoginRunner.run(
                                ctx, vm,
                                UnifiedLoginRunner.Input(
                                    no = no, ph = ph, jwPwd = jwPwd, xxtPwd = xxtPwd,
                                    sdPwd = sdPwd, pgCode = pgCode, libPwd = libPwd,
                                    wsPwd = wsPwd, itestPwd = itestPwd,
                                    wanxiaoPwd = wanxiaoPwd, wanxiaoCode = wanxiaoCode,
                                    unipusPwd = unipusPwd, aiPwd = aiPwd,
                                    remember = remember, xxtUser = xxtUser
                                ),
                                itestApi
                            )
                            lines = out
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (busy) "正在并发登录…" else "一键登录")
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
                "工大 AI 与完美校园各自用自己的密码登录；其他平台页面只读取这一页留下的会话与结果。iTEST 只做只读考试提醒。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * 各平台状态小圆点。
 *
 * 绿 = 本机已有会话或票据；黄 = 只保存了凭据（尚未接入登录协议）；红 = 还没有。
 * 圆点只是本机状态提示，真实有效性由「一键登录」末尾的逐项检测来说明。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoginDots(items: List<LoginDot>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { item ->
            val color = when (item.state) {
                DotState.ON -> Color(0xFF2E7D32)
                DotState.SAVED -> Color(0xFFF9A825)
                DotState.OFF -> Color(0xFFC62828)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(color, CircleShape))
                Spacer(Modifier.width(4.dp))
                Text(item.name, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
