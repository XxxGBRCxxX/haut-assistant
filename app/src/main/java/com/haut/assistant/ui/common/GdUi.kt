package com.haut.assistant.ui.common

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material.icons.filled.Circle
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.Nav
import com.haut.assistant.ui.theme.GdLook

/**
 * 二级页的骨架：顶部返回箭头 + 标题 + 可选的动作按钮。
 *
 * ## 为什么不让每个页面自己写 TopAppBar
 * 三个容易漏的东西：返回箭头的 `contentDescription`（无障碍朗读要用）、
 * 标题的 `maxLines = 1`（长课程名会把标题挤成两行、推歪整页）、
 * 以及一级 Tab 页**不能有返回箭头**（退回哪里？）。集中在这里就不会各写各的。
 *
 * @param onBack 传 null 表示这是根页（不画返回箭头）。这不是「默认值」，
 *   是**必须显式表态**：忘记传的话编译不过，逼调用方想一下这页退不退得回去。
 * @param actions 右上角的动作（刷新、导出、更多）。
 */
/**
 * **页面级「子分页」注入点**（2026-12-01）。
 *
 * 用户要求：子分页（更多 / 图书馆 / 校园跑那几格）要摆在**标题栏下面、居中、单独一行**，
 * 不是压在屏幕最上面（那样会顶进状态栏）。
 *
 * 为什么用 CompositionLocal 而不是给每个页面加参数：`更多` 那一页的三格各自是独立 composable
 * （功能 / 账号 / 设置），它们各自套了一层 [GdPage]。用一个 Local 注入，三格都能自动带上同一条分页，
 * 不用给 `SettingsScreen` 之类的签名动刀。
 */
val LocalSubBar = androidx.compose.runtime.compositionLocalOf<(@Composable () -> Unit)?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GdPage(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    /**
     * **紧凑标题栏**（2026-12-03）：44dp 高、不占一整行 64dp。
     *
     * 用户截了两张课表页：顶部那块蓝色从状态栏一直压到周次条，太高。
     * 紧凑栏把「返回 + 标题 + 动作」压到 44dp，周次条随即顶上来。
     */
    compactBar: Boolean = false,
    /** 紧凑栏的高度（默认 44dp；课表页用 36dp，用户要求再薄一点）。 */
    compactBarHeight: androidx.compose.ui.unit.Dp = 44.dp,
    /**
     * 整条顶栏不画（2026-12-10）。
     *
     * 只有一种用法：**横屏 + 键盘弹起**的对话页 —— 800×360dp 里键盘吃掉两百多 dp，
     * 顶栏那 56dp 正好是「消息区还剩多少」的全部。竖屏、平板都不该打开它。
     */
    hideBar: Boolean = false,
    /**
     * 紧凑栏里**标题左边**的动作（现在只有 AI 页的搜索用）。
     * 放这儿而不是塞进 [actions]，是因为用户要求「搜索框挪到左上角」——
     * 左上角就是返回箭头右边那一格，和右上角的三颗动作分开。
     */
    leadingActions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    // 顶栏是品牌渐变（135°：左上深蓝 #1e40af → 右下亮蓝 #3b82f6），与图标那套渐变同一个色。
    // **深色模式下也不换色**：需求里写明深色模式顶栏保持原渐变、文字与图标保持白色；
    // 这里把内容色显式钉成白色，而不是跟着 colorScheme.onSurface 走，否则深色主题下会变成浅色字压在深蓝上、对比度反而不够。
    // 顶栏跟着**主题色**走（2026-12-03 用户要求「主题色修改包括顶部的蓝色」）：
    // 以前固定 BrandDeep → BrandBright 的蓝渐变，换主色调时顶栏纹丝不动。
    // 现在取 colorScheme.primary（动态取色 / 预设色板都由它决定），文字用 onPrimary。
    // 深色模式（2026-12-10 Phase 7）：顶栏还是蓝的，但把那支蓝**压向页面底色** ——
    // 纯 primary 在深底上是一块发光的蓝板，压到 62% 之后是深海军蓝，白字对比度 8:1 以上。
    // 浅色模式一个字不变。
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.35f
    val barColor = if (darkTheme) {
        androidx.compose.ui.graphics.lerp(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.background,
            0.62f
        )
    } else MaterialTheme.colorScheme.primary
    val onBar = if (darkTheme) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary
    val barBrush = Brush.linearGradient(listOf(barColor, barColor))
    // 顶栏外面再套一层仿毛玻璃（顶部高光加一圈淡白描边），配方与它**不是**真模糊这件事
    // 写在 ui/common/Glass.kt 顶上那段说明里。渐变本身保持不透明 —— 白字压在上面，
    // 掉一点对比度就是可读性问题，这笔账不该拿观感来换。
    Scaffold(
        // 页面底这一级显式写出来（Scaffold 默认值本来就是 background，写出来是为了
        // 三级层次在同一处看得见。页面底 background → 分区标签带 surfaceContainerHigh
        // → 卡片 surfaceContainerHighest，三档的值都在 ui/theme/Theme.kt 里）
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // 标题栏 + （可选）子分页：两行都在 topBar 里，Scaffold 的 inner padding 会把它们一起算进去，
            // 页面内容自然落在第二行下面
            if (hideBar) return@Scaffold
            androidx.compose.foundation.layout.Column {
            if (compactBar) {
                // 紧凑栏：44dp（Material 默认 64dp）。状态栏内边距由 statusBarsPadding 出，
                // 所以总高度 = 状态栏 + 44dp，不会把内容顶下去一大截。
                Row(
                    Modifier.fillMaxWidth()
                        .gdGlassBrush(
                            brush = barBrush,
                            borderColor = onBar.copy(alpha = 0.20f)
                        )
                        .statusBarsPadding()
                        .height(compactBarHeight),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = onBar,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    leadingActions()
                    Text(
                        title,
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                        color = onBar
                    )
                    actions()
                }
            } else {
            TopAppBar(
                modifier = Modifier.gdGlassBrush(
                    brush = barBrush,
                    borderColor = onBar.copy(alpha = 0.20f)
                ),
                // 顶栏压到 56dp（2026-12-10 Phase 6）：Material 默认 64dp，比 LSPosed / Magisk
                // 的大标题栏厚一截，页面内容要往下躲 8dp。标题字号不缩 —— 缩字号省高度
                // 会把「一级页标题」压成「正文」，认不出这是哪一页。
                expandedHeight = 56.dp,
                title = { Text(title, maxLines = 1) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = onBar,
                    navigationIconContentColor = onBar,
                    actionIconContentColor = onBar
                )
            )
            LocalSubBar.current?.let { bar ->
                bar()
                androidx.compose.material3.HorizontalDivider(
                    color = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant
                )
            }
            }
            }
        },
        floatingActionButton = floatingActionButton,
        // 内容区垫一层很淡的渐变，卡片那 86% 的底色才透得出来（见 gdBackdrop 的说明）
        content = { inner ->
            Box(Modifier.fillMaxSize().gdBackdrop()) { content(inner) }
        }
    )
}

/**
 * 页面底色：一层很淡的竖向渐变（2026-12-08 用户要求「参考液态玻璃布局、改成圆角风」）。
 *
 * 为什么必须有这一层 —— 卡片的 `surfaceContainerHighest` 现在是 **86% 不透明**，
 * 底下要是一块纯色，半透明就只是「同样的颜色浅一点」，看不出玻璃；垫一层同色系的
 * 渐变之后，卡片边缘会透出下面那一点点深浅变化，才像一块压在底上的玻璃。
 *
 * 渐变本身很浅（浅色主题从 #E8F0FF 到 #F3F7FF，深色从 #0B101C 到 #121A2A），
 * **不许调重**：这是底，不是背景图。调重了两件事会坏 —— 正文对比度掉、
 * 页面之间的观感差异被拉大（有的页有列表、有的页是白底表单）。
 */
@Composable
fun Modifier.gdBackdrop(): Modifier {
    val bg = MaterialTheme.colorScheme.background
    val dark = bg.luminance() < 0.25f
    val brush = if (dark) {
        Brush.verticalGradient(
            0f to Color(0xFF0B101C),
            0.55f to bg,
            1f to Color(0xFF121A2A)
        )
    } else {
        Brush.verticalGradient(
            0f to Color(0xFFE8F0FF),
            0.55f to bg,
            1f to Color(0xFFF3F7FF)
        )
    }
    return this.background(brush)
}

/**
 * [GdPage] 的简写：返回箭头直接退导航栈。
 *
 * 名字故意不叫 GdPage —— 两个同名的顶层函数在「都有默认参数」时会**产生歧义**
 * （`GdPage(title, onBack)` 这一句编译器分不清是哪一支），那类错误在改动调用点时
 * 才发现，很费时间。分开命名最省事。
 */
@Composable
fun GdBackPage(
    nav: Nav,
    title: String,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    GdPage(title = title, onBack = { nav.back() }, actions = actions, content = content)
}

/**
 * 页面中央的「正在加载」。
 *
 * @param note 加载时的说明文字。**不写「请稍候」这种废话** ——
 *   要写清在等什么（「正在拉课表」），用户才知道值不值得等。
 */
@Composable
fun GdLoading(note: String = "正在加载") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(GdLook.GapL))
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 页面中央的错误提示。
 *
 * ⚠️ **失败路径必须说失败**：这里的文案直接来自网络层的中文 message，
 * 不许在这里替换成「暂无数据」——「拉不到」和「真的没有」是两件事，
 * 用户对前者该重试、对后者该去教务网页确认。
 *
 * @param retry 传 null 表示这种失败重试也没用（如「教务已经不提供这个页面」），
 *   这时不画重试按钮 —— 放一个按了还是错的按钮比没有按钮更糟。
 */
@Composable
fun GdError(message: String, retry: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().padding(GdLook.GapXxl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(GdLook.GapM))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            if (retry != null) {
                Spacer(Modifier.height(GdLook.GapXl))
                OutlinedButton(onClick = retry) { Text("重试") }
            }
        }
    }
}

/**
 * 页面中央的空状态。
 *
 * @param hint 告诉用户**下一步能做什么**，而不是只说「没有数据」。
 *   例如课表页空的时候要提示「先去拉一次教务课表，或者手动加一门课」。
 */
@Composable
fun GdEmpty(title: String, hint: String = "", action: (@Composable () -> Unit)? = null) {
    Box(Modifier.fillMaxSize().padding(GdLook.GapXxl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(GdLook.GapS))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (action != null) {
                Spacer(Modifier.height(GdLook.GapXl))
                action()
            }
        }
    }
}

/**
 * 一行「标签 + 值」。教务信息页和课程详情页里到处是这样的行星。
 *
 * 值用 `weight` 占满剩余宽度并允许换行 —— 教务返回的地址、教师名长短不一，
 * 固定宽度一定会截断。
 */
@Composable
fun GdField(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = GdLook.FieldPadV), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = GdLook.FieldLabelMin)
        )
        Spacer(Modifier.size(GdLook.GapM))
        Text(
            text = value.ifBlank { "—" },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 分节的标题，比正文大一号、带一点顶部间距。
 *
 * 这一批（用户 m09842 第 14 项）起，标题**上方**默认带一条分割线：
 * 一个页面上好几块内容时，光靠字号和颜色分不开「上一块的尾巴」和「下一块的开始」，
 * 一条细线比加粗标题更省地方。放在这里是为了**全工程一致** —— 20 个页面都在用
 * 这个函数，不必各写各的；哪一块确实不该有线（例如紧跟在顶部说明下面）就传
 * `divider = false` 显式表态。
 *
 * 标题**下方**留 8dp（2026-10-16 用户要的「分组头与卡片之间留白一致」）：
 * [GdInfoCard] 自己带 8dp 上边距，两处一样才不会出现「有的标题贴着卡片、
 * 有的空出一大截」。改这个数就是改全工程的分组间距，别在调用点再补 Spacer。
 *
 * ## 这是「三级层次」的第二级（这一批新加的底色）
 * 页面底是第一级、卡片是第三级，这一块夹在中间。以前它是一行裸字加一条细线，
 * 与页面底同一个色，眼睛只看见「有个标题」、看不见「这里另起了一块」。
 * 现在标题自己坐一小条**圆角标签带**（底色取 `surfaceContainerHigh`，
 * 比页面底深一档、比卡片浅一档），三级于是各有各的底色，相邻两级至少差一档明度。
 *
 * 标签带只包住标题本身、不拉通栏，是因为调用点有一半会自己加左右 16dp 的
 * `padding`、另一半不加（列表 `item {}` 里就是通栏）。包住文字的话两种情形都好看，
 * 通栏的底色块在列表里会顶到屏幕边上，反而像画歪了。
 *
 * 分隔线**照旧默认画**（这一批只加底色、不动既有的线，也没有改 `divider` 的语义）——
 * 线是分区的边界，标签带是分区的名字，两样各干一件事。
 *
 * 带子自己有 6dp 上下内边距，所以文字的上下间距要把这 6dp 减掉，
 * 里外相加之后与以前一样，全工程的分组节奏不会因为加了底色而松散。
 *
 * @param divider 是否在标题上方画分割线。默认画。
 */
@Composable
fun GdSection(title: String, modifier: Modifier = Modifier, divider: Boolean = true) {
    Column(modifier.fillMaxWidth()) {
        if (divider) {
            HorizontalDivider(
                modifier = Modifier.padding(top = GdLook.SectionLineGap),
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(
                    top = (if (divider) GdLook.SectionTitleTop else GdLook.SectionTitleTopNoLine) -
                        GdLook.SectionPadV,
                    bottom = GdLook.SectionTitleGap - GdLook.SectionPadV
                )
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(GdLook.RadiusSection)
                )
                .padding(horizontal = GdLook.SectionPadH, vertical = GdLook.SectionPadV)
        )
    }
}

/**
 * 一行可点项：左边标题、右边当前值（可空）、末尾一个箭头。**整行可点**。
 *
 * ## 为什么是全工程共用的
 * 设置页与「更多 → 账号」那一格原来各有一份（`SettingsScreen.LinkRow` 与
 * `MoreScreen` 里那行），搬到一起之后必须只剩一份 —— 两份早晚会长歪
 * （一边 56dp、一边 48dp，同一天里看着就不像同一套界面）。
 *
 * 行高至少 56dp：这是触控目标的下限，比它矮的整行可点控件手指按不准。
 * 上下留白 12dp 与 [GdInfoCardRow] 一致，所以同一张卡里「字段行」「链接行」
 * 「开关行」三种行的高矮是一样的。
 *
 * 箭头只是视觉提示，真正的可点区域是整行。
 *
 * @param value 右侧那点小字（例如「高度敏感」）。空串表示没有。
 */
@Composable
fun GdLinkRow(title: String, value: String = "", onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = GdLook.TouchMin)
            .clickable(onClick = onClick)
            .padding(vertical = GdLook.RowPadV),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        if (value.isNotBlank()) {
            Spacer(Modifier.width(GdLook.GapS))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(GdLook.GapXs))
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 一行开关：左边「标题 + 一段说明」，右边一颗 [Switch]。
 *
 * ## 说明文字为什么允许很长
 * 这一行放的往往是**风险说明**（「记住教务密码」「掉线后自动登录」那两段，
 * 说的是密码存在哪、拿密码反复撞教务会被锁号）。这种话挤成一行省略号就等于
 * 把风险藏起来了，所以**不设 maxLines、也不为了塞下去缩字号**：整段换行显示，
 * 行高自己长上去（`heightIn(min = 56.dp)` 只是下限）。
 *
 * 上下留白 12dp 与 [GdLinkRow] 一致，所以同一张卡里的行高矮一样。
 *
 * @param onCheckedChange 开关拨了之后要做什么（写偏好、通知服务…）。开关自己不存状态，
 *   状态由调用方给 —— 同一个开关两处各存一份就会「拨了又弹回去」。
 * @param enabled 传 false 表示这一项在这台设备上用不了（例如「动态取色」在 Android 12
 *   以下）。这一行照旧画出来并把原因写在说明里，只是拨不动 —— **不藏起来**，
 *   用户看不见会更莫名其妙。
 */
@Composable
fun GdSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = GdLook.TouchMin)
            .padding(vertical = GdLook.RowPadV),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(GdLook.GapXs))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(GdLook.GapM))
        GdSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

/**
 * 一块信息的**圆角长方形卡片**背景（用户 m12006 第 2 项）。
 *
 * ## 为什么要有这个件
 * 校历、成绩、教务信息这些页面以前是「一条信息一行裸字」：一屏十几行、行行等宽，
 * 眼睛分不出哪几行说的是一件事。垫一层卡片底色之后一块信息在视觉上就闭合了 ——
 * 用户提的就是这件事，所以做成全工程共用的件，而不是各页各写一遍。
 *
 * ## 两条用法规矩
 * 1. **一块信息一张卡**：本来成组的（一组学籍字段、一个学期的成绩）合成一张；
 *    条与条之间本就不成组的（一条校历事件、一条栏目）各一张。
 *    **卡里不许再套卡**（已有卡的行不要动，见 `MoreScreen.MoreRow` 那类）。
 * 2. 卡上方的分节标题仍用 [GdSection]，并且要传 `divider = false` ——
 *    卡自己就是边界，再画一条分割线就成了双线。
 *
 * ## 这是「三级层次」的第三级（这一批改的）
 * 原来这张卡只有一层 Material 的默认底色，两个坑叠在一起，卡片根本浮不起来。
 *
 * - `Card` 的默认投影是 **0dp**（`FilledCardTokens.ContainerElevation` 取的是
 *   `ElevationTokens.Level0`，不是想当然的 1dp 或 2dp），所以一张普通 `Card`
 *   连影子都没有；
 * - 默认底色取的是 `surfaceContainerHighest`，而本工程的主题从来没给过这一个角色，
 *   于是落回 Material 基线色板那个**偏紫的** #E6E0E9，压在蓝白色的页面底 #F7F9FC 上
 *   既不亮也不暗，只剩一点串色。
 *
 * 现在三级底色在 `ui/theme/Theme.kt` 里一次调好（浅色主题是页面底 #F7F9FC、
 * 分区标签带 #E9EFF8、卡片 #E3EAF5，深色主题同一思路反着来），这里再把底色、
 * 1px 描边与 2dp 投影显式钉住。钉住还有个好处，将来 Material 版本动了
 * `FilledCardTokens`，这一页也不会跟着换色。
 *
 * 描边与投影两样要一起给 —— 浅色主题里卡片比页面底**深**，只靠明度差会被看成一整块
 * 凹进去的区域，一根细边加一点影子才读得出「浮在页面底之上」。
 *
 * 圆角不写死本地值，走主题的 `Shapes.medium`（= `GdLook.RadiusCard`，14dp），
 * 所以页面里手写的 `Card(...)` 与这里的圆角是同一个数。
 *
 * @param onClick 整张卡可点时才传；不传就是纯展示的底。
 */
@Composable
fun GdInfoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(top = GdLook.CardGap),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = GdLook.CardElevation),
        border = BorderStroke(GdLook.Hairline, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
                .padding(horizontal = GdLook.CardPadH, vertical = GdLook.CardPadV),
            content = content
        )
    }
}

/**
 * 「一行一件事」的卡片：里面是 `Row`，左侧图标、中间标题、右边箭头那一类。
 *
 * 与 [GdInfoCard] 只差里面的容器；要一行里摆字段（标签 + 值）就用 [GdField] 摆在
 * [GdInfoCard] 里，别用这个。
 *
 * 触控高度由 `vertical = 12.dp` 的上下留白撑开，**调用方不要自己再压高度**：
 * 列表项的可点高度是给手指留的，压扁了单手点不准。
 *
 * 底色、描边、投影、圆角与 [GdInfoCard] 逐项相同（同一个 `surfaceContainerHighest`、
 * 同一根 1px 细边、同一档 2dp 投影）—— 一张卡里是「字段行」还是「一行一件事」
 * 只是里面的容器不同，卡本身不该长得不一样。
 *
 * @param onClick 整行可点时才传。
 */
@Composable
fun GdInfoCardRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(top = GdLook.CardGap),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = GdLook.CardElevation),
        border = BorderStroke(GdLook.Hairline, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
                .padding(horizontal = GdLook.CardPadH, vertical = GdLook.RowPadV),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/**
 * 页内子导航栏（分格用）。
 *
 * ## 用法
 *
 * ```
 * var tab by rememberSaveable { mutableStateOf(0) }
 * Column {
 *     Box(Modifier.weight(1f)) { when (tab) { 0 -> ...; 1 -> ... } }
 *     GdSubBar(titles = listOf("登录", "店铺"), icons = listOf(...),
 *              selected = tab, onPick = { tab = it })
 * }
 * ```
 *
 * ## 为什么独立成一个组件
 *
 * 「更多」页原来自己写了一条 `MoreSubBar`，只服务那一页。但「页太长就分格」
 * 是通用需求 —— 每页各抄一份 `NavigationBar + NavigationBarItem` 就是四份重复。
 *
 * @param titles 各格标题，**顺序必须与调用方的下标一一对应**
 * @param icons 同序的图标；给 null 就不画图标（`NavigationBar` 允许）
 * @param selected 当前格的下标
 * @param onPick 点了某一格
 * @param bottomInset 底部要不要留系统栏的空白。页面自己已经有底部栏时传 false
 */
@Composable
fun GdSubBar(
    titles: List<String>,
    icons: List<ImageVector>? = null,
    selected: Int,
    onPick: (Int) -> Unit,
    bottomInset: Boolean = false,
) {
    NavigationBar(
        windowInsets = if (bottomInset) NavigationBarDefaults.windowInsets else WindowInsets(0)
    ) {
        titles.forEachIndexed { i, label ->
            NavigationBarItem(
                selected = selected == i,
                onClick = { onPick(i) },
                icon = {
                    val v = icons?.getOrNull(i)
                    if (v != null) {
                        Icon(imageVector = v, contentDescription = null)
                    } else {
                        // 没给图标就画一个小圆点占位 —— 空着会让 label 往上跳
                        Icon(
                            imageVector = Icons.Filled.Circle,
                            contentDescription = null,
                            modifier = Modifier.size(6.dp)
                        )
                    }
                },
                label = { Text(label) }
            )
        }
    }
}

/**
 * 全工程统一的开关（2026-12-10 深色模式收尾）。
 *
 * 为什么包一层：Material3 的 [Switch] 在深色主题下把「已打开」的圆点画成 `onPrimary`
 * —— 本工程深色主题的 `onPrimary` 是 `#00325B`（深藏蓝），压在一颗亮蓝轨道上就是
 * 「蓝底黑点」，看着像坏了。这里把圆点钉成白色、轨道用主题 primary，
 * 关闭态用 outline + surfaceVariant，深浅两套主题都稳。
 *
 * 参数只留最常用的四个：工程里 48 处调用没有一处传过自定义 colors。
 */
@Composable
fun GdSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    androidx.compose.material3.Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedThumbColor = androidx.compose.ui.graphics.Color.White,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            checkedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            uncheckedBorderColor = androidx.compose.ui.graphics.Color.Transparent
        )
    )
}
