package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.ui.timetable.WeekLayout
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情页「今天在哪上课」（2026-11-30）。
 *
 * 用户原话：「一些课周一在 A 教室，周二在 B 教室」——
 * 所以这一行必须**按今天这个星期几**去挑，而不是把整门课的教室合成一句。
 */
class CourseDetailTodayTest {

    private fun course(vararg sections: CourseSection) =
        Course(id = 1, name = "高等数学", sections = sections.toList())

    private fun sec(day: Int, s: Int, e: Int, weeks: String = "", room: String = "") =
        CourseSection(day = day, startPeriod = s, endPeriod = e, weeks = weeks, room = room)

    /** 用默认时间规则造 slot（08:30 起、每节 45 分钟那套）。 */
    private val rule = TimeEngine.TimeRule()

    @Test
    fun `今天有课时说清节次教室`() {
        val c = course(sec(1, 3, 4, room = "教三楼305"), sec(2, 1, 2, room = "B202"))
        val slots = WeekLayout.slotsOf(c, rule)
        val line = CourseDetailText.todayLine(c, today = 1, week = 5, slots = slots)
        assertTrue(line, line.contains("今天"))
        assertTrue(line, line.contains("3-4 节"))
        assertTrue(line, line.contains("教三楼305"))
    }

    @Test
    fun `不同星期几给不同教室`() {
        val c = course(sec(1, 3, 4, room = "A101"), sec(2, 3, 4, room = "B202"))
        val slots = WeekLayout.slotsOf(c, rule)
        assertTrue(CourseDetailText.todayLine(c, 1, 5, slots).contains("A101"))
        assertTrue(CourseDetailText.todayLine(c, 2, 5, slots).contains("B202"))
    }

    @Test
    fun `今天没有这门课就说没有`() {
        val c = course(sec(1, 1, 2, room = "A101"))
        val slots = WeekLayout.slotsOf(c, rule)
        val line = CourseDetailText.todayLine(c, today = 4, week = 5, slots = slots)
        assertTrue(line, line.contains("没这门课"))
        assertTrue(line, line.contains("周四"))
    }

    @Test
    fun `今天有安排但这周不上要说明白`() {
        // 只有第 1-8 周上；现在第 12 周
        val c = course(sec(1, 1, 2, weeks = "1-8", room = "A101"))
        val slots = WeekLayout.slotsOf(c, rule)
        val line = CourseDetailText.todayLine(c, today = 1, week = 12, slots = slots)
        assertTrue(line, line.contains("第 12 周不上"))
        assertTrue(line, line.contains("1-8"))
    }

    @Test
    fun `周次认不出时按会上算而不是说这周不上`() {
        // 「见通知」这类写法解析不出周号 —— 旧写法会落进「第 N 周不上」那一支，
        // 等于把一门真课从学生眼前抹掉；现在必须照「会上」说话。
        val c = course(sec(1, 1, 2, weeks = "见通知", room = "A101"))
        val slots = WeekLayout.slotsOf(c, rule)
        val line = CourseDetailText.todayLine(c, today = 1, week = 12, slots = slots)
        assertTrue(line, line.contains("今天"))
        assertTrue(line, line.contains("A101"))
        assertTrue(line, !line.contains("不上"))
    }

    @Test
    fun `空周次按每周算`() {
        val c = course(sec(1, 1, 2, weeks = "", room = "A101"))
        val slots = WeekLayout.slotsOf(c, rule)
        val line = CourseDetailText.todayLine(c, today = 1, week = 20, slots = slots)
        assertTrue(line, line.contains("教三楼") || line.contains("A101"))
    }

    @Test
    fun `星期非法回空串`() {
        val c = course(sec(1, 1, 2))
        val slots = WeekLayout.slotsOf(c, rule)
        assertEquals("", CourseDetailText.todayLine(c, today = 0, week = 5, slots = slots))
        assertEquals("", CourseDetailText.todayLine(c, today = 8, week = 5, slots = slots))
    }

    @Test
    fun `没写教室时不说假教室`() {
        val c = course(sec(1, 1, 2, room = ""))
        val slots = WeekLayout.slotsOf(c, rule)
        val line = CourseDetailText.todayLine(c, today = 1, week = 5, slots = slots)
        assertTrue(line, line.contains("教务那边没给这一项"))
    }
}
