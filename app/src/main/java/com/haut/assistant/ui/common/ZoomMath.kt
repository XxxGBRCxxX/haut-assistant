package com.haut.assistant.ui.common

import androidx.compose.ui.geometry.Offset

/**
 * 轨迹预览的缩放几何（**纯逻辑**，可单测）。
 *
 * 三个函数各管一件事，界面层（[ZoomBox]）只负责把手指事件喂进来：
 * 1. [clampScale]：缩放夹在上下限之间（同时挡住 0、负数、NaN 这类会把 `graphicsLayer` 弄坏的值）；
 * 2. [zoomAround]：以某个锚点缩放时，平移量怎么跟着改（不然「放大时想看的那块」会跑到屏幕外）；
 * 3. [clampOffset]：平移别把内容拖出视野 —— 放大后最多拖到内容边缘，缩小时不许拖。
 *
 * 为什么单独一个文件：这三个都是「算术」，用 Compose 的单测跑不了（要 UI 环境），
 * 抽出来之后在 JVM 里直接断言，改手势参数时能立刻发现有没有把内容拖丢。
 */
object ZoomMath {

    /** 缩放夹到 `[min, max]`，非有限值一律当 1（拖坏了也别把画面弄成空白）。 */
    fun clampScale(value: Float, min: Float = 0.6f, max: Float = 6f): Float {
        if (!value.isFinite()) return 1f
        val lo = if (min.isFinite() && min > 0f) min else 0.01f
        val hi = if (max.isFinite() && max > lo) max else lo
        return value.coerceIn(lo, hi)
    }

    /**
     * 把缩放从 [oldScale] 变到 [newScale] 时，保持 [anchor]（相对内容中心的偏移）下的那一点不动。
     *
     * 推导：屏幕上某点 `p = center + offset + anchor * scale`，要让 `p` 不变
     * ⇒ `offset' = offset + anchor * (oldScale - newScale)`。
     */
    fun zoomAround(offset: Offset, oldScale: Float, newScale: Float, anchor: Offset): Offset {
        val s0 = if (oldScale.isFinite() && oldScale > 0f) oldScale else 1f
        val s1 = if (newScale.isFinite() && newScale > 0f) newScale else s0
        val k = s0 - s1
        return Offset(offset.x + anchor.x * k, offset.y + anchor.y * k)
    }

    /**
     * 平移夹取：内容放大后允许多拖出 `(scale-1)/2 * size`，缩小时不许拖。
     *
     * @param size 内容在**未缩放**时的尺寸
     */
    fun clampOffset(offset: Offset, scale: Float, size: Offset): Offset {
        val s = if (scale.isFinite() && scale > 0f) scale else 1f
        val slackX = ((s - 1f) / 2f * size.x).coerceAtLeast(0f)
        val slackY = ((s - 1f) / 2f * size.y).coerceAtLeast(0f)
        val x = if (offset.x.isFinite()) offset.x.coerceIn(-slackX, slackX) else 0f
        val y = if (offset.y.isFinite()) offset.y.coerceIn(-slackY, slackY) else 0f
        return Offset(x, y)
    }
}
