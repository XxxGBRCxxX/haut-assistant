package com.haut.assistant.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 课表导出系统日历（2026-11-30）。
 *
 * 两条硬要求：**日期要对**（第 N 周周几 = 几月几号）、**转义要对**
 * （课程名里的逗号不转义会把 SUMMARY 切成两段）。
 */
class IcsExportTest {

    private val rule = TimeEngine.TimeRule()

    private fun c(name: String, vararg sec: CourseSection) =
        Course(id = 1, name = name, sections = sec.toList(), teacher = "张三")

    private fun sec(day: Int, s: Int, e: Int, room: String = "A101", weeks: String = "") =
        CourseSection(day = day, startPeriod = s, endPeriod = e, room = room, weeks = weeks)

    // 2026-11-30 是周一（与工作区里其它测试的锚点一致）
    private val monday = LocalDate.of(2026, 11, 30)

    @Test
    fun `第1周周一的三四节日期正确`() {
        val events = IcsExport.events(listOf(c("高等数学", sec(1, 3, 4))), rule, monday, weeks = listOf(1))
        assertEquals(1, events.size)
        assertEquals(monday, events[0].date)
        assertEquals("高等数学", events[0].summary)
        assertEquals("A101", events[0].location)
    }

    @Test
    fun `第3周周三往后推对`() {
        val events = IcsExport.events(listOf(c("物理", sec(3, 1, 2))), rule, monday, weeks = listOf(3))
        assertEquals(1, events.size)
        // 第 3 周周三 = 周一 + 14 天 + 2 天
        assertEquals(monday.plusDays(16), events[0].date)
    }

    @Test
    fun `开学日不是周一时按那一周的周一算`() {
        // 2026-12-02 是周三
        val start = LocalDate.of(2026, 12, 2)
        val events = IcsExport.events(listOf(c("高数", sec(1, 1, 2))), rule, start, weeks = listOf(1))
        assertEquals(1, events.size)
        assertEquals(LocalDate.of(2026, 11, 30), events[0].date)
    }

    @Test
    fun `周次过滤只导这一周上的`() {
        val course = c("高数", sec(1, 1, 2, weeks = "1-8"))
        val ev = IcsExport.events(listOf(course), rule, monday, weeks = listOf(1, 5, 12))
        assertEquals(2, ev.size)   // 第 1、5 周有，第 12 周没有
    }

    @Test
    fun `空周次按每周全部导出`() {
        val ev = IcsExport.events(listOf(c("体育", sec(2, 5, 6, weeks = ""))), rule, monday, weeks = (1..4).toList())
        assertEquals(4, ev.size)
    }

    @Test
    fun `多段课各自摊开`() {
        val course = c("英语", sec(1, 1, 2), sec(3, 5, 6))
        val ev = IcsExport.events(listOf(course), rule, monday, weeks = listOf(1, 2))
        assertEquals(4, ev.size)
    }

    @Test
    fun `事件按日期排序`() {
        val ev = IcsExport.events(listOf(c("A", sec(5, 1, 2)), c("B", sec(1, 1, 2))), rule, monday, listOf(1))
        assertEquals(2, ev.size)
        assertFalse(ev[0].date.isAfter(ev[1].date))
    }

    @Test
    fun `时间取真实起止而不是编的`() {
        val ev = IcsExport.events(listOf(c("A", sec(1, 3, 4))), rule, monday, listOf(1))
        assertEquals(1, ev.size)
        // 第三节开始时间要等于全局规则算出来的（不是 00:00）
        assertTrue(ev[0].start.isAfter(java.time.LocalTime.of(7, 59)))
        assertTrue(ev[0].end.isAfter(ev[0].start))
    }

    @Test
    fun `导出整份时头尾与数量对`() {
        val ev = IcsExport.events(listOf(c("A", sec(1, 1, 2))), rule, monday, listOf(1, 2))
        val ics = IcsExport.build(ev)
        assertTrue(ics.startsWith("BEGIN:VCALENDAR"))
        assertTrue(ics.trimEnd().endsWith("END:VCALENDAR"))
        assertEquals(2, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertEquals(2, Regex("END:VEVENT").findAll(ics).count())
        assertTrue(ics.contains("TZID=Asia/Shanghai"))
        assertTrue(ics.contains("BEGIN:VALARM"))
    }

    @Test
    fun `课程名里的半角逗号会被转义`() {
        // ICS 只把**半角逗号**当分隔符；全角「，」是普通字符、转义它反而会显示成 \，
        val ev = IcsExport.events(listOf(c("体育(篮球,足球)", sec(1, 1, 2))), rule, monday, listOf(1))
        val ics = IcsExport.build(ev)
        assertTrue(ics.contains("SUMMARY:体育(篮球\\,足球)"))
        // SUMMARY 行里不许出现**未转义**的半角逗号（\\, 是合法的）
        val summaryLine = ics.lines().first { it.startsWith("SUMMARY:") }
        val body = summaryLine.removePrefix("SUMMARY:")
        assertTrue("SUMMARY 里有裸逗号：$body", !Regex("(?<!\\\\),").containsMatchIn(body))
    }

    @Test
    fun `分号反斜杠也转义`() {
        assertEquals("a\\;b", IcsExport.esc("a;b"))
        assertEquals("a\\\\b", IcsExport.esc("a\\b"))
    }

    @Test
    fun `换行转成反斜杠n`() {
        assertEquals("a\\nb", IcsExport.esc("a\nb"))
    }

    @Test
    fun `时间解析认格式也认坏值`() {
        assertEquals(java.time.LocalTime.of(8, 30), IcsExport.parseTime("08:30"))
        assertEquals(java.time.LocalTime.of(13, 5), IcsExport.parseTime("13:05"))
        assertNull(IcsExport.parseTime(""))
        assertNull(IcsExport.parseTime("8点30"))
        assertNull(IcsExport.parseTime("25:00"))
    }

    @Test
    fun `UID 稳定：同样的课重复导出得到同样的 UID`() {
        val a = IcsExport.build(IcsExport.events(listOf(c("A", sec(1, 1, 2))), rule, monday, listOf(1)))
        val b = IcsExport.build(IcsExport.events(listOf(c("A", sec(1, 1, 2))), rule, monday, listOf(1)))
        val uidA = a.lines().first { it.startsWith("UID:") }
        val uidB = b.lines().first { it.startsWith("UID:") }
        assertEquals(uidA, uidB)
    }

    @Test
    fun `没有课时导出空日历也不崩`() {
        val ics = IcsExport.build(IcsExport.events(emptyList(), rule, monday))
        assertTrue(ics.startsWith("BEGIN:VCALENDAR"))
        assertEquals(0, Regex("BEGIN:VEVENT").findAll(ics).count())
    }

    @Test
    fun `总结写清条数课程数与周数`() {
        val s = IcsExport.summary(240, 18, 20)
        assertTrue(s.contains("240"))
        assertTrue(s.contains("18"))
        assertTrue(s.contains("20"))
    }
}
