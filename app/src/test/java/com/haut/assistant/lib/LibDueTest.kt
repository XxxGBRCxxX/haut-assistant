package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 还书提醒逻辑（2026-11-30）。 */
class LibDueTest {

    private val today = LocalDate.of(2026, 11, 30)

    @Test
    fun `日期三种写法`() {
        assertEquals(LocalDate.of(2026, 12, 3), LibDue.parseDate("2026-12-03", today))
        assertEquals(LocalDate.of(2026, 12, 3), LibDue.parseDate("2026/12/3", today))
        assertEquals(LocalDate.of(2026, 12, 3), LibDue.parseDate("12月3日", today))
    }

    @Test
    fun `没写年份跨年算明年`() {
        assertEquals(LocalDate.of(2027, 1, 5), LibDue.parseDate("1月5日", today))
    }

    @Test
    fun `认不出回空`() {
        assertNull(LibDue.parseDate("下周", today))
        assertNull(LibDue.parseDate("", today))
        assertNull(LibDue.parseDate("2026-13-40", today))
    }

    @Test
    fun `剩余天数与状态`() {
        assertEquals(3, LibDue.Loan("高数", "2026-12-03").daysLeft(today))
        assertEquals(0, LibDue.Loan("高数", "2026-11-30").daysLeft(today))
        assertEquals(-2, LibDue.Loan("高数", "2026-11-28").daysLeft(today))
        assertTrue(LibDue.Loan("高数", "2026-12-01").line(today).contains("明天到期"))
        assertTrue(LibDue.Loan("高数", "2026-11-28").line(today).contains("已过期 2 天"))
    }

    @Test
    fun `只提醒两天内与已过期`() {
        val loans = listOf(
            LibDue.Loan("明天", "2026-12-01"),
            LibDue.Loan("三天后", "2026-12-03"),
            LibDue.Loan("过期", "2026-11-29"),
            LibDue.Loan("很久以后", "2026-12-20")
        )
        val due = LibDue.dueSoon(loans, today)
        assertEquals(2, due.size)
        assertTrue(due.any { it.title == "明天" })
        assertTrue(due.any { it.title == "过期" })
    }

    @Test
    fun `编解码往返`() {
        val list = listOf(LibDue.Loan("高等数学", "2026-12-03"), LibDue.Loan("英语", "2026-12-10"))
        val back = LibDue.decode(LibDue.encode(list))
        assertEquals(2, back.size)
        assertEquals("高等数学", back[0].title)
    }

    @Test
    fun `同名同到期日不重复加`() {
        val a = LibDue.Loan("高数", "2026-12-03")
        assertEquals(1, LibDue.add(LibDue.add(emptyList(), a), a).size)
    }

    @Test
    fun `没有要还的就回空串`() {
        assertEquals("", LibDue.reminderText(listOf(LibDue.Loan("x", "2027-01-01")), today))
    }

    @Test
    fun `提醒文案列出书与天数`() {
        val text = LibDue.reminderText(
            listOf(LibDue.Loan("高等数学", "2026-12-01"), LibDue.Loan("英语", "2026-11-29")), today
        )
        assertTrue(text, text.contains("2 本书要还"))
        assertTrue(text, text.contains("高等数学"))
        assertTrue(text, text.contains("还有 1 天"))
        assertTrue(text, text.contains("已过期 1 天"))
    }
}
