package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.notify.RunProgressService
import com.haut.assistant.net.NetResult
import com.haut.assistant.run.DeviceId
import com.haut.assistant.run.RunTaskStore
import com.haut.assistant.run.OfficialDevice
import com.haut.assistant.run.RunPlatform
import com.haut.assistant.run.RunActivity
import com.haut.assistant.run.parseActivities
import com.haut.assistant.run.activityLine
import com.haut.assistant.run.CampusMap
import com.haut.assistant.run.RunDistance
import com.haut.assistant.run.RunFence
import com.haut.assistant.run.RunSteps
import com.haut.assistant.run.RunTrack
import com.haut.assistant.run.SdApi
import com.haut.assistant.run.SdSlider
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.JoystickPad
import com.haut.assistant.ui.common.DrawPad
import com.haut.assistant.run.RunLive
import androidx.compose.runtime.LaunchedEffect
import com.haut.assistant.ui.common.RunTrackView
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material3.Slider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll

/**
 * 自动校园跑：配参数 → 生成轨迹 → 自检 → 一键提交。
 *
 * ## 设备指纹（用户点名要的那件事）
 * 这一页显示的 `deviceId` **默认是本机派生出来的**（`android_id` 加固定盐做 MD5，
 * 见 `run/DeviceId.kt`），不是随机数、也不是每次新生成 —— 闪动后台按
 * 「账号 + 设备」记账，一个账号一学期最多绑 3 台，随机 id 试三次这个账号就废了。
 *
 * 要跟手机上的闪动 App 完全一致，把真机上抓到的那一串填进输入框即可（会持久保存）。
 *
 * ## 为什么登录要用户自己填 token
 * 闪动 8.7.7 的登录要过滑块人机验证（拉图 → 比对缺口 → 加密点位）。
 * 那套算法在网页版（`07-shandong-run`）里是完整的，但移植进手机端收益很小、
 * 验证成本很高（要有真账号才能确认一次）。所以这里的做法是：
 * **在网页版登录一次，把 token 复制过来**。token 存本机偏好，不用每次填。
 *
 * ## 提交前先自检
 * 「生成轨迹」之后会把 `RunTrack.audit` 的结果显示出来：配速、步幅、步频、
 * 最大瞬时速度四条口径，有任何一条越界都会标红。**先看到，再决定要不要提交** ——
 * 提交上去被机审判异常，比在本地看到一句提示代价大得多。
 */
@Composable
fun RunScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    // SdApi 拿不到 Context：把应用上下文挂给 SdProfile，读伪造身份用
    com.haut.assistant.run.SdProfile.attach(ctx)
    val scope = rememberCoroutineScope()

    var device by remember { mutableStateOf(DeviceId.current(ctx)) }
    var deviceInput by remember { mutableStateOf("") }
    var token by remember { mutableStateOf(Prefs.shandongToken(ctx)) }

    var distText by remember { mutableStateOf("2005") }
    var paceText by remember { mutableStateOf("335-349") }
    var cadenceText by remember { mutableStateOf("140-152") }
    // 步幅（米）。留空 = 按步频推算。闪动要报 stride 那一段，用户得能自己定
    var strideText by remember { mutableStateOf("") }
    var latText by remember { mutableStateOf("34.8060") }
    var lngText by remember { mutableStateOf("113.5640") }
    var radiusText by remember { mutableStateOf("60") }

    var busy by remember { mutableStateOf(false) }
    /** 登录页自定义设备 id（空 = 用本机默认）；改了立刻存，登录/提交都会带上。 */
    var devText by remember { mutableStateOf(Prefs.shandongDeviceId(ctx)) }
    // 提交过程中的实时进度文字（"正在上传轨迹点 120/338" 这种），避免只转圈
    var stageText by remember { mutableStateOf("") }
    // **提交过程中已经交给服务端的点**（2026-11-20）：实时轨迹图用。
    // 声明在这一层而不是 doSubmit 里面 —— 页面那边要读它才能画。
    var livePoints by remember { mutableStateOf<List<RunLiveMapMath.LatLng>>(emptyList()) }
    // 进度条旁边那行「已用 3:20 / 共 11:20」（2026-11-20 用户要求）。
    // 也是提交时才有的数，同样得放在这一层给界面读。
    var submitStartedAt by remember { mutableStateOf(0L) }
    var submitTotalSec by remember { mutableStateOf(0) }
    // **快速提交开关**（2026-11-20 用户要求「真实模拟 / 快速提交」两种模式）。
    // 默认关 —— 打开就不按真实节奏等，十几分钟变半分钟，
    // 代价是 startTime 与 endTime 只差几秒（学校抽查运动时段会露）。
    var fastSubmit by remember { mutableStateOf(false) }
    // ── 分圈配置（2026-11-20 用户要求）──
    // 操场一圈多少米（标准跑道 400）
    var laneText by remember { mutableStateOf("400") }
    // 当前选中的那一圈（-1 = 没选，看总览）
    var lapPick by remember { mutableStateOf(0) }
    // 每圈的单独设置：圈号 → (步频, 步幅, 热量)。空串 = 按整体参数加抖动。
    // 用字符串存是因为输入框里允许「暂时为空」「只填了一半」，转成数字再校验会丢掉这些中间态。
    var lapCfg by remember {
        mutableStateOf<Map<Int, Triple<String, String, String>>>(emptyMap())
    }
    // 圈数规划（距离或操场长度一变就重算）
    val lapPlan = remember(distText, laneText) {
        runCatching {
            com.haut.assistant.run.RunLapPlan.plan(
                distText.trim().split('-').firstOrNull()?.toDoubleOrNull() ?: 0.0,
                laneText.trim().toDoubleOrNull() ?: 0.0
            )
        }.getOrDefault(emptyList())
    }
    // 每秒刷一次「已用」—— 不刷的话那行字会一直停在起跑那一刻
    var clockTick by remember { mutableStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(busy) {
        if (!busy) return@LaunchedEffect
        while (true) {
            clockTick = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000L)
        }
    }
    // 三个分页里当前选中的
    var tab by remember { mutableStateOf(RunTab.RUN) }
    // 中途暂停：多少米处停、停几秒（服务端 paceAbnormalTime=120s，超过会被判异常）
    // 跑步模式：活动跑 / 阳光跑 / 自由跑（自由跑不判围栏与打卡点）
    var runMode by remember { mutableStateOf("sun") }
    var pauseAtText by remember { mutableStateOf("") }
    // 自定义轨迹的归一化点列（画板 / 文字 / 黑白图统一出口）
    var drawPts by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var pauseSecText by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    // 本地那条「没跑完的任务」（2026-11-20）：进页面读一次，清掉之后置 null。
    // 用 remember 而不是每帧读盘 —— 它只在提交成功或用户主动放弃时才变。
    var pendingTask by remember { mutableStateOf<RunTaskStore.Task?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        pendingTask = runCatching { RunTaskStore.load(ctx) }.getOrNull()
    }
    var result by remember { mutableStateOf<RunTrack.Result?>(null) }
    var audit by remember { mutableStateOf<List<String>>(emptyList()) }
    var done by remember { mutableStateOf<String?>(null) }
    // ① 人脸校验的「弹药」：底图地址 + 本次照片 + 预检给的次数。
    // null = 这次不做人脸（提交时 faceCheckRecordList 发空表，与 4.44.0 完全一致）。
    var facePlan by remember { mutableStateOf<com.haut.assistant.run.FacePlan?>(null) }

    // 账号密码登录（闪动）+ 滑块
    var mobile by remember { mutableStateOf(Prefs.shandongMobile(ctx)) }
    var password by remember { mutableStateOf("") }
    // 密码默认打码显示（截图里明文那一屏就是这么露出去的），要核对时点「显示」自己放开
    var showPassword by remember { mutableStateOf(false) }
    var cap by remember { mutableStateOf<SdApi.Captcha?>(null) }
    /**
     * 自动解滑块的待办（2026-11-19）：拉到图后算出的 x 放在这儿，
     * 由一个 LaunchedEffect 去把它交给 [onSliderSolved]。
     *
     * 为什么不直接在「登录被拦」那个分支里调 onSliderSolved —— 那是局部函数，
     * 定义在后面，前面的分支调不到。用状态中转一下最省事。
     */
    var autoSolveX by remember { mutableStateOf<Double?>(null) }
    var logging by remember { mutableStateOf(false) }

    // 平台固定是闪动（运动世界与步道乐跑都已移除，App 里不再做平台切换）

    // 轨迹形态（三种方式）
    var shape by remember { mutableStateOf(RunTrack.Shape.LANE) }

    // ── 活动跑（`/activity/activityList`，2026-10-27 真会话探到）──
    // 选中的活动码会一路带到 startSunRun_v2；没选就是空串（普通阳光跑，与以前完全一致）。
    var actCode by remember { mutableStateOf("") }
    var actList by remember { mutableStateOf<List<RunActivity>>(emptyList()) }
    var actBusy by remember { mutableStateOf(false) }
    var actMsg by remember { mutableStateOf("") }

    // ── 摇杆 ──
    // 方向与状态放在 Compose 里，每秒 tick 一次去调 RunLive.joystickStep
    var joyX by remember { mutableStateOf(0f) }
    var joyY by remember { mutableStateOf(0f) }
    var joyState by remember { mutableStateOf(RunLive.JoystickState(34.83, 113.55)) }

    // ── 打卡点 ──
    // 生成轨迹时按围栏算出来的，画在校园图上让用户看到「会经过哪几个点」
    var checkpoints by remember { mutableStateOf<List<RunTrack.LatLng>>(emptyList()) }
    // 服务端固定打卡点（从最近一条记录详情里取）：只有用它，passStatus 才会被判 true
    var serverCps by remember { mutableStateOf<List<Triple<Double, Double, Int>>>(emptyList()) }

    // 校园简化路网：默认开 —— 第一眼就想知道「我这段轨迹在校区哪一片」
    var showCampusMap by remember { mutableStateOf(true) }

    // ── 真实围栏（闪动服务端下发）──
    // 空表 = 还没拉到 / 拉失败。**不用假多边形顶替** ——
    // 画一个看起来像围栏的东西比不画更糟：用户会以为轨迹合法。
    var fence by remember { mutableStateOf<List<RunTrack.LatLng>>(emptyList()) }
    var fenceName by remember { mutableStateOf("") }
    var fenceCode by remember { mutableStateOf("") }
    // **拉到的全部场地**（2026-11-20）：按离用户的远近排好序，最近的在前。
    // 界面用它显示「附近有 3 个场地，已选最近的莲花街校区·田径场1（0.3 公里）」。
    var fencePickList by remember {
        mutableStateOf<List<com.haut.assistant.run.RunFencePick.Candidate>>(emptyList())
    }
    var fenceBusy by remember { mutableStateOf(false) }
    // 围栏列表（服务端下发的 2~3 个场地）提到页面级：
    // 「场地」选择要按它来 —— 以前选校区只改了经纬度输入框，提交用的 fenceCode 还是第一个围栏
    // （本校第一个围栏是嵩山路），于是「选莲花街」永远不生效。
    var fences by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    // 步数分布（用户 2026-10-28：「步频抖动做成配置选项，可以修改」）
    // EVEN = 均匀摊（Node 跑通验证过的形态）；JITTER = 跟随步频抖动（曲线有起伏，但未在服务端验过）。
    // 默认「真实形态」（HUMAN）：官方三条真实记录的详情页都是这个形状；想最保守可切「均匀」
    var stepsJitter by remember { mutableStateOf(true) }
    /** 抖动幅度（步/分），只在 stepsJitter 打开时有效，直接进 RunTrack.Config。 */
    var cadenceJitter by remember { mutableStateOf(1.8f) }
    /** 每公里配速抖动（秒/公里）：官方三条记录每公里配速差 1–50 秒，默认 ±9。 */
    var kmPaceJitter by remember { mutableStateOf(9f) }
    /** 步幅抖动（相对值）：0.06 = 每段步幅上下浮动约 6%。 */
    var strideJitter by remember { mutableStateOf(0.06f) }
    var fenceMsg by remember { mutableStateOf("") }
    var fenceNote by remember { mutableStateOf<String?>(null) }

    // ── 手绘 ──
    // 画板抬手后拿到的归一化触点，转成轨迹点存这里
    var drawPoints by remember { mutableStateOf<List<RunTrack.LatLng>>(emptyList()) }
    var drawText by remember { mutableStateOf("34.8060,113.5640\n34.8065,113.5650\n34.8055,113.5655") }


    /** 这台机器的原始 android_id（读不到就是空串，界面照实写）。 */
    val androidId = remember {
        runCatching {
            android.provider.Settings.Secure.getString(
                ctx.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            )
        }.getOrNull().orEmpty()
    }

    /** 这次登录/提交用的账号（手机号优先，没登录过就是空串）。 */
    fun currentAccount(): String = Prefs.shandongMobile(ctx)

    /**
     * 这次请求用哪个设备 id —— **每个账号一台固定的设备**（2026-10-29 用户要求）。
     *
     * 闪动按「账号 + 设备」记账：1532 是账号一天能登录的手机台数上限，
     * 同一台设备在多个账号之间倒腾既容易撞它，也更容易被判脚本。
     * 顺序：该账号手填过就用它 → 否则按账号算一个固定的（DeviceBook）→ 再否则本机默认。
     */
    fun currentDevice(): String {
        //
        // 以前是「按账号派生」排第一，于是界面上明明填了 8bb48fee…，
        // 实际请求里发的是自动派生的 1159ea…（网络日志实证）。服务端把它当成
        // **一台新手机**，当天设备数一超就回 1532「您的账号今天登录过的手机设备过多」。
        // 这条优先级搞反，等于「自定义设备号」这个功能从来没生效过。
        val custom = Prefs.shandongDeviceId(ctx)
        if (custom.isNotBlank()) return custom
        val account = currentAccount()
        val perAccount = Prefs.deviceIdForAccount(ctx, account)
        if (perAccount.isNotBlank()) return perAccount
        return DeviceId.current(ctx)
    }

    // 以前的 key 是 (shape, joyX, joyY)：手指一动就取消重启，开头那 1 秒永远走不完，
    // 结果摇杆模式下轨迹几乎不长（只有手指按住完全不动时才每秒一格）。2026-10-27 审计 P0。
    val joyNow by androidx.compose.runtime.rememberUpdatedState(joyX to joyY)
    val paceNow by androidx.compose.runtime.rememberUpdatedState(paceText)

    /**
     * 摇杆的时钟。**只有摇杆模式才走**；摇杆回到中位时原地空转（不推进位置）。
     *
     * 为什么放在 Compose 里而不是起后台线程：轨迹点要实时画到屏幕上，
     * 用 LaunchedEffect + delay 最自然；页面一离开这个 effect 自动取消，
     * 不会留下一个偷偷跑的线程。
     */
    LaunchedEffect(shape) {
        if (shape != RunTrack.Shape.JOYSTICK) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay((RunLive.INTERVAL_SEC * 1000).toLong())
            val (jx, jy) = joyNow
            if (kotlin.math.abs(jx) < 0.02f && kotlin.math.abs(jy) < 0.02f) continue
            val pace = paceNow.toIntOrNull() ?: 360
            joyState = RunLive.joystickStep(joyState, jx.toDouble(), jy.toDouble(), pace)
        }
    }

    /** 登录成功后的收尾（写 token / 清滑块 / 提示）。 */
    fun onLogged(l: SdApi.Login) {
        token = l.token
        Prefs.setShandongToken(ctx, l.token)
        // satoken 也要存：服务端认两个头，缺 satoken 时所有业务接口都回 1516「请登录后操作」。
        // 2026-10-26 真机实测就是这一条（登录成功、下一屏全 1516）。
        Prefs.setShandongSatoken(ctx, l.satoken)
        if (l.schoolCode.isNotBlank()) Prefs.setShandongSchoolCode(ctx, l.schoolCode)
        cap = null
        password = ""
        notice = "登录成功。" + if (l.userName.isNotBlank()) "当前账号是「" + l.userName + "」。" else ""
        if (l.satoken.isBlank()) {
            notice = notice + "（注意：这次回包没给 satoken，个别接口可能会说未登录）"
        }
    }

    /** 进页面先验一次 token：失效就清掉并回到登录门禁，别让人对着一排 1516 点。 */
    fun verifyToken() {
        if (token.isBlank() || checking) return
        checking = true
        scope.launch {
            val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = currentDevice())
            val r = withContext(Dispatchers.IO) { api.validateSession() }
            when (r) {
                is NetResult.NeedLogin -> {
                    token = ""
                    runCatching { Prefs.setShandongToken(ctx, "") }
                    runCatching { Prefs.setShandongSatoken(ctx, "") }
                    notice = "登录已失效：" + r.hint + "。请重新登录一次。"
                }
                is NetResult.Failed -> notice = "自检没连上：" + r.message + "（不影响下面操作，但可能也会失败）"
                else -> { /* 还有效，什么都不说 */ }
            }
            checking = false
        }
    }

    fun doLogin() {
        if (logging) return
        val m = mobile.trim()
        if (m.isBlank() || password.isBlank()) {
            notice = "手机号和密码都要填。"
            return
        }
        Prefs.setShandongMobile(ctx, m)
        logging = true
        notice = null
        scope.launch {
            val api = SdApi(token = "", deviceId = currentDevice())
            // ① 先**自动过滑块**：captcha/get → 本地 NCC 识别缺口 → captcha/check → loginPassword
            //    captchaPoint 必须是**这次 captcha/check 提交的 pointJson**（实测记录见 SdApi.captchaCheck），
            //    loginPassword 还必须带表单头 —— 两条都齐了服务端才回 code 0。
            notice = "正在解滑块…"
            val auto = withContext(Dispatchers.IO) {
                var result: NetResult<SdApi.Login> = NetResult.Rejected(1600, "自动过滑块失败")
                for (attempt in 1..2) {
                    val c = api.captchaGet()
                    val view = c.valueOrNull()
                    if (view == null) {
                        // 拉图失败：退回裸登录（服务端要滑块就回 1600，界面走老提示）
                        result = api.loginAuto(m, password)
                        break
                    }
                    val hit = if (view.bgUrl.isNotBlank())
                        SdSlider.solveUrls(view.bgUrl, view.pieceUrl)
                    else SdSlider.solveX(view.bgBase64, view.pieceBase64)
                    if (hit == null) {
                        // 认不出位置：把图交给用户，不瞎蒙
                        cap = view
                        notice = "滑块没认出来（相关度不够），把下面那块拼图拖到缺口上。"
                        result = NetResult.Rejected(1600, "需要人工拖滑块")
                        break
                    }
                    Thread.sleep(400)   // 别让服务端判「手速太快」
                    val chk = api.captchaCheck(view.token, hit.x.toDouble())
                    val point = chk.valueOrNull()
                    if (point != null) {
                        result = api.loginPassword(m, password, point)
                        break
                    }
                    // 位置没对上（result:false）：换一张再自动认一次，第二次还不行才交给用户拖
                    result = NetResult.Rejected(1600, chk.message("滑块位置对不上"))
                    if (attempt < 2) {
                        notice = "自动过滑块没成（" + chk.message("位置对不上") + "），换一张再认一次。"
                    } else {
                        cap = view
                        notice = "滑块校验没过：" + chk.message("未知原因") + "，手动拖一次。"
                    }
                }
                result
            }
            when {
                auto is NetResult.Ok -> {
                    cap = null
                    onLogged(auto.data)
                }
                // ② 自动没成（识别不确定 / 图没解开）→ **直接拉图让用户拖**。
                //    这里不再补一次裸 loginPassword：那会多消耗一次失败次数，
                //    而且刚提交过滑块，紧接着再登会被判「手速太快」（1006）。
                auto is NetResult.Rejected && auto.code == 1600 -> {
                    val c = withContext(Dispatchers.IO) { api.captchaGet() }
                    val view = c.valueOrNull()
                    if (view == null) {
                        notice = "要滑块验证，但拉图失败了：" + c.message("未知原因")
                    } else {
                        // 先自动解一次（2026-11-19 用户要求：默认自动，解失败才手动）
                        val (autoX, diag) = withContext(Dispatchers.IO) { autoNotchX(view) }
                        if (autoX != null) {
                            cap = view
                            notice = "自动认出缺口 " + Math.round(autoX) + "，正在提交…（" + diag + "）"
                            autoSolveX = autoX
                        } else {
                            cap = view
                            notice = "自动识别没成：" + diag + "　可以把拼图拖到缺口上，或去网页版登录后粘 token。"
                        }
                }
                }
                // ③ 手速太快：别连着点，等几秒
                auto is NetResult.Rejected && auto.code == 1006 -> {
                    notice = "刚才提交太快了（手速太快）。等 3 秒再点「登录」。"
                }
                auto is NetResult.Rejected -> notice = "登录没成功：" + auto.message + loginHint(auto.code)
                else -> notice = "登录没成功：" + auto.message("未知原因")
            }
            logging = false
        }
    }

    /** 用户拖完滑块并确认：先校验滑块，再用同一个 pointJson 去登录。 */
    fun onSliderSolved(rawX: Double) {
        val view = cap ?: return
        if (logging) return
        logging = true
        notice = null
        scope.launch {
            val api = SdApi(token = "", deviceId = currentDevice())
            // 手动拖也可能拖得飞快：同样等 1.2 秒，别让服务端判 1006
            val chk = withContext(Dispatchers.IO) {
                Thread.sleep(1200)
                api.captchaCheck(view.token, rawX)
            }
            val point = chk.valueOrNull()
            if (point == null) {
                notice = "滑块没过：" + chk.message("未知原因") + "　换一张再试。"
                val c2 = withContext(Dispatchers.IO) { api.captchaGet() }
                cap = c2.valueOrNull()
                logging = false
                return@launch
            }
            val r = withContext(Dispatchers.IO) {
                api.loginPassword(mobile.trim(), password, point)
            }
            when {
                r is NetResult.Ok -> onLogged(r.data)
                r is NetResult.Rejected && r.code == 1600 -> {
                    notice = "滑块过了，但服务器还要求再验一次。换一张重拖。"
                    val c3 = withContext(Dispatchers.IO) { api.captchaGet() }
                    cap = c3.valueOrNull()
                }
                else -> notice = "登录没成功：" + r.message("未知原因")
            }
            logging = false
        }
    }
    // 自动解滑块的触发器（2026-11-19）：登录被拦时算出的 x 存在 autoSolveX 里，
    // 这里把它交给 onSliderSolved（局部函数不能前向引用，所以靠状态中转）。
    androidx.compose.runtime.LaunchedEffect(autoSolveX) {
        val x = autoSolveX ?: return@LaunchedEffect
        autoSolveX = null
        kotlinx.coroutines.delay(150)   // 让上面那句 notice 先刷出来
        onSliderSolved(x)
    }



    /**
     * 解析「单值或区间」：`335` → (335,335)；`335-349` → (335,349)；空 → null。
     * 端点写反了自动交换，不报错。
     */
    fun parseRange(s: String): Pair<Double, Double>? {
        val t = s.trim().replace("～", "-").replace("—", "-").replace("~", "-")
        if (t.isEmpty()) return null
        val parts = t.split("-").map { it.trim() }.filter { it.isNotEmpty() }
        return when (parts.size) {
            1 -> parts[0].toDoubleOrNull()?.let { it to it }
            2 -> {
                val a = parts[0].toDoubleOrNull() ?: return null
                val b = parts[1].toDoubleOrNull() ?: return null
                if (a <= b) a to b else b to a
            }
            else -> null
        }
    }

    fun buildResult(): RunTrack.Result? {
        // 没有围栏就不生成：以前这里是异步触发 loadFence()，协程还没回、轨迹已按
        // 输入框中心算完，必然整条在界外 —— 「5 次生成只有 1 次正常」的根因。
        // 手绘模式例外（用户自己给点，不依赖围栏）。
        if (fence.size < 3 && shape != RunTrack.Shape.DRAW) {
            notice = "还没有围栏：先点「拉围栏」拿到学校边界，再生成（没有边界算出来的轨迹一定在界外）。"
            return null
        }
        // 距离支持区间（2005 或 2000-2100）：用户 2026-10-28 的要求。
        // 以前这里只 parseInt 一个数，更糟的是下面构造 Config 时**漏了 targetDistanceM** ——
        // 于是不管输入框填什么，跑出来的永远是默认的 2005 米（「修改跑步距离失效」就是这么来的）。
        val distParsed = RunDistance.parse(distText)
        val distRange = distParsed.range
        if (distRange == null) {
            notice = distParsed.note.orEmpty()
            return null
        }
        // 区间就按 seed 取一个具体目标；固定值就原样用
        val targetM = RunDistance.pick(distRange, System.currentTimeMillis() / 1000)
        val dist = targetM
        // **起跑中心优先用围栏**（2026-11-20）：
        //
        // 输入框里那三个数是给「没拉到围栏」时兜底用的。一旦拉到围栏，
        // 就必须用**围栏自己的顶点**当起点 —— 否则换到另一个校区时，
        // 围栏选对了、坐标还停在默认的莲花街，每个点又都落到围栏外几千米。
        val fenceFirst = fence.firstOrNull()
        val latIn = latText.trim().toDoubleOrNull()
        val lngIn = lngText.trim().toDoubleOrNull()
        val lat = fenceFirst?.lat ?: latIn
        val lng = fenceFirst?.lng ?: lngIn
        val radius = radiusText.trim().toDoubleOrNull()
        // 配速/步频/步幅现在是「区间」写法，不再在这里按整数解析
        if (lat == null || lng == null || radius == null) {
            notice = if (fenceFirst == null)
                "还没拉到围栏，也没填经纬度。先点「拉围栏」，或者手动填一组坐标。"
            else
                "半径要填数字（距离与配速/步频/步幅可以填区间）。"
            return null
        }
        // 三个参数都支持区间写法：`335` 或 `335-349`（配速：秒/公里；步频：步/分；步幅：米）
        val paceRange = parseRange(paceText.trim())
        val cadRange = parseRange(cadenceText.trim())
        val strideRange = parseRange(strideText.trim())
        if (paceRange == null) { notice = "配速填 `335` 或 `335-349`（秒/公里）。"; return null }
        if (cadRange == null) { notice = "步频填 `146` 或 `140-152`（步/分）。"; return null }
        val cfg = RunTrack.Config(
            // ★ 这一行以前是漏的：漏了它，界面上改距离就完全不生效
            targetDistanceM = dist,
            pauseAtM = pauseAtText.trim().toDoubleOrNull() ?: 0.0,
            cadenceJitter = cadenceJitter.toDouble(),
            kmPaceJitterSec = kmPaceJitter.toDouble(),
            strideJitterM = strideJitter.toDouble(),
            pauseSec = (pauseSecText.trim().toIntOrNull() ?: 0).coerceIn(0, RunTrack.MAX_PAUSE_SEC),
            paceMinSec = paceRange.first.toInt(),
            paceMaxSec = paceRange.second.toInt(),
            cadenceMin = cadRange.first.toInt(),
            cadenceMax = cadRange.second.toInt(),
            strideMinM = strideRange?.first ?: 0.0,
            strideMaxM = strideRange?.second ?: 0.0,
            // **分圈参数**（2026-11-20）：界面上给某几圈单独设了步频/步幅就转成 LapCfg。
            // 没设的圈不出现在表里（`simulate` 遇到空表就用整体参数，与以前一模一样）。
            lapCfgs = runCatching {
                lapPlan.mapIndexedNotNull { i, _ ->
                    val c = lapCfg[i] ?: return@mapIndexedNotNull null
                    val cad = c.first.toIntOrNull()
                    val st = c.second.toDoubleOrNull()
                    val kc = c.third.toIntOrNull()
                    if (cad == null && st == null && kc == null) return@mapIndexedNotNull null
                    val (from, to) = com.haut.assistant.run.RunLapPlan.rangeOf(lapPlan, i)
                    RunTrack.LapCfg(
                        fromM = from, toM = to,
                        cadence = cad?.takeIf { it in 60..260 },
                        strideM = st?.takeIf { it in 0.4..2.5 },
                        kcal = kc?.takeIf { it in 1..3000 }
                    )
                }
            }.getOrDefault(emptyList()),
            seed = System.currentTimeMillis() / 1000
        )
        // 自定义轨迹（画板 / 文字 / 黑白图）优先：有归一化点列就按它生成，
        val drawn: List<RunTrack.LatLng> = if (drawPts.size >= 2 && fence.size >= 3) {
            var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
            var minLng = Double.MAX_VALUE; var maxLng = -Double.MAX_VALUE
            for (p in fence) {
                if (p.lat < minLat) minLat = p.lat
                if (p.lat > maxLat) maxLat = p.lat
                if (p.lng < minLng) minLng = p.lng
                if (p.lng > maxLng) maxLng = p.lng
            }
            normalizedToLatLng(drawPts, minLat, maxLat, minLng, maxLng)
        } else if (shape == RunTrack.Shape.DRAW) parseDraw(drawText) else emptyList()
        // ── 有真实围栏时以围栏为准 ──
        // 以前一直用输入框中心（默认 34.8060/113.5640），而嵩山田径场在 34.7403/113.6248，
        // 差 8 公里 → 自检必然「337/337 个采样点在围栏外」。
        val fenceRing: List<RunTrack.LatLng>
        if (fence.size >= 3 && shape != RunTrack.Shape.DRAW) {
            // ① 先在围栏里摆一条跑道形（两直道 + 两半圆，像真操场）
            // ② 摆不下（围栏太窄/形状怪）再退回沿围栏内缩
            val stadium = RunTrack.stadiumInFence(fence, insetM = 8.0)
            fenceRing = if (stadium.size >= 3) stadium
                         else RunFence.shrinkTowardCentroid(fence, RunTrack.Config().wanderAmpM + 6.0).let { if (it.size >= 3) it else fence }
        } else {
            val c = if (fence.size >= 3) RunFence.centroid(fence) else null
            fenceRing = RunTrack.buildShape(shape, RunTrack.LatLng(c?.lat ?: lat, c?.lng ?: lng), radius, drawn)
        }
        // 有打卡点时把跑道环线「拉」过每个点（20 米内即判通过），轨迹仍像操场
        val ringFit = if (checkpoints.isNotEmpty())
            RunTrack.pullRingToPoints(fenceRing, checkpoints)
        else fenceRing
        val path = RunTrack.buildPath(ringFit, cfg)
        return RunTrack.simulate(path, cfg, startMs = System.currentTimeMillis(), fence = fence)
    }

    /** 拉一次真实围栏。失败就如实说，不拿假数据顶。 */
    fun loadFence() {
        if (fenceBusy) return
        fenceBusy = true
        fenceNote = null
        scope.launch {
            val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = currentDevice())
            // 围栏接口必须带 schoolCode（空体一律回 1516「请登录后操作」）。
            // 老版本登录没存过 schoolCode，这里先从账号信息补一次再拉。
            var sc = Prefs.shandongSchoolCode(ctx)
            if (sc.isBlank()) {
                val info = withContext(Dispatchers.IO) { api.userInfo() }
                if (info is NetResult.Ok) {
                    val d0 = info.data.optJSONObject("data") ?: info.data
                    sc = d0.optString("schoolCode")
                    if (sc.isNotBlank()) Prefs.setShandongSchoolCode(ctx, sc)
                }
            }
            if (sc.isBlank()) {
                fenceBusy = false
                fenceNote = "还没有 schoolCode（重新登录一次就有了，登录回包里带）"
                return@launch
            }
            val r = withContext(Dispatchers.IO) { api.schoolFences(sc) }
            fenceBusy = false
            when (r) {
                is NetResult.Ok -> {
                    val arr = r.data
                    if (arr.length() == 0) {
                        fence = emptyList()
                        fenceNote = "服务端没给围栏（data 是空数组）。换一个场地或稍后再拉。"
                        return@launch
                    }
                    // **按用户位置挑最近的场地**（2026-11-20 修）：
                    //
                    // 旧代码是 `arr.optJSONObject(0)`，注释写「一个学校通常只有一个围栏」。
                    // 河南工大有两个校区、服务端一次回**三个**：
                    //   嵩山校区田径场 / 莲花街校区田径场1 / 莲花街校区田径场2
                    // 数组第一个是**嵩山校区**，而页面默认起跑坐标是莲花街校区，
                    // 两者差 12 公里 ⇒ 每个点的 offFenceDisM 都是几千米 ⇒ 1112。
                    //
                    // 现在按围栏中心到用户的球面距离排序，取最近的；都不近也取最近的
                    // （服务端只认这几个，不能假装「没有可用场地」）。
                    val cands = com.haut.assistant.run.RunFencePick.candidates(arr)
                    if (cands.isEmpty()) {
                        fence = emptyList()
                        fenceNote = "围栏回来了 " + arr.length() +
                            " 个，但没有一个能解析出顶点（字段名可能变了，看网络日志里的 fenceList）。"
                        return@launch
                    }
                    val hereLat = latText.trim().toDoubleOrNull() ?: 0.0
                    val hereLng = lngText.trim().toDoubleOrNull() ?: 0.0
                    val ranked = com.haut.assistant.run.RunFencePick.nearest(cands, hereLat, hereLng)
                    val best = ranked.first()
                    val pts = best.points
                    fence = pts
                    fenceName = best.fenceName
                    fenceCode = best.fenceCode
                    fencePickList = ranked
                    fenceNote = if (ranked.size == 1) {
                        "已拉到围栏" + (if (best.fenceName.isNotBlank()) "「${best.fenceName}」" else "") +
                            "：" + pts.size + " 个顶点，周长 " +
                            "%.0f".format(RunFence.perimeter(pts)) + " 米。"
                    } else {
                        "这台手机附近有 " + ranked.size + " 个场地，已选最近的「" +
                            best.display() + "」。其它：" +
                            ranked.drop(1).joinToString("，") { it.display() } +
                            "。如果选错了，去别的校区再点一次「拉围栏」。"
                    }
                }
                is NetResult.Rejected -> {
                    fence = emptyList()
                    fenceNote = "拉围栏被拒：" + r.message
                }
                is NetResult.NeedLogin -> {
                    fence = emptyList()
                    fenceNote = "登录态失效了，重新登录一次再拉。"
                }
                is NetResult.Failed -> {
                    fence = emptyList()
                    fenceNote = "拉围栏失败：" + r.message
                }
            }
        }
    }

    /**
     * 选中一个场地：**同时**换围栏、围栏码、中心坐标。
     *
     * 以前「场地」那排 chips 只往输入框里填经纬度，`fenceCode` / `fence` 还是「拉围栏」时取的第一个
     * （本校第一个是嵩山路）—— 于是选莲花街、选田径场2 全都不生效，提交永远落在嵩山路。
     * 用户 2026-10-27 报的「选择跑步校区失效，全部在嵩山路」就是这个。
     */
    fun chooseFence(o: org.json.JSONObject?) {
        if (o == null) return
        val pts = RunFence.fencePointsOf(o)
        val code = o.optString("fenceCode")
        val name = o.optString("fenceName")
        val sub = o.optString("subSchoolName")
        if (code.isBlank() || pts.size < 3) {
            notice = "这个场地选不了：" + (name.ifBlank { code.ifBlank { "未知场地" } }) +
                " 没有可用的围栏（顶点 " + pts.size + " 个、围栏码" +
                (if (code.isBlank()) "缺" else "有") + "）"
            return
        }
        fence = pts
        fenceCode = code
        fenceName = name
        // 服务端下发了围栏中心就用它；没有就用形心
        val lat = o.optDouble("lat", Double.NaN)
        val lng = o.optDouble("lng", Double.NaN)
        val center = if (lat.isFinite() && lng.isFinite()) RunTrack.LatLng(lat, lng)
        else RunFence.centroid(pts)
        if (center != null) {
            latText = "%.6f".format(center.lat)
            lngText = "%.6f".format(center.lng)
        }
        radiusText = "60"
        // 生成过的轨迹是按旧场地算的，换场地必须重生成
        result = null
        audit = emptyList()
        notice = "已选场地「" + name.ifBlank { code } +
            (if (sub.isNotBlank()) "（" + sub + "）" else "") +
            "」，围栏 " + pts.size + " 个顶点；提交会带围栏码 " + code + "，要重新生成轨迹。"
    }

    // 进来且已登录时自动拉一次
    LaunchedEffect(token) {
        if (token.isNotBlank() && fence.isEmpty()) loadFence()
    }

    /**
     * 步数分布选的是哪种（界面上那对开关）。
     *
     * 默认 **HUMAN**：与官方 App 真实记录一致（起步爬升 → 中段起伏 → 收尾掉速，
     * 2026-10-29 从三条真实记录的详情页读出来的形态，见 `RunHumanize`）。
     * 想最保守可以切 EVEN（均匀摊，Node 跑通过的那套）。
     */
    fun stepsMode(): RunSteps.Mode =
        if (stepsJitter) RunSteps.Mode.HUMAN else RunSteps.Mode.EVEN

    fun doGenerate() {
        done = null
        val r = buildResult() ?: return
        result = r

        // 交之前如果还没有真实围栏，先拉一次：出围栏是机审判「不在有效区域」的硬伤，
        // 拿不到围栏也照交，但 audit 里会写清楚「没检查」的原因。
        if (fence.size < 3) {
            loadFence()
        }
        // audit 是委托属性，不能直接当可变列表用 —— 先攒到局部变量再赋值
        val issues = RunTrack.audit(r).toMutableList()

        // **出围栏检查** —— 这是机审真正会判的那一条：
        // 轨迹有一截跑到围栏外，上传上去就是「不在有效跑步区域内」。
        // 用带 2 米容差的判定，因为顶点可能正好压边界上。
        if (fence.size >= 3) {
            var outside = 0
            for (s in r.samples) {
                if (!RunFence.pointInPolygonTol(s.lat, s.lng, fence, tolM = 2.0)) outside++
            }
            if (outside > 0) {
                issues.add(
                    "有 " + outside + "/" + r.samples.size +
                        " 个采样点在围栏外 —— 交上去会被判「不在有效跑步区域内」。"
                )
            }
        }
        audit = issues

        // 打卡点：沿着轨迹的外轮廓等距取几个点，再往里收 15 米。
        // 内缩是因为真实围栏边界就是栏杆，贴边站会被判出界。
        // 轨迹点太少（<3）时算不出轮廓，就不画 —— 不硬造。
        // 打卡点：**优先按真实围栏算**，没有再退回轨迹轮廓。
        // 围栏是服务端下发的判分边界，按它算出来的点才和机审一致。
        checkpoints = if (fence.size >= 3) {
            RunFence.makeCheckpoints(fence, count = 4, insetM = 12.0)
        } else {
            val outline = r.samples.map { RunTrack.LatLng(it.lat, it.lng) }
            if (outline.size >= 3) {
                val closed = RunFence.closePolygon(outline, closeM = 50.0)
                RunFence.makeCheckpoints(closed, count = 4, insetM = 15.0)
            } else {
                emptyList()
            }
        }
        // 说清这一次到底按多少米生成：距离可以填区间，不报出来用户没法判断「改了有没有生效」
        val distLine = "本次生成 " + Math.round(r.distanceM) + " 米、" +
            (r.durationS / 60) + " 分 " + (r.durationS % 60) + " 秒、" + r.stepCount + " 步"
        notice = if (audit.isEmpty()) {
            distLine + "。自检全过，没问题就可以提交。"
        } else {
            distLine + "。但自检有 " + audit.size + " 项越界，先看一眼再决定。"
        }
    }

    fun doSubmit() {
        if (busy) return
        val r = result
        if (r == null) {
            notice = "先生成一次轨迹。"
            return
        }
        if (audit.isNotEmpty()) {
            notice = "自检没过就先别提交（" + audit.first() + "）。"
            return
        }
        val lat = latText.trim().toDoubleOrNull() ?: 0.0
        val lng = lngText.trim().toDoubleOrNull() ?: 0.0



        // ── 闪动：原有那条路 ──
        val id = DeviceId.current(ctx)
        if (!DeviceId.isValid(id)) {
            notice = "deviceId 还没就绪：这台机器读不到 android_id，请在下面手填一串 32 位十六进制。"
            return
        }
        if (token.isBlank()) {
            notice = "先登录一次（或填 token）。"
            return
        }
        Prefs.setShandongToken(ctx, token.trim())
        busy = true
        notice = null
        scope.launch {
            val api = SdApi(token = token.trim(), satoken = Prefs.shandongSatoken(ctx), deviceId = id)
            // 打卡点一起交：服务端记录详情里 targetPoints 是有的，提交时也该带
            // 打卡点用服务端固定点位：自己造的点位 passStatus 会是 false
            val basePts: List<Triple<Double, Double, Int>> = if (serverCps.isNotEmpty())
                serverCps
            else checkpoints.map { Triple(it.lat, it.lng, 1) }
            val tp = basePts.map {
                linkedMapOf<String, Any?>(
                    "lat" to String.format(java.util.Locale.ROOT, "%.6f", it.first),
                    "lng" to String.format(java.util.Locale.ROOT, "%.6f", it.second),
                    "type" to it.third,
                    "passStatus" to true,
                    "nfcEnable" to false,
                    "nfcClock" to false
                )
            }
            // 提交前先问「今天是不是已经跑过」：服务端在已有有效记录时会回 2030 / 1006，
            // 不先查的话用户只会看到「手速太快」，以为是自己点快了。
            // 先看有没有「未完成的跑步」：有的话服务端会拦住新开跑（1006 手速太快 / 2070）。
            // 这是 2026-10-26 实测出来的真因，必须先结束它。
            stageText = "正在检查未完成的跑步…"
            // ⑥ 时间窗：服务端规则里的 timeFragment（如 06:00-22:30）。在窗外提交会被判
            //    「不在有效时段」并白耗一次额度，所以先自己拦一句。解析不出来就放行。
            stageText = "正在检查跑步时段…"
            val ruleRes = withContext(Dispatchers.IO) { api.sunRunRule() }
            val ruleJson = ((ruleRes as? NetResult.Ok)?.data)?.optJSONObject("data")
            val rules = com.haut.assistant.run.RunRules.parse(ruleJson)
            val timeFragment = rules.timeFragment
            if (timeFragment.isNotBlank()) {
                val cal0 = java.util.Calendar.getInstance()
                val minuteOfDay = cal0.get(java.util.Calendar.HOUR_OF_DAY) * 60 +
                    cal0.get(java.util.Calendar.MINUTE)
                if (!com.haut.assistant.run.RunWindow.canRunNow(timeFragment, minuteOfDay)) {
                    notice = "现在不在学校允许的跑步时段（" + timeFragment + "），先别提交。"
                    busy = false
                    stageText = ""
                    return@launch
                }
            }
            val unfinished = withContext(Dispatchers.IO) { api.unfinishedRun() }
            val unfinishedPair = (unfinished as? NetResult.Ok)?.data
            val unfinishedCode = unfinishedPair?.first.orEmpty()
            // 用户 2026-10-27 的要求：**自动取消旧任务、同时再跑一轮**。
            // 以前这里「能续跑就续跑并 return」—— 用户点提交却只得到「已续跑上次记录」，
            // 本次生成的轨迹直接白扔。现在一律先作废那条未完成的，再接着提交本次这条。
            if (unfinishedCode.isNotBlank()) {
                stageText = "正在自动结束上一次没跑完的记录 " + unfinishedCode + "…"
                val ab = withContext(Dispatchers.IO) { api.abortUnfinishedAndVerify(unfinishedCode) }
                if (ab !is NetResult.Ok) {
                    notice = ab.message("上次那条没跑完的记录（" + unfinishedCode + "）没能自动结束，稍等一下再点提交。")
                    busy = false
                    stageText = ""
                    return@launch
                }
                notice = "已自动作废上一次未完成的记录（" + unfinishedCode + "），继续提交这一次。"
            }
            stageText = "正在检查今天是否已跑…"
            val todayChk = withContext(Dispatchers.IO) { api.todayDone() }
            val doneObj = (todayChk as? NetResult.Ok)?.data
            if (doneObj != null && doneObj.first) {
                notice = "今天已经有一条计入成绩的记录了（" + doneObj.second +
                    "），服务端会拦住新的开跑（2030 / 1006）。明天再跑。"
                busy = false
                stageText = ""
                return@launch
            }

            // **先取一次风控盐**（2026-11-20 修，这是一直 1112 的根因）：
            //
            // `ext`（8.8.1 起的风控摘要）= md5(token + salt + action + ts)，而 `salt` 只在
            // `queryCommonUserInfo` 的回包 `data.ext` 里。以前这个接口只在 `loadFence()` 里调，
            // 且**仅当 schoolCode 为空时**才调 —— 老账号早就有 schoolCode，于是它从不执行，
            // riskSalt 一直是空串，`ext` 被「按官方做法省略」，完赛就回 1112「网络可能异常」。
            stageText = "正在取风控材料…"
            runCatching { withContext(Dispatchers.IO) { api.userInfo() } }
            // 计划号：startSunRun_v2 少了它就是 2100「学校没有围栏点位信息」
            val plans = withContext(Dispatchers.IO) { api.runPlans() }
            val planCode = ((plans as? NetResult.Ok)?.data)
                ?.optJSONObject("data")?.optJSONArray("list")?.optJSONObject(0)?.optString("runPlanCode")
                ?: ((plans as? NetResult.Ok)?.data)?.optJSONArray("list")?.optJSONObject(0)?.optString("runPlanCode")
                ?: ""
            if (planCode.isBlank()) {
                notice = "拉不到跑步计划（run/plan/selectList），先重新登录一次"
                busy = false
                return@launch
            }
            if (fenceCode.isBlank()) {
                notice = "还没有围栏码：先点「拉围栏」，否则服务端回 2100"
                busy = false
                return@launch
            }
            // 起点必须在**选中的那块围栏**里：手改过经纬度、或换了场地却没重新点选时，
            // 这里会当场拦住 —— 否则提交上去的起点落在别的校区，服务端只会回一句看不懂的 2100/1002。
            if (fence.size >= 3 && !RunFence.pointInPolygon(lat, lng, fence)) {
                val c = RunFence.centroid(fence)
                notice = "起点 (" + "%.6f".format(lat) + ", " + "%.6f".format(lng) + ") 不在当前场地" +
                    (if (fenceName.isNotBlank()) "「" + fenceName + "」" else "") + "的围栏里。" +
                    (if (c != null) "这个场地的中心是 " + "%.6f".format(c.lat) + ", " + "%.6f".format(c.lng) + "。" else "") +
                    "点上面那排「场地」重新选一个，或把起点改回围栏内。"
                busy = false
                return@launch
            }
            // 提交快照：把每步真实发出的 body 攒起来，失败时落盘（用户 2026-10-28 要求「用日志的请求模拟」）
            val snap = com.haut.assistant.run.SubmitSnapshot()
            // 正在跑：通知栏常驻（2026-11-08）——起跑前清零，结束/失败时收掉
            var runDoneM = 0.0
            val runStartedAt = System.currentTimeMillis()
            // 这次已经把哪条记录存进本地任务本了（避免 onStage 每秒重复写盘）
            var taskSavedFor = ""
            // 新一轮提交从头画：不清的话上一轮的轨迹会留在图上
            livePoints = emptyList()
            submitStartedAt = System.currentTimeMillis()
            submitTotalSec = r.durationS
            runCatching { RunProgressService.start(ctx, r.distanceM) }
            val r2 = if (runMode == "free") withContext(Dispatchers.IO) {
                api.pushFreeRun(r, lat, lng, stepsMode = stepsMode(), onStage = { s -> stageText = s })
            } else withContext(Dispatchers.IO) {
                api.pushRun(
                    r, lat, lng,
                    runPlanCode = planCode, fenceCode = fenceCode, targetPoints = tp,
                    stepsMode = stepsMode(),
                    onSnapshot = { name, body ->
                        snap.add(name, body)
                        // **每批轨迹点到位就往实时图上追加**（2026-11-20）：
                        // body 就是这一步真的发出去的那一包，里面 pois 是这一批的点。
                        // 只追加、不回填 —— 图上的线永远等于「已经交给服务端的东西」。
                        if (name == "pois") {
                            runCatching {
                                val arr0 = org.json.JSONObject(body).optJSONArray("pois")
                                if (arr0 != null && arr0.length() > 0) {
                                    val add = ArrayList<RunLiveMapMath.LatLng>(arr0.length())
                                    for (i0 in 0 until arr0.length()) {
                                        val o0 = arr0.optJSONObject(i0) ?: continue
                                        add.add(
                                            RunLiveMapMath.LatLng(
                                                o0.optDouble("lat"), o0.optDouble("lng")
                                            )
                                        )
                                    }
                                    // 必须换一个新 list，不然 Compose 认为没变化、不重画
                                    livePoints = livePoints + add
                                }
                            }
                        }
                        // 已跑距离与通知栏刷新都在 onStage 那一支里做（2026-11-20）：
                        // 这里只负责攒快照，不要再算距离 —— 以前两处都算，且这里的
                        // 批内累加会把 onStage 算好的值**覆盖**回去（每批 prev 重置）。
                    },
                    schoolCode = Prefs.shandongSchoolCode(ctx),
                    // 活动跑：选了活动就把活动码带过去；没选是空串（行为与以前一模一样）
                    activityCode = actCode,
                    // ① 人脸校验：null = 这次不做（faceCheckRecordList 发空表，与 4.44.0 一致）；
                    // 非空 = 按预检的次数逐次上传+比对，结果写进 finish 的 faceCheckRecordList。
                    face = facePlan,
                    fast = fastSubmit,
                    // 「让工大 AI 帮忙润色数据」的总开关（2026-12-08）：只影响本地轨迹平滑
                    polish = Prefs.aiAssist(ctx),
                    onStage = { s ->
                        stageText = s
                        // **已跑距离改从进度文字里算**（2026-11-20 修）：
                        //
                        // 以前是 onSnapshot 里累加「本批相邻点距离」，但每批的 `prev` 都重置，
                        // 批与批之间的那段永远加不上 —— 而且一旦某一批只有 1 个点就整个跳过。
                        // 用户截图里「0.00 / 2.01 公里、已跑 5 分 11 秒」就是这么来的。
                        //
                        // 现在直接读「正在上传轨迹点 120/336」里的比例，乘目标距离 ——
                        // 与页面进度条**同一个数**，不会出现「文字说到一半、通知栏还在 0」。
                        runCatching {
                            val f = com.haut.assistant.run.RunStageProgress.fractionOf(s)
                            if (f != null && f > 0f) runDoneM = r.distanceM * f
                            // **起跑一成功就把这条记录存进本地任务本**（2026-11-20）：
                            // 那一刻服务端已经有这条未完成记录了。用户切走、锁屏、被杀，
                            // 回到这一页时顶部会显示「有一条 N 分钟前起跑的任务」，
                            // 而不是一片空白、不知道自己白等了多久。
                            val liveCode = api.lastRunCode
                            if (liveCode.isNotBlank() && liveCode != taskSavedFor) {
                                taskSavedFor = liveCode
                                com.haut.assistant.run.RunTaskStore.save(
                                    ctx,
                                    com.haut.assistant.run.RunTaskStore.Task(
                                        runRecordCode = liveCode,
                                        startedAtMs = runStartedAt,
                                        targetM = r.distanceM,
                                        note = if (runMode == "free") "自由跑" else "阳光跑"
                                    )
                                )
                            }
                            RunProgressService.update(
                                ctx, runDoneM, r.distanceM,
                                ((System.currentTimeMillis() - runStartedAt) / 1000L).toInt()
                            )
                        }
                    },
                )
            }
            // 跑完了（不管成败）：通知栏那条收掉，避免「跑完还挂着正在跑」
            runCatching { RunProgressService.stop(ctx) }

            // 写一条跑步日志（2026-11-19）：成败都记 —— 只记成功的话，
            // 用户看到「3 条」却不知道第四条为什么没进去
            runCatching {
                // **提交成功了就把本地那条任务清掉**（2026-11-20）：
                // 不清的话，用户下次进来还会看到「有一条未完成的任务」，
                // 点「继续」反而会去续一条其实已经结算完的记录。
                if (r2 is NetResult.Ok) com.haut.assistant.run.RunTaskStore.clear(ctx)
                val ok2 = r2 is NetResult.Ok
                com.haut.assistant.run.RunLogStore.append(
                    ctx,
                    com.haut.assistant.run.RunLog.Entry(
                        kind = when (runMode) {
                            "free" -> com.haut.assistant.run.RunLog.KIND_FREE
                            "activity" -> com.haut.assistant.run.RunLog.KIND_ACTIVITY
                            else -> com.haut.assistant.run.RunLog.KIND_SUN
                        },
                        atMs = System.currentTimeMillis(),
                        distM = Math.round(r.distanceM).toInt(),
                        durationS = r.durationS,
                        steps = r.stepCount,
                        ok = ok2,
                        note = if (ok2) "" else r2.message("未知原因").take(120)
                    )
                )
            }
            // 消息中心（2026-12-08）：跑完/失败都记一条，成功率与失败原因如实写
            runCatching {
                val ok3 = r2 is NetResult.Ok
                val brief = com.haut.assistant.run.RunPolish.brief(
                    distanceM = r.distanceM,
                    seconds = r.durationS,
                    steps = r.stepCount,
                    hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                )
                com.haut.assistant.notify.MessageStore.post(
                    ctx,
                    com.haut.assistant.notify.MessageFeed.Kind.RUN,
                    if (ok3) "校园跑完成：" + String.format(java.util.Locale.ROOT, "%.2f", r.distanceM / 1000.0) + " 公里"
                    else "校园跑提交失败",
                    if (ok3) brief else r2.message("未知原因").take(120),
                    target = com.haut.assistant.OpenRoute.RUNDATA
                )
                // AI 润色（2026-12-08）：开关开着才做，且只润「说明」这一句。
                // 用**工大自己的 AI**（要教务账号登录的那个），票不在就如实记一条原因 ——
                // 绝不拿本地模板冒充 AI 的结果。
                if (ok3 && com.haut.assistant.data.prefs.Prefs.aiAssist(ctx)) {
                    val out = runCatching {
                        withContext(Dispatchers.IO) {
                            com.haut.assistant.run.RunAiPolish.polish(ctx, brief)
                        }
                    }.getOrNull()
                    com.haut.assistant.notify.MessageStore.post(
                        ctx,
                        com.haut.assistant.notify.MessageFeed.Kind.RUN,
                        if (out?.ok == true) "AI 润色后的说明" else "AI 润色没成功",
                        out?.let { if (it.ok) it.text else it.why }
                            ?: "调用出错（没有返回值）",
                        target = com.haut.assistant.OpenRoute.RUNDATA
                    )
                }
            }
            // 落到用户能直接翻到的位置（/sdcard/haut_assistant/，见 PublicLog）；失败才退回私有目录
            val snapPath = try {
                com.haut.assistant.util.PublicLog.save(
                    ctx,
                    com.haut.assistant.run.SubmitSnapshot.FILE_NAME,
                    snap.render(if (r2 is NetResult.Ok) r2.data else "", r2.message(""))
                )
            } catch (e: Exception) {
                ""
            }
            when (r2) {
                is NetResult.Ok -> {
                    done = r2.data
                    notice = "提交成功了。" +
                        (if (snapPath.isNotBlank()) "（请求快照已存到 " + snapPath + "）" else "")
                }
                else -> {
                    var msg = "提交失败：" + r2.message("未知原因")
                    // 1006 / 2030 多半是「今天已经跑过」—— 再查一次记录，把结论说清楚
                    if (r2 is NetResult.Rejected && (r2.code == 1006 || r2.code == 2030)) {
                        val chk = withContext(Dispatchers.IO) { api.todayDone() }
                        val obj = (chk as? NetResult.Ok)?.data
                        if (obj != null && obj.first) {
                            msg = "今天已经有一条计入成绩的记录了（" + obj.second +
                                "），服务端一天只收一次，明天再跑。"
                        }
                    }
                    // **自动打排查包**（2026-11-20）：失败时把网络日志、跑步日志、
                    // 学习通日志、提交快照、设备信息打成一个 zip 放进 Download，
                    // 用户只要把那个文件发过来就够排查，不用一条条截图。
                    val bundle = runCatching {
                        withContext(Dispatchers.IO) {
                            com.haut.assistant.ui.common.ErrorBundle.create(ctx, "run-submit")
                        }
                    }.getOrNull()
                    notice = msg +
                        (if (snapPath.isNotBlank()) "（本次请求快照已存到 " + snapPath + "）" else "") +
                        (if (bundle != null) "\n已自动打包排查材料：" + bundle + "（发这个文件就行）" else "")
                }
            }
            busy = false
        }
    }

    // 分页注入到标题栏下面（2026-12-01 用户要求：顶部、居中、单独一行）
    androidx.compose.runtime.CompositionLocalProvider(
        com.haut.assistant.ui.common.LocalSubBar provides {
            RunTabBar(selected = tab, onSelect = { tab = it }, centeredRow = true)
        }
    ) {
    GdPage(title = "自动校园跑", onBack = onBack) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {

            // 分页栏只留底部那一条（与图书馆一致）。这里以前还摆着一条 TabRow，
            // 它跟着内容一起滚走，界面上等于两条分页栏 —— 已删。

            // ── 未完成的任务（2026-11-20）──
            //
            // 刷跑要按真实节奏等十来分钟，这期间切走、锁屏、被系统回收都可能发生。
            // 以前回来是一片空白，用户既不知道自己白等了多久，也不知道服务端那边
            // 还挂着一条未完成的记录。现在顶部固定摆一张卡。
            pendingTask?.let { t ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("有一条没跑完的任务", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            t.note.ifBlank { "跑步" } + " · " + RunTaskStore.ageText(t) +
                                " · " + String.format(Locale.ROOT, "%.2f", t.targetM / 1000.0) + " 公里",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "记录编号 " + t.runRecordCode + "（还挂在服务端）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    // 直接再点一次「提交」会走「自动作废上一次未完成」那条路，
                                    // 所以这里只负责把它从本地抹掉
                                    RunTaskStore.clear(ctx)
                                    pendingTask = null
                                    notice = "已把本地那条任务标记为放弃。服务端那条会在下次提交时自动作废。"
                                }
                            ) { Text("我不跑了") }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // ── 登录门禁 ──
            //
            // 没登录闪动就什么都不显示 —— 跑参数、摇杆、画板全藏着。
            // 理由：这些参数是给「已经登录的人」准备提交用的，
            // 没登录时摆出来只会让人以为点了就能跑。
            if (tab == RunTab.ACCOUNT && token.isBlank()) {
                GdSection("先登录闪动校园")
                Text(
                    text = "自动校园跑要用你闪动账号的登录态才能提交。" +
                        "没登录时这一页只显示登录入口，避免误以为能直接跑。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = mobile,
                    onValueChange = { mobile = it.filter { c -> c.isDigit() } },
                    label = { Text("手机号") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) "隐藏" else "显示")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                // 自定义设备 id（用户 2026-10-28 要求）：留空 = 用本机默认。
                // 闪动按「账号 + 设备」记账，想复现某台手机的样子就在这里填它的 id。
                OutlinedTextField(
                    value = devText,
                    onValueChange = {
                        // 写进「账号 → 设备」账本：**每个账号一台**（留空 = 让它按账号自己算一个固定的）
                        devText = it.trim()
                        Prefs.setShandongDeviceBook(
                            ctx,
                            com.haut.assistant.run.DeviceBook.put(
                                Prefs.shandongDeviceBook(ctx), currentAccount(), devText
                            )
                        )
                    },
                    label = { Text("这个账号的设备 id（留空 = 按账号自动生成一台）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "这台账号当前用：" + currentDevice() +
                        (if (com.haut.assistant.run.DeviceBook.isCustom(Prefs.shandongDeviceBook(ctx), currentAccount()))
                            "（手填）" else "（按账号自动生成）"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { doLogin() }, enabled = !logging) {
                        Text(if (logging) "正在登录…" else "登录")
                    }
                    if (logging) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(18.dp).padding(top = 1.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }

                // 服务器要滑块时，提示去网页版登录后复制 token
                // （App 里做滑块要 OpenCV 比对，成本远大于收益）
                if (cap != null) {
                    Spacer(Modifier.height(12.dp))
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                text = "服务器要滑块人机验证。",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "先点「登录」试一次自动识别（多数情况能过）；\n" +
                                    "还不行就在下面把拼图拖到缺口上，或去网页版登录后把 token 粘进来。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                            Spacer(Modifier.height(8.dp))
                            // 真图 + 可拖动拼图：自动识别没成时，这里能手动拖过去
                            SliderCaptchaView(
                                bgUrl = cap?.bgUrl.orEmpty(),
                                pieceUrl = cap?.pieceUrl.orEmpty(),
                                bgBase64 = cap?.bgBase64.orEmpty(),
                                pieceBase64 = cap?.pieceBase64.orEmpty(),
                                enabled = !logging,
                                onSolved = { x -> onSliderSolved(x) }
                            )
                }

                // ── 短信验证码登录（EasyRun 的 account/getAuthCode + account/login_v3）──
                //
                // 账密登录在本机偶尔会被判「要短信验证」（回 10101）：
                // 这时不用换一堆参数瞎试 —— 直接走这条官方链路，两步：
                //   sendSmsCode：loginCheck 拿 terminalType → 解滑块 → getAuthCode（回 ticket）
                //   loginWithCode：loginCheck → login_v3（terminalType + authCode + ticket）
                Spacer(Modifier.height(14.dp))
                GdSection("或者用短信验证码登录")
                var smsTicket by remember { mutableStateOf("") }
                var smsCode by remember { mutableStateOf("") }
                var smsBusy by remember { mutableStateOf(false) }
                OutlinedButton(
                    enabled = !smsBusy,
                    onClick = {
                        val m = mobile.trim()
                        if (m.length < 11) { notice = "先填完整的手机号。" }
                        else scope.launch {
                            smsBusy = true
                            notice = "正在拿验证码（要先解一张滑块）…"
                            val r = withContext(Dispatchers.IO) {
                                SdApi(token = "", deviceId = currentDevice()).sendSmsCode(m)
                            }
                            when (r) {
                                is NetResult.Ok -> { smsTicket = r.data; notice = "验证码已发出，填进下面的框。" }
                                is NetResult.Rejected -> notice = "发码失败：" + r.message
                                is NetResult.NeedLogin -> notice = "发码失败：登录态问题"
                                is NetResult.Failed -> notice = "发码失败：" + r.message
                            }
                            smsBusy = false
                        }
                    }
                ) { Text(if (smsBusy) "处理中…" else "发送验证码") }

                if (smsTicket.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = smsCode,
                        onValueChange = { smsCode = it.filter { c -> c.isDigit() }.take(8) },
                        label = { Text("短信验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        enabled = smsCode.length >= 4,
                        onClick = {
                            scope.launch {
                                smsBusy = true
                                val r = withContext(Dispatchers.IO) {
                                    SdApi(token = "", deviceId = currentDevice())
                                        .loginWithCode(mobile.trim(), smsCode, smsTicket)
                                }
                                when (r) {
                                    is NetResult.Ok -> onLogged(r.data)
                                    is NetResult.Rejected -> notice = "验证码登录失败：" + r.message
                                    is NetResult.NeedLogin -> notice = "验证码登录失败：登录态问题"
                                    is NetResult.Failed -> notice = "验证码登录失败：" + r.message
                                }
                                smsBusy = false
                            }
                        }
                    ) { Text("验证码登录") }
                }
                // 手动填 token —— 网页版登录后复制过来
                Spacer(Modifier.height(10.dp))
                // ── JSON 登录：token / satoken / userId / schoolCode 四个字段一次填全 ──
                // 为什么要 JSON：手填 token 没有 satoken，服务端一律回 1516「请登录后操作」。
                // 这四个值都能在网页版登录后从 LocalStorage / 抓包里抄到，粘一次就够。
                Spacer(Modifier.height(10.dp))
                var jsonInput by remember { mutableStateOf("") }
                OutlinedTextField(
                    value = jsonInput,
                    onValueChange = { jsonInput = it },
                    label = { Text("JSON 登录（token / satoken / userId / schoolCode）") },
                    placeholder = {
                        Text("{\n  \"token\": \"eyJ…\",\n  \"satoken\": \"xxxxxxxx-…\",\n  \"userId\": \"2610…\",\n  \"schoolCode\": \"22022511142988867\"\n}")
                    },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val raw = jsonInput.trim()
                        if (raw.isBlank()) { notice = "先把 JSON 粘进来。"; return@Button }
                        val parsed = runCatching { org.json.JSONObject(raw) }.getOrNull()
                        if (parsed == null) {
                            // 兼容：只粘了一串 token 也认
                            if (raw.startsWith("eyJ") && !raw.contains("{")) {
                                onLogged(SdApi.Login(token = raw, satoken = "", userName = "", userId = ""))
                                notice = "只识别到 token（没有 satoken）——个别接口可能回 1516。"
                            } else {
                                notice = "不是合法 JSON：需要 token / satoken / userId / schoolCode 四个字段。"
                            }
                            return@Button
                        }
                        val tk = parsed.optString("token")
                        if (tk.isBlank()) { notice = "JSON 里缺 token。"; return@Button }
                        val sk = parsed.optString("satoken")
                        val uid = parsed.optString("userId")
                        val school = parsed.optString("schoolCode")
                        onLogged(
                            SdApi.Login(
                                token = tk, satoken = sk, userName = "",
                                userId = uid, schoolCode = school
                            )
                        )
                        notice = "JSON 登录已保存。" +
                            (if (sk.isBlank()) "注意缺 satoken，可能回 1516。" else "satoken 已带上。" ) +
                            (if (school.isBlank()) "缺 schoolCode 的话拉围栏会失败。" else "")
                    }) { Text("用这份 JSON 登录") }
                    OutlinedButton(onClick = {
                        jsonInput = buildString {
                            append("{\n  \"token\": \"").append(token).append("\",\n")
                            append("  \"satoken\": \"").append(Prefs.shandongSatoken(ctx)).append("\",\n")
                            append("  \"schoolCode\": \"").append(Prefs.shandongSchoolCode(ctx)).append("\"\n}")
                        }
                        }) { Text("填入当前的") }
                }
                notice?.let { n ->
                    Spacer(Modifier.height(10.dp))
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(n, modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "登录过之后 token 会存在本机，下次进这一页就直接是跑配置了。" +
                        "想换账号：设置 → 数据 → 清掉闪动的登录态。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(24.dp))

                // 后面的跑配置一个都不渲染
                return@Column
            }




            // ── 登录态：当前账号 + 退出登录 ──
            //
            // 退出登录只清「闪动的 token 与 satoken」：
            //   - 设备指纹（shandong_device_id）**留着** —— 闪动按「账号+设备」记账，
            //     换回来时不该变成一台新设备；
            //   - 手机号留着，下次登录少打一遍。
            if (tab == RunTab.ACCOUNT) run {

            // 伪造页：只在「账号」页里给一个入口（底部导航不变，先把功能放出来）
            if (tab == RunTab.ACCOUNT) {
                var spoofOpen by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { spoofOpen = !spoofOpen }) {
                    Text(if (spoofOpen) "收起伪造设置" else "伪造 App 身份（型号/版本/渠道…）")
                }
                if (spoofOpen) {
                    Spacer(Modifier.height(8.dp))
                    RunSpoofPage(onNotice = { notice = it })
                }
                Spacer(Modifier.height(12.dp))
            }
                val sdMobile = remember { Prefs.shandongMobile(ctx) }
                Spacer(Modifier.height(6.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (sdMobile.isNotBlank()) "已登录闪动：" + sdMobile else "已登录闪动（token 方式）",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            runCatching { Prefs.setShandongToken(ctx, "") }
                            runCatching {
                                ctx.getSharedPreferences("gongda_prefs", 0).edit()
                                    .remove("shandong_satoken").apply()
                            }
                            token = ""
                            result = null
                            audit = emptyList()
                            done = null
                            notice = "已退出登录：闪动 token 与 satoken 都清掉了。设备指纹和手机号留着。"
                        }) { Text("退出登录") }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            // ── 协议诊断（L4 规则 / L5 人脸）──
            // 只读：只查「有没有底图」「本学期规则是什么」，不会改账号上的任何东西。
            // 它属于「账号」这一页 —— 以前摆在分页判断外面，四个分页顶上都会顶着这块。
            if (tab == RunTab.ACCOUNT) {
                ProtocolDiagCard(token = token, deviceId = currentDevice(), onNotice = { notice = it })
                Spacer(Modifier.height(12.dp))
            }

            if (tab == RunTab.ACCOUNT) {
            // ── 本机设备身份（决定"算不算新设备"）──
            //
            // 闪动按「账号 + deviceId」记账。这一串一旦定下来就必须**永远不变**：
            // 变了就是一台新手机，立刻吃掉当日/本学期的设备名额。
            // 现在第一次算出来就落盘（见 DeviceId.resolve），这里把「是哪来的」摊开给人看。
            run {
                val info = remember { DeviceId.resolve(ctx) }
                var importText by remember(info.id) { mutableStateOf(info.id) }
                val clip = LocalClipboardManager.current
                Spacer(Modifier.height(4.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("本机设备身份（自动读取，已固定）", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (info.id.isBlank()) "还没算出来" else info.id,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "来源：" + info.source + "（同一台手机永远同一串）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                if (info.id.isNotBlank()) {
                                    clip.setText(AnnotatedString(info.id))
                                    notice = "deviceId 已复制"
                                }
                            }) { Text("复制") }
                            TextButton(onClick = {
                                DeviceId.set(ctx, "")
                                runCatching { DeviceId.ensure(ctx) }
                                device = DeviceId.current(ctx)
                                importText = device
                                notice = "已恢复本机 id：" + device
                            }) { Text("恢复本机 id") }
                        }
                        // ── 读闪动自己的 deviceId（要 root）/ 手动导入 ──
                        //
                        // ANDROID_ID 是"按应用签名"派生的，我们算不出闪动那一串；
                        // 想真正"同一台机器"，只能从它自己那儿取，或者抓包贴进来。
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                val (id, why) = OfficialDevice.read()
                                if (id.isBlank()) {
                                    notice = "没读到：" + why
                                } else {
                                    DeviceId.set(ctx, id)
                                    notice = "已导入闪动的 deviceId（" + why + "），从下一轮登录起就是本机那一台了"
                                }
                            }) { Text("从闪动 App 读取（需 root，可选）") }
                        }
                        // 候选算法：闪动自己那串拿不到源码，只能拿真机原值来对；
                        // 对不上就来这里逐个试，哪一串不再触发 1532/1537 就是它。
                        val aidRaw = runCatching {
                            android.provider.Settings.Secure.getString(
                                ctx.contentResolver, android.provider.Settings.Secure.ANDROID_ID
                            )
                        }.getOrNull().orEmpty()
                        if (aidRaw.isNotBlank()) {
                            Text(
                                "android_id = " + aidRaw,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                "候选算法（点一下填入下面输入框，再点「应用这个 id」）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            DeviceId.candidates(aidRaw, android.os.Build.MODEL).forEach { (name, value) ->
                                TextButton(onClick = { importText = value; notice = "已填入：" + name }) {
                                    Text(name + "：" + value.take(10) + "…")
                                }
                            }
                        }
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it.trim() },
                            label = { Text("设备 id（默认是本机这一串，可改几位伪造）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                val v = importText.trim().lowercase()
                                if (!DeviceId.isValid(v)) {
                                    notice = "格式不对：要 8~32 位十六进制"
                                } else {
                                    DeviceId.set(ctx, v)
                                    device = v
                                    notice = "已改用 " + v + "（伪造生效，下次登录/提交都用它）"
                                }
                            }) { Text("应用这个 id") }
                        }
                }
                Spacer(Modifier.height(8.dp))
            }
            }
            }
            // ── 我的跑步记录（真实数据，可点开详情）──
            //
            // 已搬到 ui/RunRecordPage.kt（`docs/run-screen-split-plan.md` 第 1 步）：
            // 这一行是唯一入口，原段落一字未改地搬过去了（只把 token / deviceId 改成参数）。
            if (tab == RunTab.RECORD && token.isNotBlank()) RunRecordPage(token = token, deviceId = currentDevice())
            if (tab == RunTab.FREE && token.isNotBlank()) RunFreePage(api = com.haut.assistant.run.SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = currentDevice()), onNotice = { notice = it })
            // 日志页（2026-11-19）：从全局导航挪进校园跑自己的底部栏
            if (tab == RunTab.LOG) {
                com.haut.assistant.ui.runninglog.RunningLogPane()
            }

            // 没登录时这三页（跑步 / 记录 / 自由跑）本该什么都干不了，可它们以前照样整页摊开：
            // 默认分页就是「跑步」，于是一进来就看到全套参数与提交按钮，点了才吃 1516。
            // 现在按 token 判：没登录就只说一句话，把人送回「账号」页。
            if (token.isBlank() &&
                (tab == RunTab.RUN || tab == RunTab.RECORD || tab == RunTab.FREE)
            ) {
                Spacer(Modifier.height(12.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("这一页要先登录闪动校园", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "没登录时提交一定失败（服务端会回「请登录后操作」），所以这里先不摆参数。" +
                                "点下面这颗按钮去「账号」页登录。",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { tab = RunTab.ACCOUNT }) { Text("去登录") }
                    }
                }
            }

            if (tab == RunTab.RUN && token.isNotBlank()) {
            // ── 今日场地（围栏列表 + 推荐）──
            run {
                Spacer(Modifier.height(6.dp))
                GdSection("今日可跑场地")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(enabled = !fenceBusy, onClick = {
                        fenceBusy = true; fenceMsg = "正在取…"
                        scope.launch {
                            val sc = Prefs.shandongSchoolCode(ctx)
                            if (sc.isBlank()) { fenceMsg = "还没登录过（缺 schoolCode），先登录"; fenceBusy = false; return@launch }
                            val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = currentDevice())
                            val r = withContext(Dispatchers.IO) { api.schoolFences(sc) }
                            when (r) {
                                is NetResult.Ok -> {
                                    val rows = ArrayList<org.json.JSONObject>()
                                    for (i in 0 until r.data.length()) r.data.optJSONObject(i)?.let { rows.add(it) }
                                    fences = rows
                                    fenceMsg = if (rows.isEmpty()) "服务端没给围栏" else "共 " + rows.size + " 个"
                                }
                                is NetResult.Rejected -> fenceMsg = "拉围栏失败：" + r.message
                                is NetResult.NeedLogin -> fenceMsg = "登录已失效：" + r.hint
                                is NetResult.Failed -> fenceMsg = "拉围栏失败：" + r.message
                            }
                            fenceBusy = false
                        }
                    }) { Text(if (fenceBusy) "取围栏…" else "拉取场地列表") }
                    // 「结束上次未完成跑步」= 清僵尸记录：
                    // 循环查未完成列表、清一条再查一条，最多 5 轮；遇到「还能恢复（resume=true）」
                    // 的记录会先停下来问，再点一次才强制清 —— 免得把真还能续上的跑步当僵尸删了。
                    OutlinedButton(enabled = !fenceBusy, onClick = {
                        fenceBusy = true
                        fenceMsg = "正在查未完成的跑步记录…"
                        scope.launch {
                            val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = currentDevice())
                            // 第二次点同一颗按钮时强制清（第一次只清僵尸、遇到可恢复的先问）
                            val force = fenceMsg.contains("还能恢复")
                            val r = withContext(Dispatchers.IO) { api.clearAllUnfinished(force = force) }
                            fenceMsg = when {
                                r is NetResult.Ok && r.data == 0 -> "没有未完成的跑步，可以直接开跑"
                                r is NetResult.Ok -> "已清掉 " + r.data + " 条未完成记录，复查已清空，可以开跑了"
                                else -> r.message("清僵尸记录失败")
                            }
                            fenceBusy = false
                        }
                    }) { Text(if (fenceBusy) "清理中…" else "结束上次未完成跑步") }
                    if (fenceMsg.isNotBlank()) Text(fenceMsg, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // 今日推荐：服务端没有"今天只能用哪个"的字段，只有 openStatus/openTimes/clockMode。
                // 推荐：先看「最近一条记录的起点落在哪个围栏里」（真实数据），没有才按日期轮换
                var lastStart by remember { mutableStateOf<RunTrack.LatLng?>(null) }
                LaunchedEffect(fences.size, token) {
                    if (fences.isEmpty() || token.isBlank()) return@LaunchedEffect
                    val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = currentDevice())
                    val listR = withContext(Dispatchers.IO) { api.sunRecords(1, 5) }
                    val j0 = (listR as? NetResult.Ok)?.data ?: return@LaunchedEffect
                    val body = j0.optJSONObject("data") ?: j0
                    val firstCode = body.optJSONArray("list")?.optJSONObject(0)?.optString("runRecordCode").orEmpty()
                    if (firstCode.isBlank()) return@LaunchedEffect
                    val d = withContext(Dispatchers.IO) { api.recordDetail(firstCode) }
                    val pois = ((d as? NetResult.Ok)?.data)?.optJSONArray("pois") ?: return@LaunchedEffect
                    val p0 = pois.optJSONObject(0) ?: return@LaunchedEffect
                    lastStart = RunTrack.LatLng(p0.optDouble("lat"), p0.optDouble("lng"))
                    val tps = ((d as? NetResult.Ok)?.data)?.optJSONArray("targetPoints")
                    if (tps != null && tps.length() > 0) {
                        val list = ArrayList<Triple<Double, Double, Int>>()
                        for (i in 0 until tps.length()) {
                            val o = tps.optJSONObject(i) ?: continue
                            list.add(Triple(o.optDouble("lat"), o.optDouble("lng"), o.optInt("type", 1)))
                        }
                        serverCps = list
                    }
                }
                fun fenceIndexOf(target: RunTrack.LatLng?): Int {
                    if (target == null) return -1
                    fences.forEachIndexed { i, fo ->
                        val poly = ArrayList<RunTrack.LatLng>()
                        val arr = fo.optJSONArray("fenceList")
                        if (arr != null) for (k in 0 until arr.length()) {
                            val p = arr.optJSONObject(k) ?: continue
                            poly.add(RunTrack.LatLng(p.optDouble("lat"), p.optDouble("lng")))
                        }
                        if (poly.size >= 3 && RunFence.pointInPolygon(target.lat, target.lng, poly)) return i
                    }
                    return -1
                }
                val byRecord = fenceIndexOf(lastStart)
                // 这里按日期轮换给出**推荐**，并明确说明这是推荐而不是服务端强制。
                val todayIdx = runCatching {
                    (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)) % 2
                }.getOrDefault(0)
                fences.forEachIndexed { idx, o ->
                    val pts = o.optJSONArray("fenceList")?.length() ?: 0
                    val name = o.optString("fenceName")
                    val sub = o.optString("subSchoolName")
                    val open = o.optBoolean("openStatus", false)
                    val clockMode = o.optInt("clockMode", 0)
                    val req = o.optInt("requiredPointCounts", 0)
                    val opt = o.optInt("optionalPointCounts", 0)
                    val recommend = if (byRecord >= 0) idx == byRecord else (fences.size > 1 && idx == todayIdx)
                    val reason = if (byRecord >= 0) "上次就在这跑（按最近记录起点判定）" else "按日期轮换的推测"
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (o.optString("fenceCode") == fenceCode)
                                MaterialTheme.colorScheme.secondaryContainer
                            else if (recommend) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text((if (recommend) "推荐 · " else "") + name + "（" + sub + "）",
                                style = MaterialTheme.typography.bodyMedium)
                            if (recommend) Text(reason, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("顶点 " + pts + " · " + (if (open) "开放中" else "未开放") +
                                " · 打卡模式 " + clockMode + " · 必打 " + req + " / 可选 " + opt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (o.optString("fenceCode") == fenceCode) {
                                    Text("当前提交用的就是这块场地",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary)
                                } else {
                                    OutlinedButton(onClick = { chooseFence(o) }) {
                                        Text("选这个场地")
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (fences.isNotEmpty()) {
                    Text("「推荐」是按日期在场地间轮换的猜测 —— 服务端没有下发「今天只能用哪个」的字段，" +
                        "只有开放状态与打卡模式。真跑之前以闪动 App 里的场地为准。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // ── 活动跑 ──
            // 2026-10-27 探到接口：POST /run-front/activity/activityList → data.activityList。
            // 本校当天是空表，所以「拉不到活动」要如实说，不能编一个活动出来。
            run {
                Spacer(Modifier.height(6.dp))
                GdSection("活动跑")
                Text(
                    text = "学校搞活动时开跑要带那个活动的活动码。点「拉取活动」看看现在有没有；" +
                        "列表是空的就照常跑普通阳光跑（活动码留空）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(enabled = !actBusy, onClick = {
                        if (token.isBlank()) {
                            actMsg = "先登录闪动校园"
                        } else {
                            actBusy = true
                            actMsg = "正在取…"
                            scope.launch {
                                val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = currentDevice())
                                val r = withContext(Dispatchers.IO) {
                                    api.activityList(Prefs.shandongSchoolCode(ctx))
                                }
                                when (r) {
                                    is NetResult.Ok -> {
                                        actList = parseActivities(r.data)
                                        actMsg = if (actList.isEmpty())
                                            "服务端回的活动列表是空的：今天没有活动跑。"
                                        else "共 " + actList.size + " 个活动"
                                    }
                                    is NetResult.NeedLogin -> actMsg = "登录已失效：" + r.hint
                                    else -> actMsg = "拉活动失败：" + r.message("未知原因")
                                }
                                actBusy = false
                            }
                        }
                    }) { Text(if (actBusy) "取活动…" else "拉取活动") }
                    if (actCode.isNotBlank()) {
                        Text("这次带活动码 " + actCode, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (actMsg.isNotBlank()) {
                    Text(actMsg, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (actList.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = actCode.isBlank(),
                            onClick = { actCode = "" },
                            label = { Text("不参加") }
                        )
                        for (a in actList) {
                            FilterChip(
                                selected = actCode == a.code,
                                onClick = { actCode = a.code },
                                label = { Text(a.name) }
                            )
                        }
                    }
                    for (a in actList) {
                        Text(
                            activityLine(a),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 每天自动跑设置（2026-11-08）：开关、时刻、抖动；其余参数沿用本页
            AutoRunCard(androidx.compose.ui.platform.LocalContext.current)
            Spacer(Modifier.height(4.dp))
            GdSection("跑步参数")

            // ── 场地选择 ──
            //
            // **按服务端围栏列表选**：点哪块场地，围栏 / 围栏码 / 中心坐标一起换。
            // 以前这里是三个硬编码场地，只往输入框填经纬度，`fenceCode` 仍是「拉围栏」时取的第一个
            // （嵩山路）—— 于是「选择跑步校区」根本不生效（用户 2026-10-27 报的问题）。
            // 围栏还没拉到时退回硬编码场地，只填坐标并明说「这还没换围栏」。
            run {
                Spacer(Modifier.height(2.dp))
                if (fences.isNotEmpty()) {
                    Text(
                        "场地（点一下换围栏与中心坐标；当前：" +
                            (fenceName.ifBlank { if (fenceCode.isBlank()) "未选" else fenceCode }) + "）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fences.forEach { o ->
                            val code = o.optString("fenceCode")
                            val name = o.optString("fenceName").ifBlank { code.takeLast(6) }
                            val sub = o.optString("subSchoolName")
                            FilterChip(
                                selected = code == fenceCode,
                                onClick = { chooseFence(o) },
                                label = {
                                    Text(if (sub.isNotBlank()) name + "·" + sub else name)
                                }
                            )
                        }
                    }
                } else {
                    var picked by remember { mutableStateOf(-1) }
                    Text(
                        "场地（还没拉到围栏：这里只填中心坐标，围栏与围栏码仍要按「拉取场地列表」）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RunTrack.CAMPUS_COURTS.forEachIndexed { i, c ->
                            FilterChip(
                                selected = picked == i,
                                onClick = {
                                    picked = i
                                    latText = "%.6f".format(c.lat)
                                    lngText = "%.6f".format(c.lng)
                                    radiusText = "60"
                                    notice = "已把中心改成「" + c.name + "」，但围栏还没换 —— " +
                                        "先点「拉取场地列表」，再在这排里选场地。"
                                },
                                label = { Text(c.name) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = shape.hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = distText, onValueChange = { distText = it.trim() },
                    label = { Text("距离（米）：2005 或区间 2000-2100") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = paceText, onValueChange = { paceText = it.trim() },
                    label = { Text("配速区间（秒/公里，如 335-349）") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cadenceText, onValueChange = { cadenceText = it.trim() },
                    label = { Text("步频区间（步/分，如 140-152）") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = strideText, onValueChange = { strideText = it.trim() },
                    label = { Text("步幅区间（米，如 1.18-1.28；空=自动）") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                }
            RunPauseFields(
                pauseAt = pauseAtText,
                onPauseAtChange = { pauseAtText = it.trim() },
                pauseSec = pauseSecText,
                onPauseSecChange = { pauseSecText = it.trim() }
            )
            // ── 步数分布：均匀 / 跟随步频抖动（用户 2026-10-28 要的可配置项）──
            Spacer(Modifier.height(8.dp))
            Text(
                "步数分布（决定记录详情里那条「步/分钟」曲线）",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !stepsJitter,
                    onClick = { stepsJitter = false },
                    label = { Text("均匀（最保守）") }
                )
                FilterChip(
                    selected = stepsJitter,
                    onClick = { stepsJitter = true },
                    label = { Text("真实形态（与官方记录一致）") }
                )
            }
            if (stepsJitter) {
                Text(
                    "抖动幅度：±" + String.format("%.1f", cadenceJitter) + " 步/分（0 = 不抖）",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = cadenceJitter,
                    onValueChange = { v -> cadenceJitter = (Math.round(v * 10f) / 10f).coerceIn(0f, 6f) },
                    valueRange = 0f..6f,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                // ── 每公里配速抖动（官方记录里每公里配速都不一样）──
                Text(
                    "每公里配速抖动：±" + Math.round(kmPaceJitter) + " 秒（0 = 每公里一样）",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = kmPaceJitter,
                    onValueChange = { v -> kmPaceJitter = Math.round(v).toFloat().coerceIn(0f, 30f) },
                    valueRange = 0f..30f,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                // ── 步幅抖动 ──
                Text(
                    "步幅抖动：±" + Math.round(strideJitter * 100) + "%（0 = 每段一样）",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = strideJitter,
                    onValueChange = { v -> strideJitter = (Math.round(v * 100f) / 100f).coerceIn(0f, 0.15f) },
                    valueRange = 0f..0.15f,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "曲线会起伏、看着更真；但这条形态没在服务端验过，被拒就切回「均匀」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    "均匀是把总步数按时间摊平 —— 这是我端到端跑通、计入成绩时用的形态。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "步频与步幅一起决定报上去的步数（步数 ≈ 距离 ÷ 步幅）。留空就按步频推算；" +
                    "两个都填时以你填的为准。闪动要报 stride 那一段，不只是步频。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = radiusText, onValueChange = { radiusText = it.trim() },
                    label = { Text("绕圈半径（米）") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = latText, onValueChange = { latText = it.trim() },
                    label = { Text("中心纬度") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = lngText, onValueChange = { lngText = it.trim() },
                    label = { Text("中心经度") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            // ① 人脸校验（L5）：底图 → 起跑预检 → 备照片 → 试校验。
            // 放这里是因为它决定「提交要不要带 faceCheckRecordList」，与提交按钮挨着最不容易漏。
            RunFaceCard(
                token = token,
                deviceId = currentDevice(),
                schoolCode = Prefs.shandongSchoolCode(ctx),
                // 距离可能填成区间（2000-2100）：人脸校验要的次数按「区间下限」算更保守，
                // 直接 toDoubleOrNull 会得到 null 然后悄悄退回 2005
                targetDistanceM = RunDistance.parse(distText).range?.let { it.lo } ?: 2005.0,
                fenceCode = fenceCode,
                plan = facePlan,
                onPlan = { facePlan = it },
                onNotice = { notice = it }
            )

            Spacer(Modifier.height(10.dp))
            // ── 分圈设置（2026-11-20）──
            //
            // 用户要求：填好距离与操场长度后自动算圈数，每圈能单独设步频/步幅/热量。
            // 内置在距离那一块下方、提交按钮上方，不做成单独模块。
            if (lapPlan.isNotEmpty()) {
                GdSection("分圈设置")
                Text(
                    com.haut.assistant.run.RunLapPlan.summary(
                        lapPlan,
                        laneText.trim().toDoubleOrNull() ?: 400.0
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    lapPlan.forEachIndexed { i, lap ->
                        FilterChip(
                            selected = lapPick == i,
                            onClick = { lapPick = i },
                            label = {
                                Text(
                                    lap.label + if (lapCfg.containsKey(i)) " ●" else "",
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }
                // 选中那一圈的三项（留空 = 自动）
                val cur = lapCfg[lapPick] ?: Triple("", "", "")
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = cur.first,
                        onValueChange = { v ->
                            lapCfg = lapCfg + (lapPick to Triple(v.filter { it.isDigit() }, cur.second, cur.third))
                        },
                        label = { Text("步频") },
                        suffix = { Text("步/分") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cur.second,
                        onValueChange = { v ->
                            lapCfg = lapCfg + (lapPick to Triple(cur.first, v.filter { it.isDigit() || it == '.' }.take(4), cur.third))
                        },
                        label = { Text("步幅") },
                        suffix = { Text("米") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cur.third,
                        onValueChange = { v ->
                            lapCfg = lapCfg + (lapPick to Triple(cur.first, cur.second, v.filter { it.isDigit() }))
                        },
                        label = { Text("热量") },
                        suffix = { Text("千卡") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "留空 = 按整体参数自动加抖动。带 ● 的圈是单独设过的。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (lapCfg.isNotEmpty()) {
                        TextButton(onClick = { lapCfg = emptyMap() }) { Text("全部清空") }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { doGenerate() }, enabled = !busy) { Text("生成轨迹") }
                Button(onClick = { doSubmit() }, enabled = !busy) {
                    Text(if (busy) "正在提交…" else "提交")
                }
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(20.dp).padding(top = 2.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
            // **真实模拟 / 快速提交**（2026-11-20 用户要求）。
            //
            // 真实模拟（默认）：按真实节奏一批一批等，整条提交真的耗时与声明时长一致。
            // 快速提交：不等，半分钟左右发完。
            //
            // 2026-11-20 17:00 用真实账号验证过：快速那条路服务端也回 code 0、
            // 距离与次数都算 —— 所以它是能用的，不是猜的。代价写在下面那行字里。
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Checkbox(
                    checked = fastSubmit,
                    onCheckedChange = { fastSubmit = it },
                    enabled = !busy
                )
                Column(Modifier.weight(1f)) {
                    Text("快速提交（不等那十几分钟）", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (fastSubmit)
                            "会跳过真实节奏：几十秒发完。代价是服务端看到的开跑与结束只差几秒，" +
                                "学校事后抽查运动时段时这种记录经不起看。"
                        else
                            "现在是真实模拟：每批轨迹点都等到它该出现的那一秒，整条提交与跑步时长一致。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            // 单次刷取进度（2026-11-19）：文字 + 进度条。
            // 比例从 stageText 里的「120/338」解析；没有数字的阶段不画条（不拿 0% 假装）。
            if (busy && stageText.isNotBlank()) {
                val frac = com.haut.assistant.run.RunStageProgress.fractionOf(stageText)
                Spacer(Modifier.height(10.dp))
                Text(
                    com.haut.assistant.run.RunStageProgress.describe(stageText),
                    style = MaterialTheme.typography.bodySmall
                )
                if (frac != null) {
                    Spacer(Modifier.height(4.dp))
                    // 换成不带 lambda 的写法（2026-11-19）：progress = { … } 是新版 Material3 的签名，
                    // 编译能过、旧运行时抛 NoSuchMethodError —— 日志页闪退就是这一类。
                    LinearProgressIndicator(
                        progress = frac,
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                }
                // 「已用 3:20 / 共 11:20」（2026-11-20）：光有百分比看不出还剩多久，
                // 而这一版提交真的要等十来分钟 —— 这行字是用户唯一能判断「还要多久」的东西。
                if (submitStartedAt > 0L && submitTotalSec > 0) {
                    Spacer(Modifier.height(4.dp))
                    val usedSec = ((clockTick.coerceAtLeast(submitStartedAt) - submitStartedAt) / 1000L)
                        .toInt().coerceAtLeast(0)
                    Text(
                        "已用 " + mmss(usedSec) + " / 共 " + mmss(submitTotalSec) +
                            "（还要 " + mmss((submitTotalSec - usedSec).coerceAtLeast(0)) + "）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // **实时轨迹图**（2026-11-20 用户要求）：提交过程中把已经传给服务端的点画出来。
            // 只在「传过点」或「正在提交」时出现 —— 没跑的时候不占地方。
            if (livePoints.isNotEmpty() || busy) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "已交给服务端的轨迹（" + livePoints.size + " 个点，实时）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                RunLiveMap(
                    points = livePoints,
                    finished = !busy && livePoints.size >= 2,
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                )
            }

            notice?.let { line ->
                Spacer(Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                }
            }

            result?.let { r ->
                GdSection("这次的数据")
                KeyRow("距离", String.format(Locale.ROOT, "%.0f 米", r.distanceM))
                KeyRow("时长", durationText(r.durationS))
                KeyRow("平均配速", paceText(r.avgPaceSecPerKm))
                KeyRow("步数", r.stepCount.toString() + " 步")
                KeyRow("步幅", String.format(Locale.ROOT, "%.2f 米", r.strideM))
                KeyRow("采样点", r.samples.size.toString() + " 个（每 2 秒一个）")
                KeyRow("分段", r.paceSegments.size.toString() + " 段（每 200 米）")
                KeyRow("千卡", r.kcal.toString() + " 千卡（本地估算，67.3 千卡/公里）")

                if (audit.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("自检没过的项", style = MaterialTheme.typography.titleSmall)
                            for (line in audit) {
                                Text("· " + line, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            done?.let { line ->
                Spacer(Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                }
            }

            // ── 轨迹预览 ──
            // 放在「说明」之前、「这次的数据」之后：先看数据，再看形状，最后看注意事项
            result?.let { r ->
                GdSection("真实围栏")
                // 围栏是闪动服务端下发的判分边界。
                // **拉不到就明说，不画假围栏** —— 画一个看起来像的东西更危险。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            fenceBusy -> "正在拉围栏…"
                            fence.size >= 3 -> "围栏：" + fence.size + " 个顶点" +
                                (if (fenceName.isNotBlank()) "（" + fenceName + "）" else "")
                            else -> "还没拉到围栏"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { loadFence() },
                        enabled = !fenceBusy && token.isNotBlank()
                    ) { Text(if (fence.size >= 3) "重新拉" else "拉围栏") }
                }
                if (fence.size >= 3) {
                    Text(
                        text = "周长 " + "%.0f".format(RunFence.perimeter(fence)) + " 米 · " +
                            "面积 " + "%.0f".format(RunFence.area(fence)) + " 平方米",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                fenceNote?.let { n ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        n,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(8.dp))
                GdSection("轨迹形状")

                // 校园图开关。关掉退回经纬网格 —— 有人嫌路网挡着看轨迹。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "真实底图（OSM）",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    GdSwitch(checked = showCampusMap, onCheckedChange = { showCampusMap = it })
                }
                // 生成后的预览也用真实底图（OSM），围栏/轨迹/打卡点按经纬度落位。
                // 底图拉不到时仍画轨迹与围栏 —— 不因为没网就让人看不到形状。
                // 生成后的预览也用真实底图；**带动态回放**：
                // 点「回放」按采样顺序一段段画出来（就是官方那个播放按钮的效果）。
                var playIdx by remember(r.samples.size) { mutableStateOf(r.samples.size) }
                var playing by remember(r.samples.size) { mutableStateOf(false) }
                LaunchedEffect(playing) {
                    if (!playing) return@LaunchedEffect
                    playIdx = 0
                    while (playing && playIdx < r.samples.size) {
                        kotlinx.coroutines.delay(40L)
                        playIdx += (r.samples.size / 90).coerceAtLeast(1)
                        if (playIdx >= r.samples.size) { playIdx = r.samples.size; playing = false }
                    }
                }
                OsmMapView(
                    centerLat = r.samples.firstOrNull()?.lat ?: (latText.toDoubleOrNull() ?: 34.8337),
                    centerLng = r.samples.firstOrNull()?.lng ?: (lngText.toDoubleOrNull() ?: 113.5468),
                    zoom = 17,
                    fence = fence.map { it.lat to it.lng },
                    track = r.samples.take(playIdx).map { it.lat to it.lng },
                    marks = checkpoints.map { it.lat to it.lng },
                    modifier = Modifier.fillMaxWidth(),
                    heightDp = 300
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        if (playIdx >= r.samples.size) playIdx = 0
                        playing = !playing
                    }) { Text(if (playing) "暂停回放" else "动态回放") }
                    Text(
                        (if (playIdx >= r.samples.size) r.samples.size else playIdx).toString() +
                            "/" + r.samples.size + " 点",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "闪动的 runImgRecord 不是图，是一个 md5 校验串（runRecordCode + 版本 + 时间戳 算出来的）。" +
                        "所以这里画形状是为了给你自己看，提交时并不上传这张图。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            GdSection("说明")
            Text(
                text = "轨迹在围栏里摆成跑道形（两直道 + 两半圆），多圈互相错开 0.6–1.8 米，" +
                    "边缘是连续的 GPS 抖动（σ 1.6 米，偶发 6–28 秒弱信号段），不是描多边形。" +
                    "配速、步频、步幅都夹在你给的区间里，距离/时长/步数/步幅由同一条恒等式推出来。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "提交链路已在真账号上跑通（2026-10-26，莲花街东操场，2049 米、配速 347、计入成绩）。" +
                    "开跑要带 runPlanCode + fenceCode，少了会回「学校没有围栏点位信息」；" +
                    "步数按每 60 秒一个整数、配速按每公里一个整数上报；打卡点用服务端固定点位。" +
                    "失败时上面照抄服务端原话，并指出是第几步。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            }
        }
        }
    }
    }
}

/**
 * 协议诊断：L5 人脸底图 + L4 本学期规则。**只读**，不碰账号。
 *
 * 为什么这两条值得单独放一块：它们决定「跑得成不成」——
 *  · 没有底图 ⇒ 人脸校验必失败（invalidType 70），且不会自愈，每天都白跑；
 *  · 规则决定里程/配速/时段，越界的那条记录会被判作废（不是被封）。
 */
/**
 * 登录失败码的处置建议（原话照抄，后面补一句该怎么办）。
 *
 * 这几个码今天在真机上全见过：1006 手速太快、1600 未执行人机校验、1604 密码不正确。
 * 服务端把「设备数超限 / 短时间内失败太多次」也包装成 1604，所以不能一律说成密码错。
 */
private fun loginHint(code: Int): String = when (code) {
    1006 -> "（提交太快，等 3 秒再点）"
    1600 -> "（没做人机校验，稍等一下再登）"
    1601 -> "（滑块校验没过，重拉一张再拖一次）"
    1603 -> "（短时间内失败太多次，等 10 分钟再试）"
    1604 -> "（密码不对；也可能是今天登录设备过多，明天再试）"
    1510 -> "（设备验签没过，换台设备或明天再试）"
    // 2026-10-29 实测：1532 是**账号**维度的（「您的账号今天登录过的手机设备过多」），
    // 1537 才是**设备**维度的（这台手机本学期被限制）。以前两句合成一句，把维度说反了。
    1532 -> "（这个账号今天登录过的手机太多了：闪动一天只允许有限台，明天再换新设备）"
    1537 -> "（这台手机本学期被限制登录了：换一台设备，或等新学期）"
    else -> ""
}

@Composable
private fun ProtocolDiagCard(token: String, deviceId: String, onNotice: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    /** 登录页自定义设备 id（空 = 用本机默认）；改了立刻存，登录/提交都会带上。 */
    var stageText by remember { mutableStateOf("") }
    // 三个分页里当前选中的
    var tab by remember { mutableStateOf(RunTab.RUN) }
    // 中途暂停：多少米处停、停几秒（服务端 paceAbnormalTime=120s，超过会被判异常）
    var pauseAtText by remember { mutableStateOf("") }
    // 自定义轨迹的归一化点列（画板 / 文字 / 黑白图统一出口）
    var drawPts by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var pauseSecText by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("协议诊断（8.7.9）", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "查账号的人脸底图与开关，以及本学期规则；只读，不会改任何东西。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        text = "查人脸底图…"
                        scope.launch {
                            val api = SdApi(token = token, deviceId = deviceId)
                            val r = withContext(Dispatchers.IO) { api.faceBase() }
                            busy = false
                            text = when (r) {
                                is NetResult.Ok -> {
                                    val d = r.data.optJSONObject("data") ?: r.data
                                    val face = d.optString("faceImg")
                                    if (face.isBlank()) {
                                        "账号里还没有人脸底图（faceImg 为空）——开跑前要先在闪动 App 里录一次，否则人脸校验必失败。"
                                    } else {
                                        "底图：" + (if (face.length > 48) face.take(48) + "…" else face) +
                                            "\n阈值 " + d.optInt("similarityValue", 0) +
                                            " · faceAuth=" + d.optBoolean("faceAuth") +
                                            " · faceEnabled=" + d.optInt("faceEnabled", -1) +
                                            " · faceModelType=" + d.optInt("faceModelType", -1)
                                    }
                                }
                                is NetResult.Rejected -> "被拒（" + r.code + "）：" + r.message
                                is NetResult.NeedLogin -> "登录态失效，回上面重新登录一次。"
                                is NetResult.Failed -> "失败：" + r.message
                            }
                        }
                    }
                ) { Text("查人脸底图") }

                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        text = "查本学期规则…"
                        scope.launch {
                            val api = SdApi(token = token, deviceId = deviceId)
                            val r = withContext(Dispatchers.IO) { api.sunRunRule() }
                            busy = false
                            text = when (r) {
                                is NetResult.Ok -> ruleText(r.data)
                                is NetResult.Rejected -> "被拒（" + r.code + "）：" + r.message
                                is NetResult.NeedLogin -> "登录态失效，回上面重新登录一次。"
                                is NetResult.Failed -> "失败：" + r.message
                            }
                        }
                    }
                ) { Text("查本学期规则") }
            }
            if (text.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * 把规则回包说成人话。
 *
 * - **没有 data** = 学期阳光跑还没开始（服务端只回 code 0），如实说，不当错误；
 * - 字段名反直觉：`maxPace` 是**最快**、`minPace` 是**最慢**；`segmentStrideAvg` 单位是**厘米**。
 */
private fun ruleText(json: org.json.JSONObject): String {
    val d = json.optJSONObject("data")
    if (d == null) return "服务端没下发规则：学期阳光跑还没开始（code 0、没有 data）。等有活动时再查。"
    val rule = d.optJSONObject("schoolDemandRule") ?: d
    val fastest = rule.optInt("maxPace", rule.optInt("fastest_pace_sec_per_km", 210))
    val slowest = rule.optInt("minPace", rule.optInt("slowest_pace_sec_per_km", 600))
    val minD = rule.optInt("min_distance_m", rule.optInt("singleMinDistance", 1600))
    val maxD = rule.optInt("max_distance_m", rule.optInt("singleMaxDistance", 5000))
    val strideCm = rule.optInt("segmentStrideAvg", 160)
    fun pace(v: Int) = (v / 60).toString() + "'" + "%02d".format(v % 60) + "\""
    return "里程 " + minD + "–" + maxD + " m · 配速 " + pace(fastest) + "–" + pace(slowest) +
        "（maxPace 是最快、minPace 是最慢）· 步幅上限 " + (strideCm / 100.0) + " m"
}

@Composable
private fun KeyRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** 把「每行 lat,lng」解析成点。认不出的行**跳过**（不猜坐标），界面上会显示认出了几个。 */
private fun parseDraw(text: String): List<RunTrack.LatLng> = text.lineSequence().mapNotNull { line ->
    val t = line.trim()
    if (t.isEmpty()) return@mapNotNull null
    val parts = t.split(',', ' ', '\t').filter { it.isNotBlank() }
    if (parts.size < 2) return@mapNotNull null
    val lat = parts[0].toDoubleOrNull() ?: return@mapNotNull null
    val lng = parts[1].toDoubleOrNull() ?: return@mapNotNull null
    if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return@mapNotNull null
    RunTrack.LatLng(lat, lng)
}.toList()

private fun durationText(sec: Int): String {    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.ROOT, "%d 分 %02d 秒", m, s)
}

private fun paceText(secPerKm: Int): String {
    val m = secPerKm / 60
    val s = secPerKm % 60
    return String.format(Locale.ROOT, "%d'%02d\" /公里", m, s)
}

/**
 * 滑块验证码：底图 + 可拖动的拼图块。
 *
 * 自动识别（[SdSlider]）认得出来就不需要它；认不出来时这是**唯一**能过验证的路，
 * 所以必须真的把图画出来、真的能拖 —— 以前这里只有一句「把拼图拖到缺口上」，没有图。
 *
 * 坐标口径：拖动的位移 = 拼图左边缘在底图里的横坐标（与服务端 pointJson 的 x 一致）。
 */
@Composable
fun SliderCaptchaView(
    bgUrl: String,
    pieceUrl: String,
    bgBase64: String,
    pieceBase64: String,
    enabled: Boolean,
    onSolved: (Double) -> Unit
) {
    var bg by remember(bgUrl, bgBase64) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var piece by remember(pieceUrl, pieceBase64) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var dragX by remember(bgUrl) { mutableStateOf(0f) }
    var widthPx by remember { mutableStateOf(0f) }

    LaunchedEffect(bgUrl, bgBase64, pieceUrl, pieceBase64) {
        bg = withContext(Dispatchers.IO) {
            if (bgUrl.isNotBlank()) SdSlider.download(bgUrl) else SdSlider.decode(bgBase64)
        }
        piece = withContext(Dispatchers.IO) {
            if (pieceUrl.isNotBlank()) SdSlider.download(pieceUrl) else SdSlider.decode(pieceBase64)
        }
        dragX = 0f
    }

    val bgBmp = bg
    val pcBmp = piece
    if (bgBmp == null || pcBmp == null) {
        Text(
            if (bgUrl.isBlank() && pieceUrl.isBlank()) "验证码图没拿到（服务端没下发地址）" else "验证码图下载中…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .onSizeChanged { widthPx = it.width.toFloat() }
                .pointerInput(bgBmp, pcBmp, enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            // 交回去的是「底图原始像素」坐标，不是屏幕 dp
                            val scale = bgBmp.width / widthPx.coerceAtLeast(1f)
                            onSolved((dragX * scale).toDouble())
                        }
                    ) { change, delta ->
                        change.consume()
                        val max = (widthPx - pcBmp.width * (widthPx / bgBmp.width)).coerceAtLeast(0f)
                        dragX = (dragX + delta).coerceIn(0f, max)
                    }
                }
        ) {
            androidx.compose.foundation.Image(
                bitmap = bgBmp.asImageBitmap(),
                contentDescription = "滑块底图",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize()
            )
            androidx.compose.foundation.Image(
                bitmap = pcBmp.asImageBitmap(),
                contentDescription = "拼图块",
                contentScale = ContentScale.None,
                modifier = Modifier
                    .offset { IntOffset(dragX.toInt(), 0) }
                    .height(150.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Spacer(Modifier.height(6.dp))
        // 最大可拖位置 = 图宽 - 拼图宽（2026-11-19）：缺口最右边也只能在这儿。
        // 以前 valueRange 写成 0..图宽，拖到右半段换算出来的 x 早超出缺口范围，必然判没对上。
        // 拼图块宽度（2026-11-19 修）：服务端下发的 jigsaw 可能是**整张背景大小**、只靠透明通道
        // 露出那块拼图。这时 pcBmp.width ≈ bgBmp.width，maxDrag 会被算成 0、滑条整条全蓝、
        // 怎么拖都提交不了。宽度超过图的一半就按 20% 估（真实拼图块通常就是图宽的 1/5 上下）。
        val pieceWpx = if (pcBmp.width > bgBmp.width / 2) (bgBmp.width * 0.2).toInt()
                       else pcBmp.width
        val maxDrag = (widthPx - pieceWpx * (widthPx / bgBmp.width)).coerceAtLeast(0f)
        Slider(
            value = dragX,
            onValueChange = { v -> dragX = v.coerceIn(0f, maxDrag) },
            valueRange = 0f..maxDrag.coerceAtLeast(1f),
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )
        // 自动识别缺口（2026-11-19）：按列数白像素，把滑条直接拖到算出来的位置
        val slideCtx = androidx.compose.ui.platform.LocalContext.current
        TextButton(
            enabled = enabled,
            onClick = {
                val bw = bgBmp.width
                val bh = bgBmp.height
                runCatching {
                    // 缩到宽 300 再扫：像素越少算得越快，300 宽对缺口定位够用
                    val sw = 300
                    val sh = (bh * sw / bw).coerceAtLeast(1)
                    val small = android.graphics.Bitmap.createScaledBitmap(bgBmp, sw, sh, true)
                    val px = IntArray(sw * sh)
                    small.getPixels(px, 0, sw, 0, 0, sw, sh)
                    if (small !== bgBmp) small.recycle()
                    val pieceW = (pcBmp.width * sw / bw).coerceAtLeast(20)
                    val nx = com.haut.assistant.run.SlideNotch.findX(px, sw, sh, pieceW)
                    if (nx == null) {
                        android.widget.Toast.makeText(
                            slideCtx,
                            "这张图没认出缺口（白描边太淡或被照片吃掉），手动拖一下",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    } else {
                        // 换算回原图坐标 → 再换算成滑条位置
                        val origX = nx.toFloat() * bw / sw
                        val scale = bw / widthPx.coerceAtLeast(1f)
                        dragX = (origX / scale).coerceIn(0f, widthPx)
                        android.widget.Toast.makeText(slideCtx, "认出缺口在 " + Math.round(origX) + "，可以直接提交", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    android.widget.Toast.makeText(slideCtx, "识别失败：" + it.message, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        ) { Text("自动识别缺口") }
        TextButton(
            enabled = enabled,
            onClick = {
                val scale = bgBmp.width / widthPx.coerceAtLeast(1f)
                onSolved((dragX * scale).toDouble())
            }
        ) { Text("按这个位置提交") }
    }
}

/**
 * 自动算滑块缺口（2026-11-19 用户要求「默认自动解滑块」）。
 *
 * 只认 `bgBase64`（服务端把背景图直接塞进 JSON 的那种）；`bgUrl` 那种要先下载，
 * 这里回 null 让界面退回手动 —— 多一条下载路径不值得，实测下发的是 base64。
 *
 * @return 缺口在原图上的 x（像素）；认不出回 null
 */
private fun autoNotchX(view: com.haut.assistant.run.SdApi.Captcha): Pair<Double?, String> {
    return runCatching {
        val bg = loadCaptchaImage(view.bgBase64, view.bgUrl)
            ?: return@runCatching null to "背景图没加载出来（地址为空或下载失败）"
        val pc = loadCaptchaImage(view.pieceBase64, view.pieceUrl)
            ?: return@runCatching null to "拼图块没加载出来（地址为空或下载失败）"
        val bw = bg.width
        val bh = bg.height
        // 2026-11-19 实测：服务端下发的图只有 310×155，**根本不需要缩放**。
        // 之前缩到宽 240 再匹配，采样丢精度，算出的 x 比真值小 13 像素（真值 223、算出 209）。
        // 现在原尺寸直接匹配 —— 三万次窗口、每次一千八百像素，半秒以内。
        if (bw < 40 || bh < 40) {
            bg.recycle(); pc.recycle()
            return@runCatching null to "图太小（" + bw + "×" + bh + "）"
        }
        val bgPx = pixelsOf(bg, bw, bh) ?: return@runCatching null to "背景取像素失败"
        bg.recycle()
        val pcPx = pixelsOf(pc, pc.width, pc.height) ?: return@runCatching null to "拼图取像素失败"
        val pw = pc.width
        val ph = pc.height
        pc.recycle()
        val box = com.haut.assistant.run.SlideMatch.opaqueBox(pcPx, pw, ph)
            ?: return@runCatching null to "拼图块全是透明的，量不出包围盒"
        val tw = box[2] - box[0] + 1
        val th = box[3] - box[1] + 1
        val r = com.haut.assistant.run.SlideMatch.find(bgPx, bw, bh, pcPx, pw, ph)
            ?: return@runCatching null to ("没匹配上（图 " + bw + "×" + bh + "，块 " + tw + "×" + th + "）")
        val cx = r[0].toDouble() + r[2] / 2.0
        cx to ("模板匹配：图 " + bw + "×" + bh + "，块 " + tw + "×" + th + "，落在 " + r[0] + "," + r[1] + "，中心 " + Math.round(cx))
    }.getOrElse { null to ("识别过程抛异常：" + (it.message ?: it.javaClass.simpleName)) }
}

/** 取一张图的像素（缩放到指定尺寸）。失败回 null。 */
private fun pixelsOf(src: android.graphics.Bitmap, w: Int, h: Int): IntArray? = runCatching {
    val s = android.graphics.Bitmap.createScaledBitmap(src, w, h, true)
    val px = IntArray(w * h)
    s.getPixels(px, 0, w, 0, 0, w, h)
    if (s !== src) s.recycle()
    px
}.getOrNull()

/** 加载一张验证码图：优先 base64，其次链接。都失败回 null。 */
private fun loadCaptchaImage(b64: String, url: String): android.graphics.Bitmap? = runCatching {
    when {
        b64.isNotBlank() -> {
            val raw = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size)
        }
        url.startsWith("http") -> downloadBitmap(url)
        else -> null
    }
}.getOrNull()

/** 下载一张图（滑块背景）。失败回 null，不抛。 */
private fun downloadBitmap(url: String): android.graphics.Bitmap? = runCatching {
    val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
    conn.connectTimeout = 8000
    conn.readTimeout = 12000
    conn.requestMethod = "GET"
    conn.instanceFollowRedirects = true
    conn.inputStream.use { ins ->
        android.graphics.BitmapFactory.decodeStream(ins)
    }
}.getOrNull()
