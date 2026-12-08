package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.60.0：打印排版（D17）——只缩不放、留边、居中。 */
class PageFitTest {

    @Test
    fun `大图按宽缩到可打印区`() {
        val s = PageFit.fit(2000, 1000)
        val a = PageFit.area()
        assertTrue(s[0] <= a[0])
        assertTrue(s[1] <= a[1])
        assertEquals(2.0, s[0].toDouble() / s[1], 0.02)
    }

    @Test
    fun `小图不放大`() {
        val s = PageFit.fit(100, 50)
        assertEquals(100, s[0])
        assertEquals(50, s[1])
    }

    @Test
    fun `竖图按高缩`() {
        val s = PageFit.fit(1000, 4000)
        val a = PageFit.area()
        assertTrue(s[1] <= a[1])
        assertTrue(s[0] < 200)
    }

    @Test
    fun `居中偏移不为负`() {
        val o = PageFit.offset(100, 100)
        assertTrue(o[0] >= 0)
        assertTrue(o[1] >= 0)
        assertEquals((PageFit.A4_W - 100) / 2, o[0])
    }

    @Test
    fun `坏尺寸兜底成 1x1`() {
        val s = PageFit.fit(0, -3)
        assertEquals(1, s[0])
        assertEquals(1, s[1])
    }
}
