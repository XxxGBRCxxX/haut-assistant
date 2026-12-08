package com.haut.assistant.core.time

import com.haut.assistant.ui.CalendarScreenText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * 「今天是第几周」的算术测试。
 *
 * 这一批用例盯的是三件真会让用户看到错周次的事：
 *   1. **第一周周一当天必须算第 1 周**（差一天就整周错位，用户按错的周去准备考试）；
 *   2. 今天早于开学、日期认不出、超出学期上限时一律回 0 —— **0 = 算不出来**，
 *      课表页据此什么都不做，不许当成第 1 周，也不许拿它去覆盖用户选的周次；
 *   3. 与 [CalendarScreenText.mondayOfWeek] 必须互为逆运算：一个由周次算周一、
 *      一个由日期反推周次，两边不一致就会「按第几周定位」和「这一周是哪几天」互相打架。
 */
class TimeEngineWeekTest {

    /** 2026-09-07 是星期一，取它当「本学期第一周的周一」 */
    private val first = "2026-09-07"

    private fun day(text: String): LocalDate = LocalDate.parse(text)

    @Test
    fun `第一周周一当天算第一周`() {
        assertEquals(1, TimeEngine.weekOf(first, day("2026-09-07")))
    }

    @Test
    fun `第一周的最后一天还算第一周`() {
        assertEquals(1, TimeEngine.weekOf(first, day("2026-09-13")))
    }

    @Test
    fun `第八天开始是第二周`() {
        assertEquals(2, TimeEngine.weekOf(first, day("2026-09-14")))
        assertEquals(2, TimeEngine.weekOf(first, day("2026-09-20")))
    }

    @Test
    fun `开学之前回零而不是第一周`() {
        assertEquals(0, TimeEngine.weekOf(first, day("2026-09-06")))
        assertEquals(0, TimeEngine.weekOf(first, day("2025-09-07")))
    }

    @Test
    fun `日期认不出时回零不猜`() {
        assertEquals(0, TimeEngine.weekOf("", day("2026-09-07")))
        assertEquals(0, TimeEngine.weekOf("   ", day("2026-09-07")))
        assertEquals(0, TimeEngine.weekOf("不是日期", day("2026-09-07")))
        assertEquals(0, TimeEngine.weekOf("2026-13-45", day("2026-09-07")))
    }

    @Test
    fun `宽容写成 yyyy-M-d 的日期`() {
        assertEquals(2, TimeEngine.weekOf("2026-9-7", day("2026-09-14")))
    }

    @Test
    fun `超出学期上限回零`() {
        // 第 31 周起就不在 MAX_WEEKS 里：宁可什么都不做，也不显示一个教务根本没有的周次
        assertEquals(30, TimeEngine.weekOf(first, day("2026-09-07").plusWeeks(29)))
        assertEquals(0, TimeEngine.weekOf(first, day("2026-09-07").plusWeeks(30)))
    }

    @Test
    fun `与 mondayOfWeek 互为逆运算`() {
        val monday = day(first)
        for (week in 1..WeekParser.MAX_WEEKS) {
            val iso = CalendarScreenText.mondayOfWeek(week, first)
            assertEquals(monday.plusWeeks((week - 1).toLong()).toString(), iso)
            // 那一周的周一与周日都要还回同一个周次
            assertEquals(week, TimeEngine.weekOf(first, day(iso)))
            assertEquals(week, TimeEngine.weekOf(first, day(iso).plusDays(6)))
        }
    }

    @Test
    fun `一年之内每七天往前进一周`() {
        val monday = day(first)
        for (offset in 0 until 210) {
            assertEquals(offset / 7 + 1, TimeEngine.weekOf(first, monday.plusDays(offset.toLong())))
        }
    }

    @Test
    fun `today 用的是本机时区的今天`() {
        assertEquals(LocalDate.now(), TimeEngine.today())
    }
}
