package com.haut.assistant.xueshi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按月份看学时（2026-11-30）。
 *
 * 关键一条：**认不出的日期不许往任何一个月里塞** —— 否则「10 月学时」会莫名变多，
 * 用户拿着这个数去交材料就对不上。
 */
class XsMonthTest {

    private fun e(date: String, hours: Double, cat: String = XsCategory.IDEOLOGY, title: String = "活动") =
        XsEntry(id = date + title + hours, category = cat, title = title, hours = hours, date = date)

    @Test
    fun `日期归月`() {
        assertEquals("2026-10", XsMonth.keyOf("2026-10-31"))
        assertEquals("2026-10", XsMonth.keyOf("2026/10/1"))
        assertEquals("2026-10", XsMonth.keyOf("2026年10月"))
        assertEquals("2026-01", XsMonth.keyOf("2026-1-5"))
        assertEquals(XsMonth.NO_DATE, XsMonth.keyOf(""))
        assertEquals(XsMonth.NO_DATE, XsMonth.keyOf("不知道"))
        assertEquals("13 月不该被认", XsMonth.NO_DATE, XsMonth.keyOf("2026-13-01"))
    }

    @Test
    fun `月份标题`() {
        assertEquals("2026年10月", XsMonth.labelOf("2026-10"))
        assertEquals("没写日期", XsMonth.labelOf(XsMonth.NO_DATE))
    }

    @Test
    fun `新的月份在前且没写日期的垫底`() {
        val list = listOf(
            e("2026-09-05", 1.0),
            e("", 2.0),
            e("2026-10-31", 3.0),
            e("2026-10-02", 4.0)
        )
        val months = XsMonth.group(list)
        assertEquals(3, months.size)
        assertEquals("2026-10", months[0].key)
        assertEquals(7.0, months[0].hours, 1e-6)
        assertEquals(2, months[0].count)
        assertEquals("2026-09", months[1].key)
        assertEquals(XsMonth.NO_DATE, months[2].key)
    }

    @Test
    fun `总学时不受分组影响`() {
        val list = listOf(e("2026-10-01", 2.0), e("", 3.0), e("2026-11-01", 1.0))
        assertEquals(6.0, XsMonth.group(list).sumOf { it.hours }, 1e-6)
    }

    @Test
    fun `某月学时`() {
        val list = listOf(e("2026-10-01", 2.0), e("2026-10-20", 3.0), e("2026-11-01", 1.0))
        assertEquals(5.0, XsMonth.hoursOf(list, "2026-10"), 1e-6)
        assertEquals(0.0, XsMonth.hoursOf(list, "2026-12"), 1e-6)
    }

    @Test
    fun `一行说明写了学时条数与占比`() {
        val m = XsMonth.Month(key = "2026-10", label = "2026年10月", hours = 6.0, entries = listOf(e("2026-10-01", 6.0)))
        val line = XsMonth.lineOf(m, XsTerm.TERM_HOURS)
        assertTrue(line.contains("6 学时"))
        assertTrue(line.contains("1 项"))
        assertTrue(line.contains("40%"))
    }

    @Test
    fun `没有学期基准时不写占比`() {
        val m = XsMonth.Month(key = "2026-10", label = "2026年10月", hours = 6.0, entries = listOf(e("2026-10-01", 6.0)))
        val line = XsMonth.lineOf(m, 0.0)
        assertTrue(line.contains("6 学时"))
        assertTrue(!line.contains("%"))
    }
}
