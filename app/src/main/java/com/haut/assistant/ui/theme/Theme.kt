package com.haut.assistant.ui.theme

import androidx.compose.material3.ColorScheme
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 河工大蓝做种子的基线配色。
 * 未开启动态取色（或系统低于 Android 12）时用这套，保证浅色/深色两套都够对比度。
 *
 * 主色与次要色直接取图标那套渐变的两个端点（#1e40af -> #3b82f6），
 * 与 res/values/colors.xml 里的 brand_blue_deep / brand_blue_bright 是同一个色；
 * 顶栏的渐变也用它俩，见 com.haut.assistant.ui.common.GdPage。
 */
internal val BrandDeep = Color(0xFF1E40AF)
internal val BrandBright = Color(0xFF3B82F6)

/**
 * 全工程的圆角、间距、字重**只有这一份**（用户要的现代简约，2026-10-18 这一批）。
 *
 * ## 为什么要收成一份
 * 在这之前 20 个页面各写各的，同一屏里卡片内边距有 10、12、14 三种，
 * 分区标题到卡片的留白有 8、12、16 三种，圆角有默认 12dp 与自己传的 16dp 两种 ——
 * 单看每一页都说得过去，连起来看就像几个人拼的。收到这里之后 [GdShapes] 与
 * [GdTypography] 直接取值，页面通过 `ui/common/GdUi.kt` 的那几个共用件间接用它。
 * 页面里再出现裸的 `8.dp` / `12.dp` 就是漏改，不是风格。
 *
 * ## 取值理由（每个数都不是随手写的）
 * - [RadiusCard] 取 14dp。Material3 默认的 `medium` 是 12dp，抬到 14dp 是为了与
 *   [RadiusSection] 的 10dp 拉开两级 —— 同屏出现分区标签与卡片时能看出是两个层次；
 *   再大（16dp 以上）在 6 英寸屏上会显得软塌塌的，与「层次分明」相反。
 * - [RadiusSmall] 取 6dp（M3 默认 `extraSmall` 是 4dp），输入框与描边按钮用，
 *   4dp 在这个配色下看着像没做圆角。
 * - 间距阶梯 [GapXs] 到 [GapXxl] 取 4 的倍数。Compose 的 dp 到像素要乘屏幕密度，
 *   在 2.75 与 3.0 这两档常见密度上，非 4 倍数的值会落出半个像素的灰边。
 * - [CardPadH] 14dp 与 [CardPadV] 10dp 是 `GdInfoCard` 原来就在用的值，**故意不动** ——
 *   这一批只把散落的字面量收成常量，不趁机换版式，否则 20 个页面会同时换气口，
 *   真机上一次性看不出好坏。
 * - [CardElevation] 取 2dp。1dp 的投影在浅色底上几乎看不见（这正是「卡片浮不起来」
 *   的原因之一），2dp 才读得出层次，而 4dp 以上就成 Material 2 那种厚重卡片了。
 * - [TouchMin] 取 56dp，这是 Android 触控目标的下限，比它矮的整行可点控件单手按不准。
 * - [SectionWeight] 取 SemiBold(600)。分区标题已经有一层比正文深的底色，
 *   字重再重（Bold 700）就是两层强调叠着喊；Medium(500，M3 默认) 又压不住底色。
 */
internal object GdLook {
    // ---- 圆角，与 GdShapes 一一对应 ----
    /** 卡片圆角，对应 `MaterialTheme.shapes.medium`。 */
    val RadiusCard = GdRadius.card

    /** 分区标签与 chips 的圆角，对应 `MaterialTheme.shapes.small`。 */
    val RadiusSection = 10.dp

    /** 输入框那一档，对应 `MaterialTheme.shapes.extraSmall`。 */
    val RadiusSmall = GdRadius.field

    /** 大块与内置卡片，对应 `MaterialTheme.shapes.large`。 */
    val RadiusLarge = 16.dp

    /** 弹窗与底部弹出的那两张，对应 `MaterialTheme.shapes.extraLarge`。 */
    val RadiusDialog = GdRadius.dialog

    // ---- 间距阶梯，4 的倍数 ----
    val GapXs = GdSpace.s1
    val GapS = GdSpace.s2
    val GapM = GdSpace.s3
    val GapL = GdSpace.s4
    val GapXl = 20.dp
    val GapXxl = GdSpace.s6

    // ---- 卡片 ----
    /** 卡片之间的竖直间距，也是卡片自己带的上边距。 */
    val CardGap = 8.dp

    val CardPadH = GdSpace.s3
    val CardPadV = 10.dp

    /** 行式卡片（`GdInfoCardRow` 与设置页那些行）的上下留白。 */
    val RowPadV = GdSpace.s3

    /** 卡片描边与全工程所有细线的宽度。 */
    val Hairline = 1.dp

    /** 卡片投影高度。见类注释里为什么是 2dp。 */
    val CardElevation = 2.dp

    // ---- 分区标题 ----
    /** 分割线之上的留白。 */
    val SectionLineGap = 18.dp

    /** 有分割线时，标题块之上留多少。 */
    val SectionTitleTop = 12.dp

    /** 没有分割线时（紧跟顶部说明的那种）标题块之上留多少。 */
    val SectionTitleTopNoLine = 20.dp

    /** 标题块之下留多少，也就是与下面那张卡片之间的气口。 */
    val SectionTitleGap = 8.dp

    /** 分区标签带自己的内边距。 */
    val SectionPadH = 12.dp
    val SectionPadV = 6.dp

    /** 分区标题的字重与字距。 */
    val SectionWeight = FontWeight.SemiBold
    val SectionLetterSpacing = 0.5.sp

    // ---- 一行「标签 值」 ----
    val FieldPadV = 6.dp

    /** 标签列的最小宽度，比它窄的话四字标签就会折行。 */
    val FieldLabelMin = 84.dp

    /** 触控目标下限。 */
    val TouchMin = 56.dp
}

private val SeedBlue = BrandDeep
private val SeedBlueDark = Color(0xFF9ECBF5)

private val LightColors = lightColorScheme(
    primary = BrandDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4FF),
    onPrimaryContainer = Color(0xFF001C38),
    secondary = BrandBright,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6E7F8),
    onSecondaryContainer = Color(0xFF06203A),
    tertiary = Color(0xFF3F6B4A),
    onTertiary = Color.White,
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE3E8F2),
    onSurfaceVariant = Color(0xFF43474E),
    // ---- 层次的三级底色（浅色主题，页面底最浅、往卡片方向一档比一档深）----
    // 第一级 页面底 = background / surface（#F7F9FC），Scaffold 默认就取它
    // 第二级 分区标签带 = surfaceContainerHigh（#E9EFF8），见 GdUi.kt 的 GdSection
    // 第三级 卡片 = surfaceContainerHighest（#E3EAF5），与 Material 自己的 Card 默认值同一档，
    //        所以页面里手写的 Card(...) 与 GdInfoCard 落的是同一个色，不会一半深一半浅
    // 底下这三档是给「再往里一层」的嵌块留的，本工程当前没有用到，写出来是为了整条阶梯完整
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F7FC),
    surfaceContainer = Color(0xFFEEF2FA),
    surfaceContainerHigh = Color(0xFFE9EFF8),
    surfaceContainerHighest = Color(0xFFE3EAF5).copy(alpha = 0.86f),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD9E0EB),
    // 原来没有覆盖 outline / outlineVariant，取的是 Material 基线色板里的紫灰（#79747E / #CAC4D0），
    // 压在蓝白色的底上会显出一点串色；这两个是照品牌蓝重新调的冷灰
    outline = Color(0xFF737B8C),
    outlineVariant = Color(0xFFC9D2E0),
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = SeedBlueDark,
    onPrimary = Color(0xFF00325B),
    primaryContainer = Color(0xFF00497F),
    onPrimaryContainer = Color(0xFFD3E4FF),
    secondary = Color(0xFFA9C9EA),
    onSecondary = Color(0xFF0B3050),
    secondaryContainer = Color(0xFF2A4767),
    onSecondaryContainer = Color(0xFFD6E7F8),
    tertiary = Color(0xFFA6D3B4),
    onTertiary = Color(0xFF0C3720),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF3A424E),
    onSurfaceVariant = Color(0xFFC3C6CF),
    // ---- 层次的三级底色（深色主题，页面底最深、往卡片方向一档比一档亮）----
    // 深色主题里「浮起来」= 更亮（Material 的高程模型就是这样），所以这条阶梯的方向与浅色相反，
    // 但每一档之间的差值与浅色保持同一量级
    // 第一级 页面底 = background / surface（#111318）
    // 第二级 分区标签带 = surfaceContainerHigh（#212630）
    // 第三级 卡片 = surfaceContainerHighest（#272C37）
    surfaceContainerLowest = Color(0xFF0C0E12),
    surfaceContainerLow = Color(0xFF16191F),
    surfaceContainer = Color(0xFF1C2027),
    surfaceContainerHigh = Color(0xFF212630),
    surfaceContainerHighest = Color(0xFF272C37).copy(alpha = 0.86f),
    surfaceBright = Color(0xFF3A4048),
    surfaceDim = Color(0xFF0B0D10),
    // 同样是照品牌蓝调的冷灰，替掉 Material 基线的 #938F99 / #49454F
    outline = Color(0xFF8B93A1),
    outlineVariant = Color(0xFF39404C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

/**
 * 圆角全工程一套，值都来自 [GdLook]。
 *
 * 为什么必须在这里覆盖 Material 的默认值 —— 不覆盖的话 `Shapes.medium` 是 12dp，
 * 而页面里手写的 `Card(...)` 与 `GdInfoCard` 会各按各的来（有的页面自己传了 shape），
 * 同一屏里出现两种圆角，是最容易被一眼看出来的不统一。
 */
private val GdShapes = Shapes(
    extraSmall = RoundedCornerShape(GdLook.RadiusSmall),
    small = RoundedCornerShape(GdLook.RadiusSection),
    medium = RoundedCornerShape(GdLook.RadiusCard),
    large = RoundedCornerShape(GdLook.RadiusLarge),
    extraLarge = RoundedCornerShape(GdLook.RadiusDialog)
)

/**
 * 字重只调一处 —— 分区标题用的那一档 `titleSmall`。
 *
 * M3 默认是 Medium(500)，这里抬到 SemiBold(600) 并加一点字距，是为了让分区标题
 * 除了「底色比正文深一档」之外还有字重这一层区别。别的档位一律不动 ——
 * 字重是很容易改过头的东西，一页里三处加粗就等于哪儿都没加粗。
 */
private val GdTypographyBase = Typography().let { base ->
    base.copy(
        titleSmall = base.titleSmall.copy(
            fontWeight = GdLook.SectionWeight,
            letterSpacing = GdLook.SectionLetterSpacing
        )
    )
}

/**
 * 按字号倍数缩放整套字体（2026-11-19 用户要求「文字大小修改」）。
 *
 * ## 为什么 fontSize 与 lineHeight 一起缩
 * Material3 每个 TextStyle 都带 `lineHeight`，只改 `fontSize` 会让行高与字号脱钩、
 * 多行文字挤在一起。所以两个按同一倍数缩放。
 *
 * ## 为什么在应用层缩、不改系统字号
 * 系统字号是「设置 → 显示 → 字体大小」的事，改了会与它**叠加**
 * （用户 1.3 × 我们 1.3 = 1.69，界面直接爆）。这里只影响本应用，各页面不用改一行。
 *
 * @param scale 0.90 / 1.00 / 1.15 / 1.30 四档（见 `Prefs.FONT_SCALES`）
 */
private fun typographyOf(scale: Float): Typography {
    val s = scale.coerceIn(0.8f, 1.5f)
    if (Math.abs(s - 1.0f) < 0.001f) return GdTypographyBase
    fun sc(ts: androidx.compose.ui.text.TextStyle) =
        ts.copy(fontSize = ts.fontSize * s, lineHeight = ts.lineHeight * s)
    val b = GdTypographyBase
    return Typography(
        displayLarge = sc(b.displayLarge), displayMedium = sc(b.displayMedium),
        displaySmall = sc(b.displaySmall),
        headlineLarge = sc(b.headlineLarge), headlineMedium = sc(b.headlineMedium),
        headlineSmall = sc(b.headlineSmall),
        titleLarge = sc(b.titleLarge), titleMedium = sc(b.titleMedium),
        titleSmall = sc(b.titleSmall),
        bodyLarge = sc(b.bodyLarge), bodyMedium = sc(b.bodyMedium),
        bodySmall = sc(b.bodySmall),
        labelLarge = sc(b.labelLarge), labelMedium = sc(b.labelMedium),
        labelSmall = sc(b.labelSmall)
    )
}

/**
 * 全局主题。
 *
 * @param darkTheme 深色模式。**传 null = 跟随系统**（默认值就是 null）。
 *   为什么用可空布尔而不是直接给 `isSystemInDarkTheme()` 当默认值：
 *   主题偏好存在 SharedPreferences 里（system / light / dark），而读它、并
 *   决定要不要覆盖系统设置这件事发生在 Composable 之外（见 `MainActivity`）。
 *   用 null 表达「没意见，听系统的」，那边就不用为了拿系统值而进 Composable。
 * @param dynamicColor MD3 动态取色；仅 Android 12+ 生效。
 *   开着的时候整套颜色（含下面那条 `surfaceContainer*` 阶梯）由壁纸生成，
 *   但**三级层次照样成立** —— 动态色板给的 `surfaceContainer*` 本来就是一条
 *   一档一档的色阶，`GdInfoCard` 取其中离页面底最远的那一档、分区标签带取近一档，
 *   互相之间仍然各差一档。真正被跳过的是本文件里那两个手调色板
 *   （[LightColors] / [DarkColors]）。
 */
/**
 * 六种主色调。key 必须与 `Prefs.ACCENT_KEYS` 一一对应。
 *
 * 只给**主色**一个值，其余的（容器色、上面的字色）由 [accentScheme] 算出来 ——
 * 手调六个色 × 四个角色 = 24 个值，改一个忘三个。
 */
val ACCENTS: Map<String, Color> = linkedMapOf(
    "blue" to Color(0xFF3B82F6),
    "green" to Color(0xFF22A05A),
    "purple" to Color(0xFF7C5CE0),
    "orange" to Color(0xFFE88A2A),
    "red" to Color(0xFFE04B4B),
    "teal" to Color(0xFF12A8A0),
    // 2026-11-30 补两种：粉色与石墨（有人不喜欢饱和色，石墨在深色下最耐看）
    "pink" to Color(0xFFD9558A),
    "graphite" to Color(0xFF5A6472),
)

/** sRGB 线性化（WCAG 定义）。 */
private fun linearOf(c: Float): Double {
    val v = c.toDouble()
    return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
}

/** 相对亮度，0 = 黑，1 = 白。 */
private fun luminanceOf(c: Color): Double =
    0.2126 * linearOf(c.red) + 0.7152 * linearOf(c.green) + 0.0722 * linearOf(c.blue)

/**
 * 在 [bg] 上用白字还是黑字。
 *
 * 按 WCAG 对比度算，**不写死白字** —— 黄、青这类亮底上白字看不清。
 * 对比度公式 `(L1 + 0.05) / (L2 + 0.05)`，取高的那个。
 */
private fun onColorFor(bg: Color): Color {
    val lb = luminanceOf(bg)
    val white = (1.0 + 0.05) / (lb + 0.05)
    val black = (lb + 0.05) / (0.0 + 0.05)
    return if (white >= black) Color.White else Color.Black
}

/** 把主色与他/她的容器色混出来（容器更淡，靠 alpha 往底色调）。 */
private fun containerOf(accent: Color, dark: Boolean): Color =
    if (dark) accent.copy(alpha = 0.26f) else accent.copy(alpha = 0.14f)

/**
 * 按主色调造一套色板。
 *
 * **只覆盖四个角色**，其余沿用 [LightColors] / [DarkColors] ——
 * 换强调色不该让整页的灰阶层次也跟着变，那会让人以为换了整个主题。
 *
 * @param accentKey `Prefs.ACCENT_KEYS` 里的某一个；认不出按 `blue`
 * @param dark 深色主题
 * @param amoled 深色时页面底用纯黑（只在 `dark = true` 时有意义）
 */
fun accentScheme(accentKey: String, dark: Boolean, amoled: Boolean = false): ColorScheme {
    val accent = ACCENTS[accentKey] ?: ACCENTS.getValue("blue")
    val base = if (dark) DarkColors else LightColors
    // 深色下把强调色往白里抬 28%（2026-12-10 深色收尾）：
    // #3B82F6 这种饱和蓝压在 #1C2027 的卡上只有 3.6:1，做「查看」「重登」这类
    // 正文链接不合 WCAG AA（4.5:1）。抬完是 #7DA7FA，对比度 5.9:1，色相没变。
    // 浅色模式一个字不动 —— 白底上 3B82F6 是 4.6:1，本来就够。
    val shown = if (dark) androidx.compose.ui.graphics.lerp(accent, Color.White, 0.28f) else accent
    val cont = containerOf(shown, dark)
    return base.copy(
        primary = shown,
        onPrimary = onColorFor(shown),
        primaryContainer = cont,
        onPrimaryContainer = if (dark) shown else accent,
        background = if (dark && amoled) Color(0xFF000000) else base.background,
        surface = if (dark && amoled) Color(0xFF000000) else base.surface,
    )
}

@Composable
fun GongdaTheme(
    darkTheme: Boolean? = null,
    dynamicColor: Boolean = true,
    /** 主色调 key，见 [ACCENTS]。给空串就按 `blue`。 */
    accent: String = "blue",
    /** 字号倍数（2026-11-19）：0.9 / 1.0 / 1.15 / 1.3，见 `Prefs.FONT_SCALES`。 */
    fontScale: Float = 1.0f,
    /** 深色时页面底用纯黑（OLED 省电）。**只在深色下有效**。 */
    amoled: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    // 在 Composable 里才调 isSystemInDarkTheme()，这样系统夜间模式切换时能自动重组
    val dark = darkTheme ?: isSystemInDarkTheme()
    val scheme = when {
        // 动态取色优先级最高：系统给的色板比预设色更贴合壁纸
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        // 否则按选中的主色调造一套（只覆盖 primary 四个角色 + 可选纯黑底）
        else -> accentScheme(accent, dark, amoled)
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = GdShapes,
        typography = typographyOf(fontScale),
        content = content
    )
}
