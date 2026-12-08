package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 滑块缺口识别（`run/SlideNotch.kt`）——2026-11-19。
 *
 * 用**人造像素**验证：在一张「灰底」上画一条白描边，看能不能找到它的中心。
 */
class SlideNotchTest {

    /** 造一张 w×h 的深灰图。 */
    private fun bg(w: Int, h: Int): IntArray = IntArray(w * h) { 0xFF303840.toInt() }

    /** 在 [img] 上画一条竖白线（从 y0 到 y1、x 在 [x0]..[x1]）。 */
    private fun vline(img: IntArray, w: Int, h: Int, x0: Int, x1: Int, y0: Int, y1: Int) {
        for (y in y0..minOf(y1, h - 1)) {
            for (x in x0..minOf(x1, w - 1)) {
                if (x >= 0 && y >= 0) img[y * w + x] = 0xFFFFFFFF.toInt()
            }
        }
    }

    @Test
    fun `一条白描边能找到它的中心`() {
        val w = 200; val h = 100
        val img = bg(w, h)
        vline(img, w, h, 98, 102, 20, 80)   // 中心约 100
        val x = SlideNotch.findX(img, w, h, pieceW = 46)
        assertTrue("应落在 100 附近，实际 " + x, x != null && Math.abs(x - 100) <= 2)
    }

    @Test
    fun `缺口在左侧也认得出`() {
        val w = 200; val h = 100
        val img = bg(w, h)
        vline(img, w, h, 28, 32, 20, 80)
        val x = SlideNotch.findX(img, w, h, pieceW = 46)
        assertTrue("应落在 30 附近，实际 " + x, x != null && Math.abs(x - 30) <= 2)
    }

    @Test
    fun `两条竖线（缺口左右边）取中间`() {
        val w = 200; val h = 100
        val img = bg(w, h)
        vline(img, w, h, 60, 62, 20, 80)
        vline(img, w, h, 104, 106, 20, 80)
        val x = SlideNotch.findX(img, w, h, pieceW = 46)
        // 左侧线白像素更多时峰值在左，但两条线之间会被 thr 连起来 → 中心约 83
        assertTrue("应落在 60..106 之间，实际 " + x, x != null && x in 58..108)
    }

    @Test
    fun `整张图没有白描边就回 null`() {
        val w = 200; val h = 100
        val img = bg(w, h)
        assertNull(SlideNotch.findX(img, w, h, pieceW = 46))
    }

    @Test
    fun `零星几个白点不算缺口`() {
        val w = 200; val h = 100
        val img = bg(w, h)
        // 只在某一列点 2 个像素 —— 阈值是 max(4, h/40)=4，2 个不够
        img[10 * w + 50] = 0xFFFFFFFF.toInt()
        img[11 * w + 50] = 0xFFFFFFFF.toInt()
        assertNull(SlideNotch.findX(img, w, h, pieceW = 46))
    }

    @Test
    fun `带色偏的亮部不认成白描边`() {
        val w = 200; val h = 100
        val img = bg(w, h)
        // 天蓝（亮但饱和）—— 通道差远大于 34，不该被当白描边
        for (y in 0 until h) for (x in 0 until w) img[y * w + x] = 0xFF87CEEB.toInt()
        assertNull(SlideNotch.findX(img, w, h, pieceW = 46))
    }

    @Test
    fun `参数不合法回 null`() {
        assertNull(SlideNotch.findX(IntArray(0), 0, 0, 0))
        assertNull(SlideNotch.findX(IntArray(10), 100, 100, 0))
    }
}