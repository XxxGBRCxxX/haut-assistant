package com.haut.assistant.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.haut.assistant.run.CampusMap
import com.haut.assistant.run.RunTrack

/**
 * 跑步轨迹预览：把经纬度序列画成一条折线，底下垫一层经纬网格当「底图」。
 *
 * ## 为什么不用真地图
 *
 * 项目里没有地图 SDK（引了要多几十 MB，还要配 key）。
 * 而这里**只需要看形状**——绕没绕圈、有没有漏点、起点终点在不在一块儿。
 * 所以画的是「相对形状 + 经纬网格 + 比例尺」，不是地理底图。
 *
 * **界面上写清楚这一点**，别让人以为这是真地图。
 *
 * ## 坐标系
 *
 * 纬度高、经度低的东西，屏幕上是「上北下南」——所以 y 要按纬度**反向**映射。
 * 1 度纬度 ≈ 111.32 km；1 度经度要乘 cos(纬度)。
 */
@Composable
fun RunTrackView(
    points: List<RunTrack.LatLng>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    caption: String = "",
    checkpoints: List<RunTrack.LatLng> = emptyList(),
    showCampus: Boolean = true,
    fence: List<RunTrack.LatLng> = emptyList()
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val startColor = MaterialTheme.colorScheme.tertiary
    val endColor = MaterialTheme.colorScheme.error
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val roadColor = MaterialTheme.colorScheme.outline
    val pathColor = MaterialTheme.colorScheme.outlineVariant
    val blockColor = MaterialTheme.colorScheme.surfaceVariant
    val cpColor = MaterialTheme.colorScheme.secondary
    val fenceColor = MaterialTheme.colorScheme.primary

    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
        ) {
            if (points.size < 2) {
                // 少于两个点画不成线，如实说，别画个空白框让人猜
                Text(
                    text = "还没有轨迹点（至少要有两个才能画线）",
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColor,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                Canvas(modifier = Modifier.fillMaxWidth().height(height)) {
                    val w = size.width
                    val h = size.height
                    val pad = 14f

                    // ── 换算成「以米为单位」的相对坐标 ──
                    val lat0 = points.first().lat
                    val mPerLat = 111320.0
                    val mPerLng = 111320.0 * Math.cos(Math.toRadians(lat0))

                    fun toM(q: RunTrack.LatLng): Pair<Double, Double> =
                        Pair((q.lng - points.first().lng) * mPerLng, (q.lat - lat0) * mPerLat)

                    // 边界先按轨迹取，再把路网和打卡点并进来 ——
                    // 否则轨迹很小的时候，底图会整个跑到画布外面
                    var minX = Double.MAX_VALUE
                    var maxX = -Double.MAX_VALUE
                    var minY = Double.MAX_VALUE
                    var maxY = -Double.MAX_VALUE
                    fun take(x: Double, y: Double) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }

                    for (q in points) {
                        val (x, y) = toM(q)
                        take(x, y)
                    }
                    if (showCampus) {
                        for (r in CampusMap.roads) for (q in r.pts) { val (x, y) = toM(q); take(x, y) }
                        for (b in CampusMap.blocks) for (q in b.outline) { val (x, y) = toM(q); take(x, y) }
                    }
                    for (q in checkpoints) { val (x, y) = toM(q); take(x, y) }
                    for (q in fence) { val (x, y) = toM(q); take(x, y) }

                    val spanX = (maxX - minX).coerceAtLeast(1.0)
                    val spanY = (maxY - minY).coerceAtLeast(1.0)
                    // 等比缩放：取两个方向里更「挤」的那个，保证形状不变形
                    val scale = minOf((w - pad * 2) / spanX, (h - pad * 2) / spanY).toFloat()
                    val offX = (w - spanX * scale) / 2f
                    val offY = (h - spanY * scale) / 2f

                    fun sx(x: Double): Float = (offX + (x - minX) * scale).toFloat()
                    // y 反向：纬度大的在上面
                    fun sy(y: Double): Float = (h - offY - (y - minY) * scale).toFloat()

                    fun px(q: RunTrack.LatLng): Offset {
                        val (x, y) = toM(q)
                        return Offset(sx(x), sy(y))
                    }

                    // ── 0) 真实围栏（最底下，虚线框）──
                    //
                    // 这是闪动服务端下发的多边形，不是我们画的 ——
                    // 轨迹出了这个框，机审会判「不在围栏内」。
                    if (fence.size >= 3) {
                        val fp = Path()
                        val f0 = px(fence.first())
                        fp.moveTo(f0.x, f0.y)
                        for (k in 1 until fence.size) {
                            val o = px(fence[k])
                            fp.lineTo(o.x, o.y)
                        }
                        fp.close()
                        drawPath(
                            fp, fenceColor,
                            style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
                            alpha = 0.75f
                        )
                    }

                    // ── 1) 校园简化路网（垫在最下面）──
                    if (showCampus) {
                        // 建筑块：淡淡的一块底，能看出「这是操场 / 那是教学楼」
                        for (b in CampusMap.blocks) {
                            if (b.outline.size < 3) continue
                            val poly = Path()
                            val first = px(b.outline.first())
                            poly.moveTo(first.x, first.y)
                            for (k in 1 until b.outline.size) {
                                val o = px(b.outline[k])
                                poly.lineTo(o.x, o.y)
                            }
                            poly.close()
                            drawPath(poly, blockColor, alpha = 0.45f)
                        }

                        // 路：主干道粗、支路细
                        for (r in CampusMap.roads) {
                            if (r.pts.size < 2) continue
                            val isMain = r.kind == CampusMap.Kind.MAIN
                            val path = Path()
                            val f = px(r.pts.first())
                            path.moveTo(f.x, f.y)
                            for (k in 1 until r.pts.size) {
                                val o = px(r.pts[k])
                                path.lineTo(o.x, o.y)
                            }
                            drawPath(
                                path,
                                if (isMain) roadColor else pathColor,
                                style = Stroke(width = if (isMain) 2.5f else 1.2f),
                                alpha = if (isMain) 0.55f else 0.4f
                            )
                        }

                        // 出入口：小方块
                        for (g in CampusMap.gates) {
                            val o = px(g.at)
                            drawCircle(labelColor, radius = 2.5f, center = o, alpha = 0.6f)
                        }
                    } else {
                        // 不带校园图时才画经纬网格
                        val grids = 4
                        for (i in 0..grids) {
                            val fx = pad + (w - pad * 2) * i / grids
                            val fy = pad + (h - pad * 2) * i / grids
                            drawLine(gridColor, Offset(fx, pad), Offset(fx, h - pad), strokeWidth = 1f)
                            drawLine(gridColor, Offset(pad, fy), Offset(w - pad, fy), strokeWidth = 1f)
                        }
                    }

                    // ── 2) 轨迹 ──
                    val xsv = DoubleArray(points.size)
                    val ysv = DoubleArray(points.size)
                    for (i in points.indices) {
                        val (x, y) = toM(points[i])
                        xsv[i] = x
                        ysv[i] = y
                    }
                    val path = Path()
                    path.moveTo(sx(xsv[0]), sy(ysv[0]))
                    for (i in 1 until points.size) {
                        path.lineTo(sx(xsv[i]), sy(ysv[i]))
                    }
                    drawPath(path, lineColor, style = Stroke(width = 3f))

                    // ── 3) 打卡点 ──
                    for (c in checkpoints) {
                        val o = px(c)
                        drawCircle(cpColor, radius = 5f, center = o)
                        drawCircle(Color.White, radius = 2f, center = o)
                    }

                    // ── 4) 起点 / 终点 ──
                    drawCircle(startColor, radius = 7f, center = Offset(sx(xsv[0]), sy(ysv[0])))
                    drawCircle(endColor, radius = 7f, center = Offset(sx(xsv.last()), sy(ysv.last())))

                    // ── 5) 比例尺 ──
                    val barM = niceScale(spanX, spanY)
                    val barPx = (barM * scale).toFloat()
                    val bx = pad + 2f
                    val by = h - pad - 2f
                    drawLine(
                        labelColor, Offset(bx, by), Offset(bx + barPx, by),
                        strokeWidth = 2f, alpha = 0.7f
                    )
                    drawLine(labelColor, Offset(bx, by - 3f), Offset(bx, by + 3f), strokeWidth = 2f, alpha = 0.7f)
                    drawLine(
                        labelColor, Offset(bx + barPx, by - 3f), Offset(bx + barPx, by + 3f),
                        strokeWidth = 2f, alpha = 0.7f
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    caption.isNotBlank() -> caption
                    showCampus -> CampusMap.DISCLAIMER
                    else -> "相对形状，不是地理底图"
                },
                style = MaterialTheme.typography.bodySmall,
                color = labelColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (points.size < 2) "" else "${points.size} 个点",
                style = MaterialTheme.typography.bodySmall,
                color = labelColor
            )
        }
    }
}

/** 比例尺取一个「整数」长度：50 / 100 / 200 / 500 … */
private fun niceScale(spanX: Double, spanY: Double): Double {
    val span = maxOf(spanX, spanY)
    val target = span / 4.0
    val pow = Math.pow(10.0, Math.floor(Math.log10(target.coerceAtLeast(1.0))))
    val n = target / pow
    val m = when {
        n < 1.5 -> 1.0
        n < 3.5 -> 2.0
        n < 7.5 -> 5.0
        else -> 10.0
    }
    return m * pow
}

/**
 * 轨迹的几条硬指标，一行一条。
 *
 * 数字都是**从轨迹本身算出来的**（[RunTrack.simulate] 的结果），不是编的。
 * 算不出来的项留空并在界面上说明，不填 0。
 */
@Composable
fun RunTrackStats(
    result: RunTrack.Result?,
    modifier: Modifier = Modifier
) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        if (result == null) {
            Text(
                text = "还没生成轨迹",
                style = MaterialTheme.typography.bodySmall,
                color = labelColor
            )
            return@Column
        }
        val rows = listOf(
            "总距离" to ("%.2f 公里".format(result.distanceM / 1000.0)),
            "总时长" to clockOf(result.durationS),
            "平均配速" to paceOf(result.durationS, result.distanceM),
            "轨迹点" to ("${result.samples.size} 个"),
            "步数" to ("${result.stepCount} 步"),
            "平均步幅" to ("%.2f 米".format(result.strideM)),
            "分段数" to ("${result.paceSegments.size} 段（每段 ${RunTrack.SEGMENT_M.toInt()} 米）")
        )
        for ((k, v) in rows) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(
                    text = k,
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColor,
                    modifier = Modifier.weight(1f)
                )
                Text(text = v, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

internal fun clockOf(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val r = s % 60
    return if (h > 0) "%d 时 %02d 分 %02d 秒".format(h, m, r) else "%d 分 %02d 秒".format(m, r)
}

internal fun paceOf(sec: Int, meters: Double): String {
    if (meters <= 1.0) return "算不出来（距离太短）"
    val perKm = sec / (meters / 1000.0)
    val m = (perKm / 60).toInt()
    val s = (perKm % 60).toInt()
    return "%d 分 %02d 秒 / 公里".format(m, s)
}


