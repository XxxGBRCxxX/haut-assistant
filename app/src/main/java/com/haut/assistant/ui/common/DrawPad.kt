package com.haut.assistant.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 画板：手指在上面画，得到归一化的触点序列。
 *
 * ## 采样口径
 *
 * 这里**只收集原始触点**（每个 move 事件都收），真正的「1 秒一个点」在
 * [com.haut.assistant.run.RunLive.drawPath] 里做。
 *
 * 为什么分两处：采集要密（否则画快了会丢形状），采样要疏（否则轨迹点太多、
 * 上报时像个机器在抖）。两件事分开，各自好测。
 *
 * ## 坐标约定
 *
 * 输出是 **0..1 的归一化坐标**，`(0,0)` 是画板左上角。
 * 上层再用 [com.haut.assistant.run.RunLive.drawPath] 换算成经纬度。
 */
@Composable
fun DrawPad(
    onStrokeEnd: (samples: List<Triple<Float, Float, Long>>) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    // 当前这一笔的触点：(x 0..1, y 0..1, 时刻 ms)
    val samples = remember { mutableStateListOf<Triple<Float, Float, Long>>() }
    var boxW by remember { mutableStateOf(1f) }
    var boxH by remember { mutableStateOf(1f) }

    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { p ->
                            samples.clear()
                            if (boxW > 1f && boxH > 1f) {
                                samples.add(
                                    Triple(
                                        (p.x / boxW).coerceIn(0f, 1f),
                                        (p.y / boxH).coerceIn(0f, 1f),
                                        System.currentTimeMillis()
                                    )
                                )
                            }
                        },
                        onDragEnd = {
                            // 抬手：把这一笔交给上层
                            if (samples.size >= 2) onStrokeEnd(samples.toList())
                        },
                        onDragCancel = { samples.clear() }
                    ) { change, _ ->
                        change.consume()
                        val p = change.position
                        if (boxW > 1f && boxH > 1f) {
                            samples.add(
                                Triple(
                                    (p.x / boxW).coerceIn(0f, 1f),
                                    (p.y / boxH).coerceIn(0f, 1f),
                                    System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(height)) {
                boxW = size.width
                boxH = size.height

                // 网格：给用户一个比例参照
                val n = 4
                for (i in 0..n) {
                    val fx = size.width * i / n
                    val fy = size.height * i / n
                    drawLine(gridColor, Offset(fx, 0f), Offset(fx, size.height), strokeWidth = 1f)
                    drawLine(gridColor, Offset(0f, fy), Offset(size.width, fy), strokeWidth = 1f)
                }

                // 已画的线
                if (samples.size >= 2) {
                    val path = Path()
                    path.moveTo(samples[0].first * size.width, samples[0].second * size.height)
                    for (i in 1 until samples.size) {
                        path.lineTo(samples[i].first * size.width, samples[i].second * size.height)
                    }
                    drawPath(path, lineColor, style = Stroke(width = 4f))
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "在上面画一条路线，抬手就算画完（每秒只记一个点）",
                style = MaterialTheme.typography.bodySmall,
                color = labelColor,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (samples.size >= 2) "${samples.size} 个触点" else "",
                style = MaterialTheme.typography.bodySmall,
                color = labelColor
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "画的时候不用管点密不密 —— 抬手后只按「每秒一个」采样，" +
                "这样报上去的轨迹密度跟真跑步接近。",
            style = MaterialTheme.typography.bodySmall,
            color = labelColor,
            modifier = Modifier.padding(bottom = 2.dp)
        )
    }
}
