package com.haut.assistant.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.AgentLoop
import com.haut.assistant.ai.AgentSpec
import com.haut.assistant.ai.AgentTools
import com.haut.assistant.ai.AiChat
import com.haut.assistant.ai.AiLogin
import com.haut.assistant.ai.AppCapabilities
import com.haut.assistant.ai.Skills
import com.haut.assistant.ai.Voice
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * **软件内悬浮球**（2026-11-30 用户要求改成「只显示在软件内」）。
 *
 * ## 三种输入（2026-11-30 第二批要求）
 * - **语音模式（默认）**：点一下球直接说话 —— 说完就办；
 * - **打字模式**：点一下球弹出一个**对话气泡式输入框**，打一句再发（安静场合用）；
 * - 两种模式在「工大 AI → 设置 → 悬浮球」里切，切完立刻生效（读的是同一份偏好）。
 *
 * ## 它现在能干什么
 * 1. 命中 [Skills] 的常见问题（成绩/课表/作业/空教室/电费/校园网/天气）→ 本地只读工具直接答，不绕大模型；
 * 2. 其它问题 → 走工大 AI，并且**能连续调工具**（最多 [AgentLoop.MAX_ROUNDS] 步）：
 *    开应用、点按钮、读屏幕、写文件……每做一步都在气泡里记一行（这就是「显示步骤」）；
 * 3. 遇到**会改动**的那一步（点屏幕、删文件、跑脚本），气泡里出「允许 / 拒绝」两颗按钮，
 *    点「允许」才做，做完继续下一步。**悬浮球不会跳过确认**。
 *
 * ## 一条底线
 * 悬浮球用的白名单与「工大 AI」页**同一套**（模式/档位/授权都读设置），
 * 唯一的额外限制是：气泡里只显示最近 6 步，免得把整个屏幕盖住。
 */
/** 球静止多久变半透明（毫秒）。 */
private const val BALL_IDLE_MS = 4000L

@Composable
fun AiBallOverlay(vm: RootViewModel) {
    if (!Prefs.floatingBallOn(LocalContext.current)) return
    // 全局模式下由 FloatingBallService 画系统覆盖层，这里不再画（2026-12-01）
    if (Prefs.ballScope(LocalContext.current) == Prefs.BALL_SCOPE_GLOBAL) return
    // 对话框打开时把球藏起来，免得被盖住（2026-11-30）
    if (vm.overlayBlocked.value) return
    // 在「工大 AI」页面上不画球（2026-12-01 用户要求）：那一页本身就有输入框，
    // 球挡在右上角只会误触；切到别的页面再自己回来。
    if (vm.nav.current == Route.AiChat) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg = LocalConfiguration.current
    val screenW = cfg.screenWidthDp.dp

    var offsetX by remember { mutableStateOf(Prefs.ballX(ctx).dp) }
    var offsetY by remember { mutableStateOf(Prefs.ballY(ctx).dp) }

    var bubble by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    /** 每一步做了什么（气泡里显示最近 6 条）。 */
    var steps by remember { mutableStateOf<List<String>>(emptyList()) }
    /** 等用户点「允许 / 拒绝」的那一步。 */
    var pending by remember { mutableStateOf<AgentSpec.Call?>(null) }
    /** 输入方式：voice / type。 */
    var mode by remember { mutableStateOf(Prefs.ballInputMode(ctx)) }
    var typing by remember { mutableStateOf(false) }

    // 球静止 4 秒变半透明（2026-12-10）：它钉在屏幕左中，压住「我的」「狐友」「抢场地」
    // 三页的表单标题。挪位置只会挡别处，所以改成「不碰它就淡下去，一碰立刻回来」。
    // touchTick 只是用来触发下面那个 effect，值本身没有意义。
    var touchTick by remember { mutableIntStateOf(0) }
    var ballIdle by remember { mutableStateOf(true) }
    val ballAlpha by animateFloatAsState(
        targetValue = if (ballIdle) 0.55f else 1f,
        animationSpec = tween(durationMillis = 220),
        label = "ballAlpha"
    )
    LaunchedEffect(touchTick, bubble, typing, pending) {
        ballIdle = false
        kotlinx.coroutines.delay(BALL_IDLE_MS)
        ballIdle = true
    }
    var draft by remember { mutableStateOf("") }
    /** 续跑需要的上下文。 */
    var carry by remember { mutableStateOf("") }
    /**
     * 本球这次用的会话 id。
     *
     * **与软件内 AI 对齐**（2026-12-01 用户要求「修复悬浮窗 AI 问题 对齐软件 AI」）：
     * - 默认沿用**软件里当前正在聊的那条会话**（`Prefs.aiCurrentConversation`），
     *   于是球里问的、和进软件看到的是同一段上下文；
     * - 只有当用户明确打开「每次新对话」时才开新会话；
     * - 登录态（web/console 票）、工具档位与授权也全部读同一份偏好，不再各用一套。
     */
    val ballCtx = ctx
    var ballConv by remember { mutableStateOf(Prefs.aiCurrentConversation(ballCtx)) }
    var question by remember { mutableStateOf("") }
    var roundNo by remember { mutableStateOf(0) }
    // 登录状态**从偏好起步**（2026-12-01 用户反馈：AI 页已经「登录成功 · 有票」，
    // 悬浮球还写着「未登录工大 AI」）。以前这里初值是空串，只有球自己登录过才会变。
    var token by remember { mutableStateOf(Prefs.aiWebToken(ctx)) }
    var consoleToken by remember { mutableStateOf(Prefs.aiConsoleToken(ctx)) }
    var cookie by remember { mutableStateOf("") }
    var allowTools by remember {
        mutableStateOf(Prefs.agentMode(ctx) != AgentSpec.Mode.NORMAL.key)
    }
    /** 指向下面的 ask()：语音监听器在它之前定义，用引用绕开"必须先声明"。 */
    var askRef by remember { mutableStateOf<((String) -> Unit)?>(null) }

    // 设置版本号：AI 页改了模式/档位/授权/域开关/单颗工具/通道之后，这颗球也要跟着变
    //（2026-12-03 用户要求「AI 设置同步到 AI 悬浮窗」）。
    var settingsRev by remember { mutableStateOf(0) }
    var lastSig by remember { mutableStateOf("") }

    fun aiMode(): AgentSpec.Mode =
        AgentSpec.Mode.entries.firstOrNull { it.key == Prefs.agentMode(ctx) } ?: AgentSpec.Mode.PRO

    fun aiTier(): AgentSpec.Tier =
        AgentSpec.Tier.entries.firstOrNull { it.key == Prefs.agentTier(ctx) } ?: AgentSpec.Tier.NO_ROOT

    fun aiPerm(): AgentSpec.Permission =
        AgentSpec.Permission.entries.firstOrNull { it.key == Prefs.agentPermission(ctx) }
            ?: AgentSpec.Permission.ASK

    /** 只读工具白名单：悬浮球**永远拿不到写能力**；模式/档位/授权全部跟设置走。 */
    val allowed = remember(settingsRev) {
        if (aiMode() == AgentSpec.Mode.NORMAL) emptyList()
        else AgentSpec.availableTools(
            aiMode(), aiTier(), aiPerm(), Prefs.agentShellOn(ctx),
            askOn = Prefs.agentAskUser(ctx),
            subAgentsOn = Prefs.agentSubAgentOn(ctx),
            disabledDomains = Prefs.disabledToolDomains(ctx),
            disabledTools = Prefs.disabledTools(ctx)
        ).filter { it.effect == AgentSpec.Effect.READ }
    }

    /**
     * 登录状态实时对齐（2026-12-01 用户要求）。
     *
     * 为什么用轮询而不是回调：token 的写入方有好几处（AI 页登录、统一登录、粘贴凭证、网页登录、
     * 自动重登），要挨个通知到这颗球就得改一圈；而 `Prefs` 背后是 SharedPreferences 的内存表，
     * 每 1.5 秒读两个键比维护一整套观察者便宜得多，也不会漏（页面被回收也照旧）。
     */
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            val t = Prefs.aiWebToken(ctx)
            val c = Prefs.aiConsoleToken(ctx)
            if (t != token) token = t
            if (c != consoleToken) consoleToken = c
            // 只在设置**真的变了**时才重算（档位 / 命令行 / 域开关），别每 1.5 秒重建一次工具表
            // 只要设置里任何一项变了就重算工具表（AI 设置 → 悬浮窗同步）
            val sig = Prefs.agentMode(ctx) + "|" + Prefs.agentTier(ctx) + "|" +
                Prefs.agentPermission(ctx) + "|" + Prefs.agentShellOn(ctx) + "|" +
                Prefs.agentAskUser(ctx) + "|" + Prefs.agentSubAgentOn(ctx) + "|" +
                Prefs.agentDeepThink(ctx) + "|" + Prefs.agentWebSearch(ctx) + "|" +
                Prefs.aiVpnMode(ctx) + "|" + Prefs.speakFloating(ctx) + "|" +
                Prefs.ballInputMode(ctx) + "|" + Prefs.ballNewConversation(ctx) + "|" +
                Prefs.disabledToolDomains(ctx).sorted().joinToString(",") + "|" +
                Prefs.disabledTools(ctx).sorted().joinToString(",")
            if (sig != lastSig) {
                lastSig = sig
                settingsRev++
                allowTools = Prefs.agentMode(ctx) != AgentSpec.Mode.NORMAL.key
            }
            kotlinx.coroutines.delay(1500)
        }
    }

    fun step(line: String) {
        steps = (steps + line).takeLast(6)
    }

    /** 当前能用的学号：优先跟软件内 AI 一样读界面状态，再退回本地保存。 */
    fun aiStudent(): String =
        runCatching { vm.ui.studentNo }.getOrDefault("").ifBlank { Prefs.studentNo(ctx) }

    /** 密码来源与软件内 AI 完全一致：SecureStore(.ai) → SecureStore(学号) → 教务凭据库。 */
    fun aiPwd(no: String): String {
        if (no.isBlank()) return ""
        return SecureStore.passwordOf(ctx, no + ".ai")
            .ifBlank { SecureStore.passwordOf(ctx, no) }
            .ifBlank {
                val id = runCatching { vm.ui.accountId }.getOrDefault(0L)
                if (id <= 0) "" else runCatching {
                    com.haut.assistant.data.crypto.CredentialVault.load(
                        ctx, RootViewModel.credentialKey(id)
                    ).orEmpty()
                }.getOrDefault("")
            }
    }

    /** 没票时用同一套凭据换票；失败原因写进气泡，绝不让调用方卡在 busy。 */
    suspend fun ensureAiTicket(force: Boolean = false): Boolean {
        if (!force) {
            if (token.isBlank() && cookie.isBlank()) {
                val saved = Prefs.aiWebToken(ctx)
                if (saved.isNotBlank()) token = saved
                val savedConsole = Prefs.aiConsoleToken(ctx)
                if (savedConsole.isNotBlank()) consoleToken = savedConsole
            }
            if (token.isNotBlank() || cookie.isNotBlank()) return true
        }
        val no = aiStudent()
        val pwd = aiPwd(no)
        if (no.isBlank() || pwd.isBlank()) {
            bubble = "还没登录：先在「统一登录」填学号密码并保存，悬浮球才能自动换票。"
            return false
        }
        bubble = "正在登录工大 AI…"
        val first = withContext(Dispatchers.IO) { AiLogin.login(no, pwd) }
        var logged = first
        if (!logged.ok) {
            // 密码直登被 CAS 挡时，用教务会话的 Cookie 再换一次票（与 AI 页一致）。
            val cookies = runCatching {
                vm.sessions.session(vm.ui.accountId)?.cookieJar?.allCookieHeader().orEmpty()
            }.getOrDefault("")
            if (cookies.isNotBlank()) {
                val byCookie = withContext(Dispatchers.IO) { AiLogin.loginByCookies(cookies) }
                if (byCookie.ok) logged = byCookie
            }
        }
        if (!logged.ok) {
            bubble = "登录没通过：" + logged.why
            return false
        }
        token = logged.token
        consoleToken = logged.consoleToken
        cookie = logged.cookieHeader
        if (logged.token.isNotBlank()) Prefs.setAiWebToken(ctx, logged.token)
        if (logged.consoleToken.isNotBlank()) Prefs.setAiConsoleToken(ctx, logged.consoleToken)
        if (logged.appCode.isNotBlank()) Prefs.setAiAppCode(ctx, logged.appCode)
        return true
    }

    /** 一轮工具循环（可续跑）。 */
    suspend fun loop(q: String) {
        val prompt = AgentSpec.promptFor(
            aiMode(),
            aiTier(),
            aiPerm(),
            Prefs.agentWorkspaceName(ctx),
            Prefs.agentDeepThink(ctx),
            Prefs.agentWebSearch(ctx),
            Prefs.agentShellOn(ctx),
            askOn = Prefs.agentAskUser(ctx),
            subAgentsOn = Prefs.agentSubAgentOn(ctx),
            disabledTools = Prefs.disabledTools(ctx)
        ) + com.haut.assistant.ai.ThinkMode.suffix(Prefs.fastThink(ctx))
        val tools = AgentSpec.availableTools(
            aiMode(),
            aiTier(),
            aiPerm(),
            Prefs.agentShellOn(ctx),
            askOn = Prefs.agentAskUser(ctx),
            subAgentsOn = Prefs.agentSubAgentOn(ctx),
            disabledDomains = Prefs.disabledToolDomains(ctx),
            disabledTools = Prefs.disabledTools(ctx)
        )
        var again = true
        var relogged = false
        // 步骤浮窗（2026-12-01）：悬浮球这条路也走同一套工具循环，浮窗同样要跟着动。
        // 浮窗上的「×」= 取消：每轮开头清标记、每步开头问一次。
        com.haut.assistant.ai.AgentHud.beginRun()
        com.haut.assistant.ai.AgentHud.start(ctx, q)
        while (again && AgentLoop.canContinue(roundNo)) {
            if (com.haut.assistant.ai.AgentHud.isCancelled()) {
                bubble = "已按你的要求停下。"
                busy = false
                return
            }
            roundNo++
            val query = prompt + (if (carry.isBlank()) "" else "\n\n[工具返回]\n" + carry) +
                "\n\n[用户问题]\n" + q
            val r = withContext(Dispatchers.IO) {
                // 「每次新对话」是默认（用户 2026-12-01 要求）：空串 = 服务端开新会话；
                // 关掉这个开关时沿用上一次那条，让上下句能连起来。
                // 对齐软件：默认沿用软件里那条会话；用户开了「每次新对话」才另起
                if (ballConv.isBlank()) ballConv = Prefs.aiCurrentConversation(ctx)
                val conv = if (Prefs.ballNewConversation(ctx)) "" else ballConv
                // 通道/应用码也跟设置走（2026-12-03「AI 设置同步到悬浮窗」）：
                // 以前这里用默认参数，设置里改成「总是走 WebVPN」对球不生效。
                val vpnCookie = Prefs.aiWebVpnCookie(ctx).ifBlank { cookie }
                AiChat.send(
                    token, cookie, query, conv, emptyList(), consoleToken,
                    appCode = Prefs.aiAppCode(ctx).ifBlank { com.haut.assistant.ai.AiText.APP_CODE },
                    vpn = Prefs.aiVpnMode(ctx) == "always" && vpnCookie.isNotBlank(),
                    vpnCookie = vpnCookie,
                    // 与软件内 AI 共用同一条分支（2026-12-03）
                    parentMessageId = Prefs.aiParentMsg(ctx, conv)
                )
            }
            if (r.messageId.isNotBlank() && r.conversationId.isNotBlank()) {
                Prefs.setAiParentMsg(ctx, r.conversationId, r.messageId)
                ballConv = r.conversationId
            }
            if (!r.ok) {
                if (r.needLogin) {
                    Prefs.setAiWebToken(ctx, "")
                    Prefs.setAiConsoleToken(ctx, "")
                    token = ""
                    consoleToken = ""
                    if (!relogged) {
                        relogged = true
                        bubble = "旧票失效了，正在重新登录…"
                        if (ensureAiTicket(force = true)) {
                            roundNo = (roundNo - 1).coerceAtLeast(0)
                            bubble = "正在想…"
                            continue
                        }
                    }
                }
                bubble = r.why
                busy = false
                return
            }
            val call = if (allowTools) AgentSpec.parseCall(r.answer, tools) else null
            if (call == null) {
                bubble = r.answer
                com.haut.assistant.ai.AgentHud.done(ctx, r.answer.take(60), true)
                if (Prefs.speakFloating(ctx)) Voice.speak(ctx, r.answer)
                busy = false
                return
            }
            val tool = tools.firstOrNull { it.name == call.tool }
            if (tool == null) {
                bubble = "这一步要用「" + call.tool + "」，但它不在当前权限里。去「工大 AI → 设置」调一下档位。"
                busy = false
                return
            }
            step(AgentLoop.stepHead(roundNo) + " " + AgentSpec.progressText(call.tool).removePrefix("正在").removeSuffix("…"))
            com.haut.assistant.ai.AgentHud.tool(ctx, roundNo, AgentSpec.progressText(call.tool))
            if (AgentSpec.needsConfirm(tool, aiPerm())) {
                com.haut.assistant.ai.AgentHud.waitConfirm(ctx, AgentSpec.progressText(call.tool))
                pending = call
                bubble = "要执行「" + tool.title + "」，点「允许」我就做，点「拒绝」就跳过。"
                busy = false
                again = false
                return
            }
            val res = AgentTools.run(ctx, call.tool, call.argsJson)
            com.haut.assistant.ai.AgentHud.result(ctx, res.text, res.ok)
            step((if (res.ok) "✔ " else "✘ ") + tool.title + "：" + res.text.take(40))
            carry = AgentLoop.carryOf(carry, res.text)
        }
        if (!AgentLoop.canContinue(roundNo)) {
            bubble = AgentLoop.exhausted()
            com.haut.assistant.ai.AgentHud.done(ctx, "步数用完了，还没做完", false)
        }
        busy = false
    }

    /**
     * 没凭据时不再把用户踢到 AI 页，而是在气泡里直接说清怎么登录。
     * 判据与 AI 页一致：有票 / 有保存的票 / 有学号且能从 SecureStore 或教务凭据库取到密码。
     */
    fun requireAiLogin(): Boolean {
        if (token.isNotBlank() || cookie.isNotBlank()) return false
        if (Prefs.aiWebToken(ctx).isNotBlank()) return false
        val no = aiStudent()
        if (no.isNotBlank() && aiPwd(no).isNotBlank()) return false
        title = "工大 AI"
        bubble = "还没登录：先在「统一登录」填学号密码并保存，悬浮球才能自动换票。"
        steps = emptyList()
        typing = false
        return true
    }

    /** 问一句：先本地技能，后大模型；没票自动换票，异常与登录失败都会复位 busy。 */
    fun ask(q: String) {
        if (q.isBlank() || busy) return
        if (requireAiLogin()) return
        busy = true
        bubble = ""
        title = ""
        steps = emptyList()
        pending = null
        roundNo = 0
        carry = ""
        question = q
        typing = false
        draft = ""
        step("问：" + q.take(24))
        scope.launch {
            try {
                val skill = Skills.match(q, allowed)
                if (skill != null) {
                    title = skill.title
                    bubble = Skills.runningText(skill)
                    val r = AgentTools.run(ctx, skill.tool, skill.args)
                    bubble = r.text
                    step((if (r.ok) "✔ " else "✘ ") + skill.title)
                    if (Prefs.speakFloating(ctx)) runCatching { Voice.speak(ctx, r.text) }
                    return@launch
                }
                title = "工大 AI"
                bubble = "正在想…"
                if (!ensureAiTicket()) return@launch
                bubble = ""
                loop(q)
            } catch (t: Throwable) {
                bubble = "发不出去：" + (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName)
                runCatching {
                    com.haut.assistant.ai.AgentHud.done(ctx, bubble.take(60), false)
                }
            } finally {
                busy = false
            }
        }
    }

    // 语音识别监听器在 ask() 之前定义，这里把引用接上
    askRef = { q -> ask(q) }

    /** 用户点了「允许」。 */
    fun allow() {
        val call = pending ?: return
        pending = null
        val tool = AgentSpec.TOOLS.firstOrNull { it.name == call.tool }
        busy = true
        scope.launch {
            val res = AgentTools.run(ctx, call.tool, call.argsJson)
            step((if (res.ok) "✔ " else "✘ ") + (tool?.title ?: call.tool) + "：" + res.text.take(40))
            carry = AgentLoop.carryOf(carry, res.text)
            loop(question)
        }
    }

    /** 用户点了「拒绝」。 */
    fun deny() {
        val call = pending ?: return
        pending = null
        step("已拒绝：" + call.tool)
        carry = AgentLoop.carryOf(carry, AgentLoop.rejected(call.tool))
        busy = true
        scope.launch { loop(question) }
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val q = Voice.firstResult(r.data)
        if (q.isNotBlank()) ask(q)
    }

    // **常驻识别**（2026-12-03 重构悬浮窗语音模式）：不再弹系统识别页，
    // 边说边在气泡里出字；说完自动发问。
    val hear = remember { com.haut.assistant.ai.VoiceSession(ctx) }
    var micAsk by remember { mutableStateOf(false) }
    val micPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micAsk = false
            runCatching { hear.start() }
        } else {
            bubble = "没有麦克风权限：去系统设置里给「HAUT」打开麦克风。"
        }
    }
    androidx.compose.runtime.DisposableEffect(hear) {
        hear.continuous = false
        hear.listener = object : com.haut.assistant.ai.VoiceSession.Listener {
            override fun onListening(on: Boolean) {
                if (on) bubble = "在听…（说完自动发）"
            }

            override fun onPartial(text: String) {
                bubble = "🎙 " + text
                if (bubble.length > 240) bubble = bubble.take(240) + "…"
            }

            override fun onFinal(text: String) {
                bubble = ""
                askRef?.invoke(text)
            }

            override fun onLevel(l: Float) {}
            override fun onError(message: String) {
                bubble = message
            }
        }
        onDispose { hear.destroy() }
    }

    fun startVoice() {
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                ctx, android.Manifest.permission.RECORD_AUDIO
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            micAsk = true
            micPerm.launch(android.Manifest.permission.RECORD_AUDIO)
            return
        }
        typing = false
        bubble = "在听…（说完自动发）"
        hear.start()
    }

    Box(Modifier.fillMaxSize()) {
        // 气泡（贴在球的上方）
        if (bubble.isNotBlank() || steps.isNotEmpty() || typing) {
            // 球在左半边 → 气泡放它右边；球在右半边 → 气泡放它左边（2026-11-30 用户要求）
            val onLeft = offsetX.value < screenW.value / 2f
            Column(
                Modifier
                    .align(if (onLeft) Alignment.TopStart else Alignment.TopEnd)
                    .padding(
                        start = if (onLeft) (offsetX + 60.dp) else 6.dp,
                        end = if (onLeft) 6.dp else (screenW - offsetX + 60.dp)
                    )
                    .offset {
                        IntOffset(0, (offsetY - 96.dp).roundToPx().coerceAtLeast(0))
                    }
                    .widthIn(max = (screenW - 32.dp))
                    .shadow(8.dp, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    // MD3 的 tonal surface：比页面底高一档，不靠描边也能看出是浮层
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        RoundedCornerShape(18.dp)
                    )
                    .padding(12.dp)
            ) {
                // 登录状态 + 跳转（2026-12-03：状态从球上移到气泡/语音框里）
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape).background(
                            if (token.isNotBlank() || cookie.isNotBlank()) Color(0xFF22C55E)
                            else Color(0xFFEF4444)
                        )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (token.isNotBlank() || cookie.isNotBlank()) "已登录工大 AI" else "未登录工大 AI",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (token.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                    if (token.isBlank() && cookie.isBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "去登录",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable {
                                vm.nav.switchTab(com.haut.assistant.ui.Route.AiChat)
                            }
                        )
                    }
                }
                if (title.isNotBlank()) {
                    Text(title, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(2.dp))
                }
                if (bubble.isNotBlank()) {
                    Text(bubble, style = MaterialTheme.typography.bodySmall)
                }
                if (steps.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    for (s in steps) {
                        Text("· " + s, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (typing) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("问点什么…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { ask(draft) }) { Text("发送") }
                        TextButton(onClick = { typing = false }) { Text("收起") }
                    }
                }
                if (pending != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { allow() }) { Text("允许") }
                        TextButton(onClick = { deny() }) { Text("拒绝") }
                    }
                } else if (!typing && !busy) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { if (mode == Prefs.BALL_MODE_TYPE) typing = true }) {
                            Text(if (mode == Prefs.BALL_MODE_TYPE) "打字再问" else "再说一句")
                        }
                        TextButton(onClick = {
                            bubble = ""; steps = emptyList(); pending = null
                        }) { Text("收起") }
                    }
                }
            }
        }

        // 球本体（2026-12-03 重做；2026-12-10 加静止半透明）：品牌渐变 + 星芒图标 + 右下角登录状态点
        Box(
            Modifier
                .offset { IntOffset(offsetX.roundToPx(), offsetY.roundToPx()) }
                .graphicsLayer { alpha = ballAlpha }
                .size(54.dp)
                .shadow(10.dp, CircleShape)
                .clip(CircleShape)
                .background(
                    // 跟着主题色走（2026-12-03）：主色 → 第三色，换主题时球也跟着变
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { change, drag ->
                            change.consume()
                            touchTick++
                            offsetX += (drag.x / 3f).dp
                            offsetY += (drag.y / 3f).dp
                        },
                        onDragEnd = {
                            val half = screenW.value / 2f
                            offsetX = if (offsetX.value < half) 8.dp else (screenW.value - 60).dp
                            offsetY = offsetY.value.coerceIn(80f, cfg.screenHeightDp * 0.7f).dp
                            Prefs.setBallPos(ctx, offsetX.value.toInt(), offsetY.value.toInt())
                        }
                    )
                }
                // 语音模式下长按说话（松手交给大模型由系统的识别界面负责收尾）；打字模式轻点开输入框
                .pointerInput(mode) {
                    detectTapGestures(
                        onLongPress = {
                            touchTick++
                            mode = Prefs.ballInputMode(ctx)
                            if (requireAiLogin()) return@detectTapGestures
                            if (mode != Prefs.BALL_MODE_TYPE) {
                                typing = false
                                startVoice()
                            }
                        },
                        onTap = {
                            touchTick++
                            if (requireAiLogin()) return@detectTapGestures
                            if (typing) { typing = false; return@detectTapGestures }
                            if (bubble.isNotBlank() || pending != null) { bubble = ""; return@detectTapGestures }
                            mode = Prefs.ballInputMode(ctx)
                            if (mode == Prefs.BALL_MODE_TYPE) {
                                typing = true
                            } else {
                                bubble = "长按这个球就能说话。"
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = "工大 AI 悬浮球",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
            // 登录状态**不再画在球上**（2026-12-03 用户要求）：点开后在气泡/语音框里显示，
            // 图标本身保持干净。
        }
    }
}
