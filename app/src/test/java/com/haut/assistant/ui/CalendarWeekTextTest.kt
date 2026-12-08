package com.haut.assistant.ui

import com.haut.assistant.net.api.CalendarText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表网格上「哪几天有校历事件」这一层（[CalendarScreenText] 里那四个新函数）的单测。
 *
 * 这一层最容易出的错不是崩，而是**标错日期**：把事件标到错的那一天，用户会按错的日期
 * 去准备考试。所以「算不出来」的每一条路都必须回空、且回空之后上层不会退化成别的说法。
 *
 * 日期都用固定的字面量（2025-09-01 是周一、2027-01-11 也是周一），不读系统时钟。
 */
class CalendarWeekTextTest {

    private fun event(id: String, name: String, start: String, end: String = start) =
        CalendarText.Event(id = id, name = name, start = start, end = end)

    // ---------------------------------------------------------------- mondayOfWeek

    @Test
    fun `第一周的周一就是给的基准日`() {
        assertEquals("2025-09-01", CalendarScreenText.mondayOfWeek(1, "2025-09-01"))
    }

    @Test
    fun `第三周是基准日往后两周`() {
        assertEquals("2025-09-15", CalendarScreenText.mondayOfWeek(3, "2025-09-01"))
    }

    @Test
    fun `周次是零或负数时不标`() {
        assertEquals("", CalendarScreenText.mondayOfWeek(0, "2025-09-01"))
        assertEquals("", CalendarScreenText.mondayOfWeek(-5, "2025-09-01"))
    }

    @Test
    fun `第一周周一没设或认不出来时不标`() {
        assertEquals("", CalendarScreenText.mondayOfWeek(3, ""))
        assertEquals("", CalendarScreenText.mondayOfWeek(3, "还没设"))
    }

    @Test
    fun `基准日写成一位月份也认`() {
        // 2025-9-1 是周一，第二周应当是 2025-09-08
        assertEquals("2025-09-08", CalendarScreenText.mondayOfWeek(2, "2025-9-1"))
    }

    // ---------------------------------------------------------------- eventsByDay

    @Test
    fun `跨天的事件在这一周里每天都标`() {
        val exam = event("e1", "考试周", "2027-01-11", "2027-01-17")
        val map = CalendarScreenText.eventsByDay(listOf(exam), "2027-01-11")
        assertEquals(7, map.size)
        for (day in 1..7) {
            assertEquals(listOf("考试周"), map[day])
        }
    }

    @Test
    fun `首尾两天都算命中`() {
        val e = event("e1", "运动会", "2027-01-12", "2027-01-13")
        val map = CalendarScreenText.eventsByDay(listOf(e), "2027-01-11")
        assertEquals(setOf(2, 3), map.keys)
    }

    @Test
    fun `不在这一周的事件不出现`() {
        val e = event("e1", "考试周", "2027-02-01", "2027-02-05")
        assertTrue(CalendarScreenText.eventsByDay(listOf(e), "2027-01-11").isEmpty())
    }

    @Test
    fun `没有事件的那天不进表`() {
        val e = event("e1", "补课", "2027-01-11")
        val map = CalendarScreenText.eventsByDay(listOf(e), "2027-01-11")
        assertEquals(setOf(1), map.keys)
    }

    @Test
    fun `名字为空的事件标不出来所以丢掉`() {
        val e = event("e1", "   ", "2027-01-11")
        assertTrue(CalendarScreenText.eventsByDay(listOf(e), "2027-01-11").isEmpty())
    }

    @Test
    fun `同一天重名只留一个`() {
        val a = event("e1", "考试周", "2027-01-11")
        val b = event("e2", "考试周", "2027-01-11", "2027-01-12")
        val map = CalendarScreenText.eventsByDay(listOf(a, b), "2027-01-11")
        assertEquals(listOf("考试周"), map[1])
    }

    @Test
    fun `周一日期认不出来时整周都不标`() {
        val e = event("e1", "考试周", "2027-01-11")
        assertTrue(CalendarScreenText.eventsByDay(listOf(e), "").isEmpty())
        assertTrue(CalendarScreenText.eventsByDay(listOf(e), "第一周").isEmpty())
    }

    // ---------------------------------------------------------------- dayBadge

    @Test
    fun `角标最多写两个名字`() {
        assertEquals(
            "考试周、运动会等3项",
            CalendarScreenText.dayBadge(listOf("考试周", "运动会", "校庆"))
        )
    }

    @Test
    fun `角标只有一个名字时原样写`() {
        assertEquals("考试周", CalendarScreenText.dayBadge(listOf("考试周")))
    }

    @Test
    fun `角标列表为空时回空串`() {
        assertEquals("", CalendarScreenText.dayBadge(emptyList()))
        assertEquals("", CalendarScreenText.dayBadge(listOf("  ")))
    }

    // ---------------------------------------------------------------- dayDetailLines

    @Test
    fun `点开某天的详情与校历页同一套说法`() {
        val e = event("e1", "考试周", "2027-01-11", "2027-01-13")
        assertEquals(
            listOf("考试周 · 2027-01-11 至 2027-01-13 · 共 3 天"),
            CalendarScreenText.dayDetailLines(listOf(e), "2027-01-11")
        )
    }

    @Test
    fun `那天没有事件时详情说没有安排`() {
        val e = event("e1", "考试周", "2027-01-11")
        assertEquals(
            listOf(CalendarScreenText.NO_TODAY),
            CalendarScreenText.dayDetailLines(listOf(e), "2027-01-12")
        )
    }

    @Test
    fun `日期认不出来时详情说认不出来`() {
        val e = event("e1", "考试周", "2027-01-11")
        assertEquals(
            listOf(CalendarScreenText.DATE_UNKNOWN),
            CalendarScreenText.dayDetailLines(listOf(e), "周一")
        )
    }
}
