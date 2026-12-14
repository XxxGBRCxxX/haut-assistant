package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **「某一天的全部课」的纯逻辑**（2026-12-01 用户要求「告诉我明天的课表」）。
 *
 * 这里不碰数据库，只钉两件容易错的事：
 * 1. 「明天」= 今天是周日时回周一（回绕），不是 8；
 * 2. 认不出「哪天」就回 null，让工具如实说「不知道你说的是哪天」，**不猜成今天**。
 */
class DayPlanTest {

    @Test
    fun `today 与明天都认，周日回绕到周一`() {
        assertEquals(3, DayPlan.whenDayOf("today", 3))
        assertEquals(4, DayPlan.whenDayOf("tomorrow", 3))
        // 周日（7）的明天是周一（1）
        assertEquals(1, DayPlan.whenDayOf("tomorrow", 7))
        // 空串按「今天」算（工具那边缺省参数是 tomorrow，这里只保证不崩）
        assertEquals(3, DayPlan.whenDayOf("", 3))
    }

    @Test
    fun `英文与中文的星期都能认`() {
        assertEquals(1, DayPlan.whenDayOf("monday", 3))
        assertEquals(5, DayPlan.whenDayOf("friday", 3))
        assertEquals(2, DayPlan.whenDayOf("周二", 3))
        assertEquals(2, DayPlan.whenDayOf("星期二", 3))
        assertEquals(6, DayPlan.whenDayOf("6", 3))
        assertEquals(7, DayPlan.whenDayOf("sunday", 3))
    }

    @Test
    fun `认不出的日子回 null，不猜成今天`() {
        assertNull(DayPlan.whenDayOf("下周", 3))
        assertNull(DayPlan.whenDayOf("明天下午", 3))
        assertNull(DayPlan.whenDayOf("8", 3))
    }

    @Test
    fun `没有课时要明说没有课，并且带上第几周`() {
        val text = DayPlan.answer(3, emptyList(), 13)
        assertTrue(text.contains("周三"))
        assertTrue(text.contains("没有课"))
        assertTrue(text.contains("第 13 周"))
    }

    @Test
    fun `说「明天」时回答开头必须带「明天（周X）」`() {
        // 2026-12-01 模拟器实测：只写「周三」的话模型会自己再换算一次，把对的答案说成没查到
        val lessons = listOf(NextClass.Lesson("人工智能与大数据通识A", 3, 1, 2, "08:30", "10:05", "A101", ""))
        val text = DayPlan.answer(3, lessons, 12, rel = "明天")
        assertTrue("开头该写「明天（周三）」：" + text, text.startsWith("明天（周三）"))
        assertEquals("明天", DayPlan.relLabel("tomorrow"))
        assertEquals("今天", DayPlan.relLabel("today"))
        assertEquals("", DayPlan.relLabel("monday"))
    }

    @Test
    fun `有课时一行一节，带时间和地点`() {
        val lessons = listOf(
            NextClass.Lesson("高等数学B", 3, 1, 2, "08:30", "10:05", "教三楼305", "张老师"),
            NextClass.Lesson("大学英语", 3, 3, 4, "10:25", "12:00", "文科楼201", "")
        )
        val text = DayPlan.answer(3, lessons, 0)
        assertTrue(text.contains("一共 2 节"))
        assertTrue(text.contains("1. 高等数学B 08:30 到 10:05，在教三楼305 上"))
        assertTrue(text.contains("张老师"))
        assertTrue(text.contains("2. 大学英语"))
        // 没有周次时不写「第 0 周」这种假话
        assertTrue(!text.contains("第 0 周"))
    }
    @Test
    fun `周次认不出时当天课表不吞掉这门课`() {
        val rule = com.haut.assistant.core.time.TimeEngine.TimeRule()
        val c = com.haut.assistant.data.model.Course(
            id = 7,
            name = "信号与系统",
            sections = listOf(
                com.haut.assistant.data.model.CourseSection(
                    day = 2, startPeriod = 1, endPeriod = 2, room = "A101", weeks = "见通知"
                )
            )
        )
        val list = DayPlan.lessonsOn(listOf(c), rule, week = 5, day = 2)
        assertEquals(1, list.size)
        assertEquals("信号与系统", list[0].name)
        // 真的不在这一周的仍然要挡掉
        val c2 = c.copy(
            sections = listOf(
                com.haut.assistant.data.model.CourseSection(
                    day = 2, startPeriod = 1, endPeriod = 2, room = "A101", weeks = "1-4"
                )
            )
        )
        assertTrue(DayPlan.lessonsOn(listOf(c2), rule, week = 5, day = 2).isEmpty())
    }
}
