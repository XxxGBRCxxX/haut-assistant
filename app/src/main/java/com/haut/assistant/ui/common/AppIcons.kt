package com.haut.assistant.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * **本工程自己画的矢量图标**（2026-11-30 用户要求「图标换成 SVG」）。
 *
 * ## 为什么不用 material-icons-extended
 * 那个包为了几十个图标要多打进 1 MB 左右；工程里真正缺的只有「麦克风」这一颗
 * （core 集里没有），其余 core 里都有。所以这里只手画缺的几颗，
 * 坐标按 24×24 视口、2px 线宽画，颜色由调用方的 `tint` 决定（`Color.Black` 只是占位）。
 *
 * ## 画法约定
 * - 一律 `stroke`（描边）而不是 `fill`：细线在深色主题下更像 DeepSeek 那套；
 * - `defaultWidth/Height = 24.dp`，`viewportWidth/Height = 24f`，缩放不糊；
 * - 每颗都有 `name`，方便无障碍与日志里认。
 */
object AppIcons {

    /** 麦克风：胶囊 + 底座 + 支杆。 */
    val Mic: ImageVector by lazy {
        ImageVector.Builder(
            name = "Mic", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                // 胶囊
                moveTo(12f, 3f)
                curveTo(10.3f, 3f, 9f, 4.3f, 9f, 6f)
                lineTo(9f, 12f)
                curveTo(9f, 13.7f, 10.3f, 15f, 12f, 15f)
                curveTo(13.7f, 15f, 15f, 13.7f, 15f, 12f)
                lineTo(15f, 6f)
                curveTo(15f, 4.3f, 13.7f, 3f, 12f, 3f)
                close()
                // 底座弧
                moveTo(5f, 11f)
                curveTo(5f, 15f, 8f, 18f, 12f, 18f)
                curveTo(16f, 18f, 19f, 15f, 19f, 11f)
                // 支杆
                moveTo(12f, 18f)
                lineTo(12f, 21f)
            }
        }.build()
    }

    /** 发送：向上的箭头。 */
    /** 停止：两根竖条（停止生成那颗按钮用）。 */
    val Stop: ImageVector by lazy {
        ImageVector.Builder(
            name = "Stop", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path {
                moveTo(7.5f, 5f)
                lineTo(10.5f, 5f)
                lineTo(10.5f, 19f)
                lineTo(7.5f, 19f)
                close()
            }
            path {
                moveTo(13.5f, 5f)
                lineTo(16.5f, 5f)
                lineTo(16.5f, 19f)
                lineTo(13.5f, 19f)
                close()
            }
        }.build()
    }

    val SendUp: ImageVector by lazy {
        ImageVector.Builder(
            name = "SendUp", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 20f)
                lineTo(12f, 4f)
                moveTo(5f, 11f)
                lineTo(12f, 4f)
                lineTo(19f, 11f)
            }
        }.build()
    }

    /** 设置：三条滑轨 + 三个滑块（比齿轮好画，也更好认）。 */
    val Sliders: ImageVector by lazy {
        ImageVector.Builder(
            name = "Sliders", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(3f, 6f); lineTo(21f, 6f)
                moveTo(3f, 12f); lineTo(21f, 12f)
                moveTo(3f, 18f); lineTo(21f, 18f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 4f, strokeLineCap = StrokeCap.Round) {
                moveTo(8f, 6f); lineTo(8f, 6f)
                moveTo(15f, 12f); lineTo(15f, 12f)
                moveTo(9f, 18f); lineTo(9f, 18f)
            }
        }.build()
    }

    /** 搜索：放大镜。 */
    val Find: ImageVector by lazy {
        ImageVector.Builder(
            name = "Find", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(11f, 4f)
                curveTo(7.1f, 4f, 4f, 7.1f, 4f, 11f)
                curveTo(4f, 14.9f, 7.1f, 18f, 11f, 18f)
                curveTo(14.9f, 18f, 18f, 14.9f, 18f, 11f)
                curveTo(18f, 7.1f, 14.9f, 4f, 11f, 4f)
                close()
                moveTo(16f, 16f)
                lineTo(20f, 20f)
            }
        }.build()
    }

    /** 菜单：三条横线（会话侧边栏）。 */
    val MenuLines: ImageVector by lazy {
        ImageVector.Builder(
            name = "MenuLines", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(4f, 7f); lineTo(20f, 7f)
                moveTo(4f, 12f); lineTo(20f, 12f)
                moveTo(4f, 17f); lineTo(20f, 17f)
            }
        }.build()
    }

    /** 加号：十字。 */
    val Plus: ImageVector by lazy {
        ImageVector.Builder(
            name = "Plus", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 5f); lineTo(12f, 19f)
                moveTo(5f, 12f); lineTo(19f, 12f)
            }
        }.build()
    }

    /** 暂停：两条竖杠（矢量图，2026-12-01 用户要求「暂停改成 svg 矢量图」）。 */
    val Pause: ImageVector by lazy {
        ImageVector.Builder(
            name = "Pause", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(7f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(7f, 19f); close()
                moveTo(14f, 5f); lineTo(17f, 5f); lineTo(17f, 19f); lineTo(14f, 19f); close()
            }
        }.build()
    }

    /** 继续：实心三角（与暂停成对）。 */
    val Play: ImageVector by lazy {
        ImageVector.Builder(
            name = "Play", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
            }
        }.build()
    }

    /** 联网：地球（经纬十字），给「联网」开关当图标。 */
    val Globe: ImageVector by lazy {
        ImageVector.Builder(
            name = "Globe", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(11f, 3f)
                curveTo(6.6f, 3f, 3f, 6.6f, 3f, 11f)
                curveTo(3f, 15.4f, 6.6f, 19f, 11f, 19f)
                curveTo(15.4f, 19f, 19f, 15.4f, 19f, 11f)
                curveTo(19f, 6.6f, 15.4f, 3f, 11f, 3f)
                close()
                moveTo(3f, 11f); lineTo(19f, 11f)
                moveTo(11f, 3f)
                curveTo(8f, 6f, 8f, 16f, 11f, 19f)
                moveTo(11f, 3f)
                curveTo(14f, 6f, 14f, 16f, 11f, 19f)
            }
        }.build()
    }

    /** 展开/收起（长消息折叠用）：向下/向上箭头。 */
    val ChevronDown: ImageVector by lazy {
        ImageVector.Builder(
            name = "ChevronDown", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
            }
        }.build()
    }
}
