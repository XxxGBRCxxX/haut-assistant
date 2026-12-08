package com.haut.assistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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

/**
 * 秒数 → `3:20` / `1:05:30`（2026-11-20）。
 *
 * 提交要等十来分钟，界面上那行「已用 3:20 / 共 11:20」用它。
 * 满一小时才出现小时位，正常跑步都在一小时内，`11:20` 比 `0:11:20` 好读。
 */
fun mmss(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) {
        h.toString() + ":" + m.toString().padStart(2, '0') + ":" + sec.toString().padStart(2, '0')
    } else {
        m.toString() + ":" + sec.toString().padStart(2, '0')
    }
}

/**
 * **提交时的实时轨迹图**（2026-11-20 用户要求）。
 *
 * ## 它画的是什么
 * 不是「计划要跑的路线」，是**真的已经发给服务端的那些点**。
 * 每批 `uploadRunRecord` 成功之后，那一批的经纬度被追加进来，这里立刻重画一遍 ——
 * 所以用户点完「提交」坐在那儿等十几分钟时，能亲眼看到线一点一点长出来，
 * 而不是盯着一句「正在上传轨迹点 120/336」发呆。
 *
 * ## 为什么单独一层
 * 纯几何（投影、裁剪、比例）抽在 [RunLiveMapMath] 里，能单测；
 * 这里只负责把算好的屏幕坐标画出来。两边不混，改样式不会碰算法。
 *
 * ## 画法
 * - 所有点按包围盒等比缩放到控件里（留 8% 边距，免得贴边看不清）；
 * - **只连真正的相邻点** —— 不闭合、不插值补点，画出来就是服务端收到的样子；
 * - 起点一个空心圈、当前点一个实心点，方便一眼看出「从哪儿出发、跑到哪儿了」。
 */
@Composable
fun RunLiveMap(
    points: List<RunLiveMapMath.LatLng>,
    modifier: Modifier = Modifier,
    /** 是否已经传完（传完把线画粗一点、加个收尾点）。 */
    finished: Boolean = false
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val dotColor = MaterialTheme.colorScheme.tertiary
    val bg = MaterialTheme.colorScheme.surfaceVariant
    val hint = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        if (points.size < 2) {
            Text(
                text = if (points.isEmpty()) "还没开始上传轨迹点" else "已传 1 个点，等第二个点就能连线",
                style = MaterialTheme.typography.bodySmall,
                color = hint
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val pad = 0.08f
                val mapped = RunLiveMapMath.project(
                    points,
                    width = size.width,
                    height = size.height,
                    paddingRatio = pad
                )
                if (mapped.size >= 2) {
                    val path = Path().apply {
                        moveTo(mapped[0].x, mapped[0].y)
                        for (i in 1 until mapped.size) lineTo(mapped[i].x, mapped[i].y)
                    }
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(
                            width = if (finished) 5f else 3f,
                            cap = StrokeCap.Round
                        )
                    )
                    // 起点：空心圈
                    drawCircle(
                        color = lineColor,
                        radius = 5f,
                        center = Offset(mapped[0].x, mapped[0].y),
                        style = Stroke(width = 2f)
                    )
                    // 当前点：实心
                    val last = mapped[mapped.size - 1]
                    drawCircle(
                        color = dotColor,
                        radius = if (finished) 6f else 4.5f,
                        center = Offset(last.x, last.y)
                    )
                }
            }
        }
    }
}

/**
 * 轨迹图的纯几何（**零 android 依赖**，可单测）。
 *
 * 为什么单独拆出来：投影写错的话画出来是一条歪线或一个点，肉眼不一定立刻看出来，
 * 但「所有点挤在中间」「跑出控件边界」「纬度越大反而越靠下」这些都能用固定输入钉住。
 */
object RunLiveMapMath {

    /** 一个经纬度。 */
    data class LatLng(val lat: Double, val lng: Double)

    /** 屏幕坐标。 */
    data class XY(val x: Float, val y: Float)

    /**
     * 把一串经纬度等比投影到 `width × height` 的矩形里。
     *
     * - **等比**：经纬跨度不一样时不拉伸（拉伸会让矩形跑道画成歪的）；
     * - **居中**：算出来的图形摆在中间；
     * - **留边**：`paddingRatio` 是每边留白的比例（0.08 = 每边 8%）；
     * - **y 轴翻转**：纬度越大越靠北，屏幕上越靠上 —— 所以 y 取负方向。
     *
     * 跨度为 0（只有一个点、或所有点重合）时全部落在中心，不除零。
     */
    fun project(
        points: List<LatLng>,
        width: Float,
        height: Float,
        paddingRatio: Float = 0.08f
    ): List<XY> {
        if (points.isEmpty() || width <= 0f || height <= 0f) return emptyList()
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        for (p in points) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lng < minLng) minLng = p.lng
            if (p.lng > maxLng) maxLng = p.lng
        }
        // 经度差要按纬度收敛一下再比（同一度经线在高纬比低纬短），
        // 不然郑州那种纬度上画出来会偏横向压扁一点点。这里只是显示，用 cos(中纬) 够了。
        val cosLat = Math.cos(Math.toRadians((minLat + maxLat) / 2.0)).coerceAtLeast(0.1)
        val spanLng = (maxLng - minLng) * cosLat
        val spanLat = maxLat - minLat
        if (spanLat <= 0.0 && spanLng <= 0.0) {
            val cx = width / 2f
            val cy = height / 2f
            return points.map { XY(cx, cy) }
        }
        val padX = width * paddingRatio.coerceIn(0f, 0.45f)
        val padY = height * paddingRatio.coerceIn(0f, 0.45f)
        val availW = (width - padX * 2f).coerceAtLeast(1f)
        val availH = (height - padY * 2f).coerceAtLeast(1f)
        // 等比：取较小的那个缩放比，两边都装得下
        val scale = if (spanLat <= 0.0) {
            availW / spanLng
        } else if (spanLng <= 0.0) {
            availH / spanLat
        } else {
            minOf(availW / spanLng, availH / spanLat)
        }
        // 实际占用尺寸，用于居中
        val usedW = (spanLng * scale).toFloat()
        val usedH = (spanLat * scale).toFloat()
        val offX = padX + (availW - usedW) / 2f
        val offY = padY + (availH - usedH) / 2f
        return points.map { p ->
            val x = offX + ((p.lng - minLng) * cosLat * scale).toFloat()
            // 纬度越大越靠上 ⇒ 用 (maxLat - lat)
            val y = offY + ((maxLat - p.lat) * scale).toFloat()
            XY(x, y)
        }
    }
}
