package com.haut.assistant.export

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表导出文档里「全部课表要不要带周次」这一件事的单测。
 *
 * 需求文档第 4.4 条要两份 PDF：本周那份每一行都在同一周里，写周次是废话；
 * 全部课表那份**不写周次就看不出哪门课上哪几周**，那份 PDF 就白导了。
 * 这里把「带不带、怎么写」都钉住，免得以后有人图省事把两处合成一份。
 */
class DocBuildTimetableTest {

    private val rule = TimeEngine.TimeRule()

    private fun course(
        name: String,
        weeks: String = "1-16",
        day: Int = 1,
        from: Int = 1,
        to: Int = 2,
        room: String = "A01-301",
        teacher: String = "王建国"
    ) = Course(
        id = 1L,
        name = name,
        credit = "5.0",
        sections = listOf(
            CourseSection(day = day, startPeriod = from, endPeriod = to, weeks = weeks, room = room, teacher = teacher)
        )
    )

    private fun doc(withWeeks: Boolean, courses: List<Course> = listOf(course("高等数学 A"))) =
        DocBuild.timetable(
            courses = courses,
            rule = rule,
            week = if (withWeeks) 0 else 3,
            accountLabel = "张三",
            semesterLabel = "2025-2026 学年 第一学期",
            withWeeks = withWeeks
        )

    private fun tables(d: ExportData.Doc) = d.sections.mapNotNull { it.table }

    @Test
    fun `本周课表不带周次列`() {
        val t = tables(doc(withWeeks = false)).first()
        assertEquals(listOf("节次", "时间", "课程", "教室", "教师"), t.headers)
        assertEquals(5, t.rows.first().size)
        assertFalse(t.headers.contains("周次"))
    }

    @Test
    fun `全部课表带周次列且列数与表头一致`() {
        val t = tables(doc(withWeeks = true)).first()
        assertEquals(listOf("节次", "时间", "课程", "周次", "教室", "教师"), t.headers)
        assertEquals(t.headers.size, t.rows.first().size)
    }

    @Test
    fun `周次写成教务那种紧凑写法加周字`() {
        val t = tables(doc(withWeeks = true, courses = listOf(course("数据结构", weeks = "1-8,10-16")))).first()
        assertTrue(t.rows.first().joinToString(" "), t.rows.first().contains("1-8,10-16 周"))
    }

    @Test
    fun `周次是空串写成每周`() {
        val t = tables(doc(withWeeks = true, courses = listOf(course("大学物理", weeks = "")))).first()
        assertTrue(t.rows.first().joinToString(" "), t.rows.first().contains("每周"))
    }

    @Test
    fun `认不出的周次原样写出来并标明未认出`() {
        val t = tables(doc(withWeeks = true, courses = listOf(course("大学英语", weeks = "看通知")))).first()
        val line = t.rows.first().joinToString(" ")
        assertTrue(line, line.contains("看通知"))
        assertTrue(line, line.contains("未认出"))
        // 认不出绝不能悄悄改写成「每周」
        assertFalse(line, line.contains("每周"))
    }

    @Test
    fun `全部课表把一学期所有分段都列出来`() {
        // 前八周周一 1-2 节、后八周周三 5-6 节：第 3 周只看得到第一段
        val c = Course(
            id = 2L,
            name = "计算机网络",
            sections = listOf(
                CourseSection(day = 1, startPeriod = 1, endPeriod = 2, weeks = "1-8", room = "A01"),
                CourseSection(day = 3, startPeriod = 5, endPeriod = 6, weeks = "9-16", room = "B02")
            )
        )
        val thisWeek = tables(doc(withWeeks = false, courses = listOf(c)))
        val all = tables(doc(withWeeks = true, courses = listOf(c)))
        assertEquals("第 3 周只应该看到周一那一段", 1, thisWeek.size)
        assertEquals("全部课表应该有周一分块与周三分块", 2, all.size)
        assertEquals(2, all.sumOf { it.rows.size })
    }

    @Test
    fun `没有课的时候给一句说明而不是一张空表`() {
        val d = doc(withWeeks = true, courses = emptyList())
        assertTrue(tables(d).isEmpty())
        val lines = d.sections.flatMap { it.lines }
        assertTrue(lines.toString(), lines.any { it.contains("空的") || it.contains("没有课") })
    }

    @Test
    fun `抬头写着学期与第几周`() {
        assertTrue(doc(withWeeks = false).subtitle, doc(withWeeks = false).subtitle.contains("第 3 周"))
        assertTrue(doc(withWeeks = true).subtitle, doc(withWeeks = true).subtitle.contains("本学期"))
    }
}
