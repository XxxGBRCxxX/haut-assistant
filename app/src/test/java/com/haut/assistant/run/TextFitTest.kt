package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文字模板的字号自适应（`RunPixelPath.fitTextScale`）。
 *
 * 2026-10-27 的现场：输入「HAUT」生成出来只有半个字 —— 因为字号写死 `sizePx * 0.55`，
 * 四个字母在 320 的画布上量出来约 460 像素宽，左右各被裁掉七十多像素。
 * 这里钉住的是「量多宽就缩多少」，以及几种退化输入不许算出 0 / 负数 / 无穷大。
 */
class TextFitTest {

    @Test
    fun `字太宽时按比例缩小，正好放进留白后的画布`() {
        val canvas = 320f
        val measured = 460f          // "HAUT" 在基准字号下的宽度
        val base = 176f
        val scale = RunPixelPath.fitTextScale(measured, base, canvas, pad = 0.10f)
        val finalWidth = measured * scale
        // 可用宽度 = 320 * 0.8 = 256（左右各留 10%）
        assertTrue("缩放后宽度 " + finalWidth + " 应当不超过 256", finalWidth <= 256f + 0.5f)
        assertTrue("也不该缩得太狠：" + finalWidth, finalWidth > 200f)
    }

    @Test
    fun `字很窄时不会无限放大`() {
        val scale = RunPixelPath.fitTextScale(20f, 176f, 320f)
        assertTrue("缩放过小：" + scale, scale > 0.5f)
        assertTrue("缩放过大（会把短字撑成一堵墙）：" + scale, scale <= 3f)
    }

    @Test
    fun `量不到宽度时回 1，不缩也不崩`() {
        assertEquals(1f, RunPixelPath.fitTextScale(0f, 176f, 320f), 1e-6f)
        assertEquals(1f, RunPixelPath.fitTextScale(-5f, 176f, 320f), 1e-6f)
        assertEquals(1f, RunPixelPath.fitTextScale(Float.NaN, 176f, 320f), 1e-6f)
    }

    @Test
    fun `画布或字号不合法时回 1`() {
        assertEquals(1f, RunPixelPath.fitTextScale(100f, 0f, 320f), 1e-6f)
        assertEquals(1f, RunPixelPath.fitTextScale(100f, 176f, 0f), 1e-6f)
    }

    @Test
    fun `极高极扁的字也被夹住`() {
        val tiny = RunPixelPath.fitTextScale(1e9f, 176f, 320f)
        assertTrue("缩得过头：" + tiny, tiny >= 0.08f)
        val huge = RunPixelPath.fitTextScale(1f, 1f, 320f)
        assertTrue("放得过头：" + huge, huge <= 3f)
    }
}
