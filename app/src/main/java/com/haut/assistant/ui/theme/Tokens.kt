package com.haut.assistant.ui.theme

import androidx.compose.ui.unit.dp

/**
 * 界面尺寸与节奏的唯一来源（**新代码一律从这里取，别再就地写数字**）。
 *
 * 为什么要有这一份：这一版要按 Magisk / LSPosed 那种「紧凑、等距、克制」的观感重排整页，
 * 如果每个页面各自写 `padding(14.dp)`、`RoundedCornerShape(20.dp)`，重排到第三页就会出现
 * 13/14/16 三种间距、12/20/24 三种圆角 —— 一眼看得出是拼起来的。把数字收在这里之后，
 * 「再紧凑一点」只是改这几个常量，不用满工程搜 `dp`。
 *
 * 取名沿用 Magisk 那套 `s1…s6` 的梯子（4 的倍数）。**不用 8 的倍数**：手机上一行
 * 「标题 + 说明 + 值」用 16 的间距会显得散，Magisk 那种密度靠的是 4/8/12。
 */
object GdSpace {
    /** 4dp：图标与文字、字号与字号之间那一线。 */
    val s1 = 4.dp

    /** 8dp：同一行里两块内容之间。 */
    val s2 = 8.dp

    /** 12dp：一张卡片内部的左右留白（Magisk 的分区卡片就是这个密度）。 */
    val s3 = 12.dp

    /** 16dp：页面左右留白、卡片之间。 */
    val s4 = 16.dp

    /** 24dp：大分区之间、页尾。 */
    val s6 = 24.dp

    /** 列表行的固定高度。固定而不是 wrap：一列行高忽高忽低，滑动时会「跳」。 */
    val rowHeight = 64.dp

    /** 行首图标的尺寸。 */
    val iconSize = 24.dp

    /** 可点区域的最小高度（手指够得着，也是 Material 的下限）。 */
    val touchMin = 44.dp

    /** 输入框高度。 */
    val fieldHeight = 52.dp
}

/**
 * 圆角。**卡片 12、弹窗 20、输入框 10** —— 三档而不是一档：
 * 卡片太圆会像按钮，弹窗太方会像系统原生弹框，输入框跟卡片同圆角又会让人以为整块能点。
 */
object GdRadius {
    val card = 12.dp
    val dialog = 20.dp
    val field = 10.dp

    /** 对话气泡：比卡片圆一点、比弹窗方一点，两边都不至于像按钮。 */
    val bubble = 16.dp

    /** 小徽标（「新」「实验」这种）用的胶囊圆角。 */
    val pill = 999.dp
}

/**
 * 动效时长（毫秒）。Magisk 的观感来自「快，但不闪」：
 * 120 用于按下/抬起这类反馈，220 用于页面内元素出现，320 只给整页切换。
 *
 * **超过 320 的动效在这个 App 里一律不要**：用户按了没反应会再按一次，比动效好看重要。
 */
object GdMotion {
    const val DUR_FAST = 120
    const val DUR_BASE = 220
    const val DUR_SLOW = 320

    /** 按下时缩到多少（画在绘制层，不动布局）。 */
    const val PRESS_SCALE = 0.97f
}

/** 内容区的最大宽度：平板 / 折叠屏展开时不让一行文字横跨 1000dp。 */
val GdContentMaxWidth = 720.dp
