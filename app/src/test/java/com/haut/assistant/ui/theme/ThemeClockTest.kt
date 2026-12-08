package com.haut.assistant.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按时间自动深浅色（2026-11-30）。
 *
 * 边界一眼看不出来对不对：18:59 浅色、19:00 深色、06:59 深色、07:00 浅色。
 * 口径与工作区 qqbot 的「自动」一致（19:00–07:00 算夜里）。
 */
class ThemeClockTest {

    @Test
    fun `晚上七点起是深色`() {
        assertTrue(ThemeClock.darkAt(19))
        assertTrue(ThemeClock.darkAt(21))
        assertTrue(ThemeClock.darkAt(23))
    }

    @Test
    fun `凌晨到七点前仍是深色`() {
        assertTrue(ThemeClock.darkAt(0))
        assertTrue(ThemeClock.darkAt(6))
    }

    @Test
    fun `早上七点起是浅色`() {
        assertFalse(ThemeClock.darkAt(7))
        assertFalse(ThemeClock.darkAt(12))
        assertFalse(ThemeClock.darkAt(18))
    }

    @Test
    fun `边界前后各差一小时`() {
        assertFalse(ThemeClock.darkAt(18))
        assertTrue(ThemeClock.darkAt(19))
        assertTrue(ThemeClock.darkAt(6))
        assertFalse(ThemeClock.darkAt(7))
    }

    @Test
    fun `越界小时按取模算而不崩`() {
        assertTrue(ThemeClock.darkAt(24))    // 24 点 = 0 点 → 深色
        assertFalse(ThemeClock.darkAt(31))   // 31 % 24 = 7 → 浅色
    }

    @Test
    fun `负小时也不崩`() {
        assertTrue(ThemeClock.darkAt(-1))    // -1 % 24 → 23 点，深色
    }

    @Test
    fun `说明那句把时间与规则都写出来`() {
        val line = ThemeClock.lineOf(21)
        assertTrue(line, line.contains("21 点"))
        assertTrue(line, line.contains("深色"))
        assertTrue(line, line.contains("19:00"))
        assertTrue(line, line.contains("07:00"))
    }
}
