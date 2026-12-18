package com.haut.assistant.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.StatsChart
import java.util.Locale

/**
 * 折线图。**自绘，不引任何第三方图表库**（这个工程从头到尾没有图表依赖，也不想为一张图引进来）。
 *
 * ## 为什么不用 Canvas 画文字
 * `drawText` 要 [androidx.compose.ui.text.TextMeasurer]，在这套 Compose 版本上还要处理
 * 实验性注解；一旦版本对不上，编译就红了。所以纵轴刻度用**左边一列 Text**，
 * 横轴标签用**下面一行等宽 Text**，Canvas 只负责参考线、折线、圆点 ——
 * 两边的纵向内边距（[PAD]）对齐之后，刻度文字的中心正好落在那条参考线上。
 *
 * ## 画不出来的情况
 * [StatsChart.isEmptySeries] 为真时**不画坐标轴**，只给一句人话：
 * 空坐标系配上一条贴着底边的直线，会被读成「天天都有课、只是很短」。
 *
 * ## 上课时长按分钟标出来
 * 分钟那条曲线（[StatsChart.UNIT_MINUTES]）在图下面多一行
 * 「每天的上课时长（分钟）：周一 45 分钟 · 今天 90 分钟」。数值直接取曲线上的分钟数
 * （[StatsChart.pointLabel]），不是把小时乘个系数凑出来的。
 *
 * @param height 绘图区高度（不含上下标签）
 * @param accent 折线与圆点的颜色，默认取主题主色
 */
@Composable
fun GdLineChart(
    series: StatsChart.Series,
    modifier: Modifier = Modifier,
    height: Dp = 170.dp,
    accent: Color = MaterialTheme.colorScheme.primary
) {
    val lineColor = accent
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = series.name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = StatsChart.totalText(series),
                style = MaterialTheme.typography.labelLarge,
                color = lineColor
            )
        }
        Spacer(Modifier.height(8.dp))

        if (StatsChart.isEmptySeries(series)) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                    Text(
                        text = emptyHint(series),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val bounds = StatsChart.axisBounds(series.points.map { it.value })
            // 从上到下：Canvas 的 y 轴朝下，所以刻度倒着摆
            val ticks = StatsChart.axisTicks(bounds).reversed()
            val values = series.points.map { it.value }

            Row(Modifier.fillMaxWidth().height(height + PAD * 2)) {
                Column(
                    modifier = Modifier
                        .width(56.dp)
                        .fillMaxHeight()
                        .padding(vertical = PAD),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    for (t in ticks) {
                        Text(
                            text = tickText(t, series.unit),
                            style = MaterialTheme.typography.labelSmall,
                            color = axisColor,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Canvas(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val pad = PAD.toPx()
                    val usableH = size.height - pad * 2
                    val lo = bounds.first
                    val hi = bounds.second
                    val span = (hi - lo).takeIf { it != 0f } ?: 1f
                    val n = values.size
                    val stepX = size.width / n

                    fun yOf(v: Float): Float {
                        val c = v.coerceIn(lo, hi)
                        return pad + usableH * (hi - c) / span
                    }

                    // 参考线（含顶与底）
                    for (i in ticks.indices) {
                        val y = pad + usableH * i / (ticks.size - 1).coerceAtLeast(1)
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    val points = values.mapIndexed { i, v ->
                        Offset(stepX * (i + 0.5f), yOf(v))
                    }

                    if (points.size > 1) {
                        val path = Path()
                        points.forEachIndexed { i, p ->
                            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                        }
                        drawPath(
                            path = path,
                            color = lineColor,
                            style = Stroke(
                                width = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                    // 只有一个点时只画点不画线（一个点连不成线）
                    for (p in points) {
                        drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = p)
                    }
                }
            }

            // 横轴标签：点多的时候隔一个画一个，否则会糊成一片
            val every = if (series.points.size > 8) 2 else 1
            Row(Modifier.fillMaxWidth().padding(start = 64.dp)) {
                series.points.forEachIndexed { i, p ->
                    val show = i % every == 0 || i == series.points.size - 1
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (show) p.label else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = axisColor,
                            maxLines = 1
                        )
                    }
                }
            }
            // 逐点把上课时长写成分钟：「每天的上课时长（分钟）：周一 45 分钟 · 今天 90 分钟」。
            // 为什么不把「45 分钟」画在每个点正上方：这台手机上 7 个点每个只有 40dp 宽，
            // 「270 分钟」那种三位数会被截成「270 分…」；写成图下面这一行，多长的天数都不会被切掉，
            // 而且横轴标签隔一个画一个的时候，这一行仍然把**每一个点**的分钟数写全。
            // 绩点那条不画这一行：纵轴刻度已经是分数，再来一行是重复。
            if (series.unit == StatsChart.UNIT_HOURS) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "每天的上课时长（小时）：${perPointMinutes(series)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = lineColor
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = StatsChart.highlightText(series),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = series.note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (series.points.isNotEmpty()) {
            var open by remember(series.name, series.points.size) { mutableStateOf(false) }
            TextButton(onClick = { open = !open }) {
                Text(if (open) "收起明细" else "看明细")
            }
            if (open) {
                for (p in series.points) {
                    Text(
                        text = p.detail,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/** 上下留白：等于一行小字的半个高度，刻度文字的中心才落得到参考线上 */
private val PAD = 8.dp

/** 空态说清是「没有数据」还是「有数据但都是短课」，**不写「暂无数据」这种等于没说的话** */
private fun emptyHint(series: StatsChart.Series): String = when (series.unit) {
    StatsChart.UNIT_GPA -> "还没有能算出绩点的学期"
    StatsChart.UNIT_FITNESS -> "还没有录入这一项"
    else -> "这几天没有课"
}

/** 纵轴刻度文字。绩点要一位小数（3.0 不能写成 3），分钟是整数 */
private fun tickText(v: Float, unit: String): String {
    if (unit == StatsChart.UNIT_GPA) return String.format(Locale.US, "%.1f", v)
    val i = v.toInt()
    return if (i.toFloat() == v) i.toString() else String.format(Locale.US, "%.1f", v)
}

/**
 * 逐点把上课时长写成分钟：「周一 45 分钟 · 周二 0 分钟 · 今天 90 分钟」。
 *
 * 数值就是曲线上的那个分钟数（[StatsChart.pointLabel]），**一个点都不省**，
 * 所以横轴标签隔一个画一个的时候，这里仍然把每个点的时长写全。
 */
private fun perPointMinutes(series: StatsChart.Series): String {
    val sb = StringBuilder()
    series.points.forEachIndexed { i, p ->
        if (i > 0) sb.append(" · ")
        sb.append(p.label).append(' ').append(StatsChart.pointLabel(series, i))
    }
    return sb.toString()
}
