package com.haut.assistant.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「只看轨迹」预览的铺满算术（`ui/common/PreviewMath.kt`）。
 *
 * 这一层错了，界面上的表现是「轨迹缩成一个小点」或者「形状被拉扁」——
 * 用户在 2026-10-27 的截图里看到的正是前者（一条 400 米的锯齿落在校园地图比例里只剩一个点）。
 */
class PreviewMathTest {

    private val w = 600f
    private val h = 400f

    @Test
    fun `正方形轨迹铺满且居中`() {
        // 边长 0.001° 的方形（纬度/修正后经度各 0.001）
        val lats = listOf(34.0, 34.001, 34.001, 34.0)
        val lngs = listOf(113.0, 113.0, 113.0 + 0.001 / Math.cos(Math.toRadians(34.0005)), 113.0 + 0.001 / Math.cos(Math.toRadians(34.0005)))
        val fit = PreviewMath.fit(lats, lngs, w, h, padding = 20f)
        assertNotNull(fit)
        fit!!
        val xs = lngs.map { fit.x(it) }
        val ys = lats.map { fit.y(it) }
        val spanX = xs.max() - xs.min()
        val spanY = ys.max() - ys.min()
        // 正方形：横纵应几乎一样长（等比，不拉伸）
        assertEquals(spanX, spanY, 2.0f)
        // 且应当贴着可用区域的上限（400-40=360 是紧的那一边）
        assertEquals(360f, Math.max(spanX, spanY), 3.0f)
        // 居中：左右留白相等
        val left = xs.min() - 0f
        val right = w - xs.max()
        assertEquals(left, right, 3.0f)
    }

    @Test
    fun `细长条保持比例并居中`() {
        // 横向 0.004°、纵向 0.001°：宽是高的 4 倍（经度已按 cos 归一）
        val lat0 = 34.0
        val cos = Math.cos(Math.toRadians(lat0))
        val lats = listOf(lat0, lat0 + 0.001)
        val lngs = listOf(113.0, 113.0 + 0.004 / cos)
        val fit = PreviewMath.fit(lats, lngs, w, h, padding = 20f)!!
        val spanX = Math.abs(fit.x(lngs[1]) - fit.x(lngs[0]))
        val spanY = Math.abs(fit.y(lats[0]) - fit.y(lats[1]))
        assertEquals(4.0f, spanX / spanY, 0.05f)
        // 横向会顶满可用宽度（600-40=560）
        assertEquals(560f, spanX, 3.0f)
        assertTrue("纵向不该超出可用高度", spanY <= 360f + 1f)
    }

    @Test
    fun `只有一个点时不除零也不给 NaN`() {
        val fit = PreviewMath.fit(listOf(34.7), listOf(113.6), w, h)
        assertNotNull(fit)
        fit!!
        assertTrue(fit.x(113.6).isFinite())
        assertTrue(fit.y(34.7).isFinite())
        // 单点应当落在画布中间附近
        assertEquals(w / 2f, fit.x(113.6), 30f)
        assertEquals(h / 2f, fit.y(34.7), 30f)
    }

    @Test
    fun `点是空的或尺寸不合法时回 null`() {
        assertNull(PreviewMath.fit(emptyList(), emptyList(), w, h))
        assertNull(PreviewMath.fit(listOf(34.0), emptyList(), w, h))
        assertNull(PreviewMath.fit(listOf(34.0), listOf(113.0), 0f, h))
        assertNull(PreviewMath.fit(listOf(34.0), listOf(113.0), w, 1f))
    }

    @Test
    fun `NaN 的点被跳过`() {
        val fit = PreviewMath.fit(
            listOf(Double.NaN, 34.0, 34.002),
            listOf(113.0, Double.NaN, 113.002),
            w, h
        )
        assertNotNull(fit)
        assertTrue(fit!!.x(113.0).isFinite())
    }

    @Test
    fun `米与度的换算自洽`() {
        val span = PreviewMath.latSpanOf(1000.0)
        assertEquals(1000.0, PreviewMath.metersOf(span), 1e-6)
        // 经度在北纬 34.8 度上要比纬度长一点（cos 修正）
        val dLat = PreviewMath.latSpanOf(1000.0)
        val dLng = PreviewMath.lngSpanOf(1000.0, 34.8)
        assertTrue("经度跨度应当大于纬度跨度：$dLng vs $dLat", dLng > dLat)
    }

    @Test
    fun `高纬度也不会算出 0 或负的 cos`() {
        val dLng = PreviewMath.lngSpanOf(1000.0, 89.9)
        assertTrue(dLng.isFinite() && dLng > 0)
    }
}
