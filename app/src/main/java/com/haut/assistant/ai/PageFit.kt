package com.haut.assistant.ai

/**
 * **打印排版**（2026-12-02，D17）：把一张位图等比缩到 A4 的可打印区域里。
 *
 * 只算比例与边距，不碰 Android 的打印 API（那部分在 `ui/common/ImagePrint`）。
 * 纯逻辑，单测钉着「不放大、不裁切、留边」。
 */
object PageFit {

    /** A4 在 72dpi 下的点尺寸（PrintAttributes 用的就是点）。 */
    const val A4_W = 595
    const val A4_H = 842

    /** 四边各留多少点。 */
    const val MARGIN = 36

    /** 可打印区域。 */
    fun area(pageW: Int = A4_W, pageH: Int = A4_H, margin: Int = MARGIN): IntArray {
        val w = (pageW - margin * 2).coerceAtLeast(1)
        val h = (pageH - margin * 2).coerceAtLeast(1)
        return intArrayOf(w, h)
    }

    /**
     * 等比缩放后的尺寸（**只缩不放**：小图不拉大，免得糊）。
     *
     * @return `[w, h]`，已保证不超出打印区
     */
    fun fit(srcW: Int, srcH: Int, pageW: Int = A4_W, pageH: Int = A4_H, margin: Int = MARGIN): IntArray {
        if (srcW <= 0 || srcH <= 0) return intArrayOf(1, 1)
        val a = area(pageW, pageH, margin)
        val scale = minOf(a[0].toFloat() / srcW, a[1].toFloat() / srcH, 1f)
        return intArrayOf(
            (srcW * scale).toInt().coerceAtLeast(1),
            (srcH * scale).toInt().coerceAtLeast(1)
        )
    }

    /** 居中时左上角的偏移。 */
    fun offset(drawW: Int, drawH: Int, pageW: Int = A4_W, pageH: Int = A4_H): IntArray =
        intArrayOf(((pageW - drawW) / 2).coerceAtLeast(0), ((pageH - drawH) / 2).coerceAtLeast(0))
}
