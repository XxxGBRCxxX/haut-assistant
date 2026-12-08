package com.haut.assistant.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.haut.assistant.run.RunTrack

/**
 * **纯轨迹**预览：只画这一趟跑出来的线，不叠校园地图、不叠围栏。
 *
 * 用户 2026-10-27 的原话：「优化预览图，只显示绘制的轨迹结果/大小，无需带地图」。
 * 原来的 [RunTrackView] 是按校园/城市固定比例画的，一条 400 米的锯齿落在那种视野里
 * 只剩一个小点（现场截图就是「一个十字 + 一个粉点」）。这里改用 [PreviewMath] 的
 * 「按外接框等比铺满」：形状一定撑满画布，尺寸信息写在下面那行字里。
 *
 * 画的东西只有四样：淡网格（当尺子）、轨迹折线、起点（绿）、终点（红）。
 *
 * @param points 轨迹点（按时间顺序）
 * @param height 画布高度
 * @param caption 底部那行说明（调用方给，例如「跨度 400 米 × 380 米 · 343 个点」）
 * @param captionPrefix 说明前的粗体标签，例如「轨迹大小」
 */
@Composable
fun TrackPreview(
    points: List<RunTrack.LatLng>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    caption: String = "",
    captionPrefix: String = "轨迹大小"
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val startColor = MaterialTheme.colorScheme.tertiary
    val endColor = MaterialTheme.colorScheme.error
    val bg = MaterialTheme.colorScheme.surfaceVariant

    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
        ) {
            if (points.size < 2) {
                Text(
                    "还没有轨迹点（至少要有两个）",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            } else {
                Canvas(Modifier.fillMaxWidth().height(height)) {
                    val lats = points.map { it.lat }
                    val lngs = points.map { it.lng }
                    val fit = PreviewMath.fit(lats, lngs, size.width, size.height, padding = 14f) ?: return@Canvas

                    // 网格：只画 4×4，够用来判断比例，不喧宾夺主
                    val stepX = size.width / 4f
                    val stepY = size.height / 4f
                    for (i in 1..3) {
                        drawLine(gridColor, Offset(stepX * i, 0f), Offset(stepX * i, size.height), 1f)
                        drawLine(gridColor, Offset(0f, stepY * i), Offset(size.width, stepY * i), 1f)
                    }

                    val path = Path()
                    path.moveTo(fit.x(points[0].lng), fit.y(points[0].lat))
                    for (i in 1 until points.size) {
                        path.lineTo(fit.x(points[i].lng), fit.y(points[i].lat))
                    }
                    drawPath(path, lineColor, style = Stroke(width = 3.2f, cap = StrokeCap.Round))

                    val first = points.first()
                    val last = points.last()
                    drawCircle(startColor, radius = 6f, center = Offset(fit.x(first.lng), fit.y(first.lat)))
                    drawCircle(endColor, radius = 6f, center = Offset(fit.x(last.lng), fit.y(last.lat)))
                }
            }
        }
        if (caption.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                captionPrefix + "：" + caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
