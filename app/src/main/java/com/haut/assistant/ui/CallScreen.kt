package com.haut.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.haut.assistant.ai.AiChat
import com.haut.assistant.ai.AiLogin
import com.haut.assistant.data.crypto.CredentialVault
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.ai.AiText
import com.haut.assistant.ai.Voice
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.service.ScreenShareOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * **通话模式**（2026-12-01 用户按参考图重做）。
 *
 * 布局照用户给的图：
 * - 底下一排四个圆钮：① 麦克风（静音）② 屏幕共享 ③ 视频 ④ 红色 ×（结束通话）；
 * - 中间一个大圆（随状态变色）：在听 / 在想 / 在说；
 * - 视频打开 → 全屏相机预览，右上角两颗：手电筒、前后摄像头翻转（参考图 3）；
 * - 屏幕共享打开 → 中间一张卡「正在共享屏幕 + 退出」，并拉起系统悬浮条（参考图 2），
 *   悬浮条可拖动、点一下停共享。
 *
 * 一轮对话：听到一句 → （视频开：自动拍一张）→（屏幕共享开：截当前这一屏）→ 一起上传发问 →
 * 文字上屏 + 朗读；**AI 还在念的时候人又开口，就立刻停掉朗读**（打断）。
 */
@Composable
fun CallScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 相机 provider 提前声明：endCall() 要解绑它，局部函数必须先声明后使用。
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    /**
     * 挂断。三件事必须都做，而且顺序不能反（用户 m10312：「无法退出」）：
     * ① 先取消正在跑的问答协程 —— 它可能在等上传，退栈之后还会往已销毁的页写状态；
     * ② 停语音、收悬浮窗、解绑无障碍/投屏；③ 最后才退栈，退不动就回 AI 页。
     */
    fun endCall() {
        runCatching { scope.cancel() }
        runCatching { Voice.stop() }
        runCatching { ScreenShareOverlay.hide() }
        runCatching { provider?.unbindAll() }
        if (!vm.nav.back()) vm.nav.switchTab(Route.AiChat)
    }
    // 系统返回键也走同一个挂断（原来这里没接管，返回键会把整页留在栈上）
    BackHandler { endCall() }
    val owner = LocalLifecycleOwner.current

    // 状态
    var muted by remember { mutableStateOf(false) }
    var videoOn by remember { mutableStateOf(false) }
    var screenOn by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var thinking by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    /** 用户正在说的（实时转写，一个字一个字长出来）。 */
    var partial by remember { mutableStateOf("") }
    /** 已经成句的那一轮用户问题（发问时填）。 */
    var heard by remember { mutableStateOf("") }
    /** AI 正在流式回的那段（也是逐字长）。 */
    var said by remember { mutableStateOf("") }
    /**
     * 已经说完的轮次（2026-12-01 用户要求：**每轮都留在屏幕上，用户提问与 AI 回答要能区分**）。
     * 只留最近 30 轮，免得越滚越沉。
     */
    val transcriptState = androidx.compose.foundation.lazy.rememberLazyListState()
    val exchanges = remember {
        androidx.compose.runtime.mutableStateListOf<Pair<String, String>>()
    }
    var note by remember { mutableStateOf("") }
    var turns by remember { mutableStateOf(0) }
    var conversation by remember { mutableStateOf(Prefs.aiCurrentConversation(ctx)) }
    var torchOn by remember { mutableStateOf(false) }
    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_BACK) }
    /** 不方便开麦时用打字（2026-12-02 用户要求）。 */
    var typed by remember { mutableStateOf("") }

    // 相机
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var shotFile by remember { mutableStateOf<File?>(null) }
    /** 相机绑定进行中（挡重入；同时绑两次会在某些机器上把预览卡死）。 */
    var binding by remember { mutableStateOf(false) }

    // 权限
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }
    LaunchedEffect(Unit) {
        permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA))
    }
    fun granted(p: String) =
        androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    var prevView by remember { mutableStateOf<PreviewView?>(null) }

    // ── 相机：预览 + 拍照 ────────────────────────────────────────────
    /**
     * 绑定相机（**只允许一条路**，2026-12-01 修"视频通话卡死"）。
     *
     * 以前有三个地方都调它（预览工厂、`LaunchedEffect(videoOn)`、`LaunchedEffect(lensFacing)`），
     * `ProcessCameraProvider.getInstance` 的 listener 会排队执行，先绑后又 `unbindAll`，
     * 结果 surface 被反复摘掉 → 界面卡住不动。现在：
     * - `binding` 标志挡住重入；
     * - 只从**预览视图创建之后**绑一次，换镜头时才重绑；
     * - 任何一步失败都如实写在状态行，不硬撑。
     */
    fun bindCamera() {
        if (binding) return
        binding = true
        val f = ProcessCameraProvider.getInstance(ctx)
        f.addListener({
            runCatching {
                val p = f.get()
                provider = p
                val prev = Preview.Builder().build()
                val cap = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                capture = cap
                val sel = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                // 先解绑再绑，避免旧 surface 残留
                runCatching { p.unbindAll() }
                camera = p.bindToLifecycle(owner, sel, prev, cap)
                prevView?.let { v -> prev.setSurfaceProvider(v.getSurfaceProvider()) }
            }.onFailure {
                note = "相机打不开：" + (it.message ?: it.javaClass.simpleName)
                videoOn = false
            }
            binding = false
        }, androidx.core.content.ContextCompat.getMainExecutor(ctx))
    }

    fun takeShot(onDone: (File?) -> Unit) {
        val cap = capture ?: run { onDone(null); return }
        val dir = File(ctx.cacheDir, "call").apply { mkdirs() }
        val f = File(dir, "shot_" + System.currentTimeMillis() + ".jpg")
        val out = ImageCapture.OutputFileOptions.Builder(f).build()
        cap.takePicture(out, androidx.core.content.ContextCompat.getMainExecutor(ctx),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(res: ImageCapture.OutputFileResults) { onDone(f) }
                override fun onError(e: ImageCaptureException) { onDone(null) }
            })
    }


    // ── 语音识别（2026-12-03 重构：常驻识别器 + 端上优先） ────────────
    var heardRef by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var startRef by remember { mutableStateOf<(() -> Unit)?>(null) }
    /** 0..1 的实时音量，用来让呼吸圈跟着说话起伏。 */
    var level by remember { mutableStateOf(0f) }

    // 兜底通道：连识别器都没有时，仍可用系统识别界面（说完点确认）
    var fallbackMode by remember { mutableStateOf(false) }
    val fallbackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val t = com.haut.assistant.ai.Voice.firstResult(res.data)
        if (t.isNotBlank()) {
            heardRef?.invoke(t)
        } else if (!thinking) {
            startRef?.invoke()
        }
    }

    fun launchFallback() {
        fallbackMode = true
        note = "这台手机不给应用直接听，改走系统识别界面（说完点一下确认）"
        fallbackLauncher.launch(com.haut.assistant.ai.Voice.recognizeIntent("说完点确认，我会接着回答"))
    }

    val voice = remember { com.haut.assistant.ai.VoiceSession(ctx) }
    androidx.compose.runtime.DisposableEffect(voice) {
        voice.continuous = true
        voice.listener = object : com.haut.assistant.ai.VoiceSession.Listener {
            override fun onListening(on: Boolean) {
                listening = on
                if (on) note = ""
            }

            override fun onPartial(text: String) {
                partial = text
                // **打断**：我在念，人又开口 → 立刻停
                if (speaking) {
                    Voice.stop()
                    speaking = false
                }
            }

            override fun onFinal(text: String) {
                heardRef?.invoke(text)
            }

            override fun onLevel(l: Float) {
                level = l
            }

            override fun onError(message: String) {
                listening = false
                note = message
                if (!fallbackMode) launchFallback()
            }
        }
        onDispose { voice.destroy() }
    }

    fun startListening() {
        if (muted || !granted(Manifest.permission.RECORD_AUDIO)) return
        if (!com.haut.assistant.ai.Voice.recognizerAvailable(ctx)) {
            if (!fallbackMode) launchFallback() else fallbackLauncher.launch(
                com.haut.assistant.ai.Voice.recognizeIntent("说完点确认")
            )
            return
        }
        voice.start()
    }

    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    // ── AI 登录票：优先复用保存的票，缺失时用学号密码或教务 Cookie 换票 ──
    fun callStudent(): String =
        runCatching { vm.ui.studentNo }.getOrDefault("").ifBlank { Prefs.studentNo(ctx) }

    fun callPassword(no: String): String {
        if (no.isBlank()) return ""
        return SecureStore.passwordOf(ctx, no + ".ai")
            .ifBlank { SecureStore.passwordOf(ctx, no) }
            .ifBlank {
                val id = runCatching { vm.ui.accountId }.getOrDefault(0L)
                if (id <= 0) "" else runCatching {
                    CredentialVault.load(ctx, RootViewModel.credentialKey(id)).orEmpty()
                }.getOrDefault("")
            }
    }

    suspend fun ensureCallTicket(force: Boolean = false): CallTicket {
        var token = Prefs.aiWebToken(ctx)
        var console = Prefs.aiConsoleToken(ctx)
        var appCode = Prefs.aiAppCode(ctx)
        if (!force && token.isNotBlank()) return CallTicket(token, console, "", appCode)
        val no = callStudent()
        val pwd = callPassword(no)
        if (no.isBlank() || pwd.isBlank()) {
            return CallTicket(
                token, console, "", appCode,
                "还没登录工大 AI：先在「统一登录」保存学号密码，或去网页登录一次"
            )
        }
        var r = withContext(Dispatchers.IO) { AiLogin.login(no, pwd) }
        if (!r.ok) {
            val cookies = runCatching {
                vm.sessions.session(vm.ui.accountId)?.cookieJar?.allCookieHeader().orEmpty()
            }.getOrDefault("")
            if (cookies.isNotBlank()) {
                val byCookie = withContext(Dispatchers.IO) { AiLogin.loginByCookies(cookies) }
                if (byCookie.ok) r = byCookie
            }
        }
        if (!r.ok) {
            return CallTicket("", console, "", appCode, "工大 AI 登录没通过：" + r.why)
        }
        if (r.token.isNotBlank()) Prefs.setAiWebToken(ctx, r.token)
        if (r.consoleToken.isNotBlank()) Prefs.setAiConsoleToken(ctx, r.consoleToken)
        if (r.appCode.isNotBlank()) Prefs.setAiAppCode(ctx, r.appCode)
        return CallTicket(
            r.token, r.consoleToken.ifBlank { console }, r.cookieHeader,
            r.appCode.ifBlank { appCode }
        )
    }

    fun ask(text: String) {
        val q0 = text.trim()
        if (q0.isEmpty() || thinking) return
        thinking = true
        partial = ""
        heard = q0
        said = ""
        note = ""
        runCatching { voice.stop() }
        listening = false
        scope.launch {
            try {
                var ticket = ensureCallTicket()
                if (!ticket.ok) ticket = ensureCallTicket(force = true)
                if (!ticket.ok) {
                    note = ticket.why.ifBlank { "发不出去：还没有工大 AI 登录票" }
                    return@launch
                }
                // 先拍/先截（视频 → 相册那张；屏幕共享 → 当前这一屏）
                val shot: File? = if (videoOn) {
                    withContext(Dispatchers.Main) {
                        var f: File? = null
                        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
                        takeShot { r -> f = r; done.complete(Unit) }
                        done.await()
                        f
                    }
                } else null
                val ids = ArrayList<String>()
                val names = ArrayList<String>()
                val tags = ArrayList<String>()
                if (shot != null) {
                    val id = withContext(Dispatchers.IO) {
                        AiChat.upload(ticket.token, ticket.cookie, shot.name, shot.readBytes(), ticket.console)
                    }
                    if (id.isNotBlank()) { ids.add(id); names.add(shot.name); tags.add("照片") } else tags.add("照片(上传失败)")
                }
                if (screenOn) {
                    val r = withContext(Dispatchers.IO) {
                        com.haut.assistant.service.AgentA11yService.get()?.captureScreen(ctx).orEmpty()
                    }
                    val path = r.substringAfter("已截屏：", "")
                    if (path.isNotBlank() && File(path).isFile) {
                        val f = File(path)
                        val id = withContext(Dispatchers.IO) {
                            AiChat.upload(ticket.token, ticket.cookie, f.name, f.readBytes(), ticket.console)
                        }
                        if (id.isNotBlank()) { ids.add(id); names.add(f.name); tags.add("屏幕") } else tags.add("屏幕(上传失败)")
                    } else tags.add("屏幕(截不到)")
                }
                val question = q0 + (if (tags.isEmpty()) "" else "\n（附件：" + tags.joinToString("、") + "）")
                var result = withContext(Dispatchers.IO) {
                    AiChat.send(
                        token = ticket.token,
                        cookieHeader = ticket.cookie,
                        query = question,
                        conversationId = conversation,
                        fileIds = ids,
                        consoleToken = ticket.console,
                        online = "否",
                        appCode = ticket.appCode,
                        fileNames = names,
                        onThought = { _, _ -> },
                        onDelta = { d -> mainHandler.post { said = said + d } }
                    )
                }
                if (!result.ok && result.needLogin) {
                    ticket = ensureCallTicket(force = true)
                    if (ticket.ok) result = withContext(Dispatchers.IO) {
                        AiChat.send(
                            token = ticket.token,
                            cookieHeader = ticket.cookie,
                            query = question,
                            conversationId = conversation,
                            fileIds = ids,
                            consoleToken = ticket.console,
                            online = "否",
                            appCode = ticket.appCode,
                            fileNames = names,
                            onThought = { _, _ -> },
                            onDelta = { d -> mainHandler.post { said = said + d } }
                        )
                    }
                }
                if (result.conversationId.isNotBlank() && result.conversationId != conversation) {
                    conversation = result.conversationId
                    Prefs.setAiCurrentConversation(ctx, conversation)
                }
                if (!result.ok) {
                    note = if (result.needLogin) {
                        "工大 AI 登录没通过：" + result.why.take(60)
                    } else {
                        "这一轮没问成：" + result.why.take(60)
                    }
                    return@launch
                }
                said = result.answer
                turns += 1
                // 落进「轮次」里；超过 30 轮就把最早的丢掉
                if (exchanges.size >= 30) exchanges.removeAt(0)
                exchanges.add(q0 to result.answer)
                // 朗读只用系统 TTS（2026-12-03 用户要求：仅使用系统 tts，不使用 api）。
                speaking = Voice.speak(ctx, result.answer)
                if (!speaking) {
                    val why = com.haut.assistant.ai.Voice.lastError.ifBlank { "系统朗读引擎没就绪" }
                    note = "念不出来：$why"
                }
                if (speaking) {
                    scope.launch {
                        kotlinx.coroutines.delay(300)
                        while (speaking) {
                            kotlinx.coroutines.delay(300)
                            if (!Voice.isSpeaking()) break
                        }
                        speaking = false
                        if (!muted && !thinking) startRef?.invoke()
                    }
                }
            } catch (t: Throwable) {
                note = "这一轮出错：" + (t.message ?: t.javaClass.simpleName)
            } finally {
                thinking = false
                if (!speaking && !muted) startRef?.invoke()
            }
        }
    }

    heardRef = { t -> ask(t) }
    startRef = { startListening() }

    // 退出：清干净
    DisposableEffect(Unit) {
        startListening()
        onDispose {
            voice.destroy()
            Voice.stop()
            ScreenShareOverlay.hide()
            runCatching { provider?.unbindAll() }
        }
    }

    // 屏幕共享：开 → 拉悬浮条；关 → 收掉
    LaunchedEffect(screenOn) {
        if (screenOn) {
            ScreenShareOverlay.show(ctx) {
                screenOn = false
            }
            if (!ScreenShareOverlay.available(ctx)) {
                note = "没有「显示在其他应用上层」权限，悬浮提示拉不起来（共享本身照常）"
            }
        } else {
            ScreenShareOverlay.hide()
        }
    }

    // 视频切换：开 → 绑相机；关 → 解绑
    LaunchedEffect(videoOn) {
        if (videoOn && !granted(Manifest.permission.CAMERA)) {
            note = "没有相机权限"
            videoOn = false
        }
        if (!videoOn) {
            torchOn = false
            runCatching { camera?.cameraControl?.enableTorch(false) }
            runCatching { provider?.unbindAll() }
            camera = null
            capture = null
        }
        // 开启时**不**在这里绑：预览视图还没建出来，先绑会拿不到 surface（这就是卡死的老原因）
    }
    // 只有换前后摄才重绑
    LaunchedEffect(lensFacing) {
        if (videoOn && prevView != null) bindCamera()
    }
    LaunchedEffect(torchOn, camera) {
        runCatching { camera?.cameraControl?.enableTorch(torchOn) }
    }

    // 新内容进来就滚到底（只在用户没往上翻时；简单的做法：无条件滚，通话里看的是最新一句）
    LaunchedEffect(exchanges.size, partial, said) {
        val n = transcriptState.layoutInfo.totalItemsCount
        if (n > 0) runCatching { transcriptState.scrollToItem(n - 1) }
    }

    // ── 界面 ────────────────────────────────────────────────────────
    Box(Modifier.fillMaxSize().background(Color(0xFF070B12))) {
        // 背景：视频时是相机预览；否则是渐变
        if (videoOn) {
            AndroidView(
                factory = { c ->
                    PreviewView(c).also {
                        it.scaleType = PreviewView.ScaleType.FILL_CENTER
                        prevView = it
                        bindCamera()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF101A2B), Color(0xFF1B1430), Color(0xFF0A0F18))
                    )
                )
            )
        }

        // 顶部一条：返回 + 标题 + 状态灯（2026-12-03 MD3 化）
        Row(
            Modifier.align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.IconButton(onClick = {
                Voice.stop()
                ScreenShareOverlay.hide()
                runCatching { provider?.unbindAll() }
                vm.nav.back()
            }) {
                androidx.compose.material3.Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White
                )
            }
            Text(
                "语音对话",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(9.dp).clip(CircleShape).background(
                    when {
                        thinking -> Color(0xFF8B5CF6)
                        speaking -> Color(0xFF3B82F6)
                        listening -> Color(0xFF22C55E)
                        else -> Color(0xFF94A3B8)
                    }
                )
            )
            Spacer(Modifier.width(12.dp))
        }

        // 中间状态圆（视频时压暗一点，别挡住画面中央）
        if (!videoOn) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    // 跟着说话音量起伏（2026-12-03：用 onRmsChanged 的 0..1）
                    Modifier.size((180 + (level * 90f)).dp).clip(CircleShape).background(
                        Brush.radialGradient(
                            listOf(
                                if (speaking) Color(0xFF3B82F6).copy(alpha = 0.55f)
                                else if (thinking) Color(0xFF8B5CF6).copy(alpha = 0.55f)
                                else Color(0xFF22D3EE).copy(alpha = 0.45f),
                                Color(0x00000000)
                            )
                        )
                    )
                )
            }
        }

        // 顶部状态
        Column(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                when {
                    screenOn -> "正在共享屏幕"
                    thinking -> "我在想…"
                    speaking -> "我在说（直接开口就能打断）"
                    listening -> "在听你说…"
                    muted -> "已静音"
                    else -> "准备好了，说话就行"
                },
                color = Color.White, style = MaterialTheme.typography.titleMedium
            )
            if (!videoOn && !screenOn) {
                Text(
                    if (note.isBlank()) "点下面的麦克风可以静音；视频/屏幕共享按需打开"
                    else note,
                    color = Color(0xFFB4C0D4), style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp)
                )
            }
        }

        // 屏幕共享卡（参考图 2）
        if (screenOn) {
            Column(
                Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("正在共享屏幕", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "屏幕上包括通知在内的内容都可能被我看到。发问时我会截取当前这一屏。",
                    color = Color(0xFFD0D7E2), style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(24.dp)).clickable { screenOn = false }
                        .background(Color.White)
                        .padding(horizontal = 28.dp, vertical = 10.dp)
                ) { Text("退出屏幕共享", color = Color.Black) }
            }
        }

        // 视频时右上角：手电筒 / 翻转（参考图 3）
        if (videoOn) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = 54.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RoundGhost(if (torchOn) "手电筒·开" else "手电筒") { torchOn = !torchOn }
                RoundGhost("翻转") {
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                        CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                }
            }
        }

        // 对话记录（2026-12-01 用户要求：用户的话与 AI 的话都要上屏，而且要能区分）
        // 布局：用户靠右、蓝底；AI 靠左、深灰底；正在说的那一句用虚线感的高亮底。
        Column(
            Modifier.align(Alignment.BottomCenter)
                .padding(bottom = 150.dp)
                .fillMaxWidth()
                .heightIn(max = 300.dp)
                .padding(horizontal = 14.dp)
        ) {
            androidx.compose.foundation.lazy.LazyColumn(
                state = transcriptState,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(exchanges.size) { i ->
                    val (q, a) = exchanges[i]
                    SayBubble(speaker = "你", text = q, mine = true)
                    if (a.isNotBlank()) SayBubble(speaker = "AI", text = a, mine = false)
                }
                // 正在说 / 正在答的那一轮（还没进 exchanges）
                if (partial.isNotBlank()) {
                    item { SayBubble(speaker = "你", text = partial, mine = true, live = true) }
                }
                if (heard.isNotBlank() && partial.isBlank() && said.isNotBlank()) {
                    item { SayBubble(speaker = "AI", text = said, mine = false, live = true) }
                }
                if (heard.isNotBlank() && said.isBlank() && thinking) {
                    item { SayBubble(speaker = "AI", text = "…", mine = false, live = true) }
                }
            }
        }

        // 打字输入（2026-12-02）：不方便开麦时直接打字发问；视频/屏幕共享开着就一起带上
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 118.dp, start = 16.dp, end = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xCC1B2233))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = typed,
                onValueChange = { typed = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                decorationBox = { inner ->
                    if (typed.isBlank()) {
                        Text(
                            if (videoOn || screenOn) "打字问，会把当前画面一起带上" else "打字问，或按住麦克风说话",
                            color = Color(0xFF8FA0B8), style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    inner()
                }
            )
            androidx.compose.material3.FilledIconButton(
                onClick = {
                    val t = typed.trim()
                    if (t.isNotEmpty() && !thinking) {
                        typed = ""
                        ask(t)
                    }
                },
                enabled = typed.isNotBlank() && !thinking,
                modifier = Modifier.size(36.dp)
            ) {
                androidx.compose.material3.Icon(
                    com.haut.assistant.ui.common.AppIcons.SendUp,
                    contentDescription = "发送文字"
                )
            }
        }

        // 底部四个圆钮（参考图 1/2/3 的顺序：麦克风 / 屏幕共享 / 视频 / 结束）
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleButton(
                icon = Icons.Filled.Mic,
                active = !muted,
                label = if (muted) "已静音" else "麦克风"
            ) {
                muted = !muted
                if (muted) { voice.stop(); listening = false }
                else startRef?.invoke()
            }
            Spacer(Modifier.size(14.dp))
            CircleButton(
                icon = Icons.Filled.ScreenShare,
                active = screenOn,
                label = "屏幕共享"
            ) {
                screenOn = !screenOn
            }
            Spacer(Modifier.size(14.dp))
            CircleButton(
                icon = Icons.Filled.Videocam,
                active = videoOn,
                label = "视频"
            ) {
                videoOn = !videoOn
            }
            Spacer(Modifier.size(14.dp))
            CircleButton(
                icon = Icons.Filled.Close,
                active = false,
                danger = true,
                label = "结束"
            ) { endCall() }
        }
    }
}

private data class CallTicket(
    val token: String,
    val console: String,
    val cookie: String,
    val appCode: String,
    val why: String = ""
) {
    val ok: Boolean get() = why.isBlank() && (token.isNotBlank() || cookie.isNotBlank())
}

/**
 * 一句对话：用户靠右（蓝）、AI 靠左（深灰），正在说的加一圈高亮边。
 *
 * @param live 还在说/还在答（文字会继续长）
 */
@Composable
private fun SayBubble(speaker: String, text: String, mine: Boolean, live: Boolean = false) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        Text(
            speaker + (if (live) "（识别中）" else ""),
            color = Color(0xFF8FA3BF), style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(bottom = 2.dp, start = 4.dp, end = 4.dp)
        )
        Box(
            Modifier
                .fillMaxWidth(0.82f)
                .clip(RoundedCornerShape(14.dp))
                .background(if (mine) Color(0xFF2563EB).copy(alpha = 0.92f) else Color(0xCC111827))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text,
                color = if (mine) Color.White else Color(0xFFE5EAF3),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

/** 底部圆钮：MD3 图标按钮（主动作用图标，不再用「麦/屏/视」首字凑）。 */
@Composable
private fun CircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(66.dp).clip(CircleShape)
                .background(
                    when {
                        danger -> Color(0xFFEF4444)
                        active -> Color.White
                        else -> Color(0x33FFFFFF)
                    }
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                icon,
                contentDescription = label,
                tint = if (active && !danger) Color(0xFF0B1220) else Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            label, color = Color(0xFFB4C0D4), style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun RoundGhost(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0x66000000))
            .padding(horizontal = 14.dp, vertical = 8.dp).androidxClick(onClick)
    ) { Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium) }
}

/** 小工具：省得到处写 `Modifier.clickable`。 */
private fun Modifier.androidxClick(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
