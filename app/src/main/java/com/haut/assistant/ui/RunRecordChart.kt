package com.haut.assistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * 跑步记录的几张图（照官方记录详情页的口径做的）：
 *
 * - [TrackCanvas]  轨迹线（服务端 `pois`）+ 打卡点（`targetPoints`），
 *                  **按段配速染色**（慢=洋红 → 快=蓝，与官方那条色带同向），
 *                  并支持**回放**（`playIndex` 只画到第 N 个点）；
 * - [PaceBars]     每公里配速条（`paceList`）；
 * - [CadenceLine]  步频曲线（`stepList`）。
 *
 * 三条规矩：没数据就直说「服务端没给」，不拿假点凑；坐标只按最小外接框等比缩放，
 * 不假装是地图；数值照原样标，不四舍五入成好看的整数。
 */
@Composable
fun TrackCanvas(
    points: List<Pair<Double, Double>>,
    targets: List<Pair<Double, Double>> = emptyList(),
    /** 与 points 一一对应的时间戳（毫秒）；有它才能算每段速度并染色 */
    times: List<Long> = emptyList(),
    /** 回放：只画到第几个点（小于 0 或超出范围 = 全画） */
    playIndex: Int = -1,
    modifier: Modifier = Modifier,
    height: Int = 220
) {
    val base = MaterialTheme.colorScheme.primary
    val fast = Color(0xFF1565C0)
    val slow = Color(0xFFD81B60)
    val mark = MaterialTheme.colorScheme.tertiary
    val limit = if (playIndex in 0 until points.size) playIndex + 1 else points.size

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (points.size < 2) {
            Text(
                "这条记录没有轨迹点（pois 为空）",
                modifier = Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Canvas(Modifier.fillMaxWidth().height(height.dp).padding(10.dp)) {
                var minLat = Double.MAX_VALUE
                var maxLat = -Double.MAX_VALUE
                var minLng = Double.MAX_VALUE
                var maxLng = -Double.MAX_VALUE
                for ((lat, lng) in points) {
                    if (lat < minLat) minLat = lat
                    if (lat > maxLat) maxLat = lat
                    if (lng < minLng) minLng = lng
                    if (lng > maxLng) maxLng = lng
                }
                val spanLat = (maxLat - minLat).coerceAtLeast(1e-6)
                val spanLng = (maxLng - minLng).coerceAtLeast(1e-6)
                val scale = minOf(size.width / spanLng, size.height / spanLat)
                fun toXY(lat: Double, lng: Double): Offset {
                    val x = ((lng - minLng) * scale).toFloat() + (size.width - (spanLng * scale).toFloat()) / 2f
                    val y = ((maxLat - lat) * scale).toFloat() + (size.height - (spanLat * scale).toFloat()) / 2f
                    return Offset(x, y)
                }

                // 逐段速度：v = 距离/时间，换成秒/公里后线性映射到色带
                val useColor = times.size == points.size
                val segPace = DoubleArray(points.size)
                var minPace = Double.MAX_VALUE
                var maxPace = 0.0
                if (useColor) {
                    for (i in 1 until points.size) {
                        val dt = (times[i] - times[i - 1]).coerceAtLeast(1) / 1000.0
                        val mPerDegLat = 111320.0
                        val mPerDegLng = 111320.0 * cos(points[i].first * PI / 180.0)
                        val dy = (points[i].first - points[i - 1].first) * mPerDegLat
                        val dx = (points[i].second - points[i - 1].second) * mPerDegLng
                        val d = hypot(dx, dy)
                        val p = if (d > 0.5) dt / (d / 1000.0) else 0.0
                        segPace[i] = p
                        if (p in 60.0..1200.0) {
                            if (p < minPace) minPace = p
                            if (p > maxPace) maxPace = p
                        }
                    }
                }

                for (i in 1 until limit) {
                    val a = toXY(points[i - 1].first, points[i - 1].second)
                    val b = toXY(points[i].first, points[i].second)
                    val c = if (useColor && maxPace > minPace && segPace[i] > 0) {
                        val t = ((maxPace - segPace[i]) / (maxPace - minPace)).coerceIn(0.0, 1.0)
                        Color(
                            red = (slow.red + (fast.red - slow.red) * t).toFloat(),
                            green = (slow.green + (fast.green - slow.green) * t).toFloat(),
                            blue = (slow.blue + (fast.blue - slow.blue) * t).toFloat(),
                            alpha = 1f
                        )
                    } else base
                    drawLine(c, a, b, strokeWidth = 3.5f, cap = StrokeCap.Round)
                }

                targets.forEach { (lat, lng) ->
                    val p = toXY(lat, lng)
                    drawCircle(Color.White, radius = 7f, center = p)
                    drawCircle(mark, radius = 5f, center = p)
                }
            }
        }
    }
}

/** 每公里配速条：条越短越快（同官方页面「慢—快」那条刻度）。 */
@Composable
fun PaceBars(paceSecPerKm: List<Int>, modifier: Modifier = Modifier) {
    if (paceSecPerKm.isEmpty()) {
        Text(
            "服务端没给分段配速",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val slowest = paceSecPerKm.max().coerceAtLeast(1)
    val fastest = paceSecPerKm.min().coerceAtLeast(1)
    Column(modifier.fillMaxWidth()) {
        paceSecPerKm.forEachIndexed { i, sec ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(22.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(sec.toFloat() / slowest.toFloat())
                            .height(16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                Text(
                    "%d'%02d\"".format(sec / 60, sec % 60) + if (sec == fastest) " 快" else "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(76.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** 步频曲线（每分钟步数）。点少就少画点，不插值。 */
@Composable
fun CadenceLine(cadence: List<Int>, modifier: Modifier = Modifier, height: Int = 120) {
    if (cadence.size < 2) {
        Text(
            "服务端没给分段步频",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val lo = cadence.min().coerceAtLeast(0)
    val hi = cadence.max().coerceAtLeast(lo + 1)
    val color = MaterialTheme.colorScheme.primary
    Column(modifier.fillMaxWidth()) {
        Text(
            "步频 ${cadence.min()}–${cadence.max()} 步/分（${cadence.size} 段）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(height.dp)) {
            val stepX = size.width / (cadence.size - 1).toFloat()
            val path = Path()
            cadence.forEachIndexed { i, v ->
                val x = i * stepX
                val y = size.height - ((v - lo).toFloat() / (hi - lo).toFloat()) * size.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = color, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
        }
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("$lo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("$hi", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
