package com.haut.assistant.ui.common

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged

/**
 * 给一块内容加「双指缩放 + 单指拖动 + 双击复位」。
 *
 * 用户 2026-10-27 的要求是「跑步轨迹支持缩放」：轨迹预览是一张自绘图，看不清时想放大看细节，
 * 而 Compose 的 Canvas 本身不认手势。这里只做**视图变换**（`graphicsLayer`），
 * 不动内容自己的坐标，所以里面的 [RunTrackView] 一行都不用改。
 *
 * ## 为什么不在内容里做
 * 缩放/平移是「怎么看」而不是「数据是什么」：放在外面既能复用到别的自绘图上，
 * 也不会让自绘逻辑多背一份状态。几何计算全在 [ZoomMath]（纯逻辑，可单测）。
 *
 * @param minScale 最小缩放（0.6 = 缩到六成）
 * @param maxScale 最大缩放
 * @param key 换了一张图就换这个值 —— 缩放与位移跟着复位（否则看新图还是上一张的放大倍数）
 */
@Composable
fun ZoomBox(
    modifier: Modifier = Modifier,
    minScale: Float = 0.6f,
    maxScale: Float = 6f,
    key: Any? = null,
    content: @Composable () -> Unit
) {
    var scale by remember(key) { mutableFloatStateOf(1f) }
    var offset by remember(key) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { size = Offset(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(key, minScale, maxScale) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val next = ZoomMath.clampScale(scale * zoom, minScale, maxScale)
                    // 以手指中心为锚点缩放：先把原来的平移按比例放大，再按「手在哪儿」修正
                    val shifted = ZoomMath.zoomAround(offset, scale, next, centroid - size / 2f)
                    scale = next
                    offset = ZoomMath.clampOffset(shifted + pan, next, size)
                }
            }
            .pointerInput(key) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1.02f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.4f
                    }
                })
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
    ) {
        content()
    }
}
