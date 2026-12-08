package com.haut.assistant.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

/**
 * 摇杆。拖到哪个方向就往哪走，**松手回中并停下**。
 *
 * ## 为什么不用现成的摇杆库
 *
 * 需求只有一件事：拖动时给出一对 `(dirX, dirY)`，松手回到 (0, 0)。
 * 引一个库要多几十 KB，还得适配它的样式。这里一个 Canvas 就够。
 *
 * ## 输出约定
 *
 * - `dirX` 向右为正，`dirY` **向上为正**（跟用户直觉一致，跟屏幕坐标相反）
 * - 两个值的范围都是 -1..1，推到底就是 1
 * - **松手立刻回调 `onMove(0f, 0f)`** —— 上层靠这个判断「该停了」
 *
 * ## 视觉上为什么画一圈刻度
 *
 * 纯圆看不出「推了多远」。加四个方向的短刻度，用户一眼能看出摇杆头偏离中心多少。
 */
@Composable
fun JoystickPad(
    onMove: (dirX: Float, dirY: Float) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 150.dp,
    enabled: Boolean = true
) {
    val baseColor = MaterialTheme.colorScheme.surfaceVariant
    val rimColor = MaterialTheme.colorScheme.outlineVariant
    val knobColor = if (enabled) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outline
    val tickColor = MaterialTheme.colorScheme.outline

    // 摇杆头相对圆心的偏移，单位是像素；松手回 (0,0)
    var knob by remember { mutableStateOf(Offset.Zero) }
    var radiusPx by remember { mutableStateOf(1f) }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(size)
                .background(baseColor, CircleShape)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectDragGestures(
                        onDragStart = { /* 起手位置不用管，只看相对位移 */ },
                        onDragEnd = {
                            knob = Offset.Zero
                            onMove(0f, 0f)     // 松手 = 停，立刻告诉上层
                        },
                        onDragCancel = {
                            knob = Offset.Zero
                            onMove(0f, 0f)
                        }
                    ) { change, drag ->
                        change.consume()
                        val next = knob + drag
                        val len = sqrt(next.x * next.x + next.y * next.y)
                        // 限制在圆内
                        knob = if (len > radiusPx && radiusPx > 1f) {
                            Offset(next.x / len * radiusPx, next.y / len * radiusPx)
                        } else {
                            next
                        }
                        // 归一化后回调。y 取反 —— 屏幕上往上拖是负 y，但用户想的是「往北」
                        onMove(
                            (knob.x / radiusPx.coerceAtLeast(1f)).coerceIn(-1f, 1f),
                            (-knob.y / radiusPx.coerceAtLeast(1f)).coerceIn(-1f, 1f)
                        )
                    }
                }
        ) {
            Canvas(modifier = Modifier.size(size)) {
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                radiusPx = this.size.width / 2f - 14f

                // 外圈
                drawCircle(rimColor, radius = radiusPx, center = Offset(cx, cy), style = Stroke(2f))

                // 四个方向的短刻度：能看出推了多远
                val tick = 7f
                drawLine(tickColor, Offset(cx, cy - radiusPx), Offset(cx, cy - radiusPx + tick), strokeWidth = 2.5f)
                drawLine(tickColor, Offset(cx, cy + radiusPx), Offset(cx, cy + radiusPx - tick), strokeWidth = 2.5f)
                drawLine(tickColor, Offset(cx - radiusPx, cy), Offset(cx - radiusPx + tick, cy), strokeWidth = 2.5f)
                drawLine(tickColor, Offset(cx + radiusPx, cy), Offset(cx + radiusPx - tick, cy), strokeWidth = 2.5f)

                // 摇杆头
                drawCircle(knobColor, radius = 26f, center = Offset(cx + knob.x, cy + knob.y))
                drawCircle(Color.White.copy(alpha = 0.35f), radius = 9f, center = Offset(cx + knob.x, cy + knob.y))
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = if (enabled) "拖动它走，松手就停" else "先登录闪动才能用",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
