package com.haut.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Shell
import com.haut.assistant.ui.theme.GongdaTheme
import com.haut.assistant.widget.TimetableWidget

/**
 * 唯一的 Activity。
 *
 * ## 为什么只有一个 Activity
 * 四个 Tab + 十来个二级页全在 Compose 的导航里，**没有一个页面需要单独的
 * `taskAffinity`、单独的通知栈或者单独的主题**。多开 Activity 的代价是：
 * 每个页面都要自己 `setContentView`、自己找 ViewModel、自己在
 * `onNewIntent` 里处理跳转；换成单 Activity 之后「从小组件点进课表」只要
 * 把 `Route.Timetable` 压进导航栈就行（见 [openRoute]）。
 *
 * ## 主题的两处来源
 * 深色/浅色与动态取色存在 [Prefs] 里（用户在「更多 → 主题」里选），
 * 用 `mutableStateOf` 读一次然后在改的时候手动刷新 —— 因为读偏好是同步的
 * 文件读，不值得为它在整个界面树上挂一个 Flow。
 */
class MainActivity : ComponentActivity() {

    /**
     * **分屏 / 小窗状态**（2026-12-02）：分屏时两个 App 都算「前台」，
     * 只按前后台判断会把 AI 步骤浮窗藏起来，而用户其实在看别的应用。
     */
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        com.haut.assistant.core.AppVisible.setMultiWindow(isInMultiWindowMode)
    }


    /** 主题偏好的内存副本；改了之后调 [reloadTheme] 让界面重组 */
    private var themeMode by mutableStateOf(Prefs.THEME_SYSTEM)
    private var dynamicColor by mutableStateOf(false)

    /** 主色调 key（见 `ui/theme/Theme.kt` 的 `ACCENTS`）。 */
    private var accentColor by mutableStateOf("blue")

    /** 字号倍数（2026-11-19）：0.9 / 1.0 / 1.15 / 1.3，改了要调 [reloadTheme] */
    private var fontScaleState by mutableStateOf(1.0f)

    /** 深色时页面底用纯黑。 */
    private var amoledBlack by mutableStateOf(false)

    /**
     * 外面进来的跳转请求（小组件点击、通知点击）。
     *
     * 用状态而不是直接调导航：**Activity 在 `onCreate` 阶段拿不到 ViewModel 的导航栈**
     * （ViewModel 是在 `setContent` 里创建的），所以先把请求记下，等 Compose 起来后
     * 由 [LaunchedEffect] 消费掉。`onNewIntent` 也改这个字段，于是「应用已经开着时
     * 点小组件」同样能跳（`launchMode="singleTop"`）。
     */
    private var pendingRoute by mutableStateOf<String?>(null)
    /** 外部要求「打开工大 AI 并直接问一句」（真机验证用；中文没法用 adb input text 打）。 */
    private var pendingAsk by mutableStateOf<String?>(null)
    /** 调试用：直接塞一条 AI 消息（base64），验证 Markdown / HTML / LaTeX 渲染。 */
    private var pendingTestMd by mutableStateOf<String?>(null)
    /** 调试：样例回答附带的轨迹（同样 base64，每行 KIND|文本）。 */
    private var pendingTestTrace by mutableStateOf<String?>(null)
    private var pendingConv by mutableStateOf<String?>(null)
    private var pendingTok by mutableStateOf<String?>(null)
    private var pendingWeb by mutableStateOf<String?>(null)

    /** 点系统通知里的消息进来：直接把消息中心打开（2026-12-08）。 */
    var openMessages by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 启动时先同步一次分屏状态（onCreate 之后系统不一定会再回调）
        runCatching { com.haut.assistant.core.AppVisible.setMultiWindow(isInMultiWindowMode) }
        themeMode = Prefs.themeMode(this)
        // 计划模式的进程内缓存（2026-12-14）：工具白名单不拿 Context，启动时先同步一次
        runCatching { com.haut.assistant.ai.PlanMode.on(this) }
        // 作业提醒（2026-11-30）：每天一次，靠 KEEP 不会越排越多
        runCatching { com.haut.assistant.xxt.HomeworkCheck.schedule(this) }
        // 自动登录一次（2026-12-08）：开关打开时，进软件就在后台把存过凭据的账号登一遍。
        // 放 IO 线程、每个进程只跑一次，失败也只写消息中心，不挡启动。
        if (Prefs.autoLoginOnce(this)) {
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.haut.assistant.core.AutoLogin.run(this@MainActivity) }
            }
        }
        // 还书提醒（2026-11-30）：每天一次，不需要网络
        runCatching { com.haut.assistant.lib.LibDueCheck.schedule(this) }
        // 悬浮球改成「只在软件内」（2026-11-30 用户要求）：不再起系统覆盖层服务，
        // 浮层由 Shell 里的 AiBallOverlay 画。老服务代码留着，但不再启动 ——
        // 留着是因为它的拖动手感与提示词还可以referenced；不启动就不会有常驻通知。
        dynamicColor = Prefs.dynamicColor(this)
        accentColor = Prefs.accentColor(this)
        fontScaleState = Prefs.fontScale(this)
        amoledBlack = Prefs.amoledBlack(this)
        pendingRoute = intent?.getStringExtra(OpenRoute.EXTRA)
            ?: intent?.data?.takeIf { it.scheme == "haut" }?.host
        pendingAsk = intent?.getStringExtra(OpenRoute.EXTRA_ASK)
        // 调试：base64 的 Markdown/HTML/LaTeX 样例，塞进对话直接看渲染
        pendingTestMd = intent?.getStringExtra(OpenRoute.EXTRA_TEST_MD)?.let { raw ->
            runCatching {
                String(android.util.Base64.decode(raw, android.util.Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrNull()
        }
        pendingTestTrace = intent?.getStringExtra(OpenRoute.EXTRA_TEST_TRACE)?.let { raw ->
            runCatching {
                String(android.util.Base64.decode(raw, android.util.Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrNull()
        }
        pendingConv = intent?.getStringExtra(OpenRoute.EXTRA_CONV)
            // 定时任务到点带过来的问题，与「带一句话进来问」走同一条路（2026-12-01）
            ?: intent?.getStringExtra("com.haut.assistant.extra.SCHEDULE_ASK")
        pendingTok = intent?.getStringExtra(OpenRoute.EXTRA_TOKEN)
        pendingWeb = intent?.getStringExtra(OpenRoute.EXTRA_WEBTOKEN)
        openMessages = intent?.getBooleanExtra(OpenRoute.EXTRA_MSG, false) == true
        // App 一起步就把桌面上已经摆着的课表小组件强制重算一遍（用户第 4 项的要求）。
        //
        // 故意放在 Activity 而不是 Application：`Application.onCreate` 在**只被桌面广播唤醒**
        // 的那种进程启动里也会跑（那一刻小组件自己的 onUpdate 本来就要重算），写在那儿等于每次
        // 唤醒都多读一遍课表；而 Activity 起来才是「用户真的打开了 App」，在这一个时刻做一次，
        // 既补上「刚装完 / 刚升级完，桌面那张卡还停在旧数据」，也顺手把被省电策略清掉的
        // 15 分钟心跳重挂一遍（refreshQuietly → onUpdate → WidgetData.ensureTicker）。
        // 一张卡都没摆时它自己什么都不做，抛不出异常。
        TimetableWidget.refreshQuietly(this)

        // App 一起来就把本机设备身份定下来（闪动那边按「账号 + deviceId」记账）。
        //
        // 放在 Activity 里、且只做一次：第一次读 android_id 派生出 deviceId 后**立刻落盘**，
        // 之后永远用这一串。这样每次登录都是同一台手机，不会因为重装/清数据变成"新设备"。
        // 读不到 android_id 的极少数 ROM 会留空，等用户手填 —— 绝不退回随机值。
        runCatching { com.haut.assistant.run.DeviceId.ensure(this) }

        // 用户自写工具插件：启动时读一次（2026-12-02）。之后增删改由 PluginRegistry 自己刷新。
        runCatching { com.haut.assistant.ai.PluginRegistry.reload(this) }
        // 联网搜索默认关（2026-12-03 一次性迁移；用户手动打开仍然有效）
        runCatching { com.haut.assistant.data.prefs.Prefs.migrateWebSearchDefaultOff(this) }

        // 首次启动弹一次「加入群聊」（二维码 / 群号可复制 / 跳转链接）。
        // 排到当前这一帧之后：先让首屏画出来，再盖一层对话框，避免启动时白屏一下。
        window.decorView.post { GroupInvite.showIfFirstRun(this) }
        // 通知权限**不再在这里无解释地弹**：改成第一次启动时由「权限说明」那一页
        // 逐条讲清为什么，用户点「允许通知」才去要（见 ui/PermissionIntroScreen.kt）。
        setContent {
            GongdaTheme(
        darkTheme = resolveDark(themeMode),
        dynamicColor = dynamicColor,
        accent = accentColor,
        amoled = amoledBlack,
        fontScale = fontScaleState,
    ) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val vm: RootViewModel = viewModel()
                    // 整个应用只在这里初始化一次；里面自己做了幂等保护（旋转屏幕会重进）
                    androidx.compose.runtime.LaunchedEffect(Unit) { vm.init() }
                    // 消费外部跳转请求。init() 与跳转是两条独立的效果，顺序不保证 ——
                    // 跳转只往导航栈里压 Tab，不依赖账号是否已经读出来，所以谁先都行。
                    androidx.compose.runtime.LaunchedEffect(pendingRoute) {
                        val key = pendingRoute ?: return@LaunchedEffect
                        vm.openRoute(key)
                        pendingRoute = null
                    }
                    // 「带一句话进来问」（2026-11-30）：先进工大 AI，再把这句话交给对话页自动发出
                    androidx.compose.runtime.LaunchedEffect(pendingTok) {
                        val t = pendingTok ?: return@LaunchedEffect
                        // 同时给了 Web 票就不必再换票（换票那一步在手机上有时会卡住）
                        if (pendingWeb == null) {
                            if (vm.nav.current != com.haut.assistant.ui.Route.AiChat) {
                                vm.nav.switchTab(com.haut.assistant.ui.Route.AiChat)
                            }
                            vm.pendingConsoleToken = t
                        }
                        pendingTok = null
                    }
                    androidx.compose.runtime.LaunchedEffect(pendingWeb) {
                        val w = pendingWeb ?: return@LaunchedEffect
                        if (vm.nav.current != com.haut.assistant.ui.Route.AiChat) {
                            vm.nav.switchTab(com.haut.assistant.ui.Route.AiChat)
                        }
                        vm.pendingWebToken = w
                        pendingWeb = null
                    }
                    androidx.compose.runtime.LaunchedEffect(pendingConv) {
                        val id = pendingConv ?: return@LaunchedEffect
                        if (vm.nav.current != com.haut.assistant.ui.Route.AiChat) {
                            vm.nav.switchTab(com.haut.assistant.ui.Route.AiChat)
                        }
                        vm.pendingConv = id
                        pendingConv = null
                    }
                    androidx.compose.runtime.LaunchedEffect(pendingAsk) {
                        val q = pendingAsk ?: return@LaunchedEffect
                        // 已经在 AI 页就别再 push：再压一层会新建一个 AiChatScreen 实例，
                        // 把刚登录完准备发问的那个实例连同它的消息一起丢掉。
                        if (vm.nav.current != com.haut.assistant.ui.Route.AiChat) {
                            vm.nav.switchTab(com.haut.assistant.ui.Route.AiChat)
                        }
                        vm.enqueueAsk(q)
                        pendingAsk = null
                    }
                    androidx.compose.runtime.LaunchedEffect(pendingTestMd) {
                        val t = pendingTestMd ?: return@LaunchedEffect
                        if (vm.nav.current != com.haut.assistant.ui.Route.AiChat) {
                            vm.nav.switchTab(com.haut.assistant.ui.Route.AiChat)
                        }
                        vm.pendingTestMd = t
                        vm.pendingTestTrace = pendingTestTrace
                        pendingTestTrace = null
                        pendingTestMd = null
                    }
                    val splash = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(650)
                        splash.value = false
                    }
                    Box(Modifier.fillMaxSize()) {
                        Shell(vm, onThemeChanged = { reloadTheme() })
                        androidx.compose.animation.AnimatedVisibility(
                            visible = splash.value,
                            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
                            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(380))
                        ) {
                            Box(
                                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary),
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) {
                                androidx.compose.material3.Text(
                                    text = "HAUT",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * 应用已经开着时又被点了一下（例如桌面小组件）。
     *
     * `launchMode="singleTop"` 会让系统复用这个实例并调这里，而不是再开一个。
     * 必须 `setIntent`，否则 `getIntent()` 永远停在最初那一次。
     */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val key = intent.getStringExtra(OpenRoute.EXTRA)
            ?: intent.data?.takeIf { it.scheme == "haut" }?.host
        if (key != null) pendingRoute = key
        val ask = intent.getStringExtra(OpenRoute.EXTRA_ASK)
        if (ask != null) pendingAsk = ask
        val conv = intent.getStringExtra(OpenRoute.EXTRA_CONV)
        if (conv != null) pendingConv = conv
        if (intent.getBooleanExtra(OpenRoute.EXTRA_MSG, false)) openMessages = true
        // **系统分享进来**（2026-12-01）：别的应用里「分享 → HAUT」的文字/链接，
        // 直接当成一次提问带到 AI 页（和 `--es ASK` 走同一条路）
        if (intent?.action == android.content.Intent.ACTION_SEND) {
            val shared = intent.getStringExtra(android.content.Intent.EXTRA_TEXT).orEmpty().trim()
            if (shared.isNotEmpty()) {
                // 只把内容留成「待提问」；AI 页自己会在拿到 pendingAsk 时发出去。
                // 这一步不去 push 导航（这个函数跑在 Activity 生命周期里，拿不到 vm/nav）
                pendingAsk = shared
            }
        }
    }

    /**
     * 主题设置改完之后刷新。
     *
     * 读偏好是同步的（SharedPreferences 首次读会读盘，之后走内存缓存），
     * 所以这里不切线程 —— `apply()` 写进去的内容在同一进程里立刻能读到。
     */
    fun reloadTheme() {
        themeMode = Prefs.themeMode(this)
        dynamicColor = Prefs.dynamicColor(this)
        // 这两项以前漏了：主题页改主色调、开 AMOLED 都会调 onThemeChanged → reloadTheme，
        // 而这里只重读前两项，于是「换了主色调、黑底开关拨了」当场都不生效，要杀进程再开。
        accentColor = Prefs.accentColor(this)
        fontScaleState = Prefs.fontScale(this)
        amoledBlack = Prefs.amoledBlack(this)
    }

    /**
     * `null` 交给系统的深色模式判断。
     *
     * 注意 `Prefs.THEME_SYSTEM` 时返回 null 而不是 `isSystemInDarkTheme()` ——
     * 后者只能在 Composable 里调，而这个方法在 setContent 之外。
     * `GongdaTheme` 的 `darkTheme` 默认参数正好就是 `isSystemInDarkTheme()`，
     * 那边会替我们做这件事。
     */
    private fun resolveDark(mode: String): Boolean? = when (mode) {
        Prefs.THEME_DARK -> true
        Prefs.THEME_LIGHT -> false
        else -> null
    }
}

/**
 * 供外部（通知点击、AppWidget）跳转到指定页面用。
 *
 * 现在只有小组件会用：RemoteViews 的 `PendingIntent` 里塞一个 action 字符串，
 * Activity 起来之后读出来压进导航栈。**不在这里直接跳二级页** ——
 * 导航栈是 ViewModel 里的，Activity 在 onCreate 阶段还拿不到它。
 */
object OpenRoute {
    const val EXTRA = "com.haut.assistant.extra.ROUTE"

    /** 带一句话进来问：`am start … --es com.haut.assistant.extra.ASK "帮我打开扫一扫"`。 */
    const val EXTRA_ASK = "com.haut.assistant.extra.ASK"

    /** 调试：base64 的样例文本，直接作为一条 AI 消息显示（验证 Markdown/HTML/LaTeX）。 */
    const val EXTRA_TEST_MD = "com.haut.assistant.extra.TEST_MD_B64"

    /** 调试：样例消息附带的思考轨迹（base64，每行 `KIND|文本`）。 */
    const val EXTRA_TEST_TRACE = "com.haut.assistant.extra.TEST_TRACE_B64"

    /** 直接跳到某条会话（2026-12-02）：通知点「AI 在等你选」时带上 conversation id。 */
    const val EXTRA_CONV = "com.haut.assistant.extra.CONV"

    /** 直接带 Console 票 / Web 票进来（adb、脚本用）：--es token … --es webtoken …。 */
    const val EXTRA_TOKEN = "com.haut.assistant.extra.TOKEN"
    const val EXTRA_WEBTOKEN = "com.haut.assistant.extra.WEBTOKEN"

    /** 直接进「抢场地」页（2026-12-10）：`--es com.haut.assistant.extra.ROUTE venue`。 */
    const val VENUE = "venue"

    /** 点消息中心的系统通知进来（2026-12-08）。 */
    const val EXTRA_MSG = "com.haut.assistant.extra.MSG"

    const val TIMETABLE = "timetable"
    const val GRAB = "grab"

    /** 直接从桌面/快捷方式进胖乖生活。 */
    const val PANGGUAI = "pangguai"

    /** 直接进自动校园跑。 */
    const val RUNS = "runs"

    /** 直接进跑步数据（榜单与记录）。 */
    const val RUNDATA = "rundata"

    /** 直接进多线程下载器（消息中心的「下载完成」点进来）。 */
    const val DOWNLOADER = "downloader"

    /** 直接进「更多」页。 */
    const val MORE = "more"

    /** 直接进「宿舍水电」（消息中心的「校园网掉线 / 恢复」点进来）。 */
    const val UTILITIES = "utilities"

    /** 直接进「能力自检」页（2026-11-30 第三批）：真机验无障碍/脚本/文件那一层。 */
    const val A11Y = "a11y"

    /** 直接进快递查询（2026-12-17，消息中心的「快递动了」点进来）。 */
    const val EXPRESS = "express"

    /** 直接进外卖跟进（2026-12-17，消息中心的外卖通知点进来）。 */
    const val TAKEOUT = "takeout"

    /** 直接进 iTEST 只读概览。 */
    const val ITEST = "itest"

    /** 直接进「场地预约」计划页（2026-12-08，到点提醒的落地页）。 */
    const val RESERVE = "reserve"

    /** 直接进「体育场地预约」官方页（放号提醒点一下就到的那一页）。 */
    const val SPORTS = "sports"
}
