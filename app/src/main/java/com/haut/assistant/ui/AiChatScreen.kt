package com.haut.assistant.ui

import android.net.Uri
import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Settings
import com.haut.assistant.ui.theme.GdRadius
import com.haut.assistant.ui.theme.GdSpace
import com.haut.assistant.ai.VoiceErr
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.style.TextAlign
import com.haut.assistant.ui.common.AppIcons
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.AgentSpec
import com.haut.assistant.ai.AgentTools
import com.haut.assistant.ai.AiChat
import com.haut.assistant.ai.AiLogin
import com.haut.assistant.ai.Voice
import com.haut.assistant.ai.Workspace
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **工大 AI（智能体版）**（2026-11-30）。
 *
 * ## 两个模式
 * - **普通**：只聊天，不调任何工具（提示词里也明确禁止）；
 * - **Pro**：允许调用工具。工具白名单由 [AgentSpec.availableTools] 按「模式 + 执行档 + 授权」算出来，
 *   **模型只能调白名单里的名字**——提示词是建议，白名单才是墙。
 *
 * ## 三档执行 + 三档授权
 * 无 ROOT / 无障碍 / ROOT；每次询问 / 完全信任 / 不允许。
 * 这一版**真接通的是只读的 `app.*` 七个工具与工作区文件列出/读取**；
 * 写文件、点屏幕、跑脚本**都接通了**；只有系统文件（`sys.file`）要 ROOT，这一版明确回「没接通」。
 *
 * ## 语音
 * 麦克风按钮走系统识别器（不需要录音权限）；回答可以朗读（TTS）。
 */
/**
 * 一条对话气泡（2026-12-01 用户要求「AI 的回答也增加对话气泡，同时显示对话时间、思考用时」）。
 *
 * @param who 谁说的（你 / AI / 工具 / 系统 / AI（失败））
 * @param costMs 这一句花了多久（AI 回答 = 从发出到落地的时间，别的 = 0）
 */
/**
 * 一个待发送的附件（2026-12-01 用户要求「选完就出现在预览区」）。
 *
 * 以前只有**上传成功**的才进列表，于是上传一失败，界面上什么都不出现（用户截图里的
 * 「附加 0/2 个（其余上传失败）」+ 空预览区）。现在先加进来、状态跟着走：
 * `uploading` → `ok`（拿到 Dify 的 file id）或 `failed`（带原因，可重试）。
 */
/** 工大 AI 的上传限制（2026-12-01 从 `/api/parameters` 实测；`AiChat.limits()` 拿到真值可覆盖）。 */
private val AI_LIMITS = com.haut.assistant.ai.AiChat.Limits()

@androidx.compose.runtime.Immutable
data class Attach(
    val name: String,
    val uri: android.net.Uri?,
    val id: String = "",
    val state: String = STATE_UPLOADING,
    val err: String = ""
) {
    companion object {
        const val STATE_UPLOADING = "uploading"
        const val STATE_OK = "ok"
        const val STATE_FAILED = "failed"
    }
}

@androidx.compose.runtime.Immutable
data class AiBubble(
    val who: String,
    val text: String,
    val at: Long = System.currentTimeMillis(),
    val costMs: Long = 0L,
    /** 这条消息带了哪些附件（2026-12-01 用户要求「发出去的消息也支持显示附件」）。 */
    val files: List<String> = emptyList(),
    /**
     * 这条回答的**执行轨迹**（2026-12-01 用户要求「修复思考的对话不显示记录」）。
     *
     * 以前 trace 是全页面一个变量：只挂在最后一条下面、切会话就没了、也不落盘。
     * 现在每条形回答自带一份，并随消息存进本机对话记录（见 `ConvStore` 的第 4 段）。
     */
    val trace: List<com.haut.assistant.ai.AgentTrace.Step> = emptyList(),
    /** 这一轮回答的 message_id（2026-12-03）：点赞/点踩、服务端 TTS 都用它。 */
    val msgId: String = ""
)

@OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)
@Composable
fun AiChatScreen(vm: RootViewModel) {
    // 键盘是否弹起（空状态用它决定要不要画欢迎语，避免和输入框叠在一起）
    val imeUp = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    val ctx = LocalContext.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current

    val studentNo = vm.ui.studentNo
    var token by remember { mutableStateOf(Prefs.aiWebToken(ctx)) }
    // console 票（聊天时放 authorization 头，Web 票放 authorizationother）
    var consoleToken by remember { mutableStateOf(Prefs.aiConsoleToken(ctx)) }
    var cookie by remember { mutableStateOf("") }
    // 站点默认应用码（2026-12-01）：换 Web 票与发消息必须用同一个，否则 chat-messages 400
    var appCode by remember {
        mutableStateOf(Prefs.aiAppCode(ctx).ifBlank { com.haut.assistant.ai.AiText.APP_CODE })
    }
    var loginNote by remember { mutableStateOf("") }
    /**
     * **浮在底部的提示**（2026-12-03 用户要求「改成单纯 toast，而不是一直在这里占位」）。
     *
     * `loginNote` 仍然是全页的**状态**（很多判断读它：验证码、保存路径、失败原因），
     * 只是不再直接画在标题下面 —— 每次变化浮出来 2.8 秒，然后自己消失。
     */
    var noteToast by remember { mutableStateOf("") }
    /** toast 是否在显示；文字留住，退场动画期间不会变成一条空灰条。 */
    var toastOn by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(loginNote) {
        if (loginNote.isBlank()) return@LaunchedEffect
        noteToast = loginNote
        toastOn = true
        kotlinx.coroutines.delay(2800)
        if (noteToast == loginNote) toastOn = false
    }
    var busy by remember { mutableStateOf(false) }

    /**
     * **旁路忙**（2026-12-03）：登录、传附件这类事以前直接借用 [busy]，于是登录那几秒
     * 界面以为「AI 正在回答」——底部冒出「正在分析请求」，发送键变停止键，这期间发的话
     * 还会被塞进队列（真机 r3.png / 用户图 5 里那张卡住 2 分 15 秒的卡就是登录留下的）。
     * 回答忙只归 [busy]，旁路忙只归这里。
     */
    var sideBusy by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    // 会话 id 落盘（2026-12-01）：重登 / 重进 App 后还认得上次那条
    var conversation by remember { mutableStateOf(Prefs.aiCurrentConversation(ctx)) }
    var pending by remember { mutableStateOf("") }
    var trace by remember { mutableStateOf<List<com.haut.assistant.ai.AgentTrace.Step>>(emptyList()) }
    // 2026-11-30：过程默认折叠；对话搜索（本会话 + 全局）
    var traceOpen by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var globalHits by remember { mutableStateOf<List<com.haut.assistant.ai.ConvStore.Hit>>(emptyList()) }

    var mode by remember { mutableStateOf(Prefs.agentMode(ctx)) }
    var tier by remember { mutableStateOf(Prefs.agentTier(ctx)) }
    var perm by remember { mutableStateOf(Prefs.agentPermission(ctx)) }
    var deep by remember { mutableStateOf(Prefs.agentDeepThink(ctx)) }
    var web by remember { mutableStateOf(Prefs.agentWebSearch(ctx)) }
    var speakOn by remember { mutableStateOf(Prefs.agentSpeakAnswer(ctx)) }
    var showSettings by remember { mutableStateOf(false) }
    // 消息中心（2026-12-08）：主页右上角铃铛，未读数来自 MessageStore
    var showMsgs by remember { mutableStateOf(false) }
    val msgUnread by com.haut.assistant.notify.MessageStore.unreadState
    // 点系统通知里的消息进来时直接打开（Activity 侧的布尔标记）
    val act = ctx as? com.haut.assistant.MainActivity
    androidx.compose.runtime.LaunchedEffect(act?.openMessages) {
        if (act?.openMessages == true) {
            showMsgs = true
            act.openMessages = false
        }
    }
    /** 预览注入提示词（2026-12-03 用户要求：设置里能看真正会发出去的那段）。 */
    var showPromptPreview by remember { mutableStateOf(false) }
    // 技能 / 工具管理器（2026-12-03）：单独一个全屏弹窗，一条一条管
    var showToolMgr by remember { mutableStateOf(false) }
    /** 被逐颗关掉的工具名（内置 + 插件共用一份）。 */
    var disabledTools by remember { mutableStateOf(Prefs.disabledTools(ctx)) }
    // 上传给 AI 的文件（file_id + 显示名）2026-11-30
    var attached by remember { mutableStateOf<List<Attach>>(emptyList()) }

    /** 改某个附件上传状态（按 uri 认；uri 为空的按名字） */
    fun markAttach(uri: android.net.Uri?, name: String, state: String, id: String = "", err: String = "") {
        attached = attached.map { a ->
            if ((uri != null && a.uri == uri) || (uri == null && a.name == name && a.id.isBlank()))
                a.copy(state = state, id = id.ifBlank { a.id }, err = err)
            else a
        }
    }

    /**
     * 读一个附件要上传的字节（2026-12-01：图片先压再传）。
     *
     * 图片按 [com.haut.assistant.ai.ImageShrink] 压（长边 1600、JPEG 90、超 900 KB 再降档），
     * 其它类型原样读；压完把「省了多少」写进上传状态，用户看得见。
     */
    fun bytesOf(uri: android.net.Uri, name: String): ByteArray? {
        val cr = ctx.contentResolver
        val mime = runCatching { cr.getType(uri) }.getOrNull()
        if (com.haut.assistant.ai.ImageShrink.looksLikeImage(mime, name)) {
            val raw = runCatching { cr.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            val small = com.haut.assistant.ai.ImageShrink.compress(ctx, uri, name)
            if (small != null) {
                if (raw != null && small.size < raw.size) {
                    loginNote = "图片已压缩：" + com.haut.assistant.ai.ImageShrink.sizeText(raw.size, small.size)
                }
                return small
            }
            return raw
        }
        return runCatching { cr.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    }

    /**
     * 把一批附件逐个传上去（2026-12-01）。
     *
     * 关键点：**先入预览、再上传**。失败的那张留在预览区并标红，带原因与「重试」；
     * 以前失败就什么都不显示，用户以为没选上（截图里「附加 0/2」+ 空预览区）。
     */
    fun uploadFiles(list: List<Attach>, unit: String) {
        if (list.isEmpty()) return
        sideBusy = true
        loginNote = "正在上传 " + list.size + " " + unit + "…"
        scope.launch {
            var ok = 0
            for (a in list) {
                val u = a.uri
                val bytes = if (u == null) null else withContext(Dispatchers.IO) { bytesOf(u, a.name) }
                if (bytes == null) {
                    markAttach(u, a.name, Attach.STATE_FAILED, err = "读不出来")
                    continue
                }
                // 服务端的硬限制（实测：单文件 15MB、图片 10MB、最多 10 个、一次批量 5 个）
                val isImg = (a.name.substringAfterLast('.', "").lowercase() in
                    setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic"))
                val capMb = if (isImg) AI_LIMITS.maxImageMb else AI_LIMITS.maxFileMb
                if (bytes.size > capMb * 1024L * 1024L) {
                    markAttach(
                        u, a.name, Attach.STATE_FAILED,
                        err = "太大（" + (bytes.size / 1048576) + "MB，上限 " + capMb + "MB）"
                    )
                    continue
                }
                val id = withContext(Dispatchers.IO) {
                    AiChat.upload(
                        token, cookie, a.name, bytes, consoleToken,
                        vpn = Prefs.aiVpnMode(ctx) == "always",
                        vpnCookie = Prefs.aiWebVpnCookie(ctx).ifBlank { cookie }
                    )
                }
                if (id.isNotBlank()) {
                    markAttach(u, a.name, Attach.STATE_OK, id = id)
                    ok++
                } else {
                    markAttach(u, a.name, Attach.STATE_FAILED, err = "上传失败")
                }
            }
            loginNote = if (ok == list.size) "已附加 " + ok + " " + unit
            else "附加 " + ok + "/" + list.size + " " + unit + "（其余没传上去，点红色那张可重试）"
            sideBusy = false
        }
    }

    /** 重试一个失败的附件。 */
    fun retryAttach(a: Attach) {
        markAttach(a.uri, a.name, Attach.STATE_UPLOADING, err = "")
        uploadFiles(listOf(a.copy(state = Attach.STATE_UPLOADING)), "个")
    }


    // mutableStateListOf：列表本身要能触发重组（以前用 mutableListOf，靠别的状态捎带着刷新）
    // 进「工大 AI」页就收起那颗悬浮球（2026-12-01 用户要求）：
    // 页面上已经有 AI 输入框，球挡在那里只会误触；离开这一页再放回来。
    androidx.compose.runtime.DisposableEffect(Unit) {
        val on = com.haut.assistant.data.prefs.Prefs.floatingBallOn(ctx)
        if (on) runCatching { com.haut.assistant.floatball.FloatingBallService.stop(ctx) }
        onDispose {
            if (on) runCatching {
                val scope2 = com.haut.assistant.data.prefs.Prefs.ballScope(ctx)
                if (scope2 == com.haut.assistant.data.prefs.Prefs.BALL_SCOPE_GLOBAL) {
                    com.haut.assistant.floatball.FloatingBallService.start(ctx)
                }
            }
        }
    }

    val messages = remember { androidx.compose.runtime.mutableStateListOf<AiBubble>() }
    // 清理/整理计划（2026-11-30）：AI 只出计划，逐条勾选后才执行
    var plan by remember { mutableStateOf<com.haut.assistant.ai.CleanPlan.Plan?>(null) }
    var picked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    // 多会话（2026-11-30）：本地索引，切换会话就是换 conversation_id
    var convs by remember {
        mutableStateOf(com.haut.assistant.ai.Conversations.parse(Prefs.aiConversations(ctx)))
    }
    var showConvs by remember { mutableStateOf(false) }
    /** 待确认删除的会话（2026-12-02：远端+本机一起删，先问一句）。 */
    var pendingDeleteConv by remember {
        mutableStateOf<com.haut.assistant.ai.Conversations.Item?>(null)
    }
    /** 会话的置顶/归档态度（2026-12-01） */
    var chatMeta by remember {
        mutableStateOf(com.haut.assistant.ai.ChatMeta.decode(Prefs.chatMeta(ctx)))
    }
    // 会话改名（2026-12-01）：云端改成功才改本地
    var renameTarget by remember { mutableStateOf<com.haut.assistant.ai.Conversations.Item?>(null) }
    var renameText by remember { mutableStateOf("") }
    // 左侧会话抽屉（2026-11-30 用户要求：点 ☰ 打开侧边栏，照 DeepSeek 那种）
    var drawerOpen by remember { mutableStateOf(false) }
    // 远端会话那一行说明（拉不到就如实说，不装作没有）
    var remoteNote by remember { mutableStateOf("") }
    var speakBall by remember { mutableStateOf(Prefs.speakFloating(ctx)) }
    var speakFeature by remember { mutableStateOf(Prefs.speakFeature(ctx)) }
    var ballOn by remember { mutableStateOf(Prefs.floatingBallOn(ctx)) }
    var askConfirm by remember { mutableStateOf<AgentSpec.Call?>(null) }
    // 「先出计划、确认后再一步步做」（2026-12-01 用户要求）
    var phonePlan by remember { mutableStateOf<List<String>?>(null) }
    /** 这一轮回答的检索来源（上游给了才有 —— 2026-12-01 用户要求显示） */
    var lastSources by remember { mutableStateOf<List<com.haut.assistant.ai.RetrievalSources.Source>>(emptyList()) }
    /** 当前生成任务的 id（用于「停止」） */
    var liveTaskId by remember { mutableStateOf("") }
    /** 最近一次工具/导出报出的**保存路径**（2026-12-01：让"存到哪了"一眼可见） */
    var lastSavedPath by remember { mutableStateOf("") }
    // 等用户点「允许/拒绝」时，这一轮问到哪、走到第几步、手上有什么结果（续跑用）
    var cont by remember { mutableStateOf<com.haut.assistant.ai.AgentLoop.Continuation?>(null) }
    // 截屏上传给模型的 file_id（下一次发消息时带上）
    var showAttach by remember { mutableStateOf(false) }
    var convQuery by remember { mutableStateOf("") }
    // 手工粘贴 Console 票（电脑 F12 里那条 authorization 的值；2026-11-30 兜底）
    var showPaste by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var shotFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    /**
     * **这次发出去时带的附件**（2026-12-02 修用户报的「发完了附件还在输入框上面」）。
     *
     * 以前 `runAgent` 直接读 `attached`，而 `attached` 发完不清：预览区一直留着那几张图，
     * 下次再发还会**重复带上**。现在发出那一刻就把 id/名字抄到这里、把预览区清空，
     * 这一轮后续的重发（重试/续跑）都只认这份快照。
     */
    var sentFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    var sentNames by remember { mutableStateOf<List<String>>(emptyList()) }
    // 2026-12-01 用户要求：消息队列 / 插队 / 暂停思考
    //  · queued：AI 正忙时再发的问题不丢，排队等这一轮做完（以前是直接 return 丢掉）
    //  · paused：在两步之间停住（不取消任务），点「继续」接着走
    //  · thinkStart：这一问开始的时间（算「思考与执行用了多久」）
    // 每个会话一条队列（2026-12-02 A7）：切会话不会把排队的问题发错地方
    val queues = remember {
        androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.runtime.snapshots.SnapshotStateList<String>>()
    }
    fun queueOf(conv: String = conversation): androidx.compose.runtime.snapshots.SnapshotStateList<String> =
        queues.getOrPut(conv) { androidx.compose.runtime.mutableStateListOf() }
    var paused by remember { mutableStateOf(false) }
    var thinkStart by remember { mutableStateOf(0L) }
    var jumpTo by remember { mutableStateOf("") }
    // AI 追问（ask.user）待用户点选的那张卡（2026-12-01）
    var askChoice by remember { mutableStateOf<com.haut.assistant.ai.AgentSpec.Ask?>(null) }
    /** 回到前台时如果还在等用户选，滚到底让卡片可见（2026-12-02）。 */
    var scrollRequest by remember { mutableStateOf(0) }
    // 选项之外的自由输入（2026-12-02 用户要求「询问框下方增加自由输入框」）
    var askFree by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(askChoice) { askFree = "" }
    // 上下文占用一句话（2026-12-02 A2）：`上下文 38%（18k / 48k 字）`
    var ctxNote by remember { mutableStateOf("") }
    // 队列面板（2026-12-02 F2）：可上移/下移/删除/插队
    var showQueue by remember { mutableStateOf(false) }
    // 写入类工具的审批（2026-12-14）：AI 要改东西时在这里问一句
    var pendingApproval by remember {
        mutableStateOf<com.haut.assistant.ai.Approval.Ask?>(null)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        com.haut.assistant.ai.Approval.asker = { a -> pendingApproval = a }
        onDispose { com.haut.assistant.ai.Approval.asker = null }
    }
    // 按轮折叠（F4）：只看最近 2 轮
    var foldTurns by remember { mutableStateOf(false) }
    // 图片查看器（D4）：点附件里的图片名打开
    var viewImage by remember { mutableStateOf<String?>(null) }
    // 搜索命中/长按定位时要高亮的那条（2026-12-02 A5）
    var highlightText by remember { mutableStateOf("") }
    // 本轮耗时（E1）：首字 / 整轮
    var latencyNote by remember { mutableStateOf("") }
    // A7（2026-12-02）：这一轮属于哪条会话。切换会话不打断，结果写回原会话。
    var runConv by remember { mutableStateOf("") }

    /** 队列归属：新会话还没有 id 时用 runConv，别让空串当 key（2026-12-02 真机错位）。 */
    fun qKey(): String = conversation.ifBlank { runConv }
    // A7 真并行（2026-12-02）：每条会话各自一份执行状态
    val traceMap = remember { androidx.compose.runtime.mutableStateMapOf<String, List<com.haut.assistant.ai.AgentTrace.Step>>() }
    val pendingMap = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val busyMap = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val pauseMap = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }

    fun isBusy(conv: String): Boolean = busyMap[conv] == true

    fun setBusyFor(conv: String, b: Boolean) {
        busyMap[conv] = b
        if (conv == conversation) busy = b
    }

    fun publishRun(conv: String, tr: List<com.haut.assistant.ai.AgentTrace.Step>, pd: String) {
        traceMap[conv] = tr
        pendingMap[conv] = pd
        if (conv == conversation) {
            trace = tr
            pending = pd
        }
    }

    /**
     * **把一份执行状态从旧 key 挪到新 key**（2026-12-03 修「思考卡住 2 分钟、还显示别的会话的步骤」）。
     *
     * 根因：新会话第一轮开始跑时 `conversation` 还是空串，`busy/trace/pending` 全挂在 `""` 上；
     * 服务端回包后 `conversation` 换成真 id，于是：
     *  · 真 id 上没人置过忙（`busy` 读的却是 `busyMap[""]` 那份，两条会话互相串）；
     *  · 空串那份永远为真 —— 再新开会话一进来就是「已思考 2 分钟」。
     * 现在 id 落地那一刻把三份状态连同队列一起搬过去，空串那份清掉。
     */
    fun rekeyRun(from: String, to: String) {
        if (from == to) return
        busyMap[to] = busyMap[from] ?: busyMap[to] ?: false
        traceMap[to] = traceMap[from] ?: traceMap[to] ?: emptyList()
        pendingMap[to] = pendingMap[from] ?: pendingMap[to] ?: ""
        pauseMap[to] = pauseMap[from] ?: pauseMap[to] ?: false
        busyMap.remove(from)
        traceMap.remove(from)
        pendingMap.remove(from)
        pauseMap.remove(from)
        // 队列也要跟着走，否则「空会话」排着的那句话永远发不出去（qKey 换了）
        val old = queues[from]
        if (old != null && old.isNotEmpty()) {
            val now = queueOf(to)
            for (x in old) now.add(x)
            old.clear()
        }
        queues.remove(from)
        if (conversation == to) {
            trace = traceMap[to] ?: emptyList()
            pending = pendingMap[to] ?: ""
            busy = isBusy(to)
        }
    }

    /** 切到某条会话时，把它自己的执行状态铺到界面上（A7）。 */
    fun hydrateRun(conv: String) {
        trace = traceMap[conv] ?: emptyList()
        pending = pendingMap[conv] ?: ""
        busy = isBusy(conv)
        paused = pauseMap[conv] == true
    }
    // 搜索框默认收起（2026-12-01）：它一直占着两行，消息区被挤得很窄
    var showSearch by remember { mutableStateOf(false) }
    // 定时任务列表变了要让设置页重组（2026-12-01）
    var tasksVersion by remember { mutableStateOf(0) }
    // 工作区名字要做成 state：以前设置里直接读 Prefs，选完目录对话框不重组，看着像「没改成」
    var wsName by remember { mutableStateOf(Prefs.agentWorkspaceName(ctx)) }
    // 长按气泡弹出的「看全文 / 选一段」面板（2026-12-01 用户要求「长按文字」）
    var textSheet by remember { mutableStateOf<AiBubble?>(null) }
    /** 思考记录浮窗（2026-12-03）：点消息下那颗「查看思考记录」打开。 */
    var traceSheet by remember { mutableStateOf<AiBubble?>(null) }
    // 本地函数不能互相前向引用（Kotlin 的规矩），而 runAgent 收尾要「出队接着发」、
    // 出队又要调 send —— 用一个可变引用把这一环接起来。
    var drainRef by remember { mutableStateOf<() -> Unit>({}) }
    // 待确认删除的照片：交给系统框，用户点「删除」才真删
    var pendingDeleteNote by remember { mutableStateOf("") }
    val deleteLauncher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { r ->
        val confirmed = r.resultCode == android.app.Activity.RESULT_OK
        scope.launch {
            val cnt = withContext(Dispatchers.IO) { AgentTools.run(ctx, "media.count", "{}") }
            messages.add(
                AiBubble(
                    "系统",
                    (if (confirmed) "你确认了删除。" else "你取消了删除（一张没删）。") + "\n" + cnt.text
                )
            )
            pendingDeleteNote = if (confirmed) "已按你的确认删除，相册现在：" + cnt.text
            else "用户取消了删除，一张都没删"
        }
    }

    // 弹窗（设置/粘贴/会话管理/确认）打开时把悬浮球藏起来，免得被盖住（2026-11-30）
    androidx.compose.runtime.LaunchedEffect(showSettings, showPaste, showConvs, askConfirm) {
        vm.overlayBlocked.value = showSettings || showPaste || showConvs || askConfirm != null
    }

    // 离开 AI 页时把「弹窗挡住球」的标记复位（2026-12-01）：
    // 这个标记是全局的，若在弹窗开着时切走页面，它会一直是 true，别的页面就再也看不到球。
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            vm.overlayBlocked.value = false
            // **切走时这一轮还没答完**（2026-12-03 用户报「返回上一级再回来会话丢了」的另一半）：
            // 这一页的协程作用域随页面销毁一起被取消，答案就停在半路；以前半截文字只活在
            // `pending` 这个界面状态里，页面一销毁就没了。这里把已经收到的部分落盘并写明
            // 「被中断」，回来时读本机记录能看见它，不会像是「问过的问题凭空消失」。
            val cut = pending.trim()
            if (busy && cut.isNotEmpty()) {
                // 这里在 `saveMsg` 声明之前（Kotlin 局部函数不能前向引用），所以直接写存储
                runCatching {
                    val all = com.haut.assistant.ai.ConvStore
                        .decode(Prefs.aiMessages(ctx)).toMutableList()
                    all.add(
                        com.haut.assistant.ai.ConvStore.Msg(
                            conversation, "AI",
                            cut + "\n\n（这条回答没说完：你切到别的页面，这一轮被中断了。）",
                            "", "", ""
                        )
                    )
                    Prefs.setAiMessages(ctx, com.haut.assistant.ai.ConvStore.encode(all))
                }
            }
        }
    }

    // 票跟偏好实时对齐（2026-12-01）：在「统一登录」里登好之后切回这一页，
    // 以前还写着「没票」，因为这里的 token 是进页面那一刻的快照。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            val w = Prefs.aiWebToken(ctx)
            val c = Prefs.aiConsoleToken(ctx)
            if (w != token) token = w
            if (c != consoleToken) consoleToken = c
            kotlinx.coroutines.delay(1500)
        }
    }

    /** 读屏用的正文：优先纯回答（去掉 ```tool 块），没有就用原文。 */
    fun plainAnswerOrText(t: String): String =
        com.haut.assistant.ai.AiText.plainAnswer(t).ifBlank { t }

    fun modeOf(k: String) = AgentSpec.Mode.entries.firstOrNull { it.key == k } ?: AgentSpec.Mode.NORMAL
    fun tierOf(k: String) = AgentSpec.Tier.entries.firstOrNull { it.key == k } ?: AgentSpec.Tier.NO_ROOT
    // 老偏好里可能还存着 "bypass"（8.30 之前的两档），Permission.of 会映射成「完全信任」
    fun permOf(k: String) = AgentSpec.Permission.of(k)

    /** 真正登录一次（挂起版：自动登录 / 外部带问题进来时等它登完再发）。 */
    suspend fun loginNow(): Boolean {
        // vm.ui 可能还没 init 完（外部带问题进来时第一帧就读它）：等账号读出来（最多 3 秒）
        var no = studentNo
        var waited = 0
        while (no.isBlank() && waited < 30) {
            kotlinx.coroutines.delay(100)
            waited++
            no = vm.ui.studentNo
        }
        if (no.isBlank()) no = Prefs.studentNo(ctx)
        // 密码可能在两个地方（2026-12-01 真机 + 模拟器都踩到）：
        // ① 学习通页存的是 SecureStore（按学号）；② 教务登录存的是 CredentialVault（按账号 id）。
        // 以前只读 ①，于是「教务明明登录成功了，AI 却说本机没存密码」—— 读不到不是没存。
        val pwd = SecureStore.passwordOf(ctx, no + ".ai").ifBlank { SecureStore.passwordOf(ctx, no) }.ifBlank {
            val id = runCatching { vm.ui.accountId }.getOrDefault(0L)
            if (id <= 0) "" else runCatching {
                com.haut.assistant.data.crypto.CredentialVault.load(
                    ctx, RootViewModel.credentialKey(id)
                ).orEmpty()
            }.getOrDefault("")
        }
        if (no.isBlank() || pwd.isBlank()) {
            loginNote = "本机没存你的密码：先去「统一登录」把教务密码填一次（勾上「保存账号密码」），" +
                "或者把教务设置里的「记住教务密码」打开，这里就能直接用同一套凭据。"
            return false
        }
        loginNote = "正在通过统一身份认证…"
        val r = withContext(Dispatchers.IO) { AiLogin.login(no, pwd) }
        token = r.token
        consoleToken = r.consoleToken
        cookie = r.cookieHeader
        if (r.token.isNotBlank()) Prefs.setAiWebToken(ctx, r.token)
        if (r.consoleToken.isNotBlank()) Prefs.setAiConsoleToken(ctx, r.consoleToken)
        if (r.appCode.isNotBlank()) {
            // 站点默认应用码要落盘：发消息那边必须与换票用同一个（否则 400）
            appCode = r.appCode
            Prefs.setAiAppCode(ctx, r.appCode)
        }
        // WebVPN 网关的会话（非校园网时改走它；2026-12-01）
        if (r.webVpnCookie.isNotBlank()) Prefs.setAiWebVpnCookie(ctx, r.webVpnCookie)
        if (r.ok) {
            loginNote = "登录成功，可以问了。"
            return true
        }
        // 失败时把逐跳记录摆出来：说清是哪一跳断的（CAS 没认 / Dify 不认票 / callback 500）
        val why = r.why + if (r.diag.isEmpty()) "" else "\n逐跳：" + r.diag.takeLast(6).joinToString("\n")
        // 密码直登这条路在手机上常被 CAS 拒（只回 JSESSIONID）；但教务登录是成功的，
        // 罐里有 CASTGC —— 用它去要 chat 的票（2026-12-01，与电脑探针同一套）
        val cookies = runCatching {
            vm.sessions.session(vm.ui.accountId)?.cookieJar?.allCookieHeader().orEmpty()
        }.getOrDefault("")
        if (cookies.isNotBlank()) {
            val byCookie = withContext(Dispatchers.IO) { AiLogin.loginByCookies(cookies) }
            if (byCookie.ok) {
                token = byCookie.token
                consoleToken = byCookie.consoleToken
                Prefs.setAiWebToken(ctx, byCookie.token)
                Prefs.setAiConsoleToken(ctx, byCookie.consoleToken)
                loginNote = "已用教务会话登录工大 AI。"
                return true
            }
        }
        loginNote = why
        return r.ok
    }

    fun login() {
        if (busy) return
        sideBusy = true
        scope.launch {
            loginNow()
            sideBusy = false
        }
    }

    /**
     * **每次进入工大 AI 页面自动重新登录一次**（2026-12-01 用户要求）。
     *
     * 为什么不能只靠"票还在就继续用"：Dify 的票有时效，过期的表现不是报错，而是**发消息没反应/被拦**，
     * 用户就得自己找「重登」。这里进页面就先静默刷一次：
     * - 有保存的学号密码 → 直接换新票（成功后状态行写「已自动重新登录」）；
     * - 没有保存的密码 → **不动**（不弹窗打断），只把状态行写成"用着旧票，过期了点重登"。
     */
    // **可见才登录**（2026-12-02）：Tab 常驻后 AI 页在应用启动时就已组合，
    // 不加这道闸就会在用户还没打开 AI 页时替他去登录。
    val pageVisible = LocalPageVisible.current
    var didAutoLogin by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(pageVisible) {
        if (!pageVisible || didAutoLogin) return@LaunchedEffect
        didAutoLogin = true
        if (busy || sideBusy) return@LaunchedEffect
        // 密码可能存在 SecureStore（按学号）或凭据库（按账号 id），这里**不自己判断有没有**，
        // 直接交给 loginNow —— 它自己会在真没有时给出"去哪存密码"的说明
        sideBusy = true
        // 静默刷票：**成功不吭声**（2026-12-03 用户抱怨「每次进来都弹一条」），
        // 失败才说话 —— 那才需要用户动手。
        val ok = loginNow()
        sideBusy = false
        if (!ok && loginNote.isBlank()) loginNote = "自动刷票没成功，可能要用「重登」换一张"
    }


    /**
     * **新建一个会话**（2026-12-01 修「无法创建新会话」）。
     *
     * 以前「＋」只把 `conversation` 置空、**消息一条都不清**，看着就像没反应。
     * 现在：清空当前消息、清空上下文 id、清空附件，旧的那条仍在「会话列表」里。
     */
    fun newConversation() {
        // **上下文一起清**（2026-12-02）：以前只清 messages 与 conversation，
        // 轨迹、待发提问、排队消息、选择题、清理计划都还挂着 —— 新会话里会突然冒出上一条的残留。
        runCatching { com.haut.assistant.ai.AgentHud.cancel(ctx) }
        // 先记下原来那条的 key：清空 conversation 之后再算 qKey() 就变成空串了，
        // 队列/暂停位会清到"新会话"上，老会话的残留反而留着（2026-12-02 修）
        val oldConv = conversation.ifBlank { runConv }
        conversation = ""
        Prefs.setAiCurrentConversation(ctx, "")
        runConv = ""
        pauseMap[oldConv] = false
        busyMap[oldConv] = false
        cont = null
        askConfirm = null
        askChoice = null
        phonePlan = null
        plan = null
        picked = emptySet()
        queueOf(oldConv).clear()
        pending = ""
        trace = emptyList()
        busy = false
        sideBusy = false
        paused = false
        messages.clear()
        attached = emptyList()
        loginNote = "新会话：上下文、排队、轨迹都清空了。之前的记录在左上角「会话列表」里。"
    }

    /**
     * **从某条消息另开一条会话**（2026-12-02 A3）。
     *
     * 只复制**本机**记录到这条新会话（云端没有它 —— 服务端不提供 fork 接口，
     * 这里也不假装有：新会话发第一条时服务端会建一条新的）。
     */
    /** 删一条会话：远端 + 本机（两处入口都走它）。 */
    fun deleteConversationEverywhere(c: com.haut.assistant.ai.Conversations.Item) {
        if (isBusy(c.id)) {
            loginNote = "这一条正在回答：先停止再删。"
            return
        }
        scope.launch {
            val okRemote = withContext(Dispatchers.IO) {
                if (c.id.isBlank()) false
                else AiChat.deleteConversation(token, consoleToken, c.id, appCode)
            }
            loginNote = when {
                c.id.isBlank() -> "本机会话已删（还没同步过远端）"
                okRemote -> "远端与本机都删掉了"
                else -> "远端没删掉（票过期？），本机已清"
            }
        }
        val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
        Prefs.setAiMessages(
            ctx,
            com.haut.assistant.ai.ConvStore.encode(all.filterNot { it.conv == c.id })
        )
        chatMeta = chatMeta - c.id
        Prefs.setChatMeta(ctx, com.haut.assistant.ai.ChatMeta.encode(chatMeta))
        Prefs.pinClear(ctx, c.id)
        Prefs.setConvPrompt(ctx, c.id, "")
        convs = com.haut.assistant.ai.Conversations.remove(convs, c)
        Prefs.setAiConversations(ctx, com.haut.assistant.ai.Conversations.encode(convs))
        if (conversation == c.id) newConversation()
    }

    /** 置顶/取消置顶：本机立刻生效，云端 `pin/unpin` 异步同步（2026-12-03）。 */
    fun togglePinEverywhere(c: com.haut.assistant.ai.Conversations.Item) {
        val want = !(chatMeta[c.id]?.pinned ?: false)
        chatMeta = com.haut.assistant.ai.ChatMeta.togglePin(chatMeta, c.id)
        Prefs.setChatMeta(ctx, com.haut.assistant.ai.ChatMeta.encode(chatMeta))
        if (c.id.isBlank()) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                AiChat.pinConversation(token, consoleToken, c.id, want, appCode)
            }
            loginNote = if (ok) (if (want) "已置顶（云端同步了）" else "已取消置顶（云端同步了）")
            else "本机已经改了；云端没同步上（票过期或服务端不收）"
        }
    }

    fun forkFrom(idx: Int) {
        if (conversation.isBlank()) {
            loginNote = "先在一条已有会话里再分支"
            return
        }
        if (isBusy(conversation)) {
            loginNote = "AI 还在回答：先停止再分支"
            return
        }
        val id = com.haut.assistant.ai.ConvKey.fork(System.currentTimeMillis(), convs.map { it.id }.toSet())
        val copied = messages.take(idx + 1)
        val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx)).toMutableList()
        val convMsgs = copied.map { com.haut.assistant.ai.ConvStore.Msg(id, it.who, it.text) }
        Prefs.setAiMessages(ctx, com.haut.assistant.ai.ConvStore.encode(all + convMsgs))
        conversation = id
        runConv = id
        Prefs.setAiCurrentConversation(ctx, id)
        messages.clear()
        messages.addAll(copied)
        loginNote = "已从这里另开一条（" + copied.size + " 条本机记录；云端没有这条分支）"
    }

    /** 把本机存的那段轨迹文本解回 Step 列表（认不出的行直接跳过，不编）。 */
    fun stepsOf(raw: String): List<com.haut.assistant.ai.AgentTrace.Step> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\u0003").mapNotNull { seg ->
            val i = seg.indexOf('|')
            if (i <= 0) null
            else {
                val kind = runCatching {
                    com.haut.assistant.ai.AgentTrace.Kind.valueOf(seg.substring(0, i))
                }.getOrNull() ?: return@mapNotNull null
                val rest = seg.substring(i + 1)
                // 第三段是详情（2026-12-04）；老记录只有两段，读出来 detail 为空，不影响
                val bar = rest.indexOf('|')
                val text = if (bar < 0) rest else rest.substring(0, bar)
                val detail = if (bar < 0) "" else rest.substring(bar + 1)
                com.haut.assistant.ai.AgentTrace.Step(kind, text, detail = detail)
            }
        }
    }

    /**
     * **一键重建上下文**（2026-12-04 用户要求）。
     *
     * 服务端那边会话坏掉时（id 还在但历史读不到、票换了人、用户在网页上删了），
     * 那个 id 是死的：接着发只会一遍遍踢空。这里在**本机新开一条**，把这条会话的记录抄过去，
     * 然后切到新会话 —— 下一句发出去时会带上本机那几轮当「上文」（`AiText.contextBlock`），
     * 模型接得上话；等这一轮拿到新的服务端 id，又回到正常的会话记忆。
     *
     * **故意不去问服务端**（拉历史 / 改名都跳过）：那条会话本来就读不到，
     * 多打一次只会多等一次、多刷一条「服务端读不到」的提示。
     */
    fun rebuildContext(item: com.haut.assistant.ai.Conversations.Item) {
        val plan = com.haut.assistant.ai.Rebuild.plan(
            item.display, System.currentTimeMillis(), convs.map { it.id }.toSet()
        )
        val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
        val copied = all.filter { it.conv == item.id }.map { it.copy(conv = plan.key) }
        if (copied.isNotEmpty()) {
            Prefs.setAiMessages(ctx, com.haut.assistant.ai.ConvStore.encode(all + copied))
        }
        convs = com.haut.assistant.ai.Conversations.upsert(
            convs,
            com.haut.assistant.ai.Conversations.Item(plan.key, plan.title, System.currentTimeMillis())
        )
        Prefs.setAiConversations(ctx, com.haut.assistant.ai.Conversations.encode(convs))
        conversation = plan.key
        Prefs.setAiCurrentConversation(ctx, plan.key)
        messages.clear()
        for (m in copied.takeLast(120)) {
            messages.add(
                AiBubble(
                    m.who, m.text, trace = stepsOf(m.trace),
                    files = splitFiles(m.files), msgId = m.msgId
                )
            )
        }
        drawerOpen = false
        loginNote = com.haut.assistant.ai.Rebuild.note(copied.size)
    }

    /**
     * **切到某个会话**（2026-12-01 修「切换会话」+「每个会话都要有对话记录」）。
     *
     * 顺序：① 先铺**本机记录**（离线、票过期、被 WAF 拦都看得到）；
     * ② 再问服务端要完整历史（它有工具步骤），拿到了就覆盖本机那份。
     */
    fun openConversation(id: String, title: String = "") {
        // A7：允许在回答过程中切换；这一轮继续跑，结果写回它自己的会话
        if (busy && runConv.isNotBlank() && runConv != id) {
            loginNote = "另一条会话还在回答（切回去能看到进度，点停止可打断）"
        }
        conversation = id
        Prefs.setAiCurrentConversation(ctx, id)
        hydrateRun(id)
        cont = null
        drawerOpen = false
        messages.clear()
        // 本机记录放 IO 读（2026-12-01：主线程 decode 几百行会让切会话顿一下），
        // 而且只铺最近 120 条 —— 再多也是往上翻，界面先要有内容。
        scope.launch {
            val localAll = withContext(Dispatchers.IO) {
                com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx)).filter { it.conv == id }
            }
            if (conversation != id) return@launch   // 切太快了，这一份作废
            for (m in localAll.takeLast(120)) {
                messages.add(
                    AiBubble(
                        m.who, m.text, trace = stepsOf(m.trace),
                        files = splitFiles(m.files), msgId = m.msgId
                    )
                )
            }
            if (localAll.isNotEmpty()) {
                loginNote = if (localAll.size > 120)
                    "本机记录 " + localAll.size + " 条，先显示最近 120 条（正在跟服务端对一下…）"
                else "本机记录 " + localAll.size + " 条（正在跟服务端对一下…）"
            }
        }
        scope.launch {
            val h = withContext(Dispatchers.IO) {
                AiChat.history(token, consoleToken, id, appCode)
            }
            if (h.isEmpty()) {
                loginNote = if (messages.isNotEmpty()) "本机记录 " + messages.size + " 条；服务端这份读不到了。"
                else "这个会话还没有消息。"
                return@launch
            }
            messages.clear()
            for ((q, a) in h.takeLast(120)) {
                val cleanQ = com.haut.assistant.ai.AiText.questionOf(q)
                if (cleanQ.isNotBlank()) messages.add(AiBubble("你", cleanQ))
                if (a.isNotBlank()) messages.add(AiBubble("AI", a))
            }
            // 服务端记录里没有附件（2026-12-03）：按「谁 + 原文」把本机那份文件贴回来，
            // 否则一切会话、图片预览就全没了。只贴附件，不改服务端文本。
            val localNow = withContext(Dispatchers.IO) {
                com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx)).filter { it.conv == id }
            }
            if (localNow.any { it.files.isNotBlank() }) {
                val filesByKey = localNow.filter { it.files.isNotBlank() }
                    .associate { (it.who + "\u0002" + it.text) to splitFiles(it.files) }
                for (i in messages.indices) {
                    val b = messages[i]
                    val f = filesByKey[b.who + "\u0002" + b.text]
                    if (!f.isNullOrEmpty()) messages[i] = b.copy(files = f)
                }
            }
            loginNote = "这个会话共 " + h.size + " 条（服务端）"
        }
    }


    /** 把「还没拿到会话 id 时」记下的本机消息挂到新 id 上（2026-12-01：不然新会话的记录就丢了）。 */
    /**
     * **把本机某个 key 下的消息挂到服务端 id 上**（2026-12-04）。
     *
     * 原来只有「空 key」一种（第一次发消息还没 id）。现在多了 `fork-…` 这种本地分叉：
     * 它带着抄过来的几条消息，第一次真正发出去之后服务端会分配一个真 id ——
     * 不搬的话那几条永远挂在没人认的 key 上，切回去就是「会话空了一半」。
     */
    fun adoptLocal(from: String, to: String) {
        if (to.isBlank()) return
        val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
        if (all.none { it.conv == from }) return
        val fixed = all.map { if (it.conv == from) it.copy(conv = to) else it }
        Prefs.setAiMessages(ctx, com.haut.assistant.ai.ConvStore.encode(fixed))
    }

    /** A7：把消息写进**指定**会话（不一定是当前界面上那条）。 */
    fun saveMsgTo(
        conv: String,
        who: String,
        text: String,
        steps: List<com.haut.assistant.ai.AgentTrace.Step> = emptyList(),
        /** 这条消息带的附件（本机图片副本路径或文件名，2026-12-03）。 */
        files: List<String> = emptyList(),
        /** 这一轮回答的 message_id（点赞/点踩与 TTS 用）。 */
        msgId: String = ""
    ) {
        val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
        // 一段 = `KIND|摘要|详情`（2026-12-04 加第三段：点开看详情用）。
        // 详情里允许有 `|`（只按前两个 `|` 切），但要把段分隔符洗掉，否则整段会被切碎。
        val traceText = steps.joinToString("\u0003") {
            it.kind.name + "|" + com.haut.assistant.ai.AgentTrace.cleanText(it.text) +
                (if (it.detail.isBlank()) "" else "|" + it.detail.replace("\u0003", " ").trim())
        }
        val next = com.haut.assistant.ai.ConvStore.add(
            all,
            com.haut.assistant.ai.ConvStore.Msg(
                conv, who, text, traceText,
                files.take(10).joinToString("\u0002"),
                msgId
            )
        )
        Prefs.setAiMessages(ctx, com.haut.assistant.ai.ConvStore.encode(next))
    }

    /** 把一条消息记进本机对话（换页/重启后还在）。 */
    fun saveMsg(
        who: String,
        text: String,
        steps: List<com.haut.assistant.ai.AgentTrace.Step> = emptyList(),
        files: List<String> = emptyList(),
        msgId: String = ""
    ) {
        saveMsgTo(conversation, who, text, steps, files, msgId)
    }

    /**
     * **朗读一条回答**：只用系统 TTS（2026-12-03 用户要求「仅使用系统 tts 朗读，不使用 api」）。
     *
     * 以前走的是学校的 `/api/text-to-audio`（一边要票、一边要联网，失败还会退回系统朗读），
     * 现在这条 API 整个不要了：点一下「朗读」就交给 [Voice]（多引擎兜底、待念排队、
     * 中文包缺失会如实说原因）。念不出来时用 `Voice.lastError` 说明，不装作念过了。
     *
     * 参数 `msgId` 保留只是为了调用点不用改（新消息才有云端 `message_id`，朗读不再依赖它）。
     */
    fun speakAnswer(text: String, msgId: String) {
        if (text.isBlank()) return
        val ok = Voice.speak(ctx, text)
        if (!ok) {
            val why = com.haut.assistant.ai.Voice.lastError.ifBlank { "系统朗读引擎没就绪" }
            loginNote = "念不出来：$why"
        }
    }

    /** 给一条回答点赞 / 点踩（2026-12-03，云端 `feedbacks`）。 */
    fun sendFeedback(m: AiBubble, rating: String) {
        if (m.msgId.isBlank()) {
            loginNote = "这条没有云端 message_id（老记录），反馈送不上去"
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                AiChat.feedback(token, consoleToken, m.msgId, rating, appCode = appCode)
            }
            loginNote = when {
                ok && rating == "like" -> "已标记「有用」"
                ok -> "已标记「没用」"
                else -> "反馈没送上去（票过期，或服务端不收）"
            }
        }
    }

    /** 把某条消息的附件从「文件名」换成「本机副本路径」（图片缓存完之后调）。 */
    fun replaceMsgFiles(conv: String, who: String, text: String, files: List<String>) {
        val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx)).toMutableList()
        val at = all.indexOfLast { it.conv == conv && it.who == who && it.text == text }
        if (at < 0) return
        all[at] = all[at].copy(files = files.take(10).joinToString("\u0002"))
        Prefs.setAiMessages(ctx, com.haut.assistant.ai.ConvStore.encode(all))
    }

    /**
     * 把**这次要发的图片**复制一份进应用私有目录（2026-12-03「图片附件自动预览」）。
     *
     * 为什么不在气泡里直接存 content://：授权是**这次会话**的，重启或换条会话之后
     * 那个 uri 就读不到了；复制到 `filesDir/ai_img/` 才能让历史消息里的缩略图一直有效。
     * 复制失败就退回原 uri 字符串（能显示就显示，不能显示也不报错）。
     */
    fun cacheOutgoingImages(list: List<Attach>): List<String> {
        val out = ArrayList<String>()
        for (a in list) {
            val u = a.uri
            if (u == null || !com.haut.assistant.ai.AiText.looksLikeImageName(a.name)) {
                out.add(a.name)
                continue
            }
            val ok = runCatching {
                val dir = java.io.File(ctx.filesDir, "ai_img").apply { mkdirs() }
                val f = java.io.File(
                    dir,
                    System.currentTimeMillis().toString() + "_" +
                        a.name.map { if (it.isLetterOrDigit() || it == '.' || it == '_' || it == '-') it else '_' }
                            .joinToString("").take(40)
                )
                ctx.contentResolver.openInputStream(u)?.use { input ->
                    f.outputStream().use { output -> input.copyTo(output) }
                }
                f.absolutePath
            }.getOrNull()
            out.add(ok ?: u.toString())
        }
        return out
    }

    /** 从本机路径/uri 解一张缩略图（列表里画预览用）。 */
    fun thumbOf(path: String, maxPx: Int = 240): android.graphics.Bitmap? = runCatching {
        if (path.startsWith("content://")) {
            ctx.contentResolver.openInputStream(android.net.Uri.parse(path))?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            }
        } else {
            android.graphics.BitmapFactory.decodeFile(path)
        }
    }.getOrNull()

    /**
     * 跑工具循环（最多 [com.haut.assistant.ai.AgentLoop.MAX_ROUNDS] 步）。
     *
     * @param startCarry 前面几步已经拿到的工具结果（用户点「允许」之后续跑时带进来）
     * @param startRound 已经走到第几步
     */
    suspend fun runAgent(q: String, allowTools: Boolean, startCarry: String, startRound: Int, home: String) {
        var myConv = home
        if (startRound == 0 && thinkStart <= 0L) thinkStart = System.currentTimeMillis()
        var round = startRound
        var carry = startCarry
        // **同一个操作重复三次就停**（2026-12-02 提速）：模型卡在「点了没反应」时
        // 会拿一模一样的参数再来一遍，每轮都要等一次完整回答；三步就是几十秒白等。
        // 这里只记「上一次调的是什么」，重复到第三次就直接收尾并说清卡在哪。
        var lastCallKey = ""
        /** 连续同一个工具（不看参数）调了几次：防「同工具转圈」。 */
        var lastToolName = ""
        var sameToolTimes = 0
        // 首字时间（E1）：sendOnce 的读线程回调要写它，所以放在 while 外面
        var firstByteAt = 0L
        var myTrace = traceMap[myConv] ?: emptyList()
        var myPending = ""
        /** 最近一轮的 message_id（循环外也要用：挂到气泡、存本机、朗读）。 */
        var lastMsgId = ""
        // 这一轮 card.show 出来的文件（2026-12-03）：挂到最后的 AI 回答下面
        val cards = ArrayList<String>()
        fun collectCards(call: AgentSpec.Call) {
            if (call.tool != "card.show") return
            val args = runCatching { org.json.JSONObject(call.argsJson) }.getOrNull() ?: return
            for (p in com.haut.assistant.ai.AgentTools.cardPaths(args)) {
                if (!cards.contains(p)) cards.add(p)
            }
        }
        // 每 100ms 把这条会话的进度铺到自己那一份状态上（切走也不影响别的会话）
        val ticker = scope.launch {
            while (true) {
                publishRun(myConv, myTrace, myPending)
                kotlinx.coroutines.delay(100)
            }
        }
        try {
        var sameCallTimes = 0
        // **能力表只注入一次**（2026-12-03 用户要求）：新会话 / 没注过的旧会话 / 隔了 8 条 → 注入；
        // 其它时候只发工具返回和问题，靠 Dify 自带的会话上下文让模型自己带着工具格式走。
        val seedCountNow = Prefs.promptSeedCount(ctx, conversation)
        val seedThisTask = com.haut.assistant.ai.PromptSeed.shouldSeed(
            newConversation = conversation.isBlank(),
            seededOnce = seedCountNow > 0,
            messagesSinceSeed = (seedCountNow - 1).coerceAtLeast(0),
            everyMessage = Prefs.aiInjectEvery(ctx)
        )
        // 「协议已加载」只在这条会话第一次注入时要（B 模式每条重发能力表，但不再反复要回执）
        val needCheck = seedThisTask && (conversation.isBlank() || seedCountNow == 0)
        val prompt = AgentSpec.promptFor(
            modeOf(mode), tierOf(tier), permOf(perm),
            Prefs.agentWorkspaceName(ctx), deep, web, Prefs.agentShellOn(ctx), Prefs.agentAskUser(ctx),
            Prefs.agentSubAgentOn(ctx),
            // **精简提示词**（2026-12-02 提速）：新会话第一轮发全套（教会它格式与能力），
            // 之后（续跑、以及**任何已有会话的追问**）都发精简版 —— 模型已有上下文，
            // 再塞一遍 4 KB 能力表只会把首字拖慢。
            // 快速模式（2026-12-02）：首轮也用精简提示词，少发几千字，首字更快
            // 2026-12-04：默认「每条都注入」，但**只有新会话第一轮发全套**，之后一律精简版
            // （不然每轮 6.4 KB 能力表会把会话记忆挤掉，反而更容易「忘了上文」）。
            slim = !seedThisTask || Prefs.agentFastMode(ctx) ||
                startRound > 0 || carry.isNotBlank() || conversation.isNotBlank(),
            // 管理器里勾掉的工具不写进提示词（2026-12-03）
            disabledTools = Prefs.disabledTools(ctx)
        ) + run {
            // **本会话规则**（2026-12-02 A11）：只对这一条会话生效，不污染全局提示词
            val rule = Prefs.convPrompt(ctx, conversation).trim()
            val fastSuffix = com.haut.assistant.ai.ThinkMode.suffix(
                // 2026-12-03：极速模式默认开，提示词尾巴也要跟着上（以前读的是另一个开关，
                // 默认 false，于是「极速」只省了提示词长度、没让它少写推理）。
                Prefs.agentFastMode(ctx) || Prefs.fastThink(ctx)
            )
            val pins = Prefs.pinned(ctx, conversation)
            val preset = com.haut.assistant.ai.PromptPresetPlan.find(
                com.haut.assistant.ai.PromptPresetPlan.decode(Prefs.promptPresets(ctx)),
                Prefs.activePreset(ctx)
            )
            val goal = com.haut.assistant.ai.PlanStore.decodeGoal(Prefs.goalText(ctx))
            val todos = com.haut.assistant.ai.PlanStore.decodeTodos(Prefs.todos(ctx)).filter { !it.done }.take(6)
            buildString {
                if (rule.isNotEmpty()) append("\n\n【本会话规则（用户设的）】\n").append(rule)
                append(fastSuffix)
                if (preset != null) append("\n\n【提示词预设：").append(preset.name).append("】\n").append(preset.text)
                if (pins.isNotEmpty()) {
                    append("\n\n【长期上下文（用户固定）】\n")
                    for (p in pins) append("· ").append(p).append("\n")
                }
                // 跨天目标与待办（C3/C4）：每轮都带上，模型才知道「还没做完」
                if (goal != null) append("\n\n【当前目标】\n").append(com.haut.assistant.ai.PlanStore.goalLine(goal)).append("\n")
                if (todos.isNotEmpty()) {
                    append("\n【没做完的待办】\n")
                    for (t in todos) append("· ").append(com.haut.assistant.ai.PlanStore.todoLine(t)).append("\n")
                }
            }
        }
        // **本机上文**（2026-12-04）：会话 key 不是服务端真 id 时（`fork-…`、或者服务端
        // 那边已经没有这条会话），服务端上下文是空的 —— 模型看用户就是「这是第一句」。
        // 把本机最近几轮压成一段随第一轮发过去，等这一轮回来拿到真 id，后面就恢复走服务端记忆。
        val carriedCtx = if (looksServerConvId(myConv)) "" else
            com.haut.assistant.ai.AiText.contextBlock(
                com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
                    .filter { it.conv == myConv }
                    .map { it.who to it.text }
            )
        var finalAnswer = ""
        var done = false
        // 步骤浮窗（2026-12-01）：从第 1 步开始就让它显示「AI 在干什么」
        // 浮窗上的「×」= 取消这次任务，所以每轮都要清一下标记、并且每步开头问一次
        // 只有「从零开始」那一轮才重置浮窗；用户点「允许」之后的续跑要接着数步数
        // （以前每轮都 start 一次，于是浮窗永远停在第 1 步）
        if (startRound == 0) {
            com.haut.assistant.ai.AgentHud.beginRun()
            com.haut.assistant.ai.AgentHud.start(ctx, q)
        }
        var stopped = false
        var relogged = false
        val fastMode = Prefs.fastThink(ctx)
        while (com.haut.assistant.ai.AgentLoop.canContinue(round) &&
            round < com.haut.assistant.ai.ThinkMode.maxRounds(fastMode)
        ) {
            if (com.haut.assistant.ai.AgentHud.isCancelled()) {
                stopped = true
                break
            }
            // 「暂停思考」（2026-12-01）：在两步之间停住，不取消任务。
            // 只在工具边界停 —— 正在飞的那次请求不硬掐，掐了会留下半截状态。
            while ((pauseMap[myConv] == true) && !com.haut.assistant.ai.AgentHud.isCancelled()) {
                kotlinx.coroutines.delay(200)
            }
            if (com.haut.assistant.ai.AgentHud.isCancelled()) {
                stopped = true
                break
            }
            round++
            val query = (if (round == 1 && seedThisTask) {
                // 把真正注入的这段留一份（设置里能预览）+ 打一条日志（用户要求"输出一次"）
                Prefs.setLastInjectPrompt(ctx, prompt)
                android.util.Log.d("PromptInject", prompt)
                prompt + (if (needCheck) com.haut.assistant.ai.PromptSeed.checkInstruction() else "")
            } else "") + (if (carry.isBlank()) "" else "\n\n[工具返回]\n" + carry) +
                (if (carriedCtx.isBlank() || round > 1) "" else "\n\n" + carriedCtx) +
                "\n\n[用户问题]\n" + q
            // **记下这一轮实际发了多少字**（2026-12-04 用户要求：设置里要能看到）。
            // 四段分开记：能力表 / 工具返回 / 本机上文 / 用户这句话 —— 只记总数的话，
            // 「为什么这么慢」就无从查起。写失败也不许影响发送。
            runCatching {
                Prefs.setPromptSizes(
                    ctx,
                    com.haut.assistant.ai.PromptSize.encode(
                        com.haut.assistant.ai.PromptSize.of(
                            if (round == 1 && seedThisTask) prompt else "",
                            carry,
                            if (carriedCtx.isBlank() || round > 1) "" else carriedCtx,
                            q
                        ),
                        System.currentTimeMillis()
                    )
                )
            }
            // 一进入"想"就拉起浮窗（2026-12-01 用户要求：思考中切后台也要能看见）
            com.haut.assistant.ai.AgentHud.start(ctx, q.take(40))
            val sink = com.haut.assistant.ai.StreamSink(intervalMs = 80, minChars = 20)
            val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
            suspend fun sendOnce(online: String): com.haut.assistant.ai.AiChat.Result = withContext(Dispatchers.IO) {
                val mode = Prefs.aiVpnMode(ctx)
                // 网关会话没落盘时（老版本登录过、或登录发生在别处），退回用这次的 Cookie 罐：
                // 电脑端实测经网关能通的那次，Cookie 头里就是整罐
                val vpnCookie = Prefs.aiWebVpnCookie(ctx).ifBlank { cookie }
                // **`fork-…` 这种本机 key 不许当 conversation_id 发**（2026-12-04）：
                // 发过去服务端认不出，等于每轮都开新会话 —— 表现就是「上下文全丢」。
                val convForServer = com.haut.assistant.ai.ConvKey.serverIdFor(myConv)
                AiChat.send(
                    token, cookie, query, convForServer,
                    sentFiles + shotFiles,
                    consoleToken, online, appCode,
                    vpn = (mode == "always" && vpnCookie.isNotBlank()), vpnCookie = vpnCookie,
                    // 上一轮回答的 message_id（2026-12-03 照抓包对齐协议）：
                    // 带上它服务端才认「这是同一条分支」，上下文更稳、也少一次重建。
                    parentMessageId = Prefs.aiParentMsg(ctx, convForServer),
                    // 文件名决定 files[].type（图片是 image、其它是 document）；截屏按 png 算
                    fileNames = sentNames + List(shotFiles.size) { "截屏.png" },
                    // **深度思考**（2026-12-01）：Dify 的 agent_thought 以前被整条丢掉，
                    // 所以界面上看不到"它在想什么"。现在实时写成 think/tool/result 步骤。
                    onThought = { kind, text ->
                        // **思考写状态统一切到主线程**（2026-12-02 修「思考内容消失」）：
                        // 这个回调来自 OkHttp 的读线程，而工具循环在主线程也会写 `trace`；
                        // 两边各拿一份旧列表去加，后写的把先写的**整段盖掉** —— 表现就是
                        // 「跑着跑着一轮思考没了」。主线程串行化之后不会再丢。
                        mainHandler?.post {
                            myTrace = if (kind == "NODE") {
                                com.haut.assistant.ai.AgentTrace.node(myTrace, text)
                            } else {
                                val k = when (kind) {
                                    "TOOL" -> com.haut.assistant.ai.AgentTrace.Kind.TOOL
                                    "RESULT" -> com.haut.assistant.ai.AgentTrace.Kind.RESULT
                                    else -> com.haut.assistant.ai.AgentTrace.Kind.THINK
                                }
                                // 模型给的原文整段留进 detail（思考只有 160 字摘要，点开看全文）
                                com.haut.assistant.ai.AgentTrace.add(
                                    myTrace, com.haut.assistant.ai.AgentTrace.Step(k, text, detail = text)
                                )
                            }
                        }
                    }
                ) { d ->
                    // 增量攒够/到点才更新一次界面（2026-12-01：以前每个 delta 都写状态，
                    // 每秒几十次重组 + 每次重启自动滚动，看起来就是一卡一卡）
                    // 只把合并后的全文丢进一个 StateFlow（线程安全），由主线程的收集器写进状态
                    // Compose 的 state 写入本身线程安全；这里的关键是**频率**已经降到 ~16 次/秒
                    sink.push(d, System.currentTimeMillis())?.let { text ->
                        // 从 OkHttp 读线程 post 到主线程再写状态（2026-12-01）：
                        // Compose 状态允许跨线程写，但每次都会走快照应用，压在读线程上容易抖
                        if (firstByteAt <= 0L) firstByteAt = System.currentTimeMillis()
                        // 应用在后台时不往界面写流式草稿（2026-12-02）：用户看不见，
                        // 每 60ms 一次重组纯属白烧电；回答最后仍会整段落进消息列表。
                        if (com.haut.assistant.core.AppVisible.inForeground) {
                            mainHandler?.post { myPending = text }
                        }
                    }
                }
            }
            // **上下文预算**（2026-12-02 A1/A2）：本地部署不算钱，但窗口照样有上限。
            // 用到 70% 就把较早的工具结果压成「关键行 + 最近一段」，并把占用写进状态栏。
            run {
                val budget = com.haut.assistant.ai.ContextPlan.budget(
                    promptChars = prompt.length + q.length,
                    carryChars = carry.length,
                    maxChars = Prefs.modelMaxChars(ctx)
                )
                ctxNote = budget.text()
                if (budget.shouldCompress && carry.isNotBlank()) {
                    val before = carry.length
                    carry = com.haut.assistant.ai.ContextPlan.compress(carry, Prefs.modelMaxChars(ctx) / 3)
                    myTrace = com.haut.assistant.ai.AgentTrace.add(
                        myTrace,
                        com.haut.assistant.ai.AgentTrace.Step(
                            com.haut.assistant.ai.AgentTrace.Kind.THINK,
                            "上下文用到 " + budget.percent + "%，已压缩较早结果（" + before + " → " + carry.length + " 字）"
                        )
                    )
                }
            }
            firstByteAt = 0L
            val roundStart = System.currentTimeMillis()
            var r = sendOnce(if (Prefs.agentWebSearch(ctx)) "是" else "否")
            // **注入结果校验**（2026-12-03）：模型照约回一行 ```inject {"ok":true}``` 就算通过；
            // 回不回执都删掉这个块，并把这轮标记成「已注入」（之后不再发能力表）。
            val convForSeed = r.conversationId.ifBlank { conversation }
            // 「协议已加载」是协议产物，**不管这一轮注没注入都要删**（2026-12-03 实测：
            // 同一会话的第二条回答模型又写了一遍，而旧代码只在注入轮里 strip）。
            if (r.ok) r = r.copy(answer = com.haut.assistant.ai.PromptSeed.stripCheck(r.answer))
            if (r.ok && seedThisTask) {
                val checked = needCheck && com.haut.assistant.ai.PromptSeed.verified(r.answer)
                if (convForSeed.isNotBlank()) Prefs.setPromptSeedCount(ctx, convForSeed, 1)
                if (needCheck) {
                    // **别把回执 JSON 摆到界面上**（2026-12-03 模拟器实测发现）：
                    // 那是一行 `{"injected":true,…}`，用户看不懂，还会把会话 id 露出来。
                    // JSON 仍然落在本机偏好里备查；这里只说人话。
                    loginNote = if (checked) "已注入「智能体规范」，模型回了确认"
                    else "规范已发出，但模型这次没回确认"
                }
            } else if (r.ok && convForSeed.isNotBlank()) {
                Prefs.bumpPromptSeed(ctx, convForSeed)
            }
            liveTaskId = r.taskId
            if (r.sources.isNotEmpty()) lastSources = r.sources
            // 把合并器里还没吐的字补上（否则最后几个字要等下一轮）
            sink.finish().let { if (it.isNotEmpty()) myPending = it }
            // **联网模式自动关掉**（2026-12-01 用户要求「若显示限制」）：被网关拦（WAF）或者报限流/额度时，
            // 联网检索是最容易被判成异常的那个因素。关掉它、把开关也同步关掉，然后**重试一次**。
            val limited = r.waf || r.why.contains("限流") || r.why.contains("限制") ||
                r.why.contains("额度") || r.why.contains("频繁")
            if (!r.ok && limited && Prefs.agentWebSearch(ctx)) {
                Prefs.setAgentWebSearch(ctx, false)
                web = false
                loginNote = "这次的失败像被限制（" + r.why.take(24) + "…）：已自动关掉联网模式，再试一次。"
                myTrace = com.haut.assistant.ai.AgentTrace.add(
                    myTrace, com.haut.assistant.ai.AgentTrace.Step(
                        com.haut.assistant.ai.AgentTrace.Kind.THINK,
                        "被限制 → 自动关闭联网模式后重试"
                    )
                )
                myPending = ""
                r = sendOnce("否")
            }
            // 记住这一轮回答的 message_id，下一轮作为 parent_message_id 带上
            if (r.messageId.isNotBlank()) {
                lastMsgId = r.messageId
                Prefs.setAiParentMsg(ctx, r.conversationId.ifBlank { myConv }, r.messageId)
            }
            if (r.conversationId.isNotBlank()) {
                // **把这轮之前记在本机 key 名下的消息挂到真 id 上**（2026-12-04）。
                // 本地 key 有两种：`""`（这一轮发出去时还没有 id）与 `fork-…`（从某条
                // 消息另开一条）。它们都不是服务端的会话，消息只存在本机这个名字下；
                // 拿到真 id 后不搬，切回去就是「会话空了一半」，再发下一轮又对不上。
                val localKey = conversation.ifBlank { myConv }
                if (localKey != r.conversationId && !looksServerConvId(localKey)) {
                    adoptLocal(localKey, r.conversationId)
                }
                if (myConv != r.conversationId) {
                    // 把忙/步骤/草稿/排队搬到真 id（2026-12-03：不搬就会「新会话永远在忙」，
                    // 或者反过来——这一轮跑在旧 id 上，界面却已经换到新 id，底部冒一句
                    // 「另一条会话答完了」，答案落在看不见的地方）。
                    rekeyRun(myConv, r.conversationId)
                    if (conversation.isNotBlank() && conversation != myConv &&
                        conversation != r.conversationId
                    ) rekeyRun(conversation, r.conversationId)
                    myConv = r.conversationId
                }
                runConv = r.conversationId
                conversation = r.conversationId
                Prefs.setAiCurrentConversation(ctx, r.conversationId)
                convs = com.haut.assistant.ai.Conversations.upsert(
                    convs,
                    com.haut.assistant.ai.Conversations.Item(
                        r.conversationId,
                        com.haut.assistant.ai.Conversations.titleOf(q),
                        System.currentTimeMillis()
                    )
                )
                Prefs.setAiConversations(ctx, com.haut.assistant.ai.Conversations.encode(convs))
            }
            if (!r.ok) {
                // **用户按了「停止」**（2026-12-02）：这不是失败，别弹红色报错。
                // 把已经收到的半截回答当成一条正常回答落地，然后如实说「你叫停的」。
                if (r.stopped) {
                    finalAnswer = r.answer
                    stopped = true
                    break
                }
                // **附件 id 上游不认**（2026-12-02 修用户截图里的
                // HTTP 400 invalid_param: Invalid upload file id）：
                // 票/会话都可能是好的，坏的是那个 file id（传过期了、被清了、或者类型不对）。
                // 处理办法：**去掉附件重发一次**，并把「附件没带上」说清楚 —— 别让用户以为图传上去了。
                if (sentFiles.isNotEmpty() && r.why.contains("upload file", true)) {
                    myTrace = com.haut.assistant.ai.AgentTrace.add(
                        myTrace, com.haut.assistant.ai.AgentTrace.Step(
                            com.haut.assistant.ai.AgentTrace.Kind.THINK,
                            "上游不认这几个附件 id，去掉附件重发一次"
                        )
                    )
                    messages.add(
                        AiBubble("系统", "附件没被上游接受（" + r.why.take(80) + "）。这次先不带附件重发，文字照样能问。")
                    )
                    sentFiles = emptyList()
                    sentNames = emptyList()
                    myPending = ""
                    r = sendOnce(if (Prefs.agentWebSearch(ctx)) "是" else "否")
                    if (r.ok) {
                        // 重发成功：继续往下走（下面的工具解析照常）
                    } else if (r.stopped) {
                        finalAnswer = r.answer
                        stopped = true
                        break
                    }
                }
            }
            if (!r.ok) {
                // 凭据过期（401/403）先自己重登一次再重试这一步（2026-12-01 真机上踩到：
                // 偏好里存着上一版留下的旧票，发第一条就 403，用户只看到「凭据过期了」）。
                // 只自动重登一次：再失败就如实报，不陷入「登录—失败—登录」的循环。
                if (r.needLogin && !relogged) {
                    relogged = true
                    myTrace = com.haut.assistant.ai.AgentTrace.add(
                        myTrace, com.haut.assistant.ai.AgentTrace.Step(
                            com.haut.assistant.ai.AgentTrace.Kind.THINK, "票被服务端拒了，先自动重登一次再试"
                        )
                    )
                    val okAgain = loginNow()
                    if (okAgain) continue
                }
                // 失败必须看得见：直接作为一条系统消息挂在对话里（2026-11-30）
                com.haut.assistant.ai.AgentHud.done(ctx, r.why, false)
                messages.add(AiBubble("系统", ("发不出去：" + r.why)))
                messages.add(AiBubble("AI（失败）", r.why))
                if (r.needLogin) {
                    token = ""; cookie = ""
                    loginNote = "凭据过期了，点上面的「重新登录」。"
                } else if (r.waf) {
                    // WAF 拦截：票是好的，别让用户白重登（2026-12-01 真机 debug 包查明）
                    loginNote = "这次被学校网关（WAF）拦了，不是票的问题。等十几秒再发，或换个网络。"
                }
                myPending = ""; setBusyFor(myConv, false); return
            }
            val allowed = if (allowTools) {
                AgentSpec.availableTools(
                    modeOf(mode), tierOf(tier), permOf(perm),
                    Prefs.agentShellOn(ctx), Prefs.agentAskUser(ctx), Prefs.agentSubAgentOn(ctx),
                    disabledDomains = Prefs.disabledToolDomains(ctx),
                    disabledTools = Prefs.disabledTools(ctx)
                )
            } else emptyList()
            // 一次把回答里所有调用都解析出来（2026-12-01）：等这段回答**流完**再动手，
            // 多个操作按顺序做完再进下一轮，不再一轮只做一件。
            val calls = if (allowed.isEmpty()) emptyList() else AgentSpec.parseCalls(r.answer, allowed)
            if (calls.isEmpty()) {
                // 没有工具调用：看看模型有没有**显式**声明一份操作计划（```plan 围栏）。
                // 2026-12-03 用户要求「只有 AI 决定是操作时才询问」：
                // 不再用"问题里有没有签到/打开"这类关键词去猜；模型不写围栏就不弹任何确认卡，
                // 真的写了写操作工具时，执行那一步仍会单独弹「允许这一步？」。
                val planSteps = com.haut.assistant.ai.AgentPlan.parse(r.answer)
                val planIsOperation = com.haut.assistant.ai.AgentPlan.isOperationPlan(r.answer, allowed)
                val trustMode = permOf(perm) == AgentSpec.Permission.TRUST
                if (planSteps.isNotEmpty() && planIsOperation && !trustMode) {
                    phonePlan = planSteps
                    // 计划同样留痕（2026-12-01）
                    val planRecord = "🗒 执行计划：\n" +
                        planSteps.withIndex().joinToString("\n") { (i, s2) -> (i + 1).toString() + ". " + s2 }
                    messages.add(AiBubble("AI", planRecord))
                    saveMsg("AI", planRecord)
                    finalAnswer = r.answer
                    // 用户点「开始执行」后从这里续跑，carry 里带上已确认的计划
                    cont = com.haut.assistant.ai.AgentLoop.Continuation(
                        q,
                        com.haut.assistant.ai.AgentLoop.carryOf(
                            carry, "[用户已确认计划]\n" + com.haut.assistant.ai.AgentPlan.format(planSteps)
                        ),
                        round - 1, allowTools
                    )
                    myPending = ""
                    setBusyFor(myConv, false)
                    loginNote = "这是我的手动作计划，确认后我开始一步步做。"
                    return
                }
                // **完全信任下「不拦人」但不能「不动手」**（2026-12-02 修用户报的
                // 「完全信任模式不会执行任何操作」）：以前这里只是 `!trustMode` 挡住了确认卡，
                // 然后直接 `done = true; break` —— 计划摆出来就结束了，一步都没做。
                // 现在把计划并进 carry、当作用户已确认，**接着往下跑**（下一轮模型就会调工具）。
                // **完全信任下也要认「这真是操作计划」**（2026-12-03 真账号实测）：
                // 以前这里只看「抠出了编号步骤」，于是「证明根号2是无理数」那种 1./2./3. 的
                // 解题步骤也被当成计划，模型不调工具 → 再来一轮 → 又是同一段编号，
                // 用户看到的就是「思考卡住、步骤一直重复」（用户图 4/5）。
                if (planSteps.isNotEmpty() && planIsOperation && trustMode) {
                    val planRecord = "🗒 执行计划（完全信任，直接开始）：\n" +
                        planSteps.withIndex().joinToString("\n") { (i, s2) -> (i + 1).toString() + ". " + s2 }
                    messages.add(AiBubble("AI", planRecord))
                    saveMsg("AI", planRecord)
                    myTrace = com.haut.assistant.ai.AgentTrace.add(
                        myTrace, com.haut.assistant.ai.AgentTrace.Step(
                            com.haut.assistant.ai.AgentTrace.Kind.THINK, "完全信任：计划不再等确认，直接开始执行"
                        )
                    )
                    carry = com.haut.assistant.ai.AgentLoop.carryOf(
                        carry,
                        "[用户已确认计划，直接执行]\n" + com.haut.assistant.ai.AgentPlan.format(planSteps) +
                            "\n从现在开始**真的调工具**一步步做，别只把计划再说一遍。"
                    )
                    myPending = ""
                    continue
                }
                finalAnswer = r.answer
                done = true
                break
            }
            // **这一轮的过程回答也留一条**（2026-12-02 修「多步对话只保留最后一次」）：
            // 中间几轮的说明以前只活在 `pending` 里，下一轮开始就被清掉，用户只看到最后一段。
            // 现在把它的前 300 字记进轨迹（展开步骤能看到），最终答案仍然只留最后一条气泡。
            run {
                val end = System.currentTimeMillis()
                val ttfb = if (firstByteAt > 0) firstByteAt - roundStart else 0L
                latencyNote = "首字 " + (ttfb / 1000.0).toString().take(4) + "s · 本轮 " +
                    ((end - roundStart) / 1000.0).toString().take(4) + "s"
            }
            val roundText = r.answer.trim()
            if (roundText.isNotEmpty()) {
                val brief = if (roundText.length <= 300) roundText else roundText.take(300) + "…"
                myTrace = com.haut.assistant.ai.AgentTrace.add(
                    myTrace, com.haut.assistant.ai.AgentTrace.Step(
                        com.haut.assistant.ai.AgentTrace.Kind.THINK,
                        "第 " + round + " 轮：" + com.haut.assistant.ai.AgentTrace.cleanText(brief)
                    )
                )
            }
            // **一切动作都是「看一步 → 决策一步」**（2026-12-01 用户要求扩到全部）：
            // 一轮只执行第一个调用，其余丢掉 —— 下一轮模型带着刚发生的结果重新决策。
            val call = calls.first()
            val callKey = call.tool + "|" + call.argsJson
            if (callKey == lastCallKey) sameCallTimes++ else { lastCallKey = callKey; sameCallTimes = 0 }
            // **同一个工具连着调三次就停**（2026-12-03）：参数可能每次都不一样
            // （分页/活动 id），只比 argsJson 挡不住「signList 转圈」这种循环。
            if (call.tool == lastToolName) sameToolTimes++ else {
                lastToolName = call.tool
                sameToolTimes = 0
            }
            if (sameToolTimes >= 2) {
                carry = com.haut.assistant.ai.AgentLoop.carryOf(
                    carry, "工具 " + call.tool + " 已经连续调用三次仍没进展，停下"
                )
                finalAnswer = "这一步卡在「" + call.tool + "」上了：连续三次调用都没推进，" +
                    "再转下去只会更慢。把已经拿到的结果先给你，换一种问法或告诉我具体要找哪一条。"
                myTrace = com.haut.assistant.ai.AgentTrace.add(
                    myTrace, com.haut.assistant.ai.AgentTrace.Step(
                        com.haut.assistant.ai.AgentTrace.Kind.ERROR, "同一工具连续三次，停止"
                    )
                )
                break
            }
            if (sameCallTimes >= 2) {
                // 第三次还是同一个调用：别再花钱等它重试，如实收尾
                carry = com.haut.assistant.ai.AgentLoop.carryOf(
                    carry, "同一个操作已经重复三次了，停下；把结果和卡点告诉用户"
                )
                finalAnswer = "这一步卡在同一个操作上了（" + call.tool + " 重复了三次都没推进），先停在这儿。" +
                    "你看一眼屏幕上的实际情况，或者告诉我换个办法。"
                myTrace = com.haut.assistant.ai.AgentTrace.add(
                    myTrace, com.haut.assistant.ai.AgentTrace.Step(
                        com.haut.assistant.ai.AgentTrace.Kind.ERROR, "同一操作重复三次，停止"
                    )
                )
                break
            }
            // 先把模型这一步的计划记下来（那是它的「思考」），再记「正在调什么」
            val plan = com.haut.assistant.ai.AgentTrace.planTextOf(r.answer)
            if (plan.isNotBlank()) {
                com.haut.assistant.ai.AgentHud.think(ctx, plan)
                myTrace = com.haut.assistant.ai.AgentTrace.add(
                    myTrace, com.haut.assistant.ai.AgentTrace.Step(
                        com.haut.assistant.ai.AgentTrace.Kind.THINK, plan
                    )
                )
            }
            myTrace = com.haut.assistant.ai.AgentTrace.add(
                myTrace, com.haut.assistant.ai.AgentTrace.Step(
                    com.haut.assistant.ai.AgentTrace.Kind.TOOL,
                    com.haut.assistant.ai.AgentLoop.stepHead(round) + " " + call.tool + " · " +
                        AgentSpec.progressText(call.tool).removePrefix("正在").removeSuffix("…"),
                    // 点开看这次到底带了什么参数（2026-12-04）
                    detail = "工具：" + call.tool + "\n入参：" + call.argsJson
                )
            )
            val tool = allowed.first { it.name == call.tool }
            // AI 追问 / 给选项（2026-12-01 用户要求，可在设置里关）：不执行工具，
            // 弹一张卡等用户点，选完把「用户选择了：…」并进 carry 继续下一步。
            if (call.tool == "ask.user") {
                val ask = AgentSpec.parseAsk(call.argsJson)
                if (ask == null) {
                    carry = com.haut.assistant.ai.AgentLoop.carryOf(
                        carry, "ask.user 没问成：要给 question 与至少 2 个 options，这次跳过"
                    )
                    continue
                }
                askChoice = ask
                // **提问之前说到一半的话先落进对话**（2026-12-03 用户报「一问就把思考和结果替换掉」）：
                // 以前这里只清 `myPending`，模型在调用 ask.user 之前写的那段说明（往往是结论、
                // 或「我需要先确认…」的理由）就整段消失了。现在先存成一条 AI 消息，再清流式缓冲。
                val partialBeforeAsk = myPending.trim()
                if (partialBeforeAsk.isNotBlank() &&
                    com.haut.assistant.ai.AiText.plainAnswer(partialBeforeAsk).isNotBlank()
                ) {
                    messages.add(AiBubble("AI", partialBeforeAsk))
                    saveMsg("AI", partialBeforeAsk)
                }
                // **决策也要留痕**（2026-12-01 用户要求「决策/选择框卡片全部保留记录」）：
                // 把「问题 + 选项」作为一条 AI 消息写进对话与本机记录，选完再追加「你：<选项>」。
                // 这样翻历史时能看到"当时问了什么、我选了哪个"，而不是只剩最后一次选择。
                val askRecord = "❓ " + ask.question + "\n" + ask.options.joinToString("\n") { "· " + it }
                messages.add(AiBubble("AI", askRecord))
                saveMsg("AI", askRecord)
                cont = com.haut.assistant.ai.AgentLoop.Continuation(q, carry, round - 1, allowTools)
                com.haut.assistant.ai.AgentHud.waitConfirm(ctx, "等你选一个选项", conversation)
                myPending = ""
                setBusyFor(myConv, false)
                return
            }
            com.haut.assistant.ai.AgentHud.tool(ctx, round, AgentSpec.progressText(call.tool))
            if (AgentSpec.needsConfirm(tool, permOf(perm))) {
                com.haut.assistant.ai.AgentHud.waitConfirm(ctx, AgentSpec.progressText(call.tool), conversation)
                // 操作手机的确认**画在当前页面上**（2026-12-01 用户要求）：用户此刻看的是微信/设置，
                // 本应用里的对话框他根本看不见。没有悬浮窗权限就退回本应用对话框。
                // **本应用不在前台 → 一律用系统悬浮框问**（2026-12-02 用户要求：
                // 前台显示前台确认弹窗、后台显示后台白色确认弹窗）。
                // 以前只对 `phone.*` 这么做；可后台时模型改了文件、提交了数据，用户同样看不见本应用里的对话框。
                if (!com.haut.assistant.core.AppVisible.inForeground) {
                    val verdict = com.haut.assistant.service.AgentConfirmOverlay.ask(
                        ctx,
                        "允许 AI " + AgentSpec.progressText(call.tool).removePrefix("正在").removeSuffix("…") + " 吗？",
                        if (call.tool.startsWith("phone.")) "这一步会操作你正在看的那个页面"
                        else "这一步会改动东西；你不在小助手页面里，所以在这里问你"
                    )
                    if (verdict != null) {
                        if (verdict) {
                            val res = AgentTools.run(ctx, call.tool, call.argsJson)
                            if (res.ok) com.haut.assistant.ai.FlowRecorder.record(call.tool, call.argsJson)
                            if (res.ok) collectCards(call)
                            com.haut.assistant.ai.AgentHud.result(ctx, res.text, res.ok)
            // **操作审计**（2026-12-01）：写操作记一条（参数脱敏、结果 120 字）
            // 顺手从结果里抠出「保存到 /path」这种绝对路径，供「打开」按钮用
            runCatching {
                val m = Regex("(/\\S+\\.(?:txt|md|json|ics|pdf|docx|xlsx|pptx|zip|log|png|jpg|jpeg|mp4|mp3))")
                    .find(res.text)
                if (m != null) lastSavedPath = m.value
            }
            if (tool.effect != AgentSpec.Effect.READ) {
                runCatching {
                    val audit = com.haut.assistant.ai.AuditLog.decode(Prefs.auditLog(ctx))
                    Prefs.setAuditLog(
                        ctx,
                        com.haut.assistant.ai.AuditLog.encode(
                            com.haut.assistant.ai.AuditLog.add(
                                audit,
                                com.haut.assistant.ai.AuditLog.Entry(
                                    System.currentTimeMillis(), res.ok, call.tool,
                                    com.haut.assistant.ai.AuditLog.summarizeArgs(call.argsJson),
                                    res.text.replace("\n", " ").take(120)
                                )
                            )
                        )
                    )
                }
            }
                            myTrace = com.haut.assistant.ai.AgentTrace.add(
                                myTrace, com.haut.assistant.ai.AgentTrace.Step(
                                    if (res.ok) com.haut.assistant.ai.AgentTrace.Kind.RESULT
                                    else com.haut.assistant.ai.AgentTrace.Kind.ERROR,
                                    res.text.take(200)
                                )
                            )
                            carry = com.haut.assistant.ai.AgentLoop.carryOf(
                                carry, call.tool + " → " + res.text.take(600)
                            )
                            continue
                        } else {
                            carry = com.haut.assistant.ai.AgentLoop.carryOf(
                                carry, "用户在悬浮框里拒绝了 " + call.tool
                            )
                            continue
                        }
                    }
                }
                // 需要确认：把「这一轮问的是什么、走到第几步、手上有什么结果」留给允许之后续跑
                askConfirm = call
                cont = com.haut.assistant.ai.AgentLoop.Continuation(q, carry, round, allowTools)
                finalAnswer = r.answer
                myPending = ""
                setBusyFor(myConv, false)
                return
            }
            // **只要在思考/执行就把浮窗拉起来**（2026-12-01 用户要求「切后台自动显示」）：
            // 服务端那边每 500ms 看一次前台状态，前台时自己 GONE，所以在后台才看得见。
            com.haut.assistant.ai.AgentHud.start(ctx, q.take(40))
            val res = AgentTools.run(ctx, call.tool, call.argsJson)
            if (res.ok) com.haut.assistant.ai.FlowRecorder.record(call.tool, call.argsJson)
            if (res.ok) collectCards(call)
            com.haut.assistant.ai.AgentHud.result(ctx, res.text, res.ok)
            // **需要无障碍但没开 → 自动带去开**（2026-12-01 用户要求）
            if (!res.ok && res.text.contains("无障碍")) {
                loginNote = "这一步要「无障碍服务」，正在带你去打开"
                val opened = runCatching {
                    ctx.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }.getOrDefault(false)
                if (!opened) com.haut.assistant.ui.AppNav.request("a11y")
            }
            // **做一步→看一步**：手机动作做完，立刻把当前屏幕读回来；其它动作的结果本来就在 res 里
            // （下面会并进 carry），所以每轮模型看到的都是"刚发生完的样子"
            if (call.tool.startsWith("phone.") && call.tool != "phone.screen" && call.tool != "phone.look") {
                val look = runCatching { AgentTools.run(ctx, "phone.screen", "{}") }.getOrNull()
                if (look != null && look.ok) {
                    carry = com.haut.assistant.ai.AgentLoop.carryOf(
                        carry, "做完 " + call.tool + " 之后的屏幕：\n" + look.text.take(900)
                    )
                    myTrace = com.haut.assistant.ai.AgentTrace.add(
                        myTrace, com.haut.assistant.ai.AgentTrace.Step(
                            com.haut.assistant.ai.AgentTrace.Kind.THINK,
                            "看了一步：" + look.text.lineSequence().firstOrNull()?.take(60).orEmpty()
                        )
                    )
                }
            }
            myTrace = com.haut.assistant.ai.AgentTrace.add(
                myTrace, com.haut.assistant.ai.AgentTrace.Step(
                    if (res.ok) com.haut.assistant.ai.AgentTrace.Kind.RESULT
                    else com.haut.assistant.ai.AgentTrace.Kind.ERROR,
                    if (res.ok) tool.title + "：" + res.text.take(160)
                    else tool.title + " 失败：" + res.text.take(160),
                    // 点开看工具到底返回了什么（截到 3000 字，够看清结论与字段名）
                    detail = res.text
                )
            )
            // 截了屏就上传给模型看（模型看不看得懂图，取决于学校那套支不支持）
            if (res.shotPath.isNotBlank()) {
                val f = java.io.File(res.shotPath)
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { if (f.isFile) f.readBytes() else null }.getOrNull()
                }
                if (bytes == null) {
                    myTrace = com.haut.assistant.ai.AgentTrace.add(
                        myTrace, com.haut.assistant.ai.AgentTrace.Step(
                            com.haut.assistant.ai.AgentTrace.Kind.ERROR, "截屏文件读不出来，没上传"
                        )
                    )
                } else {
                    val id = withContext(Dispatchers.IO) { AiChat.upload(token, cookie, f.name, bytes) }
                    if (id.isNotBlank()) {
                        shotFiles = (shotFiles + id).takeLast(3)
                        myTrace = com.haut.assistant.ai.AgentTrace.add(
                            myTrace, com.haut.assistant.ai.AgentTrace.Step(
                                com.haut.assistant.ai.AgentTrace.Kind.RESULT, "截屏已上传给模型（" + bytes.size / 1024 + " KB）"
                            )
                        )
                    } else {
                        myTrace = com.haut.assistant.ai.AgentTrace.add(
                            myTrace, com.haut.assistant.ai.AgentTrace.Step(
                                com.haut.assistant.ai.AgentTrace.Kind.ERROR, "截屏上传没成功（凭据过期或文件太大）"
                            )
                        )
                    }
                }
            }
            // 相册删除：不在这里删，交给系统确认框
            if (res.pendingDelete.isNotEmpty()) {
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
                    messages.add(AiBubble("AI", "这个 Android 版本没有系统批量删除确认框，请到相册里手动删除。"))
                    setBusyFor(myConv, false)
                    return
                }
                val sender = runCatching {
                    android.provider.MediaStore.createDeleteRequest(ctx.contentResolver, res.pendingDelete)
                }.getOrNull()
                if (sender == null) {
                    messages.add(AiBubble("AI", "系统不让弹删除框（可能没有相册权限）。去「更多 → 全部文件访问」里把照片权限打开再试。"))
                    setBusyFor(myConv, false)
                    return
                }
                deleteLauncher.launch(
                    androidx.activity.result.IntentSenderRequest.Builder(sender.intentSender).build()
                )
                messages.add(AiBubble("系统", "弹出了删除确认框：点「删除」才会真删，点取消就一张不动。"))
                setBusyFor(myConv, false)
                return
            }
            carry = com.haut.assistant.ai.AgentLoop.carryOf(carry, res.text)
            // **一次调用多个工具**（2026-12-02 用户要求「提升效率」）：
            // 这条回答里如果还有**只读、非手机**的调用，就在同一轮里接着做完。
            // 手机动作（phone.*）永远只做第一个 —— 那是「看一步走一步」的底线。
            val batch = AgentSpec.pickBatch(calls)
            if (batch > 1) {
                // 只读、非手机的额外调用**并发**跑（2026-12-02 效率）：读文件/查数据互不依赖，
                // 串行只是白等。结果仍按原顺序并进 carry 与轨迹。
                val extras = ArrayList<Pair<AgentSpec.Call, AgentSpec.Tool>>()
                for (extra in calls.drop(1).take(batch - 1)) {
                    val t2 = allowed.firstOrNull { it.name == extra.tool } ?: break
                    if (t2.effect != AgentSpec.Effect.READ) break
                    // 同一轮里重复的（工具 + 参数完全一样）只跑一次，别浪费一轮 IO
                    if (extra.tool == call.tool && extra.argsJson == call.argsJson) continue
                    if (extras.any { it.first.tool == extra.tool && it.first.argsJson == extra.argsJson }) continue
                    extras.add(extra to t2)
                }
                if (extras.isNotEmpty() && !com.haut.assistant.ai.AgentHud.isCancelled()) {
                    val results = coroutineScope {
                        extras.map { pair ->
                            async(Dispatchers.IO) {
                                runCatching { AgentTools.run(ctx, pair.first.tool, pair.first.argsJson) }.getOrNull()
                            }
                        }.awaitAll()
                    }
                    for ((idx, pair) in extras.withIndex()) {
                        val (extra, t2) = pair
                        val r2 = results.getOrNull(idx) ?: break
                        if (r2.ok) com.haut.assistant.ai.FlowRecorder.record(extra.tool, extra.argsJson)
                        myTrace = com.haut.assistant.ai.AgentTrace.add(
                            myTrace, com.haut.assistant.ai.AgentTrace.Step(
                                if (r2.ok) com.haut.assistant.ai.AgentTrace.Kind.RESULT
                                else com.haut.assistant.ai.AgentTrace.Kind.ERROR,
                                t2.title + "：" + r2.text.take(160)
                            )
                        )
                        carry = com.haut.assistant.ai.AgentLoop.carryOf(
                            carry, extra.tool + " → " + r2.text.take(500)
                        )
                    }
                }
            }
            finalAnswer = r.answer
            myPending = ""
            if (com.haut.assistant.ai.AgentHud.isCancelled()) {
                stopped = true
                break
            }
        }
        if (stopped) {
            // 用户自己叫停（点 × 或点「插队」）：不冒充「做完了」，也不冒充「步数用完」
            val home = myConv.ifBlank { conversation }
            if (home == conversation) messages.add(AiBubble("系统", "你叫停了这一轮，就停在这儿了。"))
            else saveMsgTo(home, "系统", "你叫停了这一轮，就停在这儿了。")
            com.haut.assistant.ai.AgentHud.done(ctx, "已按你的要求停下", false)
            myPending = ""
            setBusyFor(myConv, false)
            if (home == conversation) drainRef()
            return
        }
        if (!done) finalAnswer = com.haut.assistant.ai.AgentLoop.exhausted()
        // 浮窗收尾：做完给一句结论，没做完如实说卡在步数上（浮窗自己几秒后收起来）
        com.haut.assistant.ai.AgentHud.done(
            ctx,
            if (done) finalAnswer.replace(Regex("\\s+"), " ").take(60)
            else "步数用完了，还没做完 —— 回一句「继续」我就接着做",
            done
        )
        if (finalAnswer.isNotBlank()) {
            // 回答里如果是一份计划，解析出来给用户逐条确认
            // 把「用户刚才那句话」传进去：不是整理意图就根本不解析（2026-12-01 真机踩到过
            // 「工作区有什么」这种提问被当成整理计划，弹出一串离谱条目）
            val parsed = com.haut.assistant.ai.CleanPlan.parse(finalAnswer, q)
            if (parsed.ok && !com.haut.assistant.ai.ThinkMode.skipPlanCard(Prefs.fastThink(ctx))) {
                plan = parsed
                picked = parsed.items.indices.toSet()
            }
            val cost = if (thinkStart > 0L) System.currentTimeMillis() - thinkStart else 0L
            val steps = myTrace.toList()
            // **落库前只做保守清洗**（2026-12-03）：保留 HTML 片段交给 MarkdownText 切成
            // Part.Html 渲染；不是要代码的问题里，把"像网页源码的代码块"换成一句说明。
            val visibleAnswer = com.haut.assistant.ai.AnswerClean.forDisplay(finalAnswer, q)
            // A7：结果写回发起它的那条会话；只有用户还停在那条会话时才追加到界面
            val home = myConv.ifBlank { conversation }
            if (home == conversation) {
                messages.add(
                    AiBubble(
                        "AI", visibleAnswer, costMs = cost, trace = steps,
                        files = cards, msgId = lastMsgId
                    )
                )
            } else {
                loginNote = "另一条会话答完了（切回去能看到）"
            }
            saveMsgTo(home, "AI", visibleAnswer, steps, cards, lastMsgId)
            myTrace = emptyList()
            if (speakOn && home == conversation) speakAnswer(visibleAnswer, lastMsgId)
        } else if (cards.isNotEmpty()) {
            // 模型只调了 card.show、没留正文：卡片本身也要挂在对话里（2026-12-03）
            val home = myConv.ifBlank { conversation }
            if (home == conversation) messages.add(AiBubble("卡片", "", files = cards))
            saveMsgTo(home, "卡片", "", emptyList(), cards)
        }
        myPending = ""
        setBusyFor(myConv, false)
        // 队里还有话就接着发（2026-12-01 消息队列）；A7：只发这条会话自己的队列
        if (myConv.ifBlank { conversation } == conversation) drainRef()
        } finally {
            ticker.cancel()
            publishRun(myConv, myTrace, myPending)
            setBusyFor(myConv, false)
        }
    }
    /**
     * **停这一轮**（2026-12-03）：输入条那颗按钮、Esc、浮窗的 × 都走这里，行为一致。
     *
     * 两个标记各管一端：`AiChat.requestStop()` 让 SSE 读循环立刻收尾（不再吐字），
     * `AgentHud.cancel` 让工具循环在下一步开头 break 并收掉浮窗。
     */
    fun stopRun() {
        com.haut.assistant.ai.AiChat.requestStop()
        com.haut.assistant.ai.AgentHud.cancel(ctx)
        paused = false
        pending = ""
        loginNote = "已停止"
    }

    /** 发一轮提问：从零开始跑工具循环。 */
    /**
     * 发一句。
     *
     * **AI 正忙时不再把话丢掉**（2026-12-01 用户要求「支持消息队列」）：
     * 进队列排队，等这一轮做完自动接着发；想马上就问就点输入框上方那颗「插队」。
     */
    fun send(question: String, allowTools: Boolean) {
        val q = question.trim()
        if (q.isEmpty()) return
        if (isBusy(conversation)) {
            queueOf(qKey()).add(q)
            loginNote = "AI 正在干活，这句已排队（第 " + queueOf(qKey()).size + " 条）。要马上问就点「插队」。"
            return
        }
        runConv = conversation
        setBusyFor(conversation, true)
        paused = false
        pauseMap[conversation] = false
        pending = ""
        trace = emptyList()
        pendingMap[conversation] = ""
        traceMap[conversation] = emptyList()
        cont = null
        thinkStart = System.currentTimeMillis()
        // **附件快照 + 清空预览区**（2026-12-02）：发出去之后输入框上面不该还挂着那几张图。
        // 顺序很重要：先算快照 → 写消息（saveMsg 会读 attached 拼「[附件]」）→ 再清空。
        val outgoing = attached.filter { it.state == Attach.STATE_OK }
        sentFiles = outgoing.map { it.id }
        sentNames = outgoing.map { it.name }
        // 上一轮的「停止」标记清掉，否则第一条回答会立刻被自己叫停
        com.haut.assistant.ai.AiChat.beginStream()
        messages.add(AiBubble("你", q, files = outgoing.map { it.name }))
        saveMsg("你", q, files = outgoing.map { it.name })
        attached = emptyList()
        // 图片附件落一份本机副本，再把气泡/记录里的名字换成路径（2026-12-03：历史里也能看图）
        if (outgoing.isNotEmpty()) {
            scope.launch {
                val cached = withContext(Dispatchers.IO) { cacheOutgoingImages(outgoing) }
                val before = outgoing.map { it.name }
                if (cached != before) {
                    val at = messages.indexOfLast { it.who == "你" && it.text == q }
                    if (at >= 0) messages[at] = messages[at].copy(files = cached)
                    replaceMsgFiles(runConv.ifBlank { conversation }, "你", q, cached)
                }
            }
        }
        // **本地快答**（2026-12-03 用户要求「简单思考要 30 秒，太久」）：
        // 课表/成绩/作业/考试/空教室/电费/校园网/天气这几类，直接跑本机只读工具，1 秒出结果，
        // 不再绕一次大模型（一次完整环 = 首字 3–10 秒 + 生成 + 可能的第二轮工具）。
        // 只在 Pro 模式、短问题、附件为空时走这条；别的照旧交给模型。
        if (modeOf(mode) == AgentSpec.Mode.PRO && q.length <= 40 && outgoing.isEmpty()) {
            val fastAllowed = AgentSpec.availableTools(
                modeOf(mode), tierOf(tier), permOf(perm),
                Prefs.agentShellOn(ctx), Prefs.agentAskUser(ctx), Prefs.agentSubAgentOn(ctx),
                disabledDomains = Prefs.disabledToolDomains(ctx),
                disabledTools = Prefs.disabledTools(ctx)
            )
            val skill = com.haut.assistant.ai.Skills.match(q, fastAllowed)
            if (skill != null) {
                val fastConv = runConv.ifBlank { conversation }
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        AgentTools.run(ctx, skill.tool, skill.args)
                    }
                    val text = if (res.ok) res.text else "没查到：" + res.text
                    if (fastConv == conversation) messages.add(AiBubble("AI", text))
                    saveMsgTo(fastConv, "AI", text)
                    if (Prefs.agentSpeakAnswer(ctx)) Voice.speak(ctx, text)
                    busy = false
                    trace = emptyList()
                    traceMap[fastConv] = emptyList()
                    publishRun(fastConv, emptyList(), "")
                    setBusyFor(fastConv, false)
                }
                return
            }
        }
        // **音视频附件先探一遍**（2026-12-02 用户要求「多模态适配音频/视频」）：
        // 上游只吃文字，所以本机把「时长/尺寸/响度走势/抽帧」算出来，附在问题后面一起发。
        // 不阻塞界面：拷贝与解码都在 IO 线程，探完才真正开始这一轮。
        scope.launch {
            val home = runConv.ifBlank { conversation }
            // 没票时先自动用本机保存的学号密码换一张，避免“发送按钮被禁用/点了没反应”。
            // 如果页面的自动登录正在后台跑，等它结束，避免并发打两次 CAS。
            if (token.isBlank() && cookie.isBlank()) {
                var waited = 0
                while (sideBusy && waited < 80) {
                    kotlinx.coroutines.delay(100)
                    waited++
                }
                if (token.isBlank() && cookie.isBlank()) {
                    val ok = runCatching { loginNow() }.getOrElse { t ->
                        loginNote = "自动登录出错：" + (t.message ?: t.javaClass.simpleName)
                        false
                    }
                    if (!ok && token.isBlank() && cookie.isBlank()) {
                        val why = loginNote.ifBlank { "还没登录工大 AI，也没有可用的旧票" }
                        val msg = "发不出去：$why"
                        if (home == conversation) messages.add(AiBubble("AI", msg))
                        saveMsgTo(home, "AI", msg)
                        setBusyFor(home, false)
                        return@launch
                    }
                }
            }
            var enriched = q
            val notes = ArrayList<String>()
            for (a in outgoing) {
                val kind = com.haut.assistant.ai.MediaDig.kindOf(a.name)
                if (kind != com.haut.assistant.ai.MediaDig.Kind.AUDIO &&
                    kind != com.haut.assistant.ai.MediaDig.Kind.VIDEO
                ) continue
                val u = a.uri ?: continue
                val note = withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = java.io.File(ctx.cacheDir, "chatmedia").apply { mkdirs() }
                        val f = java.io.File(dir, a.name)
                        ctx.contentResolver.openInputStream(u)?.use { ins ->
                            java.io.FileOutputStream(f).use { out -> ins.copyTo(out) }
                        }
                        val r = com.haut.assistant.ai.MediaDigTool.probe(f, java.io.File(ctx.cacheDir, "frames"))
                        com.haut.assistant.ai.MediaDig.summaryOf(r)
                    }.getOrNull()
                }
                if (!note.isNullOrBlank()) notes.add("【" + a.name + "】\n" + note)
            }
            if (notes.isNotEmpty()) {
                enriched = q + "\n\n[本机对附件的检测（不是内容理解，别把它当成看懂了）]\n" +
                    notes.joinToString("\n") + "\n" + com.haut.assistant.ai.MediaDig.HONEST_LIMIT
            }
            runAgent(enriched, allowTools, "", 0, home)
        }
    }

    /** 插队：叫停当前这一轮，把队首那句马上发出去（2026-12-01）。 */
    /**
     * **外部带一句话进来问**（`am start … --es com.haut.assistant.extra.ASK`、通知点击）。
     *
     * 以前 `vm.pendingAsk` 只有"登录回调"会消费：没登录时带进来的那句永远不发
     * （2026-12-03 复现）。这里补一个通用消费点：有票、或者能走本地快答，就直接发；
     * 两者都没有就把话留着，等登录完成由登录回调接上。
     */
    androidx.compose.runtime.LaunchedEffect(pageVisible, vm.pendingAsk) {
        if (!pageVisible) return@LaunchedEffect
        val q = vm.pendingAsk ?: return@LaunchedEffect
        vm.pendingAsk = null
        // 不再要求先有票：send() 会先自动登录，没存密码时会把原因写进对话。
        send(q, modeOf(mode) == AgentSpec.Mode.PRO)
    }

    /**
     * **调试：塞一条样例回答**（2026-12-03，验证 Markdown / HTML / LaTeX 渲染）。
     * 只进界面，不落本机记录；由 MainActivity 的 `--es …TEST_MD_B64` 投递。
     */
    androidx.compose.runtime.LaunchedEffect(pageVisible, vm.pendingTestMd) {
        if (!pageVisible) return@LaunchedEffect
        val t = vm.pendingTestMd ?: return@LaunchedEffect
        vm.pendingTestMd = null
        val rawTrace = vm.pendingTestTrace
        vm.pendingTestTrace = null
        val steps = rawTrace?.lines()?.mapNotNull { line ->
            if (!line.contains("|")) null else {
                val k = line.substringBefore("|").trim()
                val body = line.substringAfter("|")
                com.haut.assistant.ai.AgentTrace.Step(
                    runCatching {
                        com.haut.assistant.ai.AgentTrace.Kind.valueOf(k)
                    }.getOrDefault(com.haut.assistant.ai.AgentTrace.Kind.THINK),
                    body
                )
            }
        } ?: emptyList()
        messages.add(AiBubble("AI", t, trace = steps))
    }

    fun jumpQueue() {
        // 先看当前会话，别被上一次运行的 runConv 带偏（2026-12-02）
        val home = conversation.ifBlank { runConv }
        val q = queueOf(home)
        if (q.isEmpty()) {
            loginNote = "队列是空的，没有可插队的问题"
            return
        }
        val next = q.removeAt(0)
        // 没在回答就直接发（2026-12-02：以前这里只看全局 busy，隐藏会话里点会闪退）
        if (!isBusy(home)) {
            jumpTo = ""
            send(next, mode == AgentSpec.Mode.PRO.key)
            return
        }
        com.haut.assistant.ai.AgentHud.cancel(ctx)
        // 当前这一轮会在下一步看到「已取消」标记停下来，收尾时把 next 顶上去
        jumpTo = next
    }

    /** 插队要接着发的那句（当前一轮收尾后自动发）。 */
    fun drainQueue() {
        val jump = jumpTo
        jumpTo = ""
        val home = conversation.ifBlank { runConv }
        val next = if (jump.isNotBlank()) jump
        else if (queueOf(home).isNotEmpty()) queueOf(home).removeAt(0) else ""
        if (next.isNotBlank()) send(next, mode == AgentSpec.Mode.PRO.key)
    }

    /**
     * 用户点了 AI 给的某个选项（`ask.user`，2026-12-01）。
     *
     * 选择结果当成一条工具结果并回 `carry`，从原来的步数继续跑 ——
     * 这样模型拿到的上下文与「它自己调了一次工具」一模一样。
     */
    fun answerAsk(pick: String) {
        val a = askChoice ?: return
        askChoice = null
        val c = cont
        cont = null
        if (pick.isBlank()) {
            loginNote = "没选就没继续；再说一句我就接着做。"
            return
        }
        messages.add(AiBubble("你", pick))
        saveMsg("你", pick)
        busy = true
        if (thinkStart <= 0L) thinkStart = System.currentTimeMillis()
        scope.launch {
            runAgent(
                c?.question ?: "继续",
                c?.tools ?: true,
                com.haut.assistant.ai.AgentLoop.carryOf(
                    c?.carry.orEmpty(), "用户选择了：" + pick + "（问的是：" + a.question + "）"
                ),
                (c?.round ?: 0) + 1,
                conversation
            )
        }
    }

    /**
     * **取消这次选择**（2026-12-02 用户要求「单选框支持直接 × 掉」）。
     *
     * 以前「先不选」只是把卡片关掉，**循环没有继续**：AI 那边一直挂在「等选择」上，
     * 用户再说什么都像没反应。现在把它当成一次「用户取消了」的答复回灌给模型，
     * 让它按最稳妥的默认往下走（或直接说缺什么），而不是卡死。
     */
    fun cancelAsk() {
        val a = askChoice ?: return
        askChoice = null
        val c = cont
        cont = null
        messages.add(AiBubble("你", "取消了这个选择"))
        saveMsg("你", "取消了这个选择")
        busy = true
        if (thinkStart <= 0L) thinkStart = System.currentTimeMillis()
        scope.launch {
            runAgent(
                c?.question ?: "继续",
                c?.tools ?: true,
                com.haut.assistant.ai.AgentLoop.carryOf(
                    c?.carry.orEmpty(),
                    "用户取消了这次选择（问的是：" + a.question + "，一个选项都没选）。" +
                        "不要重复问同一个问题：按最稳妥的默认继续，或者直接说明还缺什么。"
                ),
                (c?.round ?: 0) + 1,
                conversation
            )
        }
    }

    // 把「出队接着发」这一步接到 send 之后（此时 send / drainQueue 都已声明）
    drainRef = { drainQueue() }





    /**
     * 用户点了「允许」：跑这一步，**把结果交回模型接着往下走**。
     *
     * 2026-11-30 第三批之前这里只贴一条「工具结果」就结束 —— 多步任务卡在第一步。
     * 现在续跑：结果并进 carry，从原来的第几步继续，直到模型不再调工具或步数用完。
     */
    fun runConfirmed(call: AgentSpec.Call) {
        val allowed = AgentSpec.availableTools(
            modeOf(mode), tierOf(tier), permOf(perm), Prefs.agentShellOn(ctx),
            Prefs.agentAskUser(ctx), Prefs.agentSubAgentOn(ctx),
            disabledDomains = Prefs.disabledToolDomains(ctx),
            disabledTools = Prefs.disabledTools(ctx)
        )
        val tool = allowed.firstOrNull { it.name == call.tool } ?: return
        val c = cont
        busy = true
        scope.launch {
            val res = AgentTools.run(ctx, call.tool, call.argsJson)
            com.haut.assistant.ai.AgentHud.result(ctx, res.text, res.ok)
            trace = com.haut.assistant.ai.AgentTrace.add(
                trace, com.haut.assistant.ai.AgentTrace.Step(
                    if (res.ok) com.haut.assistant.ai.AgentTrace.Kind.RESULT
                    else com.haut.assistant.ai.AgentTrace.Kind.ERROR,
                    tool.title + "：" + res.text.take(200)
                )
            )
            messages.add(AiBubble("工具", (tool.title + "：\n" + res.text)))
            if (speakOn) Voice.speak(ctx, res.text)
            if (c == null) {
                busy = false
                return@launch
            }
            cont = null
            runAgent(c.question, c.tools, com.haut.assistant.ai.AgentLoop.carryOf(c.carry, res.text), c.round, conversation)
        }
    }

    /** 用户点了「拒绝」：把这一步当作没做，并让模型知道（它会换办法或来问你）。 */
    fun rejectConfirmed(call: AgentSpec.Call) {
        val text = com.haut.assistant.ai.AgentLoop.rejected(call.tool)
        trace = com.haut.assistant.ai.AgentTrace.add(
            trace, com.haut.assistant.ai.AgentTrace.Step(
                com.haut.assistant.ai.AgentTrace.Kind.ERROR, "已拒绝：" + call.tool
            )
        )
        messages.add(AiBubble("你", "拒绝了这一步"))
        val c = cont
        cont = null
        if (c == null) {
            busy = false
            return
        }
        busy = true
        scope.launch {
            runAgent(c.question, c.tools, com.haut.assistant.ai.AgentLoop.carryOf(c.carry, text), c.round, conversation)
        }
    }

    /**
     * 待发问题的唯一出口（2026-11-30）：票齐 + 不忙就发一条。
     *
     * 为什么是普通函数：Compose 的 LaunchedEffect 以 key 变化触发，票、问题、busy 几乎同时变的时候
     * 只会保留最后一次组合，takeAsk() 那一趟就跑不到（真机上「票到了但问题没发出去」就是这个）。
     * 改成显式调用：谁把票设好了谁调一次，队列变长也调一次，条件不满足就不消耗队列。
     */
    fun drain() {
        // 按「当前会话」判断忙，别让另一条会话把这条待发问题卡住（2026-12-02）
        if (isBusy(conversation)) return
        if (token.isBlank()) return
        val q = vm.takeAsk() ?: return
        // **统一走 send()**（2026-12-03）：以前这里自己拼气泡 + 直接 runAgent，
        // 于是「桌面快捷方式 / 通知点进来带着问题」这条路绕开了本机快答，
        // 课表这类一问就是几秒的模型往返。send() 里已经包含气泡、落库、快答与排队。
        send(q, true)
    }

    // 队列一变就试一次（票没到就空转，不消耗）
    // 按 id 恢复历史（2026-12-01 用户要求）：
    // Dify 的会话列表按 end_user_id 分，每次重登都换一个 end_user，列表就「空了」；
    // 但 `GET /api/messages?conversation_id=` 不认 end_user —— id 还在，历史就还在。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // ① 先把本机记录铺出来（离线/被拦也能看到上次的对话）。
        // **空 conv 也要铺**（2026-12-03 用户报「返回上一级再回来，会话丢了」）：
        // 本机快速回答（`Skills.match` 那条路）从头到尾没调过一次服务端，消息就存在 conv="" 这个
        // 「还没拿到 id」的桶里；老代码在最上面一行 `if (conversation.isBlank()) return` 直接跳过了
        // 本机记录，于是离开 AI 页再回来，界面上一条都不剩 —— 记录没丢，是没读出来。
        val localNow = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
            .filter { it.conv == conversation }
        if (messages.isEmpty() && localNow.isNotEmpty()) {
            for (m in localNow) {
                messages.add(
                    AiBubble(
                        m.who, m.text, trace = stepsOf(m.trace),
                        files = splitFiles(m.files), msgId = m.msgId
                    )
                )
            }
        }
        // 本机会话（还没有服务端 id）：铺完就算恢复好了，没有服务端历史可对
        if (conversation.isBlank()) return@LaunchedEffect
        var waited = 0
        while (token.isBlank() && waited < 60) { kotlinx.coroutines.delay(100); waited++ }
        if (token.isBlank()) return@LaunchedEffect
        val h = withContext(Dispatchers.IO) { AiChat.history(token, consoleToken, conversation, appCode) }
        if (h.isEmpty()) {
            // **本机有记录就别动 conversation**（2026-12-03 关键修复）：
            // 老代码这里把 `conversation` 置空并落盘，下一次回到这一页时按空会话读本机记录，
            // 一条都匹配不上 ⇒ 整个会话看起来「丢了」（用户报的正是这个）。
            // 服务端这次读不到可能只是票过期/被拦，不该拿它当「这条会话不存在」。
            if (messages.isEmpty()) {
                // 本机也一条不剩：这才是真的空会话，可以安全地开新的
                // （用户图 1 那条「读不到了（id 还在，历史为空）」的白条也正是这种情况下才出现）
                conversation = ""
                runCatching { Prefs.setAiCurrentConversation(ctx, "") }
            }
            // 本机有记录时 conversation 原样保留，界面就停在这份本机记录上；
            // 只有「本机也一条不剩」才当空会话（上面那个 if），不再无条件清 id。
            busy = false
            pending = ""
            trace = emptyList()
            return@LaunchedEffect
        }
        messages.clear()
        for ((q, a) in h) {
            // 服务端存的是「提示词 + [用户问题] + 那句话」，显示前切掉提示词
            val cleanQ = com.haut.assistant.ai.AiText.questionOf(q)
            if (cleanQ.isNotBlank()) messages.add(AiBubble("你", cleanQ))
            if (a.isNotBlank()) messages.add(AiBubble("AI", a))
        }
        loginNote = "已恢复上次会话：" + h.size + " 条"
    }

    androidx.compose.runtime.LaunchedEffect(vm.askQueue.size) { drain() }

    // 从系统设置授权回来，重新看一眼（授权成功提示条会自动消失）
    // 2026-12-02：只提示一次 —— 以前每次 ON_RESUME 都写一遍，会把「发送失败」的说明顶掉
    var allFilesAnnounced by remember { mutableStateOf(false) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                runCatching {
                    if (askChoice != null || askConfirm != null) scrollRequest++
                    if (!allFilesAnnounced && Prefs.allFilesOn(ctx) &&
                        com.haut.assistant.files.AllFiles.can(ctx)
                    ) {
                        allFilesAnnounced = true
                        loginNote = "「所有文件访问」已生效：可以让我读写 /sdcard 下任意路径了。"
                    }
                }
            }
        }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }

    // 调试注入的假排队（只 debug 包用得到，见 DebugQueueReceiver）
    androidx.compose.runtime.LaunchedEffect(com.haut.assistant.ai.DebugHooks.queueText) {
        val t = com.haut.assistant.ai.DebugHooks.queueText ?: return@LaunchedEffect
        com.haut.assistant.ai.DebugHooks.queueText = null
        queueOf(qKey()).add(t)
        loginNote = "（调试）已塞入队列：" + t
    }

    // 通知点进来要定位到某条会话（2026-12-02）
    androidx.compose.runtime.LaunchedEffect(vm.pendingConv) {
        val id = vm.pendingConv ?: return@LaunchedEffect
        vm.pendingConv = null
        if (id.isNotBlank() && id != conversation) openConversation(id)
    }

    val upPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        loginNote = "正在上传…"
        scope.launch {
            val name = uri.lastPathSegment ?: "file"
            val bytes = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null) {
                loginNote = "这个文件读不出来"
                busy = false
                return@launch
            }
            val id = withContext(Dispatchers.IO) {
                AiChat.upload(
                    token, cookie, name, bytes, consoleToken,
                    vpn = Prefs.aiVpnMode(ctx) == "always",
                    vpnCookie = Prefs.aiWebVpnCookie(ctx).ifBlank { cookie }
                )
            }
            if (id.isNotBlank()) {
                attached = attached + Attach(name = name, uri = uri, id = id, state = Attach.STATE_OK)
                loginNote = "已上传：" + name
            } else {
                attached = attached + Attach(name = name, uri = uri, state = Attach.STATE_FAILED, err = "上传失败")
                loginNote = "上传没成功（凭据过期或文件太大）"
            }
            busy = false
        }
    }

    // 相册里的图片也能直接丢给 AI 看（与「上传文件」同一条路，只是限图片）
    // 多选图片（2026-12-01 用户要求）：不限张数
    // 多选文件（同上）：一次可以选好几个
    val upPickerMulti = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val fresh = uris.mapIndexed { i, u -> Attach(name = u.lastPathSegment ?: ("file-" + i), uri = u) }
        attached = attached + fresh
        uploadFiles(fresh, "个文件")
    }

    // 相册**不限制张数**（2026-12-01 用户要求）：OpenMultipleDocuments 没有上限，
    // PickMultipleVisualMedia(10) 会在第 11 张开始不让人选。
    val imagePickerMulti = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // 先全部进预览区（2026-12-01 用户要求：选完就要看得见），再一张张上传、逐个改状态
        val fresh = uris.mapIndexed { i, u -> Attach(name = u.lastPathSegment ?: ("image-" + i + ".jpg"), uri = u) }
        attached = attached + fresh
        uploadFiles(fresh, "张")
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        loginNote = "正在上传…"
        scope.launch {
            val name = uri.lastPathSegment ?: "image.jpg"
            val one = Attach(name = name, uri = uri)
            attached = attached + one
            uploadFiles(listOf(one), "张")
        }
    }

    // 外部直接带 Web 票：两张票都齐，不用再换（2026-11-30）
    androidx.compose.runtime.LaunchedEffect(vm.pendingWebState.value) {
        val w = vm.pendingWebToken ?: return@LaunchedEffect
        vm.pendingWebToken = null
        token = w
        Prefs.setAiWebToken(ctx, w)
        loginNote = "已接上 Web 票，可以问了。"
        drain()
    }

    // 外部带 Console 票进来（adb / 脚本）：--es token eyJ...（2026-11-30）
    androidx.compose.runtime.LaunchedEffect(vm.pendingTokenState.value) {
        val t = vm.pendingConsoleToken ?: return@LaunchedEffect
        vm.pendingConsoleToken = null
        busy = true
        loginNote = "正在用外部带的票换 Web 票…"
        consoleToken = t
        Prefs.setAiConsoleToken(ctx, t)
        val web = withContext(Dispatchers.IO) { AiLogin.webTokenFromConsole(t) }
        if (web.isBlank()) {
            loginNote = "这张票没换成 Web 票（可能过期了）"
        } else {
            token = web
            Prefs.setAiWebToken(ctx, web)
            loginNote = "凭证已接上，可以问了。"
            drain()
        }
        busy = false
    }
    // 网页登录：返回的是 Console 票，再换 Web 票（2026-11-30）
    val webLogin = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val console = r.data?.getStringExtra(AiWebLoginActivity.EXTRA_TOKEN).orEmpty()
        val cookie = r.data?.getStringExtra(AiWebLoginActivity.EXTRA_COOKIE).orEmpty()
        if (console.isBlank() && cookie.isNotBlank()) {
            // 浏览器会话换票这条路（2026-11-30）：Cookie 里带着 CASTGC，交给 OkHttp 去要票
            busy = true
            loginNote = "拿到浏览器会话，正在要票…"
            scope.launch {
                val res = withContext(Dispatchers.IO) { AiLogin.loginByCookies(cookie) }
                if (res.ok) {
                    token = res.token
                    consoleToken = res.consoleToken
                    loginNote = "网页登录成功，可以问了。"
                    vm.pendingAsk?.let { q ->
                        vm.pendingAsk = null
                        messages.add(AiBubble("你", q))
                        saveMsg("你", q)
                        scope.launch { runAgent(q, true, "", 0, conversation) }
                    }
                } else {
                    loginNote = "要票没成功：" + res.why
                }
                busy = false
            }
            return@rememberLauncherForActivityResult
        }
        if (r.resultCode != android.app.Activity.RESULT_OK || console.isBlank()) {
            loginNote = "网页登录没拿到票（你退出了，或者页面没走到落点）"
            return@rememberLauncherForActivityResult
        }
        busy = true
        loginNote = "网页登录拿到了票，正在换 Web 票…"
        scope.launch {
            consoleToken = console
            val web = withContext(Dispatchers.IO) { AiLogin.webTokenFromConsole(console) }
            if (web.isBlank()) {
                loginNote = "拿到了 Console 票，但没换成 Web 票（/api/passport 没给）"
            } else {
                token = web
                Prefs.setAiConsoleToken(ctx, console)
                Prefs.setAiWebToken(ctx, web)
                loginNote = "网页登录成功，可以问了。"
                vm.pendingAsk?.let { q ->
                    vm.pendingAsk = null
                    messages.add(AiBubble("你", q))
                    saveMsg("你", q)
                    scope.launch { runAgent(q, true, "", 0, conversation) }
                }
            }
            busy = false
        }
    }

    /**
     * 系统识别界面的结果（2026-12-01 用户要求：**点确认后直接发送**）。
     *
     * 以前是 `input = text`：用户说完还得再点一次发送，中间那一步纯属多余。
     * 现在直接走 `send()`；顺带把输入框清空，免得他以为没发出去。
     */
    // **现拍照片**（2026-12-01 用户要求：相册既能选、也能拍）：
    // 走系统相机（TakePicture），照片写进 cache/camera（FileProvider 白名单已包含这个目录），
    // 拍完直接进预览区并上传，与"选照片"走同一条 uploadFiles 路径。
    var camPhoto by remember { mutableStateOf<java.io.File?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        val f = camPhoto
        camPhoto = null
        if (!ok || f == null || !f.isFile || f.length() <= 0) {
            loginNote = "这次没拍（取消了）"
            return@rememberLauncherForActivityResult
        }
        val one = Attach(name = f.name, uri = android.net.Uri.fromFile(f))
        attached = attached + one
        uploadFiles(listOf(one), "张")
    }
    fun takePhoto() {
        val dir = java.io.File(ctx.cacheDir, "camera").apply { mkdirs() }
        val f = java.io.File(dir, "shot_" + System.currentTimeMillis() + ".jpg")
        camPhoto = f
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        }.getOrNull()
        if (uri == null) {
            loginNote = "拍不了：相机临时目录没在 FileProvider 白名单里"
            return
        }
        cameraLauncher.launch(uri)
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = Voice.firstResult(r.data)
        if (text.isNotBlank()) {
            input = ""
            send(text, mode == AgentSpec.Mode.PRO.key)
        }
    }

    // ── 连续语音（2026-12-01 重构）：边听边转写，成句即发 ────────────────────
    // 为什么换一种做法：原来只有"点麦克风 → 弹系统识别界面 → 说完点确认 → 再点发送"，
    // 三步都拦在用户身上。现在如果这台手机**允许应用直接听**（SpeechRecognizer 可用），
    // 就自己连听：partial 实时显示在状态行，final 一到立刻发给 AI；
    // 不能直接听的机器（如部分小米）自动退回系统识别界面，那条路也是"确认即发送"。
    var liveText by remember { mutableStateOf("") }
    var liveRecognizer by remember { mutableStateOf<android.speech.SpeechRecognizer?>(null) }
    var liveOn by remember { mutableStateOf(false) }
    /** 输入区是不是「按住说话」那一块（左下角那颗麦克风切的，2026-12-08） */
    var voiceMode by remember { mutableStateOf(false) }
    /** 手是不是正按着（只影响那一块的高亮与文字） */
    var holding by remember { mutableStateOf(false) }
    /** 连续重开次数：同一种错连着来时别无限重开（那才是「一直在出错」）。 */
    var liveRetry by remember { mutableStateOf(0) }
    val liveHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    fun stopLiveVoice() {
        liveOn = false
        liveText = ""
        liveRetry = 0
        runCatching { liveRecognizer?.cancel() }
    }

    /**
     * 松手时收口（2026-12-08「按住说话」）。
     *
     * 不能用 [stopLiveVoice]：那是 `cancel()`，系统会把已经听到的半句一起丢掉；
     * 松手要的是 `stopListening()` —— 让识别器立刻交结果，`onResults` 里那句会照常发出去（忙就排队）。
     * 2.5 秒还没回结果就当这次没听清，收掉别让麦克风一直亮着。
     */
    fun finishVoiceHold() {
        if (!liveOn) return
        val r = liveRecognizer
        if (r == null) {
            stopLiveVoice()
            return
        }
        runCatching { r.stopListening() }
        liveHandler.postDelayed({ if (liveOn) stopLiveVoice() }, 2500L)
    }

    fun liveIntent(): android.content.Intent =
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

    /**
     * 重开一次识别（2026-12-08 用户报「代码 5」）。
     *
     * 代码 5 是 `ERROR_CLIENT`：系统认为这次调用被取消了 —— 典型原因就是**上一轮还没收干净
     * 就又 `startListening`**。所以这里先 `cancel()`，隔 250ms 再开；同一串错最多重开三次，
     * 三次还不行就明说「改用系统识别界面」并跳过去（不留在原地反复弹同一个错）。
     */
    fun restartLive(code: Int) {
        if (!liveOn) return
        if (liveRetry >= 3) {
            liveOn = false
            liveText = ""
            liveRetry = 0
            loginNote = VoiceErr.describe(code) + "。已经改成系统识别界面，说完点确认就发出去"
            voiceLauncher.launch(Voice.recognizeIntent())
            return
        }
        liveRetry += 1
        if (VoiceErr.needsCancel(code)) runCatching { liveRecognizer?.cancel() }
        liveHandler.postDelayed({
            if (liveOn) runCatching { liveRecognizer?.startListening(liveIntent()) }
        }, VoiceErr.retryDelayMs(code))
    }

    fun startLiveVoice() {
        if (com.haut.assistant.ai.Voice.recognizerAvailable(ctx).not()) {
            // 不能直接听：走系统识别界面（结果直接发送）
            loginNote = "这台手机不给应用直接听，走系统识别界面（说完点确认就直接发出去）"
            voiceLauncher.launch(Voice.recognizeIntent())
            return
        }
        liveOn = true
        liveRetry = 0
        val r = liveRecognizer ?: android.speech.SpeechRecognizer.createSpeechRecognizer(ctx)
            .also { liveRecognizer = it }
        r.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(b: android.os.Bundle?) { liveText = "在听…" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(e: Int) {
                if (!liveOn) return
                if (VoiceErr.transient(e)) {
                    // 没听清 / 上一轮没收干净：自己重开，不打扰用户
                    if (e == VoiceErr.NO_MATCH || e == VoiceErr.SPEECH_TIMEOUT) liveText = ""
                    restartLive(e)
                } else {
                    liveOn = false
                    liveText = ""
                    loginNote = VoiceErr.describe(e)
                }
            }
            override fun onResults(b: android.os.Bundle?) {
                val t = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                liveRetry = 0
                liveOn = false
                liveText = ""
                if (t.isNotBlank()) send(t, mode == AgentSpec.Mode.PRO.key)
            }
            override fun onPartialResults(b: android.os.Bundle?) {
                val t = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (t.isNotBlank()) liveText = t
            }
            override fun onEvent(e: Int, b: android.os.Bundle?) {}
        })
        // 上一轮可能还挂在系统那边：先 cancel 再开，避免一开就报代码 5
        runCatching { r.cancel() }
        liveHandler.postDelayed({ if (liveOn) runCatching { r.startListening(liveIntent()) } }, 80L)
    }
    // 退出页面就把识别器收掉（否则麦克风像被占着）
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            runCatching { liveRecognizer?.destroy() }
            liveRecognizer = null
        }
    }

    val wsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        // 名字用 SAF 给的真名（以前拿 uri.lastPathSegment，常是一串 "primary:Download/hautws"）
        val name = runCatching {
            android.provider.DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':')
                .ifBlank { "工作区" }
        }.getOrDefault(uri.lastPathSegment ?: "工作区")
        Prefs.setAgentWorkspace(ctx, uri.toString(), name)
        wsName = name
    }

    // 顶栏标题：当前会话名优先（没会话就叫「工大 AI」）
    val barTitle = if (conversation.isBlank()) "工大 AI"
    else (convs.firstOrNull { it.id == conversation }?.display ?: "工大 AI")

    // 返回键先收抽屉 / 收搜索，再交给外层（Shell）退到上一格（2026-12-03）
    androidx.activity.compose.BackHandler(enabled = drawerOpen || showSearch) {
        when {
            drawerOpen -> drawerOpen = false
            else -> {
                showSearch = false
                search = ""
                globalHits = emptyList()
            }
        }
    }

    // 键盘弹起时的两档收紧（2026-12-10 实测横屏 360dp 高、竖屏 640dp 高两种机器）：
    // - compactInput（< 640dp）：动作行收掉，输入条变单行；
    // - hideBar（< 520dp）：顶栏也让位 —— 只有横屏这种高度才需要。
    val vpH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val compactInput = InputFit.compactInput(vpH, imeUp)
    val tightInput = InputFit.hideBar(vpH, imeUp)

    GdPage(
        title = barTitle,
        // 横屏 + 键盘：顶栏让位给消息区（见 GdPage.hideBar 的注释）
        hideBar = tightInput,
        // 左上角**返回上一级**（2026-12-03 用户要求）：
        // 从别的 Tab 进来时退回那一格（Nav.lastTab）；从深链/悬浮球压栈进来的正常退栈。
        onBack = { if (!vm.nav.back()) vm.nav.leaveAi() },
        compactBar = true,
        // 搜索与**会话列表**都在左上角（2026-12-03 用户图 3：☰ 从右下角挪到左上角）
        leadingActions = {
            IconButton(
                onClick = { drawerOpen = true; convQuery = "" },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    AppIcons.MenuLines,
                    contentDescription = "会话列表",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = {
                    showSearch = !showSearch
                    if (!showSearch) {
                        search = ""
                        globalHits = emptyList()
                    }
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    AppIcons.Find,
                    contentDescription = if (showSearch) "收起搜索" else "搜索对话记录",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        actions = {
            // 计划模式（2026-12-14）：开着只读，AI 先出方案再等你批准
            val planOn = remember { mutableStateOf(com.haut.assistant.ai.PlanMode.on(ctx)) }
            TextButton(
                onClick = {
                    val v = !planOn.value
                    com.haut.assistant.ai.PlanMode.set(ctx, v)
                    planOn.value = v
                },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)
            ) {
                Text(
                    if (planOn.value) "计划·开" else "计划",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (planOn.value) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
                )
            }
            // 消息中心（2026-12-08，2026-12-14 挪走）：铃铛现在在「我的」右上角，这里不再画
            // **登录状态小圆点**（2026-12-03 用户要求）：绿=有票、红=没票；点一下重登。
            // 以前这行是「Pro 模式 · 无障碍 · 每次询问 … 重登」一整行字，白占高度。
            Box(
                Modifier.size(36.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !busy && !sideBusy) { login() },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(10.dp).clip(CircleShape).background(
                        if (token.isNotBlank() || cookie.isNotBlank()) Color(0xFF22C55E)
                        else Color(0xFFEF4444)
                    )
                )
            }
            // **视频通话入口**（2026-12-08 用户要求）：语音、视频、共享屏幕都在通话页里，
            // 以前只有「设置 → 关于下面那颗按钮」能进，等于没有入口。
            IconButton(onClick = { vm.nav.push(Route.Call) }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Videocam,
                    contentDescription = "视频通话（语音、视频、共享屏幕）",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
            // 设置：右上角改成齿轮（用户要求），不再用滑杆那种看不清的图标
            IconButton(onClick = { showSettings = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "设置",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    ) { padding ->
        // imePadding：键盘弹出时整块内容往上让位，底部输入条不会被挡住（2026-11-30 用户反馈）
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding()) {
            // 「所有文件访问」还没授权时，页面顶部给一条提示（2026-12-01：权限申请入口要显眼）
            if (Prefs.allFilesOn(ctx) && !com.haut.assistant.files.AllFiles.can(ctx)) {
                Row(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "系统还没给「所有文件访问」：AI 读不了整盘。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(com.haut.assistant.files.AllFiles.intent(ctx)) }
                    }) {
                        Text("去授权", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // 模式/档位/授权那行收进「设置」了（2026-12-03：顶栏只剩标题、搜索、圆点、设置，
            // 这一行原来每次进页面都白占一条高度；登录改成右上角小圆点 + 点一下重登）。
            // 队列 / 插队 / 暂停（2026-12-01 用户要求「支持消息队列 插队 暂停思考」）
            if (busy || queueOf(qKey()).isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (queueOf(qKey()).isNotEmpty()) {
                        TextButton(onClick = { showQueue = true }) {
                            Text(
                                "排队 " + queueOf(qKey()).size + " 条",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(onClick = { jumpQueue() }) {
                            Text("插队", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    // 暂停/继续的按钮挪到下面输入条那一行（2026-12-01 用户要求「放在下方」+ 矢量图）
                }
            }
            // **文件保存位置可见**（2026-12-01）：AI 刚保存/导出过文件时，这里给一颗直通按钮
            if (lastSavedPath.isNotBlank()) {
                TextButton(onClick = {
                    val p2 = lastSavedPath
                    if (java.io.File(p2).isFile) com.haut.assistant.ui.AppNav.requestPreview(p2)
                }, modifier = Modifier.padding(horizontal = 10.dp)) {
                    Text("打开：" + lastSavedPath.substringAfterLast('/'),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            if (liveOn || liveText.isNotBlank()) {
                Text(
                    "🎙 " + liveText.ifBlank { "在听…" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
            // 登录/操作提示不再占一行：改成底部浮出的 toast（见本页最外层 Box 的 noteToast）。
            // ── 搜索：点顶栏左上角那颗放大镜才展开，输入框钉在最上面（2026-12-03）
            if (showSearch) OutlinedTextField(
                value = search,
                onValueChange = { v ->
                    search = v
                    val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
                    globalHits = com.haut.assistant.ai.ConvStore.search(all, v)
                },
                placeholder = { Text("搜索对话记录", style = MaterialTheme.typography.labelSmall) },
                leadingIcon = { Icon(AppIcons.Find, contentDescription = null) },
                trailingIcon = {
                    TextButton(onClick = { showSearch = false; search = ""; globalHits = emptyList() }) {
                        Text("收起", style = MaterialTheme.typography.labelSmall)
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
            )
            if (showSearch && search.isNotBlank()) {
                // 搜索结果做成**浮层**（2026-12-01 用户要求「搜索浮层」）：
                // 以前它插在列表上面，一打字消息区就被顶下去；现在盖在消息上，不挤压布局。
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { showSearch = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 80.dp)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                com.haut.assistant.ai.ConvStore.summary(globalHits),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            for (h in globalHits.take(8)) {
                                Text(
                                    (if (h.conv.isBlank()) "[新会话] " else "[" + h.conv.take(6) + "] ") +
                                        h.who + "：" + h.text.replace("\n", " ").take(60),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showSearch = false
                                            if (h.conv.isNotBlank()) openConversation(h.conv)
                                            // A5：跳到这条消息并高亮（openConversation 是异步铺记录，靠 LaunchedEffect 追）
                                            highlightText = h.text
                                        }
                                        .padding(vertical = 6.dp)
                                )
                            }
                            TextButton(onClick = { showSearch = false }) { Text("关闭") }
                        }
                    }
                }
            }


            // ── 消息区（自己滚，输入条钉在底下）
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            androidx.compose.runtime.LaunchedEffect(scrollRequest) {
                if (scrollRequest > 0) {
                    runCatching {
                        listState.animateScrollToItem((messages.size).coerceAtLeast(0))
                    }
                }
            }
            // 新消息来了才做「带动画」的滚动（2026-12-01：以前把 pending.length 也放进 key，
            // 每个 token 都会取消并重启动画，于是一顿一顿）
            androidx.compose.runtime.LaunchedEffect(messages.size) {
                // 空会话不滚（2026-12-02：键盘弹起时会把欢迎语滚掉一半，看着像错位）
                if (messages.isEmpty()) return@LaunchedEffect
                val n = listState.layoutInfo.totalItemsCount
                if (n > 0) {
                    // A5：如果刚从搜索结果跳过来，先滚到那条（高亮 2 秒后自动清）
                    val target = if (highlightText.isBlank()) -1
                    else messages.indexOfFirst { it.text == highlightText }
                    if (target >= 0) {
                        runCatching { listState.animateScrollToItem(target) }
                        kotlinx.coroutines.delay(2000)
                        highlightText = ""
                    } else {
                        runCatching { listState.animateScrollToItem(n - 1) }
                    }
                }
            }
            // 流式输出期间：每 300ms 无动画跟随到底部（跟随要跟，但别每秒几十次）
            androidx.compose.runtime.LaunchedEffect(busy) {
                while (busy) {
                    kotlinx.coroutines.delay(450)
                    // 不可见就别滚了（Tab 常驻后这条循环会一直醒着）
                    if (!pageVisible) continue
                    val n = listState.layoutInfo.totalItemsCount
                    if (n <= 0) continue
                    // 空会话不自动滚（2026-12-02：键盘弹起会把欢迎语顶掉半边）
                    if (messages.isEmpty()) continue
                    // 已经在最后一项并且看到底了就别再滚（避免每 450ms 抖一下）
                    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                    val atBottom = lastVisible >= n - 1
                    if (!atBottom) runCatching { listState.animateScrollToItem(n - 1) }
                }
            }
            // 预计算（2026-12-02 性能）：以前每条消息都 lastOrNull 一次，长会话是 O(n²)
            val lastAi = remember(messages.size, messages.firstOrNull()?.at) {
                messages.lastOrNull { it.who == "AI" }
            }
            val visibleMsgs = remember(foldTurns, messages.size, messages.firstOrNull()?.at) {
                if (foldTurns) {
                    val cut = com.haut.assistant.ai.TurnFold.cutIndex(messages.map { it.who }, 2)
                    messages.drop(cut)
                } else messages
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp
                )
            ) {
                if (messages.isEmpty() && pending.isBlank() && !imeUp) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(52.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) { Text("AI", style = MaterialTheme.typography.titleMedium) }
                            Spacer(Modifier.height(10.dp))
                            Text("嗨！今天想让我做点什么？", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (mode == AgentSpec.Mode.PRO.key)
                                    "比如「打开微信，打开扫一扫」「帮我清理下相册里的截图」「这周有什么课」"
                                else "普通模式只聊天；要查数据、点手机，把上面的模式切到 Pro。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                itemsIndexed(
                    visibleMsgs,
                    // key 里带上**下标**（2026-12-03 真机崩过：历史里两条同秒同文的消息
                    // 会算出同一个 key，LazyColumn 直接抛 IllegalArgumentException）。
                    key = { i, m -> i.toString() + "-" + m.who + "-" + m.at + "-" + m.text.hashCode() },
                    // 进出场做一点位移动画（2026-12-02 UI 流畅性）：新消息从下方浮入、
                    // 删除时收拢，而不是整屏「啪」地跳一下。
                    contentType = { _, m -> m.who }
                ) { _, m ->
                    // 最后一条 AI 回答下面才显示「来源」（2026-12-01）
                    val isLastAi = m.who == "AI" && m === lastAi
                    val who = m.who
                    val text = m.text
                    // 时间戳：HH:mm（用户要「显示对话时间」）
                    val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(m.at))
                    if (who == "你") {
                        Row(
                            Modifier.fillMaxWidth()
                                // 进出场位移+淡入（2026-12-02 UI 流畅度）
                                .animateItem()
                                .combinedClickable(
                                    onClick = { },
                                    onLongClick = {
                                        // 长按先给一下触觉反馈（2026-12-02）：手指在动时也有确认感
                                        runCatching { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
                                        textSheet = m
                                    }
                                )
                                // F7：整条读成一句「我说：…」，不再逐个念附件/时间
                                .semantics(mergeDescendants = true) {
                                    contentDescription = com.haut.assistant.ai.A11yText
                                        .bubble(who, text, m.trace.size)
                                }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Column(horizontalAlignment = Alignment.End) {
                                // 这条消息带的附件：图片直接出缩略图（2026-12-03 用户要求自动预览）
                                if (m.files.isNotEmpty()) {
                                    ChatFiles(
                                        m.files,
                                        onOpenImage = { viewImage = it },
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                }
                                // 「我」的气泡用主题色实底 + 反色字，与 AI 的浅色气泡一眼分得开
                                SelectionContainer {
                                    Text(
                                        text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier
                                            .widthIn(max = 300.dp)
                                            .clip(RoundedCornerShape(GdRadius.bubble))
                                            .background(MaterialTheme.colorScheme.primary)
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                                Text(
                                    clock,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (who == "工具" || who == "系统") {
                        Text(
                            (if (who == "工具") "🔧 " else "⚙ ") + text + "  ·  " + clock,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(8.dp)
                        )
                    } else if (who == "卡片") {
                        // 模型只调了 card.show、没留正文：只画卡片（2026-12-03）
                        if (m.files.isNotEmpty()) ChatFiles(m.files, onOpenImage = { viewImage = it })
                    } else if (com.haut.assistant.ai.AiText.plainAnswer(text).isBlank()) {
                        // 洗完是空的（历史里那条只有一个 ```tool 块）：不画空气泡
                        Spacer(Modifier.height(0.dp))
                    } else {
                        // AI 的回答也做成气泡（2026-12-01 用户要求）：左边一条浅色圆角卡，
                        // 头尾带「AI · 时间 · 用时」
                        Row(
                            Modifier.fillMaxWidth()
                                .animateItem()
                                .combinedClickable(
                                    onClick = { },
                                    onLongClick = {
                                        // 长按先给一下触觉反馈（2026-12-02）：手指在动时也有确认感
                                        runCatching { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
                                        textSheet = m
                                    }
                                )
                                // F7：一句「AI 回答：…共 N 步」，步骤细节留给展开按钮
                                .semantics(mergeDescendants = true) {
                                    contentDescription = com.haut.assistant.ai.A11yText
                                        .bubble(who, plainAnswerOrText(text), m.trace.size)
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            Box(
                                Modifier.size(26.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("AI", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary)
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                // 富文本：代码块单独成卡、标题/粗体/行内代码按 Markdown 排，
                                // 并且整块可长按选择（系统菜单里有「全选 / 复制 / 选择一部分」）。
                                // 长消息默认折叠（2026-12-01）：超过 600 字或 18 行先收起
                                val plainCache = remember(m.at, m.text) {
                                    com.haut.assistant.ai.AiText.plainAnswer(text)
                                }
                                val plainLen = plainCache
                                val limit = Prefs.aiFoldLimit(ctx)
                                val tooLong = plainLen.length > limit || plainLen.lines().size > limit / 33
                                var expanded by remember(m.at) { mutableStateOf(!tooLong) }
                                val shownText = if (!tooLong || expanded) text else
                                    // 折叠时也保留 markdown 记号（2026-12-03），别折成纯文本
                                    com.haut.assistant.ai.AnswerClean.markdown(text).take(600) + "…"
                                // **混合内容交给 MarkdownText**（2026-12-03 用户要求「允许嵌套」）：
                                // 它会把整条回答切成 Markdown / HTML 段；HTML 段自己走 WebView，
                                // 文字段继续按 markdown 解析。这里不再整条判断"是不是 HTML" ——
                                // 那样一条 Markdown 里夹一个 <div> 就会把整篇当网页渲染。
                                MarkdownText(
                                    raw = shownText,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(GdRadius.bubble))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                )
                                // AI 决定引用的文件卡片 / 图片（2026-12-03 card.show）
                                if (m.files.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    ChatFiles(m.files, onOpenImage = { viewImage = it })
                                }
                                // 回答下面那排轻动作（2026-12-03 改成 **图标**，不再写字）：
                                // 复制 / 朗读 / 有用 / 没用 / 重试 / 分享
                                if (text.isNotBlank() && !isBusy(conversation)) {
                                    Row(
                                        Modifier.padding(top = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            modifier = Modifier.size(30.dp),
                                            onClick = {
                                                clip.setText(androidx.compose.ui.text.AnnotatedString(text))
                                                loginNote = "已复制这条回答"
                                            }
                                        ) {
                                            Icon(
                                                Icons.Filled.ContentCopy, "复制",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(
                                            modifier = Modifier.size(30.dp),
                                            onClick = { speakAnswer(text, m.msgId) }
                                        ) {
                                            Icon(
                                                Icons.Filled.VolumeUp, "朗读",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        // 有用 / 没用（2026-12-03）：云端 feedbacks，只有新消息才有 id
                                        IconButton(
                                            modifier = Modifier.size(30.dp),
                                            onClick = { sendFeedback(m, "like") }
                                        ) {
                                            Icon(
                                                Icons.Filled.ThumbUp, "有用",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(
                                            modifier = Modifier.size(30.dp),
                                            onClick = { sendFeedback(m, "dislike") }
                                        ) {
                                            Icon(
                                                Icons.Filled.ThumbDown, "没用",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(
                                            modifier = Modifier.size(30.dp),
                                            onClick = {
                                                val at = visibleMsgs.indexOfFirst { it === m }
                                                val q = if (at > 0) visibleMsgs.subList(0, at)
                                                    .lastOrNull { it.who == "你" }?.text else null
                                                if (q.isNullOrBlank()) loginNote = "这条前面没有提问，重试不了"
                                                else if (busy) loginNote = "AI 还在回答，先停一下再重试"
                                                else send(q, mode == AgentSpec.Mode.PRO.key)
                                            }
                                        ) {
                                            Icon(
                                                Icons.Filled.Refresh, "重试",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(
                                            modifier = Modifier.size(30.dp),
                                            onClick = {
                                                val path = com.haut.assistant.ui.common.LogExport.writeText(
                                                    ctx, "AI回答-" + System.currentTimeMillis() + ".txt", text
                                                )
                                                if (path != null) {
                                                    com.haut.assistant.ui.common.LogExport.shareFile(
                                                        ctx, java.io.File(path), "text/plain", "AI 回答"
                                                    )
                                                    loginNote = "已导出这条回答"
                                                } else loginNote = "导出失败：写不进下载目录"
                                            }
                                        ) {
                                            Icon(
                                                Icons.Filled.Share, "分享",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                                if (tooLong) {
                                    Row(
                                        Modifier.fillMaxWidth().clickable { expanded = !expanded },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            AppIcons.ChevronDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                                .rotate(if (expanded) 180f else 0f),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            if (expanded) "收起" else "展开全部（共 " + plainLen.length + " 字）",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                // **过程就在回答下面，点一下就地展开**（2026-12-03 用户要求「显示调用工具/思考/修改文件等过程」）。
                // 以前这里只有一颗「查看思考记录」把内容塞进浮窗，等于把过程藏起来了；
                // 现在标题行直接写清「思考几段、调了几次工具、动过几个文件」，展开就是逐行过程
                // （浮窗还留着：长过程截到 40 行，想看全的点标题行右边那颗图标）。
                // 一步都没有（只深度思考、没调工具）就不摆这块 —— 会出现「（0 步）」点了是空的。
                val stepsOfMine = remember(m.at) {
                    com.haut.assistant.ai.AgentTrace.trim(m.trace)
                        .filter { com.haut.assistant.ai.TraceText.countsAsStep(it.kind) }
                }
                if (stepsOfMine.isNotEmpty()) {
                    var showSteps by remember(m.at) { mutableStateOf(false) }
                    val head = remember(m.at) {
                        com.haut.assistant.ai.TraceText.digest(stepsOfMine)
                    }
                    Row(
                        Modifier.padding(top = 4.dp).clickable { showSteps = !showSteps },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Timeline, null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            (if (showSteps) "▾ " else "▸ ") + head + "（" + stepsOfMine.size + " 步）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (showSteps) {
                        Column(
                            Modifier.padding(top = 2.dp, start = 19.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f))
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            // 每一行都能点开看详情（思考原文 / 工具入参 / 工具返回正文）
                            TraceStepList(
                                steps = stepsOfMine,
                                collapseKey = "${m.at}#${m.text.length}",
                                maxRows = 40
                            )
                        }
                    }
                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        clock +
                                            (if (m.costMs > 0) " · 思考与执行 " +
                                                com.haut.assistant.ai.AgentHudText.secondsText(m.costMs) else ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                // AI 的选择卡（在对话流里，历史保持可见；选完以「你：选项」记录在下面）
                val askInline = askChoice
                if (askInline != null) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
                                .padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "AI 想先问你一句",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                // × 取消（2026-12-02）：直接关掉也让 AI 继续，不再卡在「等选择」
                                TextButton(onClick = { cancelAsk() }) {
                                    Text("×", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(askInline.question, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            for (o in askInline.options) {
                                OutlinedButton(
                                    onClick = { answerAsk(o) },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                ) { Text(o, style = MaterialTheme.typography.bodyMedium) }
                            }
                            // 自由输入：选项都不合适时直接打一句
                            androidx.compose.foundation.layout.Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                            ) {
                                androidx.compose.material3.OutlinedTextField(
                                    value = askFree,
                                    onValueChange = { askFree = it },
                                    placeholder = { Text("或者自己说…", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        val t = askFree.trim()
                                        if (t.isNotEmpty()) answerAsk(t)
                                    },
                                    enabled = askFree.isNotBlank()
                                ) { Text("发送") }
                            }
                            TextButton(onClick = { cancelAsk() }) {
                                Text("取消（先不选）", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // **状态与流式草稿合成一条**（2026-12-03 用户要求：别上下各占一块）。
                // 草稿为空时它就是原来那张状态卡；有草稿时状态头在上、回答正文在下，同一个圆角块。
                // 固定 key 仍然是必须的：状态卡位置一动就不能让打字机重建。
                // 判据用「真的调过工具」而不是「有过任何一条跟踪」：只深度思考的那一轮
                // 以前会永远留一张「已完成分析（0 步）」的卡在回答下面（2026-12-03 实测）。
                // **只在跑的时候占位**：跑完就收掉，交给下面那条最终气泡（它的「查看思考记录」
                // 里能看到全部步骤）。以前跑完还留一张「已完成分析」的空卡，跟回答上下各占一块
                // （2026-12-03 模拟器 r3.png 拍到的就是它）。
                val runToolSteps = com.haut.assistant.ai.AgentTrace.answerSteps(trace)
                if (pending.isNotBlank() || busy) {
                    item(key = "run-block") {
                        // 500ms 一跳，只为把「用时」走起来；文本本身每帧只拼一行，很便宜
                        var tick by remember { mutableStateOf(0) }
                        androidx.compose.runtime.LaunchedEffect(busy) {
                            while (busy) {
                                kotlinx.coroutines.delay(500)
                                // 不可见时不累加（回来再算，反正用的是 startedAt 差值）
                                if (pageVisible) tick++
                            }
                        }
                        // 打字机（2026-12-01 实测：上游是「整段」给，不是逐字给，所以自己逐字揭示）
                        // **常驻循环、只增不减**：以前每来一次增量就重启、把 revealed 归零，
                        // 画面就是「清空 → 重新吐字」来回闪（2026-12-03 用户图 2/3）。
                        var revealed by remember { mutableStateOf(0) }
                        val livePending by androidx.compose.runtime.rememberUpdatedState(pending)
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            while (true) {
                                val target = livePending.length
                                if (revealed > target) revealed = target
                                if (revealed < target) {
                                    // 自适应揭示（2026-12-02 提速）：长回答不能十几秒才显示完
                                    val remain = target - revealed
                                    val step = when {
                                        remain > 600 -> 48
                                        remain > 200 -> 14
                                        else -> 4
                                    }
                                    revealed = minOf(target, revealed + step)
                                    kotlinx.coroutines.delay(16)
                                } else {
                                    kotlinx.coroutines.delay(40)
                                }
                            }
                        }
                        val elapsed = if (thinkStart > 0L) System.currentTimeMillis() - thinkStart else 0L
                        val currentTool = com.haut.assistant.ai.AgentTrace.trim(trace)
                            .lastOrNull { it.kind == com.haut.assistant.ai.AgentTrace.Kind.TOOL }
                            ?.let { com.haut.assistant.ai.AgentTrace.toolOf(it) }.orEmpty()
                        // 每一步的显示文本（纯字符串，预先算好）
                        val runSteps = remember(trace) { com.haut.assistant.ai.AgentTrace.trim(trace) }
                        val shown = remember(runSteps) {
                            runSteps.map { com.haut.assistant.ai.TraceText.stepLine(it) }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Box(
                                Modifier.size(26.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    if (busy) com.haut.assistant.ai.TraceText.runningTitle(currentTool)
                                    else com.haut.assistant.ai.TraceText.DONE_TITLE,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (busy) {
                                    Text(
                                        com.haut.assistant.ai.TraceText.runningSub(
                                            if (pending.isBlank()) "" else "正在接收回答", elapsed + tick * 0L
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                    )
                                }
                                if (pending.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    val head = pending.take(minOf(revealed, pending.length))
                                    // 流式期间不原样显示源码（2026-12-03 图 13/15）：每 24 字才重算一次
                                    val draft = androidx.compose.runtime.remember(head.length / 24) {
                                        com.haut.assistant.ai.AiText.streamDisplay(head)
                                    }
                                    Text(
                                        draft,
                                        style = MaterialTheme.typography.bodyMedium,
                                        // F7：流式回答用「礼貌」播报，别每来一段就打断用户
                                        modifier = Modifier.semantics {
                                            liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                                        }
                                    )
                                }
                                // **过程要看得见**（2026-12-03 用户要求「显示调用工具/思考/修改文件等过程」）：
                                // 以前这些行全藏在「展开步骤」后面，跑的时候界面上只有一行「正在分析请求」，
                                // 看不出模型到底在调什么工具、改哪个文件。现在**运行时实时铺出最近的步骤**，
                                // 跑完以后最终气泡里也有可展开的过程。
                                // 只铺最近 6 行：再多就不是「看进度」而是「读日志」了。
                                // 每一行点开看详情（2026-12-04：思考原文 / 工具入参 / 工具返回）
                                val liveSteps = runSteps.filter {
                                    com.haut.assistant.ai.TraceText.countsAsStep(it.kind)
                                }
                                if (busy && liveSteps.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    TraceStepList(
                                        steps = liveSteps,
                                        collapseKey = runConv + "#" + runSteps.size,
                                        maxRows = 6
                                    )
                                }
                                // 只有真的干过活（思考之外还有工具/结果/失败）才给「展开全部」入口：
                                // 只「深度思考」时点开一片空（2026-12-03 模拟器实测）。
                                val runStepCount = runToolSteps
                                if (runStepCount > 0) {
                                    Text(
                                        if (traceOpen) "▾ 收起完整过程" else "▸ 展开完整过程（${com.haut.assistant.ai.AgentTrace.answerSteps(trace)} 步）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clickable { traceOpen = !traceOpen }
                                            // F7：读屏时把「点它会怎样 + 共几步」说清楚，别只念一个箭头
                                            .semantics {
                                                stateDescription = if (traceOpen) "已展开" else "已收起"
                                                contentDescription = "执行步骤，共 " +
                                                    com.haut.assistant.ai.AgentTrace.answerSteps(trace) + " 步"
                                            }
                                    )
                                }
                                if (traceOpen && runStepCount > 0) {
                                    androidx.compose.foundation.layout.Column(Modifier.animateContentSize()) {
                                        TraceStepList(
                                            steps = liveSteps,
                                            collapseKey = runConv + "#full#",
                                            maxRows = 40,
                                            // F7：展开时整段念一句，而不是十几行逐条抢读
                                            a11ySummary = com.haut.assistant.ai.A11yText.steps(shown.takeLast(40))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val pp = phonePlan
                if (pp != null) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text(
                                com.haut.assistant.ai.AgentPlan.title(pp),
                                style = MaterialTheme.typography.labelLarge
                            )
                            for ((i, st) in pp.withIndex()) {
                                Text(
                                    (i + 1).toString() + ". " + st,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    phonePlan = null
                                    val c = cont
                                    cont = null
                                    if (c != null) scope.launch { runAgent(c.question, c.tools, c.carry, c.round, conversation) }
                                }) { Text("开始执行") }
                                OutlinedButton(onClick = {
                                    phonePlan = null
                                    cont = null
                                    loginNote = "计划已放弃，什么都没做。"
                                }) { Text("放弃") }
                            }
                        }
                    }
                }
                val p0 = plan
                if (p0 != null) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text("执行计划（逐条确认）", style = MaterialTheme.typography.labelMedium)
                            Text(com.haut.assistant.ai.CleanPlan.summary(p0),
                                style = MaterialTheme.typography.bodySmall)
                            for ((i, it) in p0.items.withIndex()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Checkbox(
                                        checked = picked.contains(i),
                                        onCheckedChange = { on -> picked = if (on) picked + i else picked - i }
                                    )
                                    Text(it.line(), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = picked.isNotEmpty() && !busy,
                                    onClick = {
                                        busy = true
                                        scope.launch {
                                            val tree = Prefs.agentWorkspaceUri(ctx)
                                            var done = 0
                                            for (i in picked) {
                                                val it = p0.items[i]
                                                val ok = withContext(Dispatchers.IO) {
                                                    if (it.kind == com.haut.assistant.ai.CleanPlan.Item.Kind.DELETE)
                                                        com.haut.assistant.ai.Workspace.delete(ctx, tree, it.from)
                                                    else
                                                        com.haut.assistant.ai.Workspace.move(ctx, tree, it.from, it.to)
                                                }
                                                if (ok) done++
                                            }
                                            messages.add(AiBubble("工具", ("已按计划执行 " + done + " / " + picked.size + " 条")))
                                            plan = null
                                            busy = false
                                        }
                                    }
                                ) { Text("执行选中的 " + picked.size + " 条") }
                                OutlinedButton(onClick = { plan = null }) { Text("放弃") }
                            }
                            Text(
                                "删除与移动只作用于工作区那一个目录；相册照片不会被这段计划删到。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 队列条挪到输入框**上方**（2026-12-02 用户要求）：一眼看到还排着什么，
            // 不用先点开对话框才知道。
            // 队列条出现/消失做展开收拢动画（2026-12-02 UI 流畅度）
            AnimatedVisibility(
                visible = queueOf(qKey()).isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val qn = queueOf(qKey()).size
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showQueue = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                            Text(
                                "排队 " + qn + " 条 · 点这里管理",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { jumpQueue() }) {
                            Text("插队", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    val preview = queueOf(qKey()).take(2)
                    for ((i, item) in preview.withIndex()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (i + 1).toString() + ". " + item.replace("\n", " ").take(34),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                val q = queueOf(qKey())
                                val idx = q.indexOf(item)
                                if (idx >= 0 && idx < q.size) q.removeAt(idx)
                            }) { Text("删", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    if (qn > preview.size) {
                        Text(
                            "（还有 " + (qn - preview.size) + " 条，点上面管理）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // toast：自动消失的一条提示（登录结果 / 保存到哪 / 复制成功…）。
            // 放在输入条**正上方**（2026-12-03 真机截图：原来吸在屏底，盖住了输入框里的提示字）。
            androidx.compose.animation.AnimatedVisibility(
                visible = toastOn,
                enter = androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.fadeOut(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
            ) {
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shape = RoundedCornerShape(GdRadius.dialog),
                    tonalElevation = 3.dp
                ) {
                    Text(
                        noteToast,
                        style = MaterialTheme.typography.bodySmall,
                        // **最多两行**（2026-12-03 图 1）：日志式长句会把这条白条撑到两指高、
                        // 压住下面输入框；超出就省略，完整的话去「设置 → 状态」看。
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            // ── 输入条（DeepSeek 那种圆角盒子：上面打字，下面一排开关与按钮）
            // 输入条按设计令牌重排（2026-12-10 Phase 3）：圆角走 GdRadius.dialog、内边距走 GdSpace，
            // 与「更多」页、底栏同一套数字；以前 22/8/6 三个数各写各的，换一页就换一种手感。
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = GdSpace.s2, vertical = GdSpace.s1)
                    .clip(RoundedCornerShape(GdRadius.dialog))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = GdSpace.s2, vertical = GdSpace.s1)
            ) {
                // 登录失败时的显眼出口（2026-12-01）：CAS 要验证码时，只有网页登录能过
            if (loginNote.contains("验证码") || loginNote.contains("没换到 Web 票")) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    OutlinedButton(onClick = {
                        runCatching {
                            webLogin.launch(android.content.Intent(ctx, AiWebLoginActivity::class.java))
                        }
                    }) { Text("用网页登录（验证码你手点）") }
                }
            }

            // 输入区（2026-12-01 按用户给的那张截图重做）：
                // 上面是可以多行长的输入框（无边框），下面一排：＋ / 联网 / 模型标签 / 圆形发送。
                if (voiceMode) {
                    // 「按住说话」块（2026-12-08 用户截图）：**只换掉输入区这一块**，
                    // 下面那排（智能搜索 / ＋ / 麦克风 / 发送）一动不动。
                    // 按下开始听、松手交卷：识别成句就发；AI 正忙就按原来那条路排到队首。
                    Box(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = GdSpace.s1, vertical = 2.dp)
                            .height(GdSpace.fieldHeight)
                            .clip(RoundedCornerShape(GdRadius.field))
                            .background(
                                if (holding) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .pointerInput(voiceMode) {
                                detectTapGestures(onPress = {
                                    holding = true
                                    startLiveVoice()
                                    tryAwaitRelease()
                                    holding = false
                                    finishVoiceHold()
                                })
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when {
                                holding -> "松开，结束"
                                liveText.isNotBlank() -> liveText
                                liveOn -> "在听…"
                                else -> "按住说话"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (holding) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                } else {
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(
                        MaterialTheme.colorScheme.primary
                    ),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
                        .onPreviewKeyEvent { ev ->
                            // 外接键盘（2026-12-02 F6）：Ctrl+Enter 发送、Esc 停止
                            if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                ev.key == androidx.compose.ui.input.key.Key.Enter &&
                                    ev.isCtrlPressed && input.isNotBlank() -> {
                                    // 忙碌时 Ctrl+Enter 与那颗圆按钮一致：打断上一轮、这句马上发
                                    val t = input
                                    input = ""
                                    if (busy) {
                                        stopRun()
                                        queueOf(qKey()).add(0, t)
                                    } else {
                                        send(t, true)
                                    }
                                    true
                                }
                                ev.key == androidx.compose.ui.input.key.Key.Escape && busy -> {
                                    stopRun()
                                    loginNote = "已停止（Esc）"
                                    true
                                }
                                else -> false
                            }
                        },
                    decorationBox = { inner ->
                        if (input.isBlank()) {
                            Text(
                                "发消息或按住说话",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        inner()
                    }
                )
                }

                // 动作行（2026-12-03 压缩成一行，贴齐 DeepSeek 输入条）：
                // 左边是小胶囊「智能搜索」，中间图标，右边发送。
                //
                // 横屏 + 键盘弹起时**整行收成 0 高**（2026-12-10 实测）：800×360dp 的横屏里，
                // 键盘占掉两百多 dp，顶栏 56 + 输入卡两行 90 之后消息区只剩十几 dp，
                // 对话框里的字被输入卡盖住，等于看不见。收掉这一行后消息区回到能看到两行。
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = if (compactInput) 0.dp else 1.dp)
                        .height(if (compactInput) 0.dp else 28.dp)
                        .clipToBounds(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // 智能搜索胶囊（原来的独立一行并进来；默认关）
                    androidx.compose.material3.Surface(
                        onClick = { web = !web; Prefs.setAgentWebSearch(ctx, web) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (web) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.height(28.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                AppIcons.Globe, contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (web) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "智能搜索",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (web) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { showAttach = !showAttach }, enabled = !busy) {
                        Icon(AppIcons.Plus, contentDescription = "附件")
                    }
                    IconButton(
                        // 点一下把输入区换成「按住说话」那一块（2026-12-08 用户截图）；
                        // 再点回键盘。真正开始听是**按住**那一刻，不是点这一下。
                        onClick = {
                            if (voiceMode) {
                                stopLiveVoice()
                                voiceMode = false
                            } else {
                                voiceMode = true
                            }
                        },
                        enabled = !busy
                    ) {
                        Icon(
                            AppIcons.Mic,
                            contentDescription = if (voiceMode) "切回键盘" else "按住说话",
                            tint = if (voiceMode) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // **一颗按钮两用**（2026-12-03 用户图 2）：
                    //  · 没字 + AI 在干活 → 停止（红色方块）
                    //  · 有字 → 发送；AI 正在干活时就是「打断并发送」——
                    //    当前这轮立刻收尾，这句排到队首，收尾时自动接着发。
                    // 原来「暂停 / 停止 / ☰ / 发送」四颗并排，右下角挤成一排图标，去掉三颗。
                    // 没票也允许点发送：send() 会先在后台自动登录再发，只有空输入才禁用。
                    val canSend = input.isNotBlank()
                    val act = ComposerAction.of(busy, input, canSend)
                    val stopping = ComposerAction.isStop(act)
                    FilledIconButton(
                        onClick = {
                            when (act) {
                                ComposerAction.Kind.STOP -> stopRun()
                                ComposerAction.Kind.SEND -> {
                                    val t = input
                                    input = ""
                                    send(t, mode == AgentSpec.Mode.PRO.key)
                                }
                                ComposerAction.Kind.INTERRUPT_SEND -> {
                                    val t = input
                                    input = ""
                                    stopRun()
                                    queueOf(qKey()).add(0, t)
                                    loginNote = "已打断上一轮，这句马上发。"
                                }
                                ComposerAction.Kind.DISABLED -> Unit
                            }
                        },
                        enabled = act != ComposerAction.Kind.DISABLED,
                        colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (stopping) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            if (stopping) AppIcons.Stop else AppIcons.SendUp,
                            contentDescription = if (stopping) "停止" else "发送"
                        )
                    }
                }
                if (showAttach) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showAttach = false; takePhoto() }) { Text("拍一张") }
                        OutlinedButton(onClick = { showAttach = false; imagePickerMulti.launch(arrayOf("image/*")) }) { Text("相册（不限张数）") }
                        OutlinedButton(onClick = { showAttach = false; upPickerMulti.launch(arrayOf("*/*")) }) { Text("文件（可多选）") }
                        OutlinedButton(onClick = { showAttach = false; voiceLauncher.launch(Voice.recognizeIntent()) }) { Text("语音") }
                    }
                }
                if (attached.isNotEmpty()) {
                    // 附件预览（2026-12-01 用户要求「做成截图里那样」）：
                    // 缩略图/文件角标 + 名字 + 状态（上传中 / 失败可重试 / 已就绪）+ 右上角 ×。
                    // **选完立刻出现**，不再等上传成功——上传失败也留在原地标红。
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for ((idx, item) in attached.withIndex()) {
                            val failed = item.state == Attach.STATE_FAILED
                            val uploading = item.state == Attach.STATE_UPLOADING
                            Box(Modifier.width(96.dp)) {
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (failed)
                                            MaterialTheme.colorScheme.errorContainer
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                ) {
                                    Column(Modifier.padding(6.dp)) {
                                        val thumb: androidx.compose.ui.graphics.ImageBitmap? =
                                            if (item.uri != null) remember(item.uri) { decodeThumb(ctx, item.uri, 120) } else null
                                        if (thumb != null) {
                                            Image(
                                                bitmap = thumb,
                                                contentDescription = item.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxWidth().height(60.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                            )
                                        } else {
                                            // 非图片：给一个文件角标（扩展名），而不是空白
                                            Box(
                                                Modifier.fillMaxWidth().height(60.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(MaterialTheme.colorScheme.surface),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    item.name.substringAfterLast('.', "文件").uppercase().take(4),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            item.name.take(12),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                        Text(
                                            when {
                                                uploading -> "上传中…"
                                                failed -> item.err.ifBlank { "失败" } + "（点我重试）"
                                                else -> "已就绪"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                failed -> MaterialTheme.colorScheme.error
                                                uploading -> MaterialTheme.colorScheme.onSurfaceVariant
                                                else -> MaterialTheme.colorScheme.primary
                                            },
                                            maxLines = 1,
                                            modifier = if (failed) Modifier.clickable { retryAttach(item) } else Modifier
                                        )
                                    }
                                }
                                Text(
                                    "×",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp)
                                        .clickable { attached = attached.filterIndexed { i, _ -> i != idx } }
                                )
                            }
                        }
                    }
                    Text(
                        when {
                            attached.any { it.state == Attach.STATE_UPLOADING } ->
                                "还有 " + attached.count { it.state == Attach.STATE_UPLOADING } + " 个在上传，传完再发"
                            attached.any { it.state == Attach.STATE_FAILED } ->
                                "有 " + attached.count { it.state == Attach.STATE_FAILED } + " 个没传上去：点它重试，或点 × 去掉；点这里清空全部"
                            else -> "点 × 摘掉某一个；点这里清空全部"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { attached = emptyList() }
                    )
                }
                if (pending.isNotBlank()) {
                    TextButton(onClick = { Voice.stop() }) { Text("停止朗读", style = MaterialTheme.typography.labelSmall) }
                }
            }

            // 底部那行「N 轮 · N 步 · 有票 · 耗时」删掉了（2026-12-03）：
            // 图 6 红框里那块空白就是它 + 系统栏内边距叠出来的。这些数字在「设置 → 状态」里看。
        }
        // toast 挪到输入条上方（见下面「输入条」前那段），这里只收口
        }
    }

    // 粘贴凭证对话框
    if (showPaste) {
        AlertDialog(
            onDismissRequest = { showPaste = false },
            shape = RoundedCornerShape(GdRadius.dialog),
            title = { Text("粘贴工大 AI 凭证") },
            text = {
                Column {
                    Text(
                        "电脑浏览器打开 chat.haut.edu.cn，登录后按 F12 → Network → 随便发一句话 → " +
                            "点 chat-messages → 复制请求头里 authorization 冒号后面那串（Bearer 后面的 JWT）。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text("粘贴到这里（可带 Bearer 前缀）") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val raw = pasteText.trim().removePrefix("Bearer").removePrefix("bearer").trim()
                    if (raw.isBlank()) return@TextButton
                    showPaste = false
                    busy = true
                    loginNote = "正在用你贴的票换 Web 票…"
                    scope.launch {
                        consoleToken = raw
                        val web = withContext(Dispatchers.IO) { AiLogin.webTokenFromConsole(raw) }
                        if (web.isBlank()) {
                            loginNote = "这张票没换成 Web 票（可能过期了，或者复制少了字符）"
                        } else {
                            token = web
                            Prefs.setAiConsoleToken(ctx, raw)
                            Prefs.setAiWebToken(ctx, web)
                            loginNote = "凭证已接上，可以问了。"
                            vm.pendingAsk?.let { q ->
                                vm.pendingAsk = null
                                messages.add(AiBubble("你", q))
                                saveMsg("你", q)
                                scope.launch { runAgent(q, true, "", 0, conversation) }
                            }
                        }
                        busy = false
                    }
                }) { Text("接上") }
            },
            dismissButton = { TextButton(onClick = { showPaste = false }) { Text("取消") } }
        )
    }

    // 抽屉一打开就去拉一次远端会话列表：本机只存问过的那几条，
    // 电脑上聊过的那些这里原来根本看不到（2026-12-01 用户反馈「会话记录拿不到」）
    // 会话列表 20 秒内不重复拉（2026-12-02 API 效率）：抽屉一开一关就一次请求太浪费
    var lastConvFetch by remember { mutableStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(drawerOpen) {
        if (!drawerOpen) return@LaunchedEffect
        if (token.isBlank()) return@LaunchedEffect
        val nowMs = System.currentTimeMillis()
        if (convs.isNotEmpty() && nowMs - lastConvFetch < 20_000L) return@LaunchedEffect
        lastConvFetch = nowMs
        val remote = withContext(Dispatchers.IO) { AiChat.conversations(token, consoleToken, appCode) }
        if (remote.isEmpty()) {
            val localRows = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
            // 远端拉不到就把**本机会话**铺进列表（2026-12-02）：以前只写一句提示，
            // 用户以为会话都没了。按第一条「你」的消息做标题，最多 30 条。
            val now = System.currentTimeMillis()
            val have = convs.map { it.id }.toSet()
            val byConv = localRows.filter { it.conv.isNotBlank() }.groupBy { it.conv }
            val add = byConv.entries
                .filter { it.key !in have }
                .sortedByDescending { e -> localRows.indexOfLast { it.conv == e.key } }
                .take(30)
                .mapIndexed { i, e ->
                    val title = com.haut.assistant.ai.Conversations.titleOf(
                        e.value.firstOrNull { it.who == "你" }?.text ?: ""
                    )
                    com.haut.assistant.ai.Conversations.Item(e.key, title, now - i * 1000L)
                }
            if (add.isNotEmpty()) {
                convs = (convs + add).sortedByDescending { it.atMs }
                    .take(com.haut.assistant.ai.Conversations.MAX)
                Prefs.setAiConversations(ctx, com.haut.assistant.ai.Conversations.encode(convs))
            }
            remoteNote = "本机记录 " + localRows.size + " 条 · " + byConv.size + " 个本机会话" +
                "（远端没拉到：票可能过期，或这台手机还没聊过）"
            return@LaunchedEffect
        }
        val localRows = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
        remoteNote = "本机记录 " + localRows.size + " 条（" +
            localRows.map { it.conv }.distinct().count { it.isNotBlank() } + " 个会话）· 远端 " +
            remote.size + " 个会话"
        val localIds = convs.map { it.id }.toSet()
        val add = remote.filter { it.id !in localIds }
        if (add.isNotEmpty()) {
            convs = convs + add.map {
                com.haut.assistant.ai.Conversations.Item(
                    id = it.id,
                    title = it.name.ifBlank { "未命名" },
                    atMs = it.updatedAtMs
                )
            }
            Prefs.setAiConversations(ctx, com.haut.assistant.ai.Conversations.encode(convs))
        }
    }

    // ── 会话抽屉：点 ☰ 从左边滑出（2026-11-30）
    if (drawerOpen) {
        // 遮罩：点一下关掉
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                .clickable { drawerOpen = false }
        )
        Column(
            Modifier.fillMaxHeight().width(300.dp).statusBarsPadding()
                .background(MaterialTheme.colorScheme.surface)
                .padding(start = 12.dp, end = 8.dp, top = 16.dp, bottom = 12.dp)
        ) {
            OutlinedTextField(
                value = convQuery,
                onValueChange = { convQuery = it },
                placeholder = { Text("搜索对话内容…", style = MaterialTheme.typography.labelSmall) },
                leadingIcon = { Icon(AppIcons.Find, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = {
                // 2026-12-02 修「左上角新会话无效」：这里以前只清了会话 id、没清消息/轨迹/队列，
                // 用户看着就像没反应。统一走 newConversation()。
                drawerOpen = false
                newConversation()
            }) { Text("＋ 新会话", style = MaterialTheme.typography.bodyMedium) }
            // 「只看最近两轮」从标题下面挪到这里（2026-12-03）：它是个看历史的方式，
            // 不是每次都要看的开关，放在抽屉里正好。
            TextButton(onClick = { foldTurns = !foldTurns }) {
                Text(
                    if (foldTurns) "显示全部轮次" else "只看最近两轮",
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(Modifier.height(4.dp))
            // 列表：按「今天 / 昨天 / 更早」分组（与 DeepSeek 那张一致）
            val now = System.currentTimeMillis()
            val dayMs = 24L * 3600 * 1000
            // 置顶在前、归档在后（2026-12-01 用户要求「会话管理」）
            val shown = com.haut.assistant.ai.ChatMeta
                .order(convs.filter { convQuery.isBlank() || it.display.contains(convQuery, true) }, { it.id }, chatMeta)
            fun groupOf(ts: Long): String = when {
                now - ts < dayMs -> "今天"
                now - ts < 2 * dayMs -> "昨天"
                else -> "更早"
            }
            // 扁平化成 (标题行 | 会话行) 两种格子，LazyColumn 里不能再套 item
            val rows = ArrayList<Pair<String, com.haut.assistant.ai.Conversations.Item?>>()
            var lastG = ""
            for (c in shown) {
                val g = groupOf(c.atMs)
                if (g != lastG) { lastG = g; rows.add(g to null) }
                rows.add("" to c)
            }
            if (remoteNote.isNotBlank()) {
                Text(remoteNote, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (shown.isEmpty()) {
                Text(
                    if (convs.isEmpty()) "还没有会话。问一句就会自动建一条。"
                    else "没有匹配「" + convQuery + "」的会话。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
            androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(rows.size) { idx ->
                    val (head, conv) = rows[idx]
                    if (conv == null) {
                        Text(
                            head, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                        )
                    } else {
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { openConversation(conv.id, conv.display) }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val flags = chatMeta[conv.id] ?: com.haut.assistant.ai.ChatMeta.Flags()
                            // **正在回答的那条给一颗小圆点**（2026-12-03 用户要求：与会话外那条
                            // 「另一条会话正在回答」横条用同一份判断 `isBusy(id)`）。
                            // 判据只有一份，抽屉与横条不会一个说在跑、一个说没有。
                            if (isBusy(conv.id)) {
                                Box(
                                    Modifier.size(7.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .semantics { contentDescription = "正在回答" }
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                (if (flags.pinned) "▲ " else "") + conv.display +
                                    (if (flags.archived) " ·已归档" else ""),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (conversation == conv.id) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1
                            )
                            TextButton(onClick = {
                                togglePinEverywhere(conv)
                            }) {
                                Text(if (flags.pinned) "取消置顶" else "置顶",
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = {
                                chatMeta = com.haut.assistant.ai.ChatMeta.toggleArchive(chatMeta, conv.id)
                                Prefs.setChatMeta(ctx, com.haut.assistant.ai.ChatMeta.encode(chatMeta))
                            }) {
                                Text(if (flags.archived) "取消归档" else "归档",
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { rebuildContext(conv) }) {
                                Text("重建", style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { pendingDeleteConv = conv }) {
                                Text("删", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { drawerOpen = false; showConvs = true }) {
                    Text("管理会话（改名）", style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(
                "当前账号：" + (vm.ui.studentNo.ifBlank { Prefs.studentNo(ctx) }).ifBlank { "未登录" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // 会话改名对话框
    val rt = renameTarget
    if (rt != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("给这个会话改名") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("新名字") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newName = renameText.trim()
                    renameTarget = null
                    if (newName.isBlank() || newName == rt.display) return@TextButton
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            AiChat.renameConversation(token, consoleToken, rt.id, newName, appCode)
                        }
                        if (ok) {
                            convs = com.haut.assistant.ai.Conversations.upsert(
                                com.haut.assistant.ai.Conversations.remove(convs, rt),
                                com.haut.assistant.ai.Conversations.Item(rt.id, newName, rt.atMs)
                            )
                            Prefs.setAiConversations(ctx, com.haut.assistant.ai.Conversations.encode(convs))
                            loginNote = "已改名：" + newName
                        } else {
                            loginNote = "云端没改成功（票可能过期）—— 本地名字没动，免得两边不一致"
                        }
                    }
                }) { Text("改") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } }
        )
    }

    // 图片查看器（D4）+ 标注（D13）：全屏、缩放、画圈/箭头、保存
    val img = viewImage
    if (img != null) {
        val wsTree = Prefs.agentWorkspaceUri(ctx)
        val bmp = androidx.compose.runtime.remember(img, wsTree) {
            runCatching {
                val ins = com.haut.assistant.ai.Workspace.openStream(ctx, wsTree, "", img)
                ins?.use { com.haut.assistant.ui.common.ImageSave.decode(it) }
            }.getOrNull()
        }
        var scale by remember(img) { mutableStateOf(1f) }
        var offset by remember(img) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        var annotate by remember(img) { mutableStateOf(false) }
        var strokes by remember(img) {
            mutableStateOf<List<List<androidx.compose.ui.geometry.Offset>>>(emptyList())
        }
        var canvasSize by remember(img) { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
        val st = androidx.compose.foundation.gestures.rememberTransformableState { z, pan, _ ->
            scale = (scale * z).coerceIn(0.5f, 6f)
            offset += pan
        }
        androidx.compose.ui.window.Dialog(onDismissRequest = { viewImage = null }) {
            androidx.compose.material3.Card {
                Column(Modifier.padding(10.dp)) {
                    Text(img + (if (annotate) " · 标注中" else ""), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(6.dp))
                    if (bmp == null) {
                        Text("打不开这张图（工作区里没找到，或不是图片）", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Box(
                            Modifier.heightIn(max = 420.dp)
                                .onSizeChanged { canvasSize = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }
                        ) {
                            androidx.compose.foundation.Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = img,
                                modifier = Modifier
                                    .heightIn(max = 420.dp)
                                    .then(if (annotate) Modifier else Modifier.transformable(st))
                                    .graphicsLayer(scaleX = scale, scaleY = scale,
                                        translationX = offset.x, translationY = offset.y)
                            )
                            if (annotate) {
                                androidx.compose.foundation.Canvas(
                                    Modifier.matchParentSize()
                                        .pointerInput(Unit) {
                                            detectDragGestures(
                                                onDragStart = { strokes = strokes + listOf(listOf(it)) },
                                                onDrag = { ch, _ ->
                                                    ch.consume()
                                                    val last = strokes.lastOrNull() ?: return@detectDragGestures
                                                    strokes = strokes.dropLast(1) + listOf(last + ch.position)
                                                }
                                            )
                                        }
                                ) {
                                    for (st in strokes) {
                                        if (st.size < 2) continue
                                        val path = androidx.compose.ui.graphics.Path()
                                        path.moveTo(st[0].x, st[0].y)
                                        for (i in 1 until st.size) path.lineTo(st[i].x, st[i].y)
                                        drawPath(
                                            path,
                                            color = androidx.compose.ui.graphics.Color.Red,
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 6f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (bmp != null) {
                            TextButton(onClick = { annotate = !annotate }) {
                                Text(if (annotate) "退出标注" else "标注")
                            }
                            TextButton(onClick = { strokes = emptyList<List<androidx.compose.ui.geometry.Offset>>() }) { Text("清空笔画") }
                            TextButton(onClick = {
                                // 把笔画按画布→位图的比例合成到图上（D13）
                                val w = canvasSize.width.takeIf { it > 0 } ?: bmp.width.toFloat()
                                val k = bmp.width / w
                                val out = bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
                                val c = android.graphics.Canvas(out)
                                val paint = android.graphics.Paint().apply {
                                    color = android.graphics.Color.RED
                                    style = android.graphics.Paint.Style.STROKE
                                    strokeWidth = 6f * k
                                    isAntiAlias = true
                                }
                                for (st in strokes) {
                                    if (st.size < 2) continue
                                    val path = android.graphics.Path()
                                    path.moveTo(st[0].x * k, st[0].y * k)
                                    for (i in 1 until st.size) path.lineTo(st[i].x * k, st[i].y * k)
                                    c.drawPath(path, paint)
                                }
                                val name = img.substringBeforeLast('.') + "-标注.png"
                                val p = com.haut.assistant.ui.common.ImageSave.saveToGallery(ctx, out, name)
                                out.recycle()
                                loginNote = if (p != null) "已保存标注图：$p" else "保存失败"
                            }) { Text("存标注图") }
                            TextButton(onClick = {
                                val ok = com.haut.assistant.ui.common.ImagePrint.print(ctx, bmp, img)
                                loginNote = if (ok) "已打开系统打印面板" else "打不开打印面板（这台设备没有打印服务）"
                            }) { Text("打印") }
                            TextButton(onClick = {
                                val p = com.haut.assistant.ui.common.ImageSave.saveToGallery(ctx, bmp, img)
                                loginNote = if (p != null) "已保存到相册：$p" else "保存失败"
                            }) { Text("存原图") }
                        }
                        TextButton(onClick = { viewImage = null }) { Text("关闭") }
                    }
                }
            }
        }
    }

    // 长按气泡：弹出这一条的全文 —— Dialog 里是**原生可选文本**，能选一段 / 全选 / 复制
    val sheetMsg = textSheet
    if (sheetMsg != null) {
        // 这条回答前面最近的用户问题：判断"是不是在要代码"，决定要不要保留代码块
        val sheetIdx = messages.indexOfFirst { it === sheetMsg }
        val sheetQ = if (sheetIdx > 0) {
            messages.take(sheetIdx).lastOrNull { it.who == "你" }?.text.orEmpty()
        } else ""
        // 2026-12-02 修「对话框偏移」：默认平台宽度在 MIUI 上会被挤到一边，
        // 改成自己定宽 + 居中，长按气泡弹出的面板才稳。
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { textSheet = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 48.dp),
                contentAlignment = Alignment.Center
            ) {
            Card(Modifier.fillMaxWidth().widthIn(max = 560.dp)) {
                Column(Modifier.padding(16.dp)) {
                    // 关闭放右上角（2026-12-03 用户要求）：标题占满左侧，× 一颗就够
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (sheetMsg.who == "你") "你的消息" else "AI 的回答") + " · " +
                                java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                    .format(java.util.Date(sheetMsg.at)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { textSheet = null },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close, "关闭",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            // 详情弹窗也要洗（2026-12-03 图 4：这里直接吐整段源码与 `**`）。
                            // plainAnswer 另外去掉 `**`、反引号与行首 #，详情里不该出现排版记号。
                            com.haut.assistant.ai.AiText.plainAnswer(
                                com.haut.assistant.ai.AnswerClean.clean(sheetMsg.text, sheetQ)
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .heightIn(max = 420.dp)
                                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(
                            onClick = {
                                clip.setText(
                                    androidx.compose.ui.text.AnnotatedString(
                                        com.haut.assistant.ai.AnswerClean.clean(sheetMsg.text, sheetQ)
                                    )
                                )
                                textSheet = null
                                loginNote = "已复制这条消息（网页源码已清掉）。"
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Filled.ContentCopy, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("复制全部", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(
                            onClick = { speakAnswer(sheetMsg.text, sheetMsg.msgId) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Filled.VolumeUp, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("朗读", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    // 消息级操作（2026-12-02 A3/A9/A10）
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        if (sheetMsg.who == "你") {
                            TextButton(onClick = {
                                val t = sheetMsg.text
                                textSheet = null
                                send(t, true)
                            }) { Text("重新发送", style = MaterialTheme.typography.labelSmall) }
                        }
                        TextButton(onClick = {
                            val idx = messages.indexOfFirst { it === sheetMsg }
                            if (idx >= 0) {
                                val ok = Prefs.pinAdd(ctx, conversation, sheetMsg.text)
                                loginNote = if (ok.isNotEmpty()) "已固定到长期上下文（" + ok.size + " 条）" else "没固定上"
                            }
                            textSheet = null
                        }) { Text("固定到上下文", style = MaterialTheme.typography.labelSmall) }
                        TextButton(onClick = {
                            val idx = messages.indexOfFirst { it === sheetMsg }
                            if (idx >= 1) forkFrom(idx) else loginNote = "这条之前没有内容，开不了分支"
                            textSheet = null
                        }) { Text("从这里另开", style = MaterialTheme.typography.labelSmall) }
                        TextButton(onClick = {
                            if (sheetMsg.trace.isEmpty()) {
                                loginNote = "这条没有轨迹"
                            } else {
                                val js = com.haut.assistant.ai.TraceExport.json(sheetMsg.trace)
                                val path = com.haut.assistant.ui.common.LogExport.writeText(
                                    ctx, com.haut.assistant.ai.TraceExport.fileName(), js
                                )
                                if (path != null) {
                                    com.haut.assistant.ui.common.LogExport.shareFile(
                                        ctx, java.io.File(path), "application/json", "执行轨迹"
                                    )
                                    loginNote = "已导出 " + sheetMsg.trace.size + " 步轨迹"
                                } else loginNote = "导出失败"
                            }
                            textSheet = null
                        }) { Text("导出轨迹", style = MaterialTheme.typography.labelSmall) }
                        TextButton(onClick = {
                            val idx = messages.indexOfFirst { it === sheetMsg }
                            if (idx >= 0) {
                                messages.removeAt(idx)
                                // 本机记录里也删掉一条（按 谁+内容 匹配一次）
                                val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx)).toMutableList()
                                val at = all.indexOfFirst { it.conv == conversation && it.who == sheetMsg.who && it.text == sheetMsg.text }
                                if (at >= 0) {
                                    all.removeAt(at)
                                    Prefs.setAiMessages(ctx, com.haut.assistant.ai.ConvStore.encode(all))
                                }
                                loginNote = "已删除这条消息"
                            }
                            textSheet = null
                        }) { Text("删除", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
            }
        }
    }

    // 思考记录浮窗（2026-12-03）：线性画出「第 1 次 → 第 2 次 → … → 结果」
    val traceMsg = traceSheet
    if (traceMsg != null) {
        TraceTimelineCard(traceMsg) { traceSheet = null }
    }

    // 预览注入的提示词（2026-12-03）
    if (showPromptPreview) {
        val preview = remember {
            runCatching {
                AgentSpec.promptFor(
                    modeOf(mode), tierOf(tier), permOf(perm),
                    Prefs.agentWorkspaceName(ctx), deep, web,
                    Prefs.agentShellOn(ctx), Prefs.agentAskUser(ctx),
                    Prefs.agentSubAgentOn(ctx), slim = false,
                    disabledTools = Prefs.disabledTools(ctx)
                )
            }.getOrElse { "（生成失败：" + it.message + "）" }
        }
        PromptPreviewDialog(
            text = preview,
            lastInjected = Prefs.lastInjectPrompt(ctx),
            sizes = com.haut.assistant.ai.PromptSize.decode(Prefs.promptSizes(ctx)),
            onClose = { showPromptPreview = false }
        )
    }

    // AI 追问 / 给选项（2026-12-01 用户要求「让用户进行部分决策」，可在设置里关）
    val askQ = askChoice
    if (askQ != null) {
        AlertDialog(
            onDismissRequest = { cancelAsk() },
            // MD3 大圆角 + 图标（2026-12-03 统一对话框风格）
            shape = RoundedCornerShape(28.dp),
            icon = {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("AI 想先问你一句") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(askQ.question, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    for (o in askQ.options) {
                        OutlinedButton(
                            onClick = { answerAsk(o) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        ) { Text(o, style = MaterialTheme.typography.bodyMedium) }
                    }
                    // 自由输入（2026-12-02）
                    androidx.compose.material3.OutlinedTextField(
                        value = askFree,
                        onValueChange = { askFree = it },
                        placeholder = { Text("或者自己说…", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val t = askFree.trim()
                        if (t.isNotEmpty()) answerAsk(t)
                    },
                    enabled = askFree.isNotBlank()
                ) { Text("发送这句") }
            },
            dismissButton = {
                TextButton(onClick = { cancelAsk() }) { Text("取消（先不选）") }
            }
        )
    }

    // 队列面板（F2）：先拷一份再画，删除/调序不会在遍历中改列表（2026-12-02 修闪退）
    if (showQueue) {
        val snapshot = queueOf(qKey()).toList()
        AlertDialog(
            onDismissRequest = { showQueue = false },
            title = { Text("排队中的问题") },
            text = {
                Column {
                    if (snapshot.isEmpty()) Text("队列是空的。")
                    for ((i, item) in snapshot.withIndex()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (i + 1).toString() + ". " + item.replace("\n", " ").take(30),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                val q = queueOf(qKey())
                                val idx = q.indexOf(item)
                                if (idx > 0 && idx < q.size) {
                                    val t = q[idx]
                                    q[idx] = q[idx - 1]
                                    q[idx - 1] = t
                                }
                            }) { Text("↑", style = MaterialTheme.typography.labelSmall) }
                            TextButton(onClick = {
                                val q = queueOf(qKey())
                                val idx = q.indexOf(item)
                                if (idx >= 0 && idx < q.size - 1) {
                                    val t = q[idx]
                                    q[idx] = q[idx + 1]
                                    q[idx + 1] = t
                                }
                            }) { Text("↓", style = MaterialTheme.typography.labelSmall) }
                            TextButton(onClick = {
                                val q = queueOf(qKey())
                                val idx = q.indexOf(item)
                                if (idx >= 0 && idx < q.size) {
                                    q.removeAt(idx)
                                    q.add(0, item)
                                }
                                showQueue = false
                                jumpQueue()
                            }) { Text("插队", style = MaterialTheme.typography.labelSmall) }
                            TextButton(onClick = {
                                val q = queueOf(qKey())
                                val idx = q.indexOf(item)
                                if (idx >= 0 && idx < q.size) q.removeAt(idx)
                            }) { Text("删", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQueue = false }) { Text("好") } }
        )
    }

    // 写入审批弹窗（2026-12-14）
    pendingApproval?.let { req ->
        AlertDialog(
            onDismissRequest = {
                req.resume(com.haut.assistant.ai.Approval.Choice.DENY)
                pendingApproval = null
            },
            shape = RoundedCornerShape(28.dp),
            title = { Text("要执行「${req.title}」") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("这个工具会改东西。参数：")
                    Text(
                        req.preview.ifBlank { "（没有参数）" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(androidx.compose.ui.Modifier.height(8.dp))
                    Text("以后这个工具还要不要问，你定。", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        req.resume(com.haut.assistant.ai.Approval.Choice.ONCE)
                        pendingApproval = null
                    }) { Text("允许一次") }
                    TextButton(onClick = {
                        req.resume(com.haut.assistant.ai.Approval.Choice.SESSION)
                        pendingApproval = null
                    }) { Text("本会话") }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        req.resume(com.haut.assistant.ai.Approval.Choice.ALWAYS)
                        pendingApproval = null
                    }) { Text("永久允许") }
                    TextButton(onClick = {
                        req.resume(com.haut.assistant.ai.Approval.Choice.DENY)
                        pendingApproval = null
                    }) { Text("拒绝") }
                }
            }
        )
    }

    // 确认对话框
    val ask = askConfirm
    if (ask != null) {
        AlertDialog(
            onDismissRequest = { askConfirm = null; cont = null },
            shape = RoundedCornerShape(28.dp),
            icon = {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
                )
            },
            title = { Text("允许这一步？") },
            text = {
                Column {
                    Text(
                        "AI 想调用「" + (AgentSpec.TOOLS.firstOrNull { it.name == ask.tool }?.title ?: ask.tool) +
                            "」。"
                    )
                    // 影响面摘要（2026-12-02 H4）：别只给一串参数 JSON
                    val impact = runCatching {
                        com.haut.assistant.ai.Impact.summary(ask.tool, org.json.JSONObject(ask.argsJson))
                    }.getOrDefault("")
                    if (impact.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            impact,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (ask.tool == "shell.run") {
                        // 脚本要原样给用户看：他才是决定跑不跑的人
                        val script = runCatching {
                            org.json.JSONObject(ask.argsJson).optString("script")
                        }.getOrDefault("")
                        Text("要执行的脚本：", style = MaterialTheme.typography.labelMedium)
                        Text(script.ifBlank { "（脚本是空的）" },
                            style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("参数：" + ask.argsJson, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("「完全信任（免授权）」模式下不会问这一步，会直接执行。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { val a = ask; askConfirm = null; runConfirmed(a) }) { Text("允许") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val a = ask
                    askConfirm = null
                    // `cont` 必须由这里清掉：拒绝之后那半条计划不能还挂在状态里，
                    // 否则下一条消息会被它带着跑（原来写的 `if (a != null) … else cont = null`
                    // 里那个 else 是死的 —— 进了这个 if，ask 早就是非空了）。
                    cont = null
                    rejectConfirmed(a)
                }) { Text("拒绝") }
            }
        )
    }

    // 会话管理对话框（重命名 / 删除）
    if (showConvs) {
        AlertDialog(
            onDismissRequest = { showConvs = false },
            shape = RoundedCornerShape(GdRadius.dialog),
            title = { Text("会话") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = convQuery,
                        onValueChange = { convQuery = it },
                        placeholder = { Text("搜索会话", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(AppIcons.Find, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (convs.isEmpty()) Text("还没有会话。问一句就会自动建一条。",
                        style = MaterialTheme.typography.bodySmall)
                    // 置顶在前、归档在后（2026-12-01）
                    for (c in com.haut.assistant.ai.ChatMeta.order(convs, { it.id }, chatMeta)) {
                        if (convQuery.isNotBlank() && !c.display.contains(convQuery, true)) continue
                        val flags = chatMeta[c.id] ?: com.haut.assistant.ai.ChatMeta.Flags()
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (if (flags.pinned) "▲ " else "") +
                                    c.display + (if (flags.archived) "（已归档）" else "") +
                                    (if (c.id == conversation) "（当前）" else ""),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall
                            )
                            // 一行一个「⋮」：置顶/归档/改名/删除收进菜单（2026-12-02 收窄行宽）
                            var rowMenu by remember(c.id) {
                                androidx.compose.runtime.mutableStateOf(false)
                            }
                            androidx.compose.foundation.layout.Box {
                                IconButton(onClick = { rowMenu = true }) {
                                    Icon(AppIcons.MenuLines, contentDescription = "更多操作",
                                        modifier = Modifier.size(18.dp))
                                }
                                androidx.compose.material3.DropdownMenu(
                                    expanded = rowMenu,
                                    onDismissRequest = { rowMenu = false }
                                ) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(if (flags.pinned) "取消置顶" else "置顶") },
                                        onClick = {
                                            rowMenu = false
                                            togglePinEverywhere(c)
                                        }
                                    )
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(if (flags.archived) "取消归档" else "归档") },
                                        onClick = {
                                            rowMenu = false
                                            chatMeta = com.haut.assistant.ai.ChatMeta.toggleArchive(chatMeta, c.id)
                                            Prefs.setChatMeta(ctx, com.haut.assistant.ai.ChatMeta.encode(chatMeta))
                                        }
                                    )
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("改名") },
                                        onClick = {
                                            rowMenu = false
                                            renameTarget = c
                                            renameText = c.display
                                        }
                                    )
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            rowMenu = false
                                            pendingDeleteConv = c
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showConvs = false }) { Text("好") } }
        )
    }

    // 消息中心（2026-12-08）：整页盖在对话上，返回键先关它
    if (showMsgs) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showMsgs = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            MessageCenterPane(
                ctx = ctx,
                onClose = { showMsgs = false },
                onOpenTarget = { t ->
                    showMsgs = false
                    vm.openRoute(t)
                }
            )
        }
    }

    // 删会话确认（2026-12-02）：远端与本机都会删，先问一句
    val toDelete = pendingDeleteConv
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteConv = null },
            title = { Text("删掉这条会话？") },
            text = {
                Text(
                    "「" + toDelete.display + "」的本机记录、置顶/归档、固定上下文与会话规则都会清掉；" +
                        "云端那条也会删（服务端不支持时只清本机，会如实告诉你）。删了找不回来。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val c = toDelete
                    pendingDeleteConv = null
                    deleteConversationEverywhere(c)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteConv = null }) { Text("取消") }
            }
        )
    }

    // 技能 / 工具管理器（2026-12-03）：独立全屏弹窗，与「AI 设置」分开
    if (showToolMgr) {
        AiToolManagerDialog(
            onClose = { showToolMgr = false },
            toast = { loginNote = it },
            disabled = disabledTools,
            onDisabled = {
                disabledTools = it
                Prefs.setDisabledTools(ctx, it)
            }
        )
    }

    // 设置对话框
    if (showSettings) {
        // 2026-12-01 重构：内容按「模式 / 能力 / 通道 / 文件 / 界面 / 权限 / 登录」分块，
        // 外壳仍用 AlertDialog —— 试过 Dialog(usePlatformDefaultWidth = false) 做整屏，
        // 它的内容是**无界高度**，里面 verticalScroll 会直接崩（实测报 infinity maximum height），
        // 所以外壳保守，靠 AlertDialog 自己的窗口约束。
        // **设置改成整屏页**（2026-12-02）：AlertDialog 宽度被平台限死（~560dp），
        // 平板/横屏两栏根本摆不开，长列表也只能在个小框里滚。
        // 换成全屏 Dialog + Surface：高度有界（fillMaxSize），里面 verticalScroll 不再报
        // "infinity maximum height"（以前试过无界高度崩过一次）。
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showSettings = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    // 顶栏：返回箭头 + 标题（2026-12-03 与软件其它页对齐，不再用「关闭」两个字）
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding()
                            .padding(start = 4.dp, end = 12.dp, top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showSettings = false }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回"
                            )
                        }
                        Text(
                            "AI 设置",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    androidx.compose.foundation.layout.Box(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .widthIn(max = 760.dp)
                                .padding(horizontal = 16.dp)
                        ) {
                    // ── 控件统一成真控件（2026-12-01 用户要求「完善单选框 / 按钮等控件」）──
                    // 以前全是「● 选中 ○ 没选」的 TextButton，看着像单选、点起来是文字按钮，
                    // 选中状态只能靠那两个点猜。现在：单选 → RadioButton，开关 → Switch，
                    // 动作 → OutlinedButton / TextButton（带按钮形状，看得出能点）。
                    // 宽屏把「说明 + 控件」摆成一行，窄屏上下两段（2026-12-02 用户要的水平+垂直布局）
                    val wideRow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 400

                    @androidx.compose.runtime.Composable
                    fun settingRow(title: String, note: String, control: @Composable () -> Unit) {
                        if (wideRow) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                control()
                            }
                        } else {
                            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text(title, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    note,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                control()
                            }
                        }
                    }

                    /**
                     * 小分类标题 + **分割线**（2026-12-03 用户要求「增加小分类 分割线」）。
                     *
                     * 以前各段只靠一行标题隔开，长长一页滚下来分不清哪几项是一组；
                     * 现在每组上面一条 1px 线，眼睛有落点。
                     */
                    @androidx.compose.runtime.Composable
                    fun sectionTitle(t: String) {
                        androidx.compose.material3.HorizontalDivider(
                            modifier = Modifier.padding(top = 12.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        )
                        Text(
                            t,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }

                    @androidx.compose.runtime.Composable
                    fun radio(label: String, note: String, checked: Boolean, onPick: () -> Unit) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onPick)
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = checked,
                                onClick = onPick
                            )
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                                if (note.isNotBlank()) Text(
                                    note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    val part1: @androidx.compose.runtime.Composable () -> Unit = {
                    sectionTitle("模式")
                    for (m in AgentSpec.Mode.entries) {
                        radio(m.label, if (m == AgentSpec.Mode.PRO) "能查数据、能操作手机" else "只聊天，不调工具",
                            mode == m.key) {
                            mode = m.key
                            Prefs.setAgentMode(ctx, m.key)
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GdSwitch(
                            checked = speakOn,
                            onCheckedChange = { v -> speakOn = v; Prefs.setAgentSpeakAnswer(ctx, v) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("念出回答", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "回答完自动朗读；长回答会排队念",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    sectionTitle("执行能力")
                    for (t in AgentSpec.Tier.entries) {
                        radio(t.label, t.note, tier == t.key) {
                            tier = t.key
                            Prefs.setAgentTier(ctx, t.key)
                        }
                    }
                    // 快速模式（2026-12-02）：提示词更短、工具结果更少，首字更快
                    var fastMode by remember(showSettings) { mutableStateOf(Prefs.agentFastMode(ctx)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = fastMode,
                            onCheckedChange = {
                                fastMode = it
                                Prefs.setAgentFastMode(ctx, it)
                                loginNote = if (it) "已开快速模式：提示词更短、工具结果只留最近 6000 字"
                                else "已关快速模式：每轮带完整提示词与全部工具结果"
                            }
                        )
                        Text("快速模式（省时间）", style = MaterialTheme.typography.bodySmall)
                    }

                    sectionTitle("授权")
                    for (p in AgentSpec.Permission.selectable) {
                        radio(p.label, "", perm == p.key) {
                            perm = p.key
                            Prefs.setAgentPermission(ctx, p.key)
                        }
                    }

                    sectionTitle("非校园网通道")
                    var vpnMode by remember { mutableStateOf(Prefs.aiVpnMode(ctx)) }
                    // 默认改成 always（2026-12-03 用户要求「工大 AI 默认走 WebVPN」），
                    // 所以它排在第一颗，并标明「默认」。
                    radio("总是走 WebVPN（默认）", "不直连 chat.haut.edu.cn，一律经网关换票与收发", vpnMode == "always") {
                        vpnMode = "always"; Prefs.setAiVpnMode(ctx, "always")
                    }
                    radio("自动", "直连优先，被学校网关拦了才改走 WebVPN", vpnMode == "auto") {
                        vpnMode = "auto"; Prefs.setAiVpnMode(ctx, "auto")
                    }
                    radio("只走直连", "不绕网关（校园网内最快）", vpnMode == "off") {
                        vpnMode = "off"; Prefs.setAiVpnMode(ctx, "off")
                    }
                    Text(
                        if (Prefs.aiWebVpnCookie(ctx).isNotBlank())
                            "WebVPN 会话：已有（走网关时用它）"
                        else "WebVPN 会话：还没有 —— 点右上角圆点重登一次就会有",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 极速模式（2026-12-02）：少写推理、跳过计划卡、只读工具并发
                    var fastOn by remember(showSettings) { mutableStateOf(Prefs.fastThink(ctx)) }
                    settingRow(
                        "极速模式",
                        "让上游少写推理过程、只读工具并发跑、不弹计划卡；答案还是一样做事。"
                    ) {
                        GdSwitch(checked = fastOn, onCheckedChange = {
                            fastOn = it
                            Prefs.setFastThink(ctx, it)
                        })
                    }
                    // 自动登录与 AI 润色（2026-12-08）
                    var autoOn by remember(showSettings) { mutableStateOf(Prefs.autoLoginOnce(ctx)) }
                    settingRow(
                        "进入软件后自动登录一次",
                        "只登本机存过密码的账号（学习通多账号、闪动校园）；没存密码的跳过，不弹窗打扰。"
                    ) {
                        GdSwitch(checked = autoOn, onCheckedChange = {
                            autoOn = it
                            Prefs.setAutoLoginOnce(ctx, it)
                        })
                    }
                    var aiOn by remember(showSettings) { mutableStateOf(Prefs.aiAssist(ctx)) }
                    settingRow(
                        "让工大 AI 帮忙润色数据",
                        "打开后，刷跑提交前会把轨迹做一次平滑、去掉 GPS 跳点（本地算法，不改里程）；" +
                            "跑完再用工大 AI（要教务登录的那个）把这段跑成一句人话说明。关掉就是原始轨迹 + 本地说明。"
                    ) {
                        GdSwitch(checked = aiOn, onCheckedChange = {
                            aiOn = it
                            Prefs.setAiAssist(ctx, it)
                        })
                    }
                    // 校园网掉线提醒（2026-12-08）：默认关；开了才起前台服务
                    var netOn by remember(showSettings) { mutableStateOf(Prefs.netAutoReconnect(ctx)) }
                    settingRow(
                        "校园网掉线提醒",
                        "连着 Wi-Fi 但出不去网时记一条消息并弹通知，点通知进学校认证页。" +
                            "只做提醒，不替你发认证请求（认证参数每次都不一样，写死会假装成功）。"
                    ) {
                        GdSwitch(checked = netOn, onCheckedChange = { v ->
                            netOn = v
                            Prefs.setNetAutoReconnect(ctx, v)
                            if (v) com.haut.assistant.campusnet.ReconnectService.start(ctx)
                            else com.haut.assistant.campusnet.ReconnectService.stop(ctx)
                        })
                    }
                    sectionTitle("AI 追问")
                    var askOn by remember { mutableStateOf(Prefs.agentAskUser(ctx)) }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GdSwitch(
                            checked = askOn,
                            onCheckedChange = { v -> askOn = v; Prefs.setAgentAskUser(ctx, v) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("拿不准时问一句", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "它会弹 2–4 个选项让你选，而不是自己猜",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    sectionTitle("子代理（并行问几件小事）")
                    var subOn by remember { mutableStateOf(Prefs.agentSubAgentOn(ctx)) }
                    var subLimit by remember { mutableStateOf(Prefs.agentSubAgentLimit(ctx)) }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GdSwitch(
                            checked = subOn,
                            onCheckedChange = { v -> subOn = v; Prefs.setAgentSubAgentOn(ctx, v) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("允许工大 AI 开子代理", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "把互不相干的小问题并行问一遍，最多 " + subLimit + " 个；关掉就不会用",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (subOn) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in listOf(2, 4, 6, 8)) {
                                FilterChip(
                                    selected = subLimit == n,
                                    onClick = { subLimit = n; Prefs.setAgentSubAgentLimit(ctx, n) },
                                    label = { Text(n.toString() + " 个") }
                                )
                            }
                        }
                        // 子代理要不要带只读工具（2026-12-02）：带上它能自己查课表/读文件，
                        // 点屏幕与改文件这两类**永远不给**（会和主代理抢操作）。
                        var subTools by remember { mutableStateOf(Prefs.agentSubAgentToolsOn(ctx)) }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GdSwitch(
                                checked = subTools,
                                onCheckedChange = { v -> subTools = v; Prefs.setAgentSubAgentToolsOn(ctx, v) }
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text("子代理可以查只读数据", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "查课表/成绩/文件/文档都行；点屏幕、改删文件、开子代理一律不给",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    sectionTitle("值守与流程")
                    Text(
                        "值守要「通知使用权」才收得到；流程与值守都在对话里说一句就能加（watch.add / flow.add）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (Prefs.watchRules(ctx).isNotBlank()) {
                        TextButton(onClick = { com.haut.assistant.ai.ExtraTools3.clearWatchLog(ctx) }) {
                            Text("清空值守记录")
                        }
                    }

                    // **目标 / 待办 / 技能**（2026-12-02 C2/C3/C4）：只显示概况，编辑交给 AI
                    sectionTitle("目标与待办")
                    run {
                        val g = com.haut.assistant.ai.PlanStore.decodeGoal(Prefs.goalText(ctx))
                        val td = com.haut.assistant.ai.PlanStore.decodeTodos(Prefs.todos(ctx))
                        val sk = com.haut.assistant.ai.SkillPlan.decode(Prefs.skills(ctx))
                        Text(
                            (g?.let { com.haut.assistant.ai.PlanStore.goalLine(it) } ?: "还没有目标"),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "待办 " + td.count { !it.done } + " 条没做完 · 技能 " + sk.size + " 个",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                Prefs.setGoalText(ctx, "")
                                loginNote = "目标已清空"
                            }, modifier = Modifier.weight(1f)) { Text("清目标") }
                            OutlinedButton(onClick = {
                                Prefs.setTodos(ctx, com.haut.assistant.ai.PlanStore.encodeTodos(td.filter { !it.done }))
                                loginNote = "已清掉做完的待办"
                            }, modifier = Modifier.weight(1f)) { Text("清完的待办") }
                        }
                    }

                    // **上下文与记录**（2026-12-02 用户要求「清除上下文记忆、队列」）
                    sectionTitle("上下文与记录")
                    Text(
                        "清除上下文 = 开一条新会话（旧记录仍在「会话列表」里）；" +
                            "清空记忆只删 AI 记住的偏好，不动票与开关。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                newConversation()
                                showSettings = false
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("清除上下文") }
                        OutlinedButton(
                            onClick = {
                                val n = queueOf(qKey()).size
                                queueOf(qKey()).clear()
                                loginNote = if (n > 0) "已清空 " + n + " 条排队消息" else "队列本来是空的"
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("清空排队") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val all = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
                                Prefs.setAiMessages(ctx, "")
                                messages.clear()
                                trace = emptyList()
                                pending = ""
                                loginNote = "已清空本机对话记录（" + all.size + " 条）；云端会话还在。"
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("清空本机记录") }
                        OutlinedButton(
                            onClick = {
                                val n = Prefs.memoryClear(ctx)
                                loginNote = if (n > 0) "已清除 " + n + " 条 AI 记忆" else "本来就没有记住什么"
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("清除 AI 记忆") }
                    }

                    // 上下文窗口（本地模型：不看钱，只看窗口够不够）
                    Text(
                        "本地模型的上下文窗口：" + (Prefs.modelMaxChars(ctx) / 1000) + "k 字",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (k in listOf(48_000, 128_000, 512_000)) {
                            OutlinedButton(
                                onClick = { Prefs.setModelMaxChars(ctx, k) },
                                modifier = Modifier.weight(1f)
                            ) { Text((k / 1000).toString() + "k") }
                        }
                    }
                    // 工具域开关（H6）：关掉的整组不出现在名单里
                    var off by remember(showSettings) {
                        mutableStateOf(Prefs.disabledToolDomains(ctx))
                    }
                    // 宽屏自动横排、窄屏自动竖排（2026-12-02 用户要「水平 + 垂直布局」）
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (d in listOf("phone" to "点屏幕", "net" to "联网", "app" to "装/开应用", "device" to "音量亮度")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = !off.contains(d.first),
                                    onCheckedChange = { on ->
                                        off = if (on) off - d.first else off + d.first
                                        Prefs.setDisabledToolDomains(ctx, off)
                                    }
                                )
                                Text(d.second + "（" + d.first + ".*）", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    // 技能 / 工具（2026-12-03 用户要求：两类合成同一个功能，点开新弹窗逐条管理）
                    sectionTitle("技能 / 工具")
                    Text(
                        "内置工具 " + com.haut.assistant.ai.AgentSpec.TOOLS.size + " 个、" +
                            "自写插件 " + com.haut.assistant.ai.PluginRegistry.all().size + " 个、" +
                            "技能 " + com.haut.assistant.ai.SkillPlan.decode(Prefs.skills(ctx)).size +
                            " 条。点开可以逐条启用 / 删除，也能新建（提示词或 Python 代码）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { showToolMgr = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("打开技能 / 工具管理器") }

                    sectionTitle("本会话规则")
                    var rule by remember(showSettings, conversation) {
                        mutableStateOf(Prefs.convPrompt(ctx, conversation))
                    }
                    OutlinedTextField(
                        value = rule,
                        onValueChange = { rule = it },
                        label = { Text("本会话规则（只对这条会话）", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            Prefs.setConvPrompt(ctx, conversation, rule)
                            loginNote = "本会话规则已保存（下一轮生效）"
                        }, modifier = Modifier.weight(1f)) { Text("保存规则") }
                        // 导出当前会话（A6）：本机记录，不依赖云端
                        OutlinedButton(onClick = {
                            val msgs = com.haut.assistant.ai.ConvStore.decode(Prefs.aiMessages(ctx))
                                .filter { it.conv == conversation }
                            if (msgs.isEmpty()) {
                                loginNote = "这条会话还没有本机记录"
                            } else {
                                val title = msgs.firstOrNull { it.who == "你" }?.text?.take(24) ?: "工大 AI 会话"
                                val md = com.haut.assistant.ai.ConvExport.markdown(msgs, title)
                                val path = com.haut.assistant.ui.common.LogExport.writeText(
                                    ctx, com.haut.assistant.ai.ConvExport.fileName(title), md
                                )
                                if (path != null) {
                                    com.haut.assistant.ui.common.LogExport.shareFile(
                                        ctx, java.io.File(path), "text/markdown", "会话导出"
                                    )
                                    loginNote = "已导出 " + msgs.size + " 条"
                                } else loginNote = "导出失败"
                            }
                        }, modifier = Modifier.weight(1f)) { Text("导出会话") }
                    }
                    // 记忆面板（A8）：逐条删
                    val mems = remember(showSettings) { Prefs.memoryAll(ctx) }
                    if (mems.isNotEmpty()) {
                        Text("AI 记住的 " + mems.size + " 条：", style = MaterialTheme.typography.labelSmall)
                        for ((k, v) in mems.entries.take(8)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(k + " = " + v.take(24), style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.weight(1f))
                                TextButton(onClick = { Prefs.memorySet(ctx, k, "") }) { Text("清空", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }

                    }
                    val part2: @androidx.compose.runtime.Composable () -> Unit = {
                    sectionTitle("长回答折叠")
                    var foldNow by remember { mutableStateOf(Prefs.aiFoldLimit(ctx)) }
                    for ((v, t) in listOf(400 to "短（400 字就折）", 600 to "中（600 字，默认）", 1600 to "长（1600 字才折）")) {
                        radio(t, if (v == 600) "大多数人用这个" else "", foldNow == v) {
                            foldNow = v
                            Prefs.setAiFoldLimit(ctx, v)
                        }
                    }

                    sectionTitle("无障碍服务")
                    val a11yOn = com.haut.assistant.service.AgentA11yService.enabled(ctx)
                    val a11yLive = com.haut.assistant.service.AgentA11yService.connected()
                    Text(
                        when {
                            a11yOn && a11yLive -> "已开启，服务连着：AI 能点、能滑、能输入、能读屏。"
                            a11yOn -> "系统里已开启，但服务这会儿没连上（切走再回来会自己重连）。"
                            else -> "没开：AI 现在点不了屏幕，只能动本应用的数据与工作区文件。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            // 直达本应用的「无障碍详情页」（2026-12-01 用户要求「自动跳转」）；
                            // 系统不认这个 action 时退回无障碍列表页
                            val ok = runCatching {
                                ctx.startActivity(
                                    android.content.Intent(
                                        "android.settings.ACCESSIBILITY_DETAILS_SETTINGS",
                                        android.net.Uri.parse("package:" + ctx.packageName)
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.isSuccess
                            if (!ok) runCatching {
                                ctx.startActivity(com.haut.assistant.service.AgentA11yService.settingsIntent())
                            }
                            loginNote = "已跳到「HAUT」的无障碍详情页，把开关打开再回来。"
                        }) { Text("去开启", style = MaterialTheme.typography.labelMedium) }
                        // 悬浮窗（步骤浮窗、全局悬浮球都要它）与通知，一起给申请入口
                        OutlinedButton(onClick = {
                            val ok = com.haut.assistant.service.AgentHudService.canOverlay(ctx)
                            if (ok) loginNote = "悬浮窗权限已经有了。" else runCatching {
                                ctx.startActivity(com.haut.assistant.service.AgentHudService.permissionIntent(ctx))
                            }
                        }) {
                            Text(
                                (if (com.haut.assistant.service.AgentHudService.canOverlay(ctx)) "✔ " else "✘ ")
                                    + "悬浮窗",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        val notifPerm = rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
                        ) { granted ->
                            loginNote = if (granted) "通知权限已给：抢课、课前提醒、AI 完成都会通知你。"
                            else "没给通知权限：提醒只会在你打开软件时才看得到。"
                        }
                        OutlinedButton(onClick = {
                            if (android.os.Build.VERSION.SDK_INT >= 33) {
                                notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                loginNote = "这个系统版本不需要单独申请通知权限。"
                            }
                        }) { Text("通知权限", style = MaterialTheme.typography.labelMedium) }
                        OutlinedButton(onClick = {
                            showSettings = false
                            vm.nav.push(Route.A11yCheck)
                        }) { Text("能力自检", style = MaterialTheme.typography.labelMedium) }
                        val mediaPerm = rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
                        ) { grant ->
                            loginNote = if (grant.values.any { it }) "相册权限已给，可以让 AI 挑照片了。"
                            else "没给相册权限：AI 只能数到 0 张，删不了。"
                        }
                        OutlinedButton(onClick = {
                            mediaPerm.launch(
                                arrayOf(
                                    android.Manifest.permission.READ_MEDIA_IMAGES,
                                    android.Manifest.permission.READ_EXTERNAL_STORAGE
                                )
                            )
                        }) { Text("相册权限", style = MaterialTheme.typography.labelMedium) }
                    }

                    // **提示词注入双模式**（2026-12-03 用户要求）
                    sectionTitle("提示词注入")
                    var injectEvery by remember { mutableStateOf(Prefs.aiInjectEvery(ctx)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !injectEvery,
                            onClick = { injectEvery = false; Prefs.setAiInjectEvery(ctx, false) },
                            label = { Text("A · 只注入一次", style = MaterialTheme.typography.labelSmall) }
                        )
                        FilterChip(
                            selected = injectEvery,
                            onClick = { injectEvery = true; Prefs.setAiInjectEvery(ctx, true) },
                            label = { Text("B · 每条都注入", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    Text(
                        if (injectEvery) "每条消息都重发能力表：最稳，但更慢、更费 token。"
                        else "只在新会话（或旧会话首次）注入，之后靠会话上下文；隔 8 条补注一次。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { showPromptPreview = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("预览注入的提示词", style = MaterialTheme.typography.labelMedium) }
                    // **每轮实际发了多少字**（2026-12-04 用户要求）：数据是发送那一刻记下的，
                    // 没发过就说「还没有」——不拿「当前设置生成的提示词长度」冒充实际发送量。
                    val sizeRec = remember(injectEvery, showSettings) {
                        com.haut.assistant.ai.PromptSize.decode(Prefs.promptSizes(ctx))
                    }
                    if (sizeRec != null) {
                        Text(
                            com.haut.assistant.ai.PromptSize.line(sizeRec.parts) +
                                (com.haut.assistant.ai.PromptSize.clock(sizeRec.atMs).let {
                                    if (it.isBlank()) "" else " · " + it
                                }),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val hint = com.haut.assistant.ai.PromptSize.hint(sizeRec.parts)
                        if (hint.isNotBlank()) {
                            Text(
                                hint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        }
                    } else {
                        Text(
                            "还没发过消息，所以没有实际发送量可看。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // 顶栏瘦身之后「通话模式」没有图标位了（2026-12-03），入口挪到这里
                    sectionTitle("通话模式")
                    OutlinedButton(
                        onClick = { showSettings = false; vm.nav.push(Route.Call) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("语音对话 / 每轮拍照 / 屏幕共享") }

                    // 底部那行统计挪进设置（2026-12-03）：图 6 那块空白就是它 + 系统栏让位叠出来的。
                    sectionTitle("状态")
                    Text(
                        messages.count { it.who == "你" }.toString() + " 轮 · " +
                            com.haut.assistant.ai.AgentTrace.answerSteps(trace).toString() + " 步 · " +
                            (if (token.isNotBlank() || cookie.isNotBlank()) "有票（右上角绿点）" else "没票（右上角红点）") +
                            (if (ctxNote.isNotBlank()) " · " + ctxNote else "") +
                            (if (latencyNote.isNotBlank()) " · " + latencyNote else "") +
                            (if (busy) " · 正在处理…" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    sectionTitle("登录")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            showSettings = false
                            runCatching {
                                webLogin.launch(android.content.Intent(ctx, AiWebLoginActivity::class.java))
                            }
                        }) { Text("网页登录", style = MaterialTheme.typography.labelMedium) }
                        OutlinedButton(onClick = { showSettings = false; pasteText = ""; showPaste = true }) {
                            Text("粘贴凭证", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Text(
                        "能做到：点按控件、滑动列表、往输入框写字、读当前页面文字、打开应用。" +
                            "做不到：替你打开无障碍开关、读密码框、记住别的应用上次停在哪。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    sectionTitle("工作区（AI 只能在这里动文件）")
                    Text(
                        wsName.ifBlank { "还没选" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { wsLauncher.launch(null) }) {
                            Text(if (wsName.isBlank()) "选一个目录" else "换一个目录",
                                style = MaterialTheme.typography.labelMedium)
                        }
                        if (wsName.isNotBlank()) {
                            OutlinedButton(onClick = {
                                Prefs.setAgentWorkspace(ctx, "", "")
                                wsName = ""
                                loginNote = "工作区已清除：AI 现在动不了工作区里的文件（整盘访问不受影响）。"
                            }) { Text("清除", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    Text(Workspace.NOTE, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)

                    sectionTitle("悬浮球")
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        GdSwitch(
                            checked = ballOn,
                            onCheckedChange = { v ->
                                if (v && !com.haut.assistant.floatball.FloatingBallService.canOverlay(ctx)) {
                                    runCatching {
                                        ctx.startActivity(com.haut.assistant.floatball.FloatingBallService.permissionIntent(ctx))
                                    }
                                    loginNote = "先去系统设置里给「显示在其他应用上层」授权，再回来打开。"
                                } else {
                                    ballOn = v
                                    Prefs.setFloatingBallOn(ctx, v)
                                    runCatching { com.haut.assistant.floatball.FloatingBallService.stop(ctx) }
                                }
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("软件内悬浮球", style = MaterialTheme.typography.bodyMedium)
                            Text("任何页面右侧一颗球，点一下直接问",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        GdSwitch(
                            checked = speakBall,
                            onCheckedChange = { v -> speakBall = v; Prefs.setSpeakFloating(ctx, v) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("悬浮球朗读", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        GdSwitch(
                            checked = speakFeature,
                            onCheckedChange = { v -> speakFeature = v; Prefs.setSpeakFeature(ctx, v) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("功能页朗读", style = MaterialTheme.typography.bodyMedium)
                    }
                    var scope by remember { mutableStateOf(Prefs.ballScope(ctx)) }
                    radio("仅软件内（默认）", "退出本软件就看不见，不需要权限", scope == Prefs.BALL_SCOPE_INAPP) {
                        Prefs.setBallScope(ctx, Prefs.BALL_SCOPE_INAPP)
                        scope = Prefs.BALL_SCOPE_INAPP
                        runCatching { com.haut.assistant.floatball.FloatingBallService.stop(ctx) }
                    }
                    radio("全局显示", "要「显示在其他应用上层」权限，并常驻一条通知", scope == Prefs.BALL_SCOPE_GLOBAL) {
                        val ok = com.haut.assistant.floatball.FloatingBallService.canOverlay(ctx)
                        if (!ok) {
                            runCatching {
                                ctx.startActivity(com.haut.assistant.floatball.FloatingBallService.permissionIntent(ctx))
                            }
                            loginNote = "先去系统设置给「显示在其他应用上层」，授权后再点一次全局。"
                        } else {
                            Prefs.setBallScope(ctx, Prefs.BALL_SCOPE_GLOBAL)
                            scope = Prefs.BALL_SCOPE_GLOBAL
                            runCatching { com.haut.assistant.floatball.FloatingBallService.start(ctx) }
                        }
                    }
                    var ballMode by remember { mutableStateOf(Prefs.ballInputMode(ctx)) }
                    radio("语音模式（默认）", "点一下直接说话", ballMode == Prefs.BALL_MODE_VOICE) {
                        Prefs.setBallInputMode(ctx, Prefs.BALL_MODE_VOICE); ballMode = Prefs.BALL_MODE_VOICE
                    }
                    radio("打字模式", "点一下弹输入框", ballMode == Prefs.BALL_MODE_TYPE) {
                        Prefs.setBallInputMode(ctx, Prefs.BALL_MODE_TYPE); ballMode = Prefs.BALL_MODE_TYPE
                    }

                    sectionTitle("所有文件访问")
                    var allFiles by remember { mutableStateOf(Prefs.allFilesOn(ctx)) }
                    val allOk = com.haut.assistant.files.AllFiles.can(ctx)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        GdSwitch(
                            checked = allFiles,
                            onCheckedChange = { v ->
                                allFiles = v
                                Prefs.setAllFilesOn(ctx, v)
                                if (v && !com.haut.assistant.files.AllFiles.can(ctx)) {
                                    runCatching { ctx.startActivity(com.haut.assistant.files.AllFiles.intent(ctx)) }
                                }
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("允许 AI 直接读写整个 /sdcard", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                com.haut.assistant.files.AllFiles.statusText(allFiles, allOk),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedButton(onClick = {
                        runCatching { ctx.startActivity(com.haut.assistant.files.AllFiles.intent(ctx)) }
                        loginNote = "在系统里找到「HAUT」→ 打开「允许访问所有文件」，回来这里会显示已开启。"
                    }) { Text("去授权", style = MaterialTheme.typography.labelMedium) }

                    sectionTitle("朗读")
                    var rate by remember { mutableStateOf(Prefs.speechRate(ctx)) }
                    var pitch by remember { mutableStateOf(Prefs.speechPitch(ctx)) }
                    Text("语速 " + String.format(java.util.Locale.ROOT, "%.1f", rate) + "×", style = MaterialTheme.typography.labelSmall)
                    androidx.compose.material3.Slider(
                        value = rate, valueRange = 0.6f..1.6f,
                        onValueChange = { rate = it },
                        onValueChangeFinished = {
                            Prefs.setSpeechRate(ctx, rate)
                            Voice.speak(ctx, "语速现在是 " + String.format(java.util.Locale.ROOT, "%.1f", rate) + " 倍")
                        }
                    )
                    Text(
                        when {
                            pitch < 0.9f -> "音色：低沉"
                            pitch > 1.1f -> "音色：清亮"
                            else -> "音色：默认"
                        },
                        style = MaterialTheme.typography.labelSmall
                    )
                    androidx.compose.material3.Slider(
                        value = pitch, valueRange = 0.7f..1.4f,
                        onValueChange = { pitch = it },
                        onValueChangeFinished = {
                            Prefs.setSpeechPitch(ctx, pitch)
                            Voice.speak(ctx, "这是现在的音色")
                        }
                    )

                    // 工作区（重构时漏掉了这一段，2026-12-01 补回来；顺手把「选完不生效」也修了）
                    sectionTitle("工作区（AI 只能在这里动文件）")
                    Text(
                        wsName.ifBlank { "还没选" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { wsLauncher.launch(null) }) {
                            Text(
                                if (wsName.isBlank()) "选一个目录" else "换一个目录",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (wsName.isNotBlank()) {
                            OutlinedButton(onClick = {
                                Prefs.setAgentWorkspace(ctx, "", "")
                                wsName = ""
                                loginNote = "工作区已清除：AI 现在动不了工作区里的文件（整盘访问不受影响）。"
                            }) { Text("清除", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    Text(
                        Workspace.NOTE,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 事件规则管理器（2026-12-01：有通知 / 电量低 / 充电 / 亮屏 / 开机 / 网络）
                    OutlinedButton(onClick = {
                        // 朗读自检（2026-12-01）：小米上 TTS 念不出来时，这里能看到引擎/中文/失败原因
                        com.haut.assistant.ai.Voice.release()
                        loginNote = com.haut.assistant.ai.Voice.diagnose(ctx)
                    }) { Text("朗读自检（念不出来先点这个）", style = MaterialTheme.typography.labelMedium) }

                    // 工大 AI 应用（2026-12-01 新探到的接口）：一个账号下常有多个应用，可切换
                    sectionTitle("工大 AI 应用")
                    var appList by remember { mutableStateOf<List<com.haut.assistant.ai.AiChat.RemoteApp>>(emptyList()) }
                    var appLoading by remember { mutableStateOf(false) }
                    // 注意：这一片里 `scope` 被「悬浮球范围」那个 String 变量遮蔽了（2770 行附近），
                    // 所以这里单独取一个协程作用域，别去用外层的 scope
                    val appFetchScope = rememberCoroutineScope()
                    Text(
                        if (appCode.isBlank()) "当前用默认应用" else "当前应用码：" + appCode,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = {
                        if (!appLoading) {
                            appLoading = true
                            // 用页面作用域的 scope（设置弹窗里也能用）
                            appFetchScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                val l = com.haut.assistant.ai.AiChat.appList(consoleToken)
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    appList = l
                                    appLoading = false
                                    loginNote = if (l.isEmpty())
                                        "没拉到应用列表（可能票过期了，或者这个账号只有一个应用）"
                                    else "拉到了 " + l.size + " 个应用，点一个就切过去"
                                }
                            }
                        }
                    }) {
                        Text(if (appLoading) "正在拉…" else "刷新应用列表", style = MaterialTheme.typography.labelMedium)
                    }
                    for (a in appList) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                a.name + "（" + a.mode + "）",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                appCode = a.code
                                Prefs.setAiAppCode(ctx, a.code)
                                loginNote = "已切到「" + a.name + "」（新会话里生效）"
                            }) { Text(if (a.code == appCode) "当前" else "用它", style = MaterialTheme.typography.labelSmall) }
                        }
                    }

                    sectionTitle("事件提醒")
                    val rules = com.haut.assistant.schedule.EventRules.decode(Prefs.eventRules(ctx))
                    Text(
                        if (rules.isEmpty())
                            "还没有。跟 AI 说「有人给我发微信时提醒我」「电量低时提醒我」就会建一条。"
                        else "共 " + rules.size + " 条（触发时发通知；ask 类点开才会问）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    var evVer by remember { mutableStateOf(0) }
                    evVer.let { }
                    for (r in rules) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                com.haut.assistant.schedule.EventRules.describe(r),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                Prefs.setEventRules(
                                    ctx,
                                    com.haut.assistant.schedule.EventRules.encode(
                                        com.haut.assistant.schedule.EventRules.toggle(rules, r.id, !r.enabled)
                                    )
                                )
                                evVer++
                            }) { Text(if (r.enabled) "暂停" else "恢复", style = MaterialTheme.typography.labelSmall) }
                            TextButton(onClick = {
                                Prefs.setEventRules(
                                    ctx,
                                    com.haut.assistant.schedule.EventRules.encode(
                                        com.haut.assistant.schedule.EventRules.remove(rules, r.id)
                                    )
                                )
                                evVer++
                            }) { Text("删", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    if (rules.any { it.event == com.haut.assistant.schedule.EventRules.EV_NOTIFY }) {
                        val granted = remember {
                            runCatching {
                                android.provider.Settings.Secure.getString(
                                    ctx.contentResolver, "enabled_notification_listeners"
                                ).orEmpty().contains(ctx.packageName)
                            }.getOrDefault(false)
                        }
                        if (!granted) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        android.content.Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }) { Text("去开通知使用权", style = MaterialTheme.typography.labelMedium) }
                        }
                    }

                    // 定时任务管理器（2026-12-01）：列出来、能暂停/删除；新建直接跟 AI 说
                    tasksVersion.let { }
                    sectionTitle("定时任务")
                    val tasks = com.haut.assistant.schedule.ScheduleTasks.decode(Prefs.scheduleTasks(ctx))
                    Text(
                        if (tasks.isEmpty())
                            "还没有任务。跟 AI 说一句「每天 7:50 提醒我上课」就会建一条。"
                        else "共 " + tasks.size + " 条（到点发通知；提问类会直接在这页发出去）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (t in tasks) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                com.haut.assistant.schedule.ScheduleTasks.describe(t),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                val one = t.copy(enabled = !t.enabled)
                                Prefs.setScheduleTasks(
                                    ctx,
                                    com.haut.assistant.schedule.ScheduleTasks.encode(
                                        tasks.map { if (it.id == t.id) one else it }
                                    )
                                )
                                if (one.enabled) {
                                    val r = com.haut.assistant.schedule.TaskAlarm.schedule(ctx, one)
                                    loginNote = "已恢复：" + r
                                } else {
                                    com.haut.assistant.schedule.TaskAlarm.cancel(ctx, one)
                                    loginNote = "已暂停这条任务。"
                                }
                                tasksVersion++
                            }) { Text(if (t.enabled) "暂停" else "恢复", style = MaterialTheme.typography.labelSmall) }
                            TextButton(onClick = {
                                Prefs.setScheduleTasks(
                                    ctx,
                                    com.haut.assistant.schedule.ScheduleTasks.encode(
                                        com.haut.assistant.schedule.ScheduleTasks.remove(tasks, t.id)
                                    )
                                )
                                com.haut.assistant.schedule.TaskAlarm.cancel(ctx, t)
                                loginNote = "已删除这条任务。"
                                tasksVersion++
                            }) { Text("删", style = MaterialTheme.typography.labelSmall) }
                        }
                    }

                    sectionTitle("脚本")
                    var shellOn by remember { mutableStateOf(Prefs.agentShellOn(ctx)) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        GdSwitch(
                            checked = shellOn,
                            onCheckedChange = { v -> shellOn = v; Prefs.setAgentShellOn(ctx, v) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("允许执行 sh 脚本", style = MaterialTheme.typography.bodyMedium)
                            Text("只跑白名单命令（ls/cat/echo/grep 等）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    OutlinedButton(onClick = {
                        val n = ClearCache.run(ctx)
                        loginNote = "已清 " + n + " 项缓存（日志与临时文件；账号与课表不动）"
                    }) { Text("清除本机缓存", style = MaterialTheme.typography.labelMedium) }

                    Text(
                        "当前可用工具 " + AgentSpec.availableTools(
                            modeOf(mode), tierOf(tier), permOf(perm),
                            Prefs.agentShellOn(ctx), Prefs.agentAskUser(ctx), Prefs.agentSubAgentOn(ctx),
                            disabledDomains = Prefs.disabledToolDomains(ctx),
                            disabledTools = Prefs.disabledTools(ctx)
                        ).size + " 个",
                        style = MaterialTheme.typography.bodySmall
                    )
                    }
                    val wide2 = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720
                    if (wide2) {
                        Row(Modifier.fillMaxSize()) {
                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 8.dp)) { part1() }
                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 8.dp)) { part2() }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { part1(); part2() }
                    }
                        }
                    }
                }
            }
        }
    }
}

/** 一个小开关行。 */
@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(4.dp))
        GdSwitch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * 把选中的 Uri 解成一张小缩略图（2026-12-01）。
 *
 * 只缩到 [maxPx] 边长内再解，避免为了一张预览图把整张 4000×3000 的相片读进内存
 * （真机上一张就 40MB，选十张直接 OOM）。解不出来回 null，界面就只显示文件名。
 */
private fun decodeThumb(ctx: android.content.Context, uri: Uri, maxPx: Int): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    var scale = 1
    while (opts.outWidth / scale > maxPx || opts.outHeight / scale > maxPx) scale *= 2
    val opts2 = android.graphics.BitmapFactory.Options().apply { inSampleSize = scale }
    ctx.contentResolver.openInputStream(uri)?.use { input ->
        android.graphics.BitmapFactory.decodeStream(input, null, opts2)?.asImageBitmap()
    }
}.getOrNull()

/** 本机记录里的附件串（`\u0002` 分隔）→ 列表。顶层函数：历史加载那几处比 saveMsg 早。 */
/**
 * **这个会话 key 是服务端给的真 id，还是我们本机编的？**（2026-12-04）
 *
 * 本机会编两种 key：`""`（还没拿到 id）与 `fork-<毫秒>`（从某条消息另开一条）。
 * 这两种**都不能当 `conversation_id` 发给服务端**：发了要么被当成不存在的会话、
 * 要么服务端默默再建一条新的 —— 两种结果都是「上一轮聊的全忘了」。
 * 服务端给的是 uuid（32 位十六进制，有的带横线），这里按这个形状认。
 */
private fun looksServerConvId(key: String): Boolean =
    com.haut.assistant.ai.ConvKey.isServerId(key)

private fun splitFiles(raw: String): List<String> =
    if (raw.isBlank()) emptyList() else raw.split("\u0002").filter { it.isNotBlank() }






/**
 * **思考记录浮窗**（2026-12-03 用户要求）。
 *
 * 对话里只显示最终结果；这颗浮窗把每一步思考/工具按**线性**画出来：
 *
 * ```
 * 第 1 次思考
 *     ↓
 * 调用 xxt.signList
 *     ↓
 * 第 2 次思考
 *     ↓
 * 结果
 * ```
 *
 * 数据来自消息自带的 [com.haut.assistant.ai.AgentTrace.Step] 列表（落库时一起存的），
 * 不重新请求、不丢历史。
 */
@Composable
private fun TraceTimelineCard(m: AiBubble, onClose: () -> Unit) {
    val steps = remember(m.at) {
        com.haut.assistant.ai.AgentTrace.trim(m.trace)
            .filter { com.haut.assistant.ai.TraceText.countsAsStep(it.kind) }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(Modifier.fillMaxWidth().widthIn(max = 560.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Timeline, null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "思考记录",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Filled.Close, "关闭",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        "共 " + steps.size + " 步 · 只在这个浮窗里展开",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        for ((i, s) in steps.withIndex()) {
                            TraceStepCard(s)
                            ArrowDown()
                        }
                        // 最终结果
                        Text(
                            "最终结果",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(10.dp)
                        ) {
                            MarkdownText(
                                raw = m.text,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

/** 时间线上的一步：类型标签 + 一步的文案。 */
@Composable
private fun TraceStepCard(s: com.haut.assistant.ai.AgentTrace.Step) {
    val (label, tint) = when (s.kind) {
        com.haut.assistant.ai.AgentTrace.Kind.THINK ->
            "思考" to MaterialTheme.colorScheme.primary
        com.haut.assistant.ai.AgentTrace.Kind.TOOL ->
            "工具" to MaterialTheme.colorScheme.tertiary
        com.haut.assistant.ai.AgentTrace.Kind.RESULT ->
            "结果" to MaterialTheme.colorScheme.secondary
        com.haut.assistant.ai.AgentTrace.Kind.ERROR ->
            "出错" to MaterialTheme.colorScheme.error
        else -> "记录" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
        Spacer(Modifier.height(2.dp))
        Text(
            // 这里用**正文**，不再用 stepLine：stepLine 自带「※ 思考 ·」前缀，
            // 和上面的类型标签重复（2026-12-03 实测发现）。
            s.text.trim().ifBlank { com.haut.assistant.ai.TraceText.stepLine(s) },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/** 线性连接箭头。 */
@Composable
private fun ArrowDown() {
    Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Filled.ArrowDownward, null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

/**
 * **预览会注入的提示词**（2026-12-03 用户要求）。
 *
 * 展示两段：
 * 1. 按**当前设置**生成的能力表（与真正发出去的那段同源，`slim=false` 的全套）；
 * 2. 上一次**实际注入**的原文（来自 `Prefs.lastInjectPrompt`，注入那一刻留的）。
 *
 * 动态部分（本会话规则 / 固定上下文 / 目标 / 待办）会在注入时追加在末尾，
 * 这里不重复拼，避免预览与真实不一致 —— 想核对真实内容看第二段。
 */
@Composable
private fun PromptPreviewDialog(
    text: String,
    lastInjected: String,
    sizes: com.haut.assistant.ai.PromptSize.Record?,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 40.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(Modifier.fillMaxWidth().widthIn(max = 640.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "注入的提示词",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Filled.Close, "关闭",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // 真正发出去的量（与下面「按当前设置生成」是两件事，分开写清楚）
                    if (sizes != null) {
                        Text(
                            com.haut.assistant.ai.PromptSize.line(sizes.parts),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        "当前设置生成 · " + text.length + " 字",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(
                        Modifier
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState())
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            .padding(10.dp)
                    ) {
                        Text(text, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    if (lastInjected.isNotBlank()) {
                        Text(
                            "上次实际注入 · " + lastInjected.length + " 字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(
                            Modifier
                                .heightIn(max = 160.dp)
                                .verticalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                                .padding(10.dp)
                        ) {
                            Text(lastInjected, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        Text(
                            "还没有注入过：发一条消息后再来看这里。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                            cm?.setPrimaryClip(
                                android.content.ClipData.newPlainText("prompt", text)
                            )
                        }) { Text("复制当前", style = MaterialTheme.typography.labelSmall) }
                        if (lastInjected.isNotBlank()) {
                            TextButton(onClick = {
                                val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                                cm?.setPrimaryClip(
                                    android.content.ClipData.newPlainText("prompt", lastInjected)
                                )
                            }) { Text("复制上次", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
        }
    }
}
