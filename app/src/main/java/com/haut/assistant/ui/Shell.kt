package com.haut.assistant.ui

import com.haut.assistant.BuildConfig
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import com.haut.assistant.ui.common.gdBackdrop
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.MainActivity
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.xueshi.XsScreen
import com.haut.assistant.ui.theme.GdSpace
import com.haut.assistant.ui.lib.LibDetailScreen
import com.haut.assistant.ui.lib.LibHomeScreen

/**
 * 一个一级 Tab 的静态描述。
 *
 * 图标用 [ImageVector]（`Icons.Filled.*`）而不是 `R.drawable.*`：
 * AGP 8 起 `R.drawable.x` 不能写进 `const val`，而图标又要能在
 * 常量表里列出来。Material 的图标库本来就是 ImageVector，正好。
 */
private data class TabItem(
    val route: Route.Tab,
    val label: String,
    val icon: ImageVector
)

/** 底部五个 Tab。前四格是需求文档里定的顺序：个人主页 → 课表 → 抢课 → 更多； */
/**
 * 「图书馆」是用户 m14306 要的：原来这一格是「教务」（用户 m09842 第 18 项从「更多」里
 * 拆出来的独立标签页），现在把教务整体挪回「更多」页，这一格让给图书馆。
 */
/** TABS 的路由集合：判断「这一页是不是一级页」只认它，不认 `is Route.Tab`。 */
internal val TAB_ROUTES: Set<Route> get() = TABS.map { it.route }.toSet()

private val TABS = listOf(
    // 2026-12-10 用户要求（m07802 决策）：**四格 —— 课表 / AI / 校园 / 我的**。
    // 「更多」改叫「校园」（它本来就是各平台功能入口，叫「更多」等于没说是什么）；
    // 「设置」不再占一级格，改从「我的」页顶部齿轮进 —— 一天用不到一次的东西不配占一格。
    // 四格还有个好处：屏幕宽 2624px，五格时每格 525px，四格时 656px，拇指更容易点中。
    TabItem(Route.Timetable, "课表", Icons.Filled.DateRange),
    TabItem(Route.AiChat, "AI", Icons.Filled.AutoAwesome),
    TabItem(Route.More, "校园", Icons.Filled.School),
    TabItem(Route.Home, "我的", Icons.Filled.Person),
    TabItem(Route.Settings, "设置", Icons.Filled.Settings)
)

// ---------------------------------------------------------------- 换页动画的参数

/**
 * 进一层 / 退一层时，新页从屏幕外滑进来多少（屏幕宽度的几分之一）。
 *
 * 取值只有八分之一屏：手机上（1080 宽）大约是 135 像素，够看出「这一页是从右边来的」，
 * 又不会让人为了等动画而看不清内容 —— 这是工具应用，不是过场片头。
 * 旧页只挪 [NAV_EXIT_FRACTION] 那样一点点，它本来就要淡掉，挪多了一眼能看出「两张纸在推」。
 */
private const val NAV_ENTER_FRACTION = 8

/** 进一层 / 退一层时，旧页往相反方向挪多少（越大挪得越少）。 */
private const val NAV_EXIT_FRACTION = 20

/** 新页进来用多久。200–300 毫秒这一档里取偏短的：手指刚点完就想看到内容。 */
private const val NAV_ENTER_MS = 210

/** 返回（上一级）时新露出来那页的时长：比进入短，见 transitionSpec 里的说明。 */
private const val NAV_POP_ENTER_MS = 190

/** 被返回掉的那一页退出去的时长。 */
private const val NAV_POP_EXIT_MS = 130

/** 进入时新页的起始缩放（0.99 → 1）。 */
private const val NAV_SCALE_FROM = 0.99f

/** 返回时新页的起始缩放：比进入更接近 1，因为它是「原来就在下面那张纸」。 */
private const val NAV_POP_SCALE_FROM = 0.995f

/** 被盖住那页退到多小：只收一点点，收多了会像缩小动画而不是换页。 */
private const val NAV_EXIT_SCALE_TO = 0.985f

/** 旧页退场用多久。比新页略短 —— 它只是让位，不许拖住新页上台。 */
private const val NAV_EXIT_MS = 160

/**
 * 切一级 Tab 时的淡入与缩放。
 *
 * Tab 之间**没有前后之分**，所以这里不做横向位移（横滑会让人以为进了一个新页面）。
 * 0.97 的缩放 + 一点淡入，读起来就是「这一格的内容换掉了」，眼睛不会跟丢。
 */
private const val TAB_FADE_MS = 150

/** 切 Tab 时新页从多小开始长。**只许 0.9 以上** —— 再小就是转场那套花活了。 */
private const val TAB_SCALE_FROM = 0.985f

/**
 * 底下那条五格主栏滑上滑下用多久。
 *
 * 比换页动画短：栏只是让位，内容才是主角。150–250 毫秒这一档里取 200。
 */
private const val BAR_SLIDE_MS = 200

/**
 * 应用外壳：底部导航栏 + 当前页。
 *
 * ## 底部栏什么时候在
 * 只有停在**一级 Tab** 上时才显示。进了二级页（课程详情、成绩、设置…）就收起来，
 * 把纵向空间全给内容 —— 手机上那点高度很金贵，二级页自己顶部还有返回箭头。
 * 顺带一个好处：二级页里不会出现「点底部栏切 Tab」这种让人措手不及的跳转。
 *
 * 还有两个例外，判据都在 [mainBarVisible] 一处：图书馆那一摊（进了就收起，
 * 位置让给它自己的子导航），以及「更多」页（它自己那条三格子导航栏摆出来时，
 * 这条五格栏必须收起 —— 两条栏叠着既占高度又让人分不清哪条是全局的）。
 *
 * ## 返回键的处理顺序
 * 1. 能退栈就退栈（[Nav.back]）
 * 2. 退不动了就交给系统（真的退出应用）
 *
 * 这里**不**做「再按一次退出」的提示：那个交互在 Android 上没有统一习惯，
 * 而且容易把「用户想退栈」误判成「想退出」。
 */


@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Shell(vm: RootViewModel, onThemeChanged: () -> Unit) {
    val nav = vm.nav
    val ctx = LocalContext.current
    val current = nav.current

    /**
     * 图书馆这一摊（含它下面的详情页与登录页）。
     *
     * 用户 m17354 第 3 项：进了图书馆就把底部主导航收掉，位置让给它自己的子导航；
     * 出来（左上返回上级到顶）再摆回来。**只在返回键那一处用**。
     */
    val inLib = current == Route.Lib || current is Route.LibDetail

    // 这条五格主栏到底摆不摆。判据全在 mainBarVisible 一处（见那个函数的 KDoc）：
    // 二级页不摆、图书馆那一摊不摆、「更多」页不摆（它自己那条三格子导航栏要出系统栏内边距）。
    val showMainBar = mainBarVisible(current)

    /**
     * 悬浮导航栏（2026-12-10 用户要求，参考明途助手）。
     *
     * 开着时底部主栏**不摆**，改由 [FloatNavBar] 浮在内容上方；关着与以前一模一样。
     * 只在「一级页」上出现 —— 二级页与 AI 页各自要整屏，浮一颗胶囊在上面反而碍事。
     */
    // 开关状态放在 [FloatNavPref] 里而不是本页 remember：用户是在「设置」页拨的，
    // 那一页与 Shell 不是同一棵子树，`remember` 收不到那边的改动。
    if (!FloatNavPref.ready) {
        FloatNavPref.on = Prefs.floatNav(ctx)
        FloatNavPref.ready = true
    }
    val floatNav = FloatNavPref.on
    val floatNavHere = floatNav && current in TAB_ROUTES
    // 悬浮导航开启时，一级页用全屏：系统导航栏隐去，内容铺到屏幕底部，胶囊浮在页面上方。
    // 离开一级页 / 关掉悬浮导航时恢复系统栏，二级页和键盘照常。
    (ctx as? androidx.activity.ComponentActivity)?.let { act ->
        androidx.compose.runtime.DisposableEffect(floatNavHere) {
            val c = androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (floatNavHere) {
                c.hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
                c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                c.show(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            }
            onDispose { c.show(androidx.core.view.WindowInsetsCompat.Type.navigationBars()) }
        }
    }

    // 图书馆里没有路由可退时，返回键是「返回上级」（退到进图书馆之前那个一级标签）。
    // 返回键统一「返回上一级」（2026-12-01 用户反馈修）：
    // 原来只在「栈里有上一页」或「在图书馆里」时才接管，于是停在 更多 / 我的 / 设置
    // 这些一级标签上按返回，系统没得退就直接把 App 关了。现在再多接管一种情况：
    // **当前不在首页（课表）时**，返回键先回首页，再按一次才退出。
    val atHome = current == Route.Timetable
    BackHandler(enabled = nav.canGoBack() || inLib || !atHome || current == Route.AiChat) {
        when {
            // ① 栈里还有上一页（课程详情、成绩、设置…）→ 退栈
            nav.canGoBack() -> nav.back()
            // ② 图书馆首页上按返回 → 退回进馆前那一级标签
            inLib -> vm.libUp()
            // ③ 工大 AI 在最底下（底部栏已收起）→ 退回进 AI 之前那一格
            current == Route.AiChat -> nav.leaveAi()
            // ④ 停在别的一级标签（更多 / 我的 / 设置）→ 先回首页，而不是退出 App
            !atHome -> nav.switchTab(Route.Timetable)
        }
    }

    // 「请勿外传」：装完第一次启动弹一次，看过就不再出现（为什么只弹一次见 NoticeText）。
    // 放在 Shell 而不是某个页面里：这句话与用户当前在看哪一页无关，第一眼就该看到。
    // 首次使用也走统一登录（2026-12-01 用户要求）：还没存过学号、也没引导过，就打开那张表单。
    // 只跳一次（`unified_login_intro` 记住），免得用户每次启动都被拽过去。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // 自动统一登录由 MainActivity 的 AutoLogin.run 统一执行（覆盖全部平台，进程内只跑一次）；
        // 这里不再重复登一次教务，避免同一进程里两次请求撞在一起。
        if (Prefs.studentNo(ctx).isBlank() && !Prefs.unifiedLoginIntroSeen(ctx)) {
            Prefs.setUnifiedLoginIntroSeen(ctx, true)
            if (vm.nav.current != Route.UnifiedLogin) vm.nav.push(Route.UnifiedLogin)
        }
    }

    // **AI 工具让界面跳页**（2026-12-01）：AgentTools 往 [AppNav] 里投一个 key，
    // 这里看见就 push 对应 Route。工具层没有 nav 引用，只能这样单向传话。
    androidx.compose.runtime.LaunchedEffect(AppNav.pending.value) {
        val key = AppNav.pending.value ?: return@LaunchedEffect
        AppNav.consume()
        // `preview:<绝对路径>` 走内建预览页（2026-12-01）
        if (key.startsWith("preview:")) {
            val path = key.removePrefix("preview:")
            if (path.isNotBlank()) vm.nav.push(Route.FilePreview(path))
            return@LaunchedEffect
        }
        val route = PageTable.routeOf(key)
        if (route != null && vm.nav.current != route) vm.nav.push(route)
    }

    var permSeen by remember { mutableStateOf(Prefs.permissionIntroSeen(ctx)) }
    var onboardSeen by remember { mutableStateOf(Prefs.onboardV2Seen(ctx)) }
    val shouldShowOnboard = !onboardSeen && !permSeen
    if (shouldShowOnboard) {
        OnboardingV2(onThemeChanged = onThemeChanged) { login, wantPerm ->
            Prefs.setOnboardV2Seen(ctx, true)
            onboardSeen = true
            if (!wantPerm) {
                Prefs.setPermissionIntroSeen(ctx, true)
                permSeen = true
            }
            if (login && vm.nav.current != Route.UnifiedLogin) vm.nav.push(Route.UnifiedLogin)
        }
        return
    }

    if (vm.nav.current != Route.UnifiedLogin && PermissionPlan.shouldShow(permSeen)) {
        // 「请勿外传」之后紧接着讲权限：先说清这是什么软件，再说它要什么权限。
        // 这一页全屏替代下面的 Scaffold —— 权限这件事在首页上弹个小框讲不清，
        // 而且它逐条要用户点「允许」才去弹系统框（不再一进应用就无解释地弹）。
        //
        // 用户 m17354 第 7 项：**两块都要看的时候，弹窗要盖在这一页上面**。
        // 以前这里写的是 `else if`，于是权限页把整屏顶掉、弹窗根本没机会出现，
        // 看着就是「权限说明把不要外传顶掉了」。现在两块的先后与层叠都固定下来：
        // 弹窗永远在最上面，关掉之后露出下面已经铺好的权限页。
        PermissionIntroScreen(onDone = {
            // 点「知道了」与按返回都算看过 —— 不然每次冷启动都会再铺一次这一页
            Prefs.setPermissionIntroSeen(ctx, true)
            permSeen = true
        })
        return
    }

    Scaffold(
        // 底部栏自己会处理内边距；内容区用手动 padding 垫开
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            // 图书馆那一摊与「更多」页自己不摆这条栏（判据见 mainBarVisible）：
            // 它们的子导航就在页面里，两条栏叠着既占高度又让人分不清哪条是「全局」的；
            // 更要紧的是**系统栏内边距只能由一条栏来出**，两条都出就是两层空白。
            //
            // 这一步是**动画过的**（2026-10-18 这批）：以前 `showMainBar` 一变，这条栏
            // 就在一帧里凭空出现或消失（进二级页时闪一下）。现在它往下滑出去、回来时滑上来，
            // 判据一个字没改 —— 只把「if」换成了「AnimatedVisibility」。
            // 键盘弹起时收起主栏（2026-12-02 修「输入框被顶到半空、下面一条大空白」）：
            // 栏高会算进 Scaffold 的 innerPadding，叠上 imePadding 就是双层让位。
            val imeVisible = WindowInsets.isImeVisible
            AnimatedVisibility(
                visible = showMainBar && !imeVisible && !floatNavHere,
                // 退场与入场都往屏幕下边缘的方向走（进是 +全高、出是 +全高），
                // 所以看到的就是那条栏「滑下去 / 滑上来」，而不是从中间淡出来。
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = tween(BAR_SLIDE_MS, easing = FastOutSlowInEasing)
                ) + fadeIn(tween(BAR_SLIDE_MS, easing = FastOutSlowInEasing)),
                exit = slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = tween(BAR_SLIDE_MS, easing = FastOutSlowInEasing)
                ) + fadeOut(tween(BAR_SLIDE_MS, easing = FastOutSlowInEasing))
            ) {
                // 底部栏改成「整宽、平底、顶上一根发丝线」（2026-12-10 UI 重构 Phase 2）：
                // 以前是缩进一圈的悬浮玻璃药丸，那是 2025 年的观感；Magisk / LSPosed 的
                // 底栏是贴着屏幕底边的一条，靠一条 0.6dp 的描边与内容分开 —— 更省高度，
                // 手指也不用去够「悬空」的那一条。内边距仍由外面这层出，栏自己不出。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    HorizontalDivider(
                        thickness = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                NavigationBar(
                    // 栏高固定 64dp（与列表行同一档），底色直接用 surface：
                    // Magisk 的底栏本来就是一块不透明的面，半透明玻璃在深色壁纸上会发灰。
                    modifier = Modifier.fillMaxWidth().height(GdSpace.rowHeight),
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    // 系统栏内边距由外面那层 navigationBarsPadding 出，这里再出一次就是双层空白
                    windowInsets = WindowInsets(0)
                ) {
                    for (t in TABS) {
                        val selected = current == t.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                // 进图书馆之前先记下「从哪一格来的」，左上返回上级要回到那儿
                                if (t.route == Route.Lib) {
                                    (current as? Route.Tab)?.let { vm.libEnterFrom(it) }
                                }
                                nav.switchTab(t.route)
                            },
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = { Text(t.label) }
                        )
                    }
                }
                }
            }
        }
    ) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                // 与 GdPage 同一个渐变底（见 ui/common/GdUi.kt 的 gdBackdrop）
                .gdBackdrop()
                .padding(inner)
                // 外层 Scaffold 已经为底栏与系统栏让过位了。不把这份 padding 标记为「已消费」，
                // 里面的 GdPage 会再按导航栏高度垫一次底，个人页 / 课表页底部就多出一整段空白
                // （2026-12-17 用户截图）。消费后：一级页不再重复让位，二级页没有底栏时照常避让系统栏。
                .consumeWindowInsets(inner)
        ) {

            // 换页动画（用户 m09842 第 9 项起；2026-10-18 这一批重做口径）。
            // 三套各管一摊：
            //   · 进一层（push）→ 新页从右边滑进来、旧页轻轻往左挪一点并淡出；
            //   · 退一层（back）→ 方向整个反过来（新页从左边滑回来、旧页往右退）；
            //   · 切一级 Tab → 只淡入淡出加一点缩放，**不做横向位移**（五个 Tab 是平级）。
            // 各套的时长、位移、曲线都在本文件顶上那组常量里，一处改全带动。
            //
            // ## 方向怎么判（判据写在这里，别去改 Nav 的公开 API）
            // 只看 AnimatedContent 自己握着的 **initialState 与 targetState 两个深度**：
            // 新页比旧页深 ⇒ 进了一层，浅 ⇒ 退了一层。
            // 另外两种一律只淡不滑（平级）：
            //   · 一样深 —— 切 Tab（`Nav.switchTab` 把栈清成一层）；
            //   · 新页自己是一级 Tab —— 底部那五格是**平级**的，而且 `Nav.switchTab`
            //     会顺手清栈，所以「从设置页点底部『课表』」这种情况深度是从 1 掉到 0 的，
            //     光比深度会被判成「退了一层」，横滑一下就变成了「切 Tab 像返回」。
            // 路由也要真的变了才做动作（`targetState.first != initialState.first`）：
            // `Nav.push` 对「与栈顶相同」的路由直接忽略，那时不该有任何动画。
            //
            // ⚠️ 深度是**换页状态的一部分**（`current to nav.depth`），不只是给动画看的：
            // 同一个 Route 在栈里换个层级时（理论上不该发生，但 `Nav` 的 API 允许）
            // 光比路由会判成「没换页」，整个动画都不会启动。
            //
            // ⚠️ **不要去读外面那个 `nav.anim`**。它是「上一次换页的方向」，
            // 而 AnimatedContent 会把 transitionSpec 关进一个 remembered 的 lambda 里：
            // 连点两下返回时，第二段过渡的 lambda 仍在按第一段的目标算方向，
            // 表现就是「新页从左进来、中间那一页却往右退」那一下错乱。
            // 比深度对同一个 transitionSpec 反复取值都成立，连点也不会错乱。
            //
            // ⚠️ **不要**给这一条挂 `using(SizeTransform(...))`：调用方外面已经套了一层
            // fillMaxSize 的 Box，两页测出来的尺寸本来就一样，size 那套动画等于空转；
            // 而一旦给它一个会过冲或会裁切的 SizeTransform，长列表页就会在换页时抖一下。
            // 页面状态缓存（2026-12-02 切页卡顿）：同一个 Route 再回来时复用保存的状态，
            // 不再整页重建（列表滚动位置、输入框内容都还在），切换明显更顺。
            val pageStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            // **Tab 常驻**（2026-12-02）：五个一级页留在组合里，切 Tab 只切可见性，
            // 不再整页重建（课表滚动位置、AI 输入框、更多页的分栏都在）。
            // 副作用按 `LocalPageVisible` 判可见（见 ui/PageVisible.kt）。
            if (current in TAB_ROUTES) {
                var visited by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(setOf<Route>(current))
                }
                androidx.compose.runtime.LaunchedEffect(current) {
                    if (current in TAB_ROUTES) visited = visited + current
                }
                // 预热（2026-12-02 切 Tab 卡 0.x 秒）：第一次切到某一页要现建整页（列表、测量、请求），
                // 用户就会看到「点了没反应」。空闲 600ms 后把五页都组合好，之后切换只剩可见性切换。
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(600)
                    visited = TABS.map { it.route }.toSet()
                }
                androidx.compose.foundation.layout.Box(
                    // 悬浮导航栏是浮在内容上方的：不留出这条底边，页面最后一行会被胶囊压住
                    // （横屏课表实测：统计行与最后一节课正好在胶囊底下）。
                    Modifier
                        .fillMaxSize()
                        .padding(bottom = if (floatNavHere) 74.dp else 0.dp)
                ) {
                    for (t in TABS) {
                        androidx.compose.runtime.key(t.route) {
                            if (visited.contains(t.route)) {
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = current == t.route,
                                    enter = fadeIn(tween(90, easing = FastOutSlowInEasing)),
                                    exit = fadeOut(tween(70, easing = FastOutSlowInEasing))
                                ) {
                                    androidx.compose.runtime.CompositionLocalProvider(
                                        LocalPageVisible provides (current == t.route)
                                    ) {
                                        pageStates.SaveableStateProvider(t.route.toString()) {
                                            ScreenHost(vm, onThemeChanged, t.route, nav.depth)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else AnimatedContent(
                contentKey = { it.first },
                // 「这一页 + 它在返回栈第几层」当成换页的状态：层级一变就是一次前进/后退，
                // 判据与理由见上面那段。深度读自 nav.depth（它也是 Compose 的状态，
                // 但读发生在下面的 lambda 里 —— transitionSpec 与内容都是按它求得值的）。
                targetState = current to nav.depth,
                transitionSpec = {
                    val toDepth = targetState.second
                    val fromDepth = initialState.second
                    val sameLevel = toDepth == fromDepth
                    // 这三条里任一条成立就只淡不滑：同层（切 Tab）、路由没变（push 被忽略）、
                    // 新页是一级 Tab（底部那五格是平级，见上面那段注释）
                    val noDirection = sameLevel ||
                        targetState.first == initialState.first ||
                        targetState.first in TAB_ROUTES
                    if (noDirection) {
                        // 切 Tab（平级）：淡 + 轻微缩放。平级之间没有前后可言，
                        // 横滑会让人以为进了一个新页面。
                        val tabEnter = fadeIn(tween(TAB_FADE_MS, easing = FastOutSlowInEasing)) +
                            scaleIn(
                                initialScale = TAB_SCALE_FROM,
                                animationSpec = tween(TAB_FADE_MS, easing = FastOutSlowInEasing)
                            )
                        val tabExit = fadeOut(tween(NAV_EXIT_MS, easing = FastOutSlowInEasing)) +
                            scaleOut(
                                targetScale = TAB_SCALE_FROM,
                                animationSpec = tween(NAV_EXIT_MS, easing = FastOutSlowInEasing)
                            )
                        tabEnter togetherWith tabExit
                    } else {
                        val forward = toDepth > fromDepth
                        val enterSign = if (forward) 1 else -1
                        val exitSign = if (forward) -1 else 1
                        // 「上一级」比「进下一级」**快 40 毫秒**（2026-12-08 用户要求「完善所有动画」）：
                        // 返回是用户已经知道结果的动作，等它慢慢滑完只会显得迟钝；
                        // 进入新页保留原来的从容，两者因此读起来有前后之分。
                        val enterMs = if (forward) NAV_ENTER_MS else NAV_POP_ENTER_MS
                        val exitMs = if (forward) NAV_EXIT_MS else NAV_POP_EXIT_MS
                        // 进出都带一点缩放（0.99 ↔ 1）：只有横滑时两张纸看起来一样大，
                        // 加这一点纵深，用户能看出「新的一页压在上面」还是「底下那页退回去」。
                        val enter = slideInHorizontally(
                            // 除号右边是常量（编译期整数），所以 `it / 8` 是整除，不会得到 0
                            initialOffsetX = { it * enterSign / NAV_ENTER_FRACTION },
                            animationSpec = tween(enterMs, easing = FastOutSlowInEasing)
                        ) + fadeIn(tween(enterMs, easing = FastOutSlowInEasing)) +
                            scaleIn(
                                initialScale = if (forward) NAV_SCALE_FROM else NAV_POP_SCALE_FROM,
                                animationSpec = tween(enterMs, easing = FastOutSlowInEasing)
                            )
                        val exit = slideOutHorizontally(
                            targetOffsetX = { it * exitSign / NAV_EXIT_FRACTION },
                            animationSpec = tween(exitMs, easing = FastOutSlowInEasing)
                        ) + fadeOut(tween(exitMs, easing = FastOutSlowInEasing)) +
                            scaleOut(
                                targetScale = if (forward) NAV_EXIT_SCALE_TO else 0.995f,
                                animationSpec = tween(exitMs, easing = FastOutSlowInEasing)
                            )
                        enter togetherWith exit
                    }
                },
                label = "route"
            ) { step ->
                pageStates.SaveableStateProvider(step.first.toString()) {
                    ScreenHost(vm, onThemeChanged, step.first, step.second)
                }
            }
            // 悬浮导航栏（2026-12-10）：贴在底部、浮在内容上方。
            // 与主栏是**二选一**（主栏那条 AnimatedVisibility 已经排除了 floatNavHere），
            // 所以两条不会同时出现、也不会各出一份系统栏内边距。
            if (floatNavHere) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !WindowInsets.isImeVisible,
                    modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                    enter = androidx.compose.animation.fadeIn(
                        androidx.compose.animation.core.tween(BAR_SLIDE_MS)
                    ),
                    exit = androidx.compose.animation.fadeOut(
                        androidx.compose.animation.core.tween(BAR_SLIDE_MS)
                    )
                ) {
                    FloatNavBar(
                        current = current,
                        items = TABS,
                        onPick = { nav.switchTab(it) }
                    )
                }
            }
            // 软件内悬浮球（2026-12-01 修：必须排在页面之后才画在上面，
            // 原来排在页面之前，被整块盖住 —— 用户看到的「球不显示」就是这个）
            com.haut.assistant.ui.AiBallOverlay(vm)
        }
    }

}

/**
 * 这条五格主导航栏摆不摆，**唯一判据**。
 *
 * 三档：
 * 1. 二级页（`current` 不是 [Route.Tab]）不摆 —— 把纵向空间全给内容；
 * 2. 图书馆那一摊（[Route.Lib] / [Route.LibDetail] / [Route.UnifiedLogin]）不摆 ——
 *    位置让给它自己那条五格子导航（用户 m17354 第 3 项）；
 * 3. 「更多」页（[Route.More]）不摆 —— 那一页自己有一条「功能 / 账号 / 设置」三格子导航栏，
 *    主栏再摆出来就是两栏叠着。三格都算（进「账号」「设置」那一格同样收起）。
 *
 * ⚠️ **这条栏不摆的时候，系统栏（底部手势条 / 三键导航）的内边距就由页面自己那条子栏出**。
 * 所以谁改了这里的判据，必须同时去看 `ui/MoreScreen.kt` 的 `MoreSubBar` ——
 * 它按同一个判据在与否决定 `windowInsets` 传 0 还是用默认值（那条规则写在 `MoreSubBar` 的 KDoc 里）。
 */
internal fun mainBarVisible(current: Route): Boolean {
    // 2026-12-10 修：判据以前是「是不是 Tab」，于是 `Route.Xxt` / `Route.Runs` 这类
    // **声明成 Tab、却不在底部四格名单里**的页也会被当成一级页 —— 底栏照样摆出来
    // （一格都没选中），而页面宿主那边只画 TABS 里的项，结果是整页空白。
    // 现在两处统一按「在不在 TABS 名单里」判。
    if (current !in TAB_ROUTES) return false
    // 2026-12-03 用户要求：**进入工大 AI 就收起底部栏**，把整屏留给对话与输入框，
    // 左上角留一颗「返回上一级（标签页）」—— 退回去的判据在 Nav.lastTab。
        // 2026-12-01 用户要求：**子分页挪到顶部之后，这些页要恢复底部主栏**。
    // 以前的理由（"要露出子栏，两套栏叠一起占地方"）已经不成立 —— 子栏现在在标题栏下面。
    // 图 4 里「更多」页底部空了，就是这个判断把主栏藏了。
    return true
}

/**
 * 「请勿外传」那张说明。
 *
 * 单独抽出来是因为它和首启权限页有**先后关系**：两块都要看的时候弹窗必须盖在最上面
 * （用户 m17354 第 7 项），两条路（权限页那支一与 Scaffold 那支一）都要摆同一个弹窗。
 */
@Composable
private fun NoticeDialog(onDismiss: () -> Unit) {
    AlertDialog(
        // 按返回键或点外面也算看过：他已经见过这句话了，不该再弹第二次
        onDismissRequest = onDismiss,
        title = { Text(NoticeText.TITLE) },
        text = { Text(NoticeText.body()) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(NoticeText.OK) }
        }
    )
}

/**
 * 路由 → 页面。
 *
 * ## 为什么集中在这一个 when 里
 * 页面多了之后最容易出的事是「某个入口指向了一个不存在的页面」——编译器在这里
 * 会直接报 `when` 不穷尽（[Route] 是 sealed interface），少接一个页面编译不过。
 * 如果改成字符串路由（`"course_detail/$id"`），漏接只会在运行时白屏。
 *
 * ## 第二个参数 depth 是给换页动画用的身份
 * 它就是这一页在返回栈里的下标（从 0 数起，见外面 `current to nav.depth`）。
 * 这里**不拿它做任何界面判断**（页面画什么只由 [route] 决定），它只保证
 * 「同一个 Route 换了个层级」这种情况也真的算一次换页 —— 见 [Shell] 里那段注释。
 * 参数留着不用是**故意**的（`@Suppress` 一行写在下面）：它出现在签名里，
 * AnimatedContent 才会把它当成换页状态的一部分。
 */
@Suppress("UNUSED_PARAMETER")
/**
 * 页面外壳：把「要铺满的页」与「正文页」分开（2026-12-10，9.46 / 用户「适配手机/平板」）。
 *
 * 平板与横屏上，正文页在 720dp 宽的列里居中（与 [com.haut.assistant.ui.common.GdPage] 的
 * `maxContentWidth` 同一套尺寸），**一次改动覆盖所有路由** —— 逐个页面去加要改二十几处，
 * 而且以后新加的页一定会漏。
 *
 * 铺满的四个例外不是审美偏好：课表要七列、视频通话与扫码要用满摄像头画面、
 * 图片导出预览要对齐真实比例。
 */
@Composable
private fun ScreenHost(vm: RootViewModel, onThemeChanged: () -> Unit, route: Route, depth: Int) {
    val full = route == Route.Timetable || route == Route.Call ||
        route == Route.QrScan
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize(),
        contentAlignment = androidx.compose.ui.Alignment.TopCenter
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .then(if (full) Modifier.fillMaxSize() else Modifier.widthIn(max = 720.dp).fillMaxHeight())
        ) { ScreenHostInner(vm, onThemeChanged, route, depth) }
    }
}

@Composable
private fun ScreenHostInner(vm: RootViewModel, onThemeChanged: () -> Unit, route: Route, depth: Int) {
    if (BuildConfig.BETA_BUILD && (route == Route.Grab || route == Route.GrabTasks ||
            route == Route.GrabRules || route == Route.Runs || route == Route.Xxt)) {
        BetaBlockedScreen(vm)
        return
    }
    when (val r = route) {
        Route.Home -> ProfileScreen(vm, onThemeChanged)
        Route.Timetable -> TimetableScreen(vm)
        Route.Grab -> GrabScreen(vm)
        // 「教务」不再是底部一格（用户 m14306 把这一格换成了图书馆），入口在「更多」页；
        // 路由本身原样留着，界面与缓存都还是原来那一套。
        Route.Jw -> JwHomeScreen(vm)
        Route.Lib -> LibHomeScreen(vm)
        // 更多页不再有「动态取色」开关（那件事只在设置页里做），所以它不需要主题回调。
        Route.More -> MoreScreen(vm, onBack = { vm.nav.switchTab(Route.Home) })

        Route.Grades -> GradesScreen(vm)
        Route.JwSystem -> JwMenuScreen(vm)
        is Route.InfoDetail -> InfoDetailScreen(vm, r)
        is Route.CourseDetail -> CourseDetailScreen(vm, r)
        is Route.CourseEdit -> CourseEditScreen(vm, r)
        Route.TimeRulePage -> TimeRuleScreen(vm)
        is Route.CourseTime -> CourseTimeScreen(vm, r)
        Route.Reminders -> RemindersScreen(vm)
        Route.GrabTasks -> GrabTasksScreen(vm)
        Route.GrabRules -> GrabRulesScreen(vm)
        Route.NewsWeather -> NewsWeatherScreen(vm)
        Route.CampusInfo -> CampusInfoScreen(vm)
        Route.Unipus -> UnipusScreen(vm)
        Route.Dashboard -> DashboardScreen(vm)
        Route.CampusNet -> CampusNetScreen(vm)
        Route.Fitness -> FitnessCenterScreen(vm)
        Route.Today -> TodayScreen(vm)
        Route.XxtWork -> XxtWorkScreen(vm)
        Route.XxtCourses -> XxtCourseScreen(
            onBack = { vm.nav.back() },
            onLogin = { vm.nav.push(Route.Xxt) }
        )
        Route.FreeRoom -> FreeRoomScreen(vm)
        Route.PhoneBook -> CampusPhoneScreen(vm)
        Route.QrShare -> QrShareScreen(vm)
        Route.AiChat -> AiChatScreen(vm)
        Route.QrScan -> QrScanScreen(vm)
        Route.FileTools -> FileToolsScreen(vm)
        Route.Downloads -> DownloadsScreen(vm)
        // 内嵌的学校网页（2026-12-08）：请假、违纪、体育场地预约。
        // 登录态用两套：haut 那两页喂教务 Cookie，超星那页喂学习通 Cookie。
        Route.SchoolWeb -> SchoolWebScreen(vm)
        Route.ProtocolStatus -> ProtocolStatusScreen(vm)
        Route.Reserve -> ReserveScreen(vm)
        Route.VenueBook -> VenueBookScreen(vm)
        Route.Huyou -> HuyouScreen(vm)
        Route.HuyouHot -> HuyouHotScreen(vm)
        Route.Chsi -> ChsiScreen(vm)
        Route.PickupIdentity -> PickupIdentityScreen(vm)
        Route.Express -> ExpressScreen(vm)
        Route.Takeout -> TakeoutScreen(vm)
        Route.CarrierSms -> CarrierSmsScreen(vm)
        Route.Itest -> ItestScreen(vm)
        Route.SearchAgg -> SearchAggScreen(vm)
        Route.InfoCenter -> InfoCenterScreen(vm)
        Route.Weather -> WeatherScreen(vm)
        Route.PortalHome -> PortalScreen(vm)
        Route.InfoDisclosure -> InfoDisclosureScreen(vm)
        Route.XgxtProfile -> XgxtProfileScreen(vm)
        Route.Tiku -> TikuScreen(vm)
        is Route.WebEmbed -> {
            val page = com.haut.assistant.campus.XgxtPages.of(r.key)
            if (page == null) {
                // 认不出的 key 不该被 push 进来；真发生了就退回去，别显示一张白页
                androidx.compose.runtime.LaunchedEffect(Unit) { vm.nav.back() }
            } else {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val cookies = androidx.compose.runtime.remember(page.key) {
                    if (page.needJwCookie) {
                        runCatching {
                            vm.sessions.session(vm.ui.accountId)?.cookieJar?.allCookieHeader().orEmpty()
                        }.getOrDefault("")
                    } else if (!page.sendXxtCookie) {
                        // 学习平台那三家不是超星的站：一个 Cookie 都不带（见 Page.sendXxtCookie）
                        ""
                    } else {
                        // 学习通：拿第一个已登录账号的会话头（`_uid=..; fid=..; uf=..`）
                        runCatching {
                            val list = com.haut.assistant.xxt.XxtAccountStore.list(ctx)
                            val uname = list.firstOrNull()?.uname.orEmpty()
                            if (uname.isBlank()) "" else
                                com.haut.assistant.xxt.XxtAccountStore.session(ctx, uname)?.header.orEmpty()
                        }.getOrDefault("")
                    }
                }
                // 原生协议层（2026-12-08 用户要求）：先按学工系统自己的接口读，
                // 读不到才在上面那一页里切官方网页。提交动作只在网页层发生。
                val accountId = vm.ui.accountId
                // 学工四页（请假 / 节假日离校 / 违纪 / 荣誉称号）都走自己的确定性协议客户端，
                // 原生 Compose 画成卡片；其余内嵌页（教务、体育场地预约、学习平台）直接用
                // 官方网页 —— 2026-12-14 之前它们也进 XgxtNativeScreen 去「抓脚本认学工接口」，
                // 永远认不出来，体育场地预约还会弹「学工登录」按钮（那是超星的页）。
                if (!com.haut.assistant.campus.XgxtPages.hasNativeView(page.key)) {
                    EmbeddedWebScreen(page = page, cookieHeader = cookies, onBack = { vm.nav.back() })
                } else XgxtNativeScreen(
                    page = page,
                    cookieHeader = cookies,
                    onBack = { vm.nav.back() },
                    onAutoLogin = {
                        val session = runCatching { vm.sessions.session(accountId) }.getOrNull()
                        val pwd = runCatching { vm.savedPassword(accountId) }.getOrNull()
                        if (session == null) {
                            com.haut.assistant.campus.XgxtCas.Outcome.Bad("还没有登录过教务，先去「我的」登录一次")
                        } else if (pwd.isNullOrBlank()) {
                            com.haut.assistant.campus.XgxtCas.Outcome.Bad("没有保存密码（登录时没勾「记住」），去官方页面登录一次即可")
                        } else {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.haut.assistant.campus.XgxtCas.login(session.studentNo, pwd)
                            }
                        }
                    }
                )
            }
        }

        Route.PlatformStatus -> PlatformStatusScreen(vm)
        Route.UnifiedLogin -> UnifiedLoginScreen(vm)
        Route.Mooc -> MoocScreen(vm)
        Route.Quzhi -> QuzhiScreen(vm)
        Route.AllFiles -> AllFilesScreen(vm)
        Route.LibDue -> LibDueScreen(vm)
        Route.XsPaste -> XsPasteScreen(vm)
        Route.A11yCheck -> A11yCheckScreen(vm)
        Route.Call -> CallScreen(vm)
        Route.Audit -> AuditScreen(vm)
        is Route.FilePreview -> FilePreviewScreen(vm, r.path)
        Route.PermCheck -> PermCheckScreen(vm)
        Route.Accounts -> AccountsScreen(vm)
        Route.Settings -> SettingsScreen(vm, onThemeChanged, root = true)
        // 设置里的单个分类（2026-12-10 拆页）：同一套界面，只画那一段
        is Route.SettingsCat -> when (r.id) {
            "other" -> TransferScreen(vm)
            "debug" -> NetLogScreen(onBack = { vm.nav.back() })
            "about" -> AboutScreen(vm)
            else -> SettingsScreen(vm, onThemeChanged, cat = r.id)
        }
        Route.Permissions -> PermissionIntroScreen(onDone = { vm.nav.back() })
        Route.Theme -> ThemeScreen(vm, onThemeChanged)
        Route.About -> AboutScreen(vm)
        Route.CookiePage -> CookieScreen(vm)
        Route.ProfileDetail -> ProfileDetailScreen(vm)
        Route.Stats -> StatsScreen(vm)
        Route.AllCourses -> AllCoursesScreen(vm)
        Route.Calendar -> CalendarScreen(vm)
        Route.SchoolApps -> SchoolAppsScreen(vm)
        is Route.LibDetail -> LibDetailScreen(vm, r)
        Route.CampusMap -> CampusMapScreen(onBack = { vm.nav.back() })
        // 学号先不在这里预填：水电与教务是两个账号体系，这一页自己记上次用的那个
        // （见 Prefs.wanxiaoSid），用户改过之后也不会被账号切换覆盖。
        Route.Utilities -> UtilitiesScreen(onBack = { vm.nav.back() })
        Route.Xxt -> XxtScreen(vm.nav)
        Route.Xueshi -> XsScreen(vm.nav)
        // 一级页不该有「返回」：栈空时 back() 会直接退出应用，传空操作
        Route.Runs -> RunScreen(onBack = { vm.nav.switchTab(Route.Timetable) })
        Route.Downloader -> DownloaderScreen(onBack = { vm.nav.back() }, onManager = { vm.nav.push(Route.Downloads) })
            Route.RunData -> RunDataScreen(onBack = { vm.nav.back() })
            Route.NetLog -> NetLogScreen(onBack = { vm.nav.back() })
        Route.Pangguai -> PangguaiScreen(onBack = { vm.nav.back() })
        Route.Transfer -> TransferScreen(vm)
    }
}

// 占位页删除记录：19 个路由的页面全部写完了，原来那个 TodoScreen 与
// ui/TodoScreens.kt 占位文件一起删掉 —— 留着会变成「谁也不敢删的死代码」。

/**
 * 悬浮导航栏（2026-12-10，用户要求「底部导航栏支持开关悬浮导航栏」，参考明途助手）。
 *
 * 一颗胶囊浮在内容上方：四格图标 + 文字，选中的那格用 `secondaryContainer` 垫底。
 * 与主栏**二选一**：开着它时主栏不摆（见 Shell 里的 `floatNavHere`），
 * 这样系统栏内边距只由一处出，不会出现两层空白。
 *
 * 位置固定在底部居中，**不做拖动**：明途那颗是可以拖着挪的球，但这里是导航栏，
 * 挪到屏幕中间会挡住内容；固定在拇指够得到的地方更稳。键盘弹起时整条淡出。
 */
/**
 * 悬浮导航栏的开关（2026-12-10）。
 *
 * 单独拎一个对象，是因为拨开关的地方（设置页）与读它的地方（Shell）不在同一棵子树里 ——
 * `remember` 管不到跨页的状态。`ready` 只用来做一次「首次从偏好里读」的兜底，
 * 之后一律以这里为准；写回偏好仍在调用方（设置页）做。
 */
internal object FloatNavPref {
    var on by mutableStateOf(false)
    var ready = false
}

@Composable
private fun FloatNavBar(current: Route, items: List<TabItem>, onPick: (Route.Tab) -> Unit) {
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 12.dp,
        modifier = Modifier
            .padding(bottom = 10.dp)
            .navigationBarsPadding()
            .widthIn(max = 380.dp)
            .semantics { contentDescription = "悬浮导航栏" }
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)
        ) {
            items.forEach { t ->
                val selected = current == t.route
                androidx.compose.foundation.layout.Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                        .then(
                            if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                            else Modifier
                        )
                        .clickable { onPick(t.route) }
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .semantics { this.selected = selected }
                ) {
                    Icon(
                        t.icon,
                        contentDescription = t.label,
                        tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        t.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
