package com.haut.assistant.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import com.haut.assistant.ui.theme.GdLook

/**
 * 「磨砂玻璃」那一层外观。**先把它不是什么说清楚，再讲它到底是什么。**
 *
 * ## 一、真毛玻璃为什么在这个工程里做不到
 * 毛玻璃的定义是「把**身后**的东西糊掉、只透出一团颜色」。Compose 里没有这个能力，
 * 三条路都不通。
 *
 * 1. `Modifier.blur()` 糊的是**它自己画出来的内容** —— 它给这个节点挂一层离屏图层，
 *    对图层做一次模糊。给栏加它，栏只会把自己那点底色糊开，身后滚上来的列表
 *    一个字都不会变。这不是取值没调对，是它管不到兄弟节点。
 * 2. 真正能糊背景的是 `RenderEffect` / 窗口模糊（`Window.setBackgroundBlurRadius`
 *    配 `FLAG_BLUR_BEHIND`），那是 Android 12（API 31）起才有的东西，
 *    而且糊的是**窗口背后**（桌面、别的应用）—— 对同一个窗口里互相叠着的两个
 *    控件同样无能为力。本工程 minSdk 26，这一路本来也不够。
 * 3. 顺带把 Compose 自己那条限制记在这里。**`Modifier.blur` 在 API 31 以下会被
 *    直接忽略**（不报错、也不糊）。官方 API 说明的原话是
 *    「only supported on Android 12 and above. Attempts to use this Modifier on older
 *    Android versions will be ignored」。所以就算只拿它做装饰层，同一份代码在
 *    Android 8 与 Android 12 上长得也不一样 —— 这正是本文件**一次都没有调用
 *    `Modifier.blur`** 的原因，而不是我忘了。
 *
 * ## 二、还有一件事让「透出身后内容」在这里无处可谈
 * `Scaffold` 会把内容区垫在顶栏与底栏**之外**（`GdPage` 与 `Shell` 都是先取 `inner`
 * 再 `padding`），所以列表不会从栏底下滚过去，栏底下只有一层页面底色。
 * 就算真有背景模糊，这里也没有可糊的东西。
 *
 * ## 三、那 [gdGlass] 做的是什么
 * 一套**不用模糊也读得成玻璃**的三层配方，API 26 上全部有效。
 *
 * 1. 半透明的底（默认不透明度 [GdGlass.BarAlpha]），让栏与页面底之间不完全断开；
 * 2. 一条 1dp 的描边（`GdLook.Hairline`）。玻璃是有边的，没有边就只是一块色块；
 * 3. 顶部高光渐变（白 [GdGlass.HighlightAlpha] 渐到透明，覆盖上部
 *    [GdGlass.HighlightStop]）—— 这一层是「像玻璃」的主要来源，模拟玻璃受光的那条亮边。
 *
 * 三层都在 [Shape] 之内裁切，所以将来放到圆角面板上也不会溢出圆角。
 *
 * 静止看是一块磨砂玻璃，**但它不随身后内容变化**。文案、界面说明、
 * 提交材料里都不许把它写成「背景模糊」或者「实时毛玻璃」。
 *
 * ## 四、为什么只给两条栏用
 * 全工程只有 `GdPage` 的顶栏与 `Shell` 那条五格主栏调用它，列表里的卡片
 * **一张都没加**。两个原因 —— 半透明底叠在浅色页面上会让每张卡都比纯色卡糊一档，
 * 卡片里的正文对比度跟着掉；而且每张卡都多一层半透明合成，
 * 长列表滚动时是白给的性能开销。层次分明靠的是三级底色的差值
 * （见 `ui/theme/Theme.kt` 里 `surfaceContainer*` 那一组与 `GdLook`），
 * 不是给所有东西都糊一层。
 */
internal object GdGlass {
    /**
     * 栏底的不透明度。留一点透，是为了让栏与页面底看着是同一条色系，
     * 而不是两块拼上去的板。低于 0.88 时白字/深字压在上面就开始掉对比度，
     * 高于 0.97 就等于不透明、这一层白做。
     */
    const val BarAlpha = 0.94f

    /** 顶部高光渐到占栏高多少的地方就没了。 */
    const val HighlightStop = 0.45f

    /** 顶部高光最亮处的白度。再高就成了一条白杠压在标题上。 */
    const val HighlightAlpha = 0.16f
}

/**
 * 给一整条通栏（顶栏、底栏）铺的仿毛玻璃底。实现方式与它**不是**什么，
 * 见本文件顶上那段说明，别只看函数名。
 *
 * [tint] 给一个不透明的色，函数自己按 [alpha] 调淡；要一条渐变底
 * （例如顶栏那条品牌渐变）用 [gdGlassBrush]。
 *
 * @param shape 默认是直角。两条栏都是通栏，通栏做圆角会在屏幕左右上角露出页面底色。
 * @param highlight 传 false 就只有半透明底加描边，没有顶部高光。
 */
@Composable
fun Modifier.gdGlass(
    tint: Color = MaterialTheme.colorScheme.surfaceContainer,
    shape: Shape = RectangleShape,
    alpha: Float = GdGlass.BarAlpha,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    highlight: Boolean = true
): Modifier = gdGlassBrush(
    brush = SolidColor(tint.copy(alpha = alpha)),
    shape = shape,
    borderColor = borderColor,
    highlight = highlight
)

/**
 * 与 [gdGlass] 同一套配方，底由调用方给一条 [Brush]（顶栏的品牌渐变走这一支）。
 * 渐变里自带的不透明度由调用方决定，这里不再乘一次。
 *
 * @param highlightAlpha 顶部高光的白度。压深色底时想更亮一点就往上给，
 *   但不要超过 0.25 —— 那时标题字的对比度会被高光吃掉一截。
 */
@Composable
fun Modifier.gdGlassBrush(
    brush: Brush,
    shape: Shape = RectangleShape,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    highlight: Boolean = true,
    highlightAlpha: Float = GdGlass.HighlightAlpha
): Modifier {
    val highlightBrush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = highlightAlpha),
        GdGlass.HighlightStop to Color.Transparent
    )
    return this
        .clip(shape)
        .background(brush)
        .then(if (highlight) Modifier.background(highlightBrush) else Modifier)
        .border(GdLook.Hairline, borderColor, shape)
}
