package com.haut.assistant.core.time

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `WeekParser.mayOccur` —— 「认不出的周次按会上算」这一条保守判据。
 *
 * 与 [WeekParser.fit] 的分工写在 KDoc 里：排课 / 今天有什么课用它，找空教室不用它。
 * 这一组用例钉的就是那个方向：**只把「确实不上」判成 false**，其余一律 true。
 */
class WeekParserMayOccurTest {

    @Test
    fun `空周次按每周都上`() {
        assertTrue(WeekParser.mayOccur("", 7))
        assertTrue(WeekParser.mayOccur("   ", 1))
    }

    @Test
    fun `解析得出的周次照集合判`() {
        assertTrue(WeekParser.mayOccur("1-16", 9))
        assertFalse(WeekParser.mayOccur("1-8", 9))
        assertTrue(WeekParser.mayOccur("9周,12周,15-17周(单)", 9))
        assertFalse(WeekParser.mayOccur("9周,12周,15-17周(单)", 10))
    }

    @Test
    fun `认不出周次时按会上算`() {
        assertTrue(WeekParser.mayOccur("见通知", 5))
        assertTrue(WeekParser.mayOccur("未安排", 5))
        assertTrue(WeekParser.mayOccur("待定", 12))
    }

    @Test
    fun `不按周次筛时一律会上`() {
        assertTrue(WeekParser.mayOccur("1-8", 0))
        assertTrue(WeekParser.mayOccur("见通知", -1))
    }

    @Test
    fun `与 fit 的三态一一对应`() {
        // YES / UNKNOWN 都是 true，只有 NO 是 false —— 这是这个函数存在的全部理由
        assertEquals(true, WeekParser.mayOccur("1-16", 3))
        assertEquals(true, WeekParser.mayOccur("无", 3))
        assertEquals(false, WeekParser.mayOccur("1-2", 3))
    }
}
