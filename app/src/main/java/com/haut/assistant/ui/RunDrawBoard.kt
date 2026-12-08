package com.haut.assistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * 自定义轨迹画板：用手指在上面写字/画图，抬手得到一串**归一化坐标**。
 *
 * 归一化（0..1）而不是像素：画板多大、手机什么分辨率都不影响结果，
 * 上层拿到点后按「场地外接框」缩放成经纬度即可（见
 * [com.haut.assistant.run.RunTrack.buildShape] 的 `Shape.DRAW` 分支）。
 *
 * 这个组件刻意**不碰任何业务状态**：只回一串点，怎么变成轨迹由调用方决定。
 * 放在独立文件里，是为了不再往 1900 行的 RunScreen 里塞控件（今天崩过四次）。
 *
 * @param onPath 抬手时回调：归一化点列（x、y 都在 0..1，左上为原点）
 */
@Composable
fun RunDrawBoard(
    modifier: Modifier = Modifier,
    height: Int = 260,
    enabled: Boolean = true,
    onPath: (List<Pair<Float, Float>>) -> Unit = {}
) {
    // 当前这一笔（归一化后的点）
    var stroke by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    // 已经画完的笔（只保留最后一笔用于展示，够用且省内存）
    var lastRun by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var boxW by remember { mutableStateOf(1f) }
    var boxH by remember { mutableStateOf(1f) }

    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    boxW = size.width.toFloat().coerceAtLeast(1f)
                    boxH = size.height.toFloat().coerceAtLeast(1f)
                    detectDragGestures(
                        onDragStart = { off ->
                            stroke = listOf(
                                (off.x / boxW).coerceIn(0f, 1f) to (off.y / boxH).coerceIn(0f, 1f)
                            )
                        },
                        onDragEnd = {
                            if (stroke.size >= 2) {
                                lastRun = stroke
                                onPath(stroke)
                            }
                            stroke = emptyList()
                        },
                        onDragCancel = { stroke = emptyList() }
                    ) { change, _ ->
                        change.consume()
                        val off = change.position
                        stroke = stroke + (
                            (off.x / boxW).coerceIn(0f, 1f) to (off.y / boxH).coerceIn(0f, 1f)
                            )
                    }
                }
        ) {
            val color = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(height.dp)) {
                fun pathOf(pts: List<Pair<Float, Float>>): Path {
                    val p = Path()
                    pts.forEachIndexed { i, (nx, ny) ->
                        val x = nx * size.width
                        val y = ny * size.height
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    return p
                }
                if (lastRun.size >= 2) {
                    drawPath(
                        pathOf(lastRun),
                        color = color.copy(alpha = 0.45f),
                        style = Stroke(width = 4f, cap = StrokeCap.Round)
                    )
                }
                if (stroke.size >= 2) {
                    drawPath(
                        pathOf(stroke),
                        color = color,
                        style = Stroke(width = 5f, cap = StrokeCap.Round)
                    )
                }
            }
            if (stroke.isEmpty() && lastRun.isEmpty()) {
                Text(
                    "在这里写字或画图（抬手后下面就能拿去生成）",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = enabled,
                onClick = {
                    stroke = emptyList()
                    lastRun = emptyList()
                    onPath(emptyList())
                }
            ) { Text("清空") }
            Text(
                "点数 " + (if (stroke.isNotEmpty()) stroke.size else lastRun.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 把归一化点列转成经纬度（按场地外接框铺满，留 6% 边距）。给调用方直接用。 */
fun normalizedToLatLng(
    points: List<Pair<Float, Float>>,
    minLat: Double,
    maxLat: Double,
    minLng: Double,
    maxLng: Double,
    pad: Double = 0.06
): List<com.haut.assistant.run.RunTrack.LatLng> {
    if (points.isEmpty()) return emptyList()
    val spanLat = (maxLat - minLat)
    val spanLng = (maxLng - minLng)
    val latLo = minLat + spanLat * pad
    val latHi = maxLat - spanLat * pad
    val lngLo = minLng + spanLng * pad
    val lngHi = maxLng - spanLng * pad
    return points.map { (nx, ny) ->
        // 画板 y 向下为正，纬度向北为正，所以要翻过来
        com.haut.assistant.run.RunTrack.LatLng(
            lat = latHi - (latHi - latLo) * ny,
            lng = lngLo + (lngHi - lngLo) * nx
        )
    }
}
