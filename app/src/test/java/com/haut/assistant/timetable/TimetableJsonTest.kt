package com.haut.assistant.timetable

import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表 JSON 导入导出（2026-11-30）。
 *
 * 重点钉三件事：
 * 1. **往返不走样** —— 导出再导入，课名/老师/分段/周次/教室/颜色全在；
 * 2. **导入的课是本地课** —— 否则从教务重拉课表时会被删掉，导了等于白导；
 * 3. **不是我们的文件要如实说** —— 不能把任何 JSON 都当课表读进来。
 */
class TimetableJsonTest {

    private fun sec(
        day: Int, s: Int, e: Int,
        weeks: String = "1-16", room: String = "A101", teacher: String = "张三"
    ) = CourseSection(day = day, startPeriod = s, endPeriod = e, weeks = weeks, room = room, teacher = teacher)

    private fun course(
        name: String = "高等数学",
        teacher: String = "张三",
        sections: List<CourseSection> = listOf(sec(1, 1, 2))
    ) = Course(id = 9, name = name, teacher = teacher, credit = "4", sections = sections)

    @Test
    fun `往返不走样`() {
        val src = listOf(course())
        val text = TimetableJson.encode(src, Semester("2026-2027", "1", "2026-09-01"), "2026-11-30 18:20")
        val parsed = TimetableJson.decode(text)
        assertEquals(1, parsed.courses.size)
        val c = parsed.courses[0]
        assertEquals("高等数学", c.name)
        assertEquals("张三", c.teacher)
        assertEquals("4", c.credit)
        assertEquals(1, c.sections.size)
        assertEquals(1, c.sections[0].day)
        assertEquals(1, c.sections[0].startPeriod)
        assertEquals(2, c.sections[0].endPeriod)
        assertEquals("1-16", c.sections[0].weeks)
        assertEquals("A101", c.sections[0].room)
        assertNull("导入的课不该带着别处的数据库 id", c.id.takeIf { it != 0L })
    }

    @Test
    fun `导入的课是本地课`() {
        val text = TimetableJson.encode(listOf(course()), Semester("2026-2027", "1", ""))
        assertTrue("必须以本地课导入，否则从教务重拉就被删了", TimetableJson.decode(text).courses[0].isLocal)
    }

    @Test
    fun `学期也能带回来`() {
        val text = TimetableJson.encode(listOf(course()), Semester("2026-2027", "1", "2026-09-01"))
        val s = TimetableJson.decode(text).semester
        assertNotNull(s)
        assertEquals("2026-2027", s!!.xnm)
        assertEquals("1", s.xqm)
        assertEquals("2026-09-01", s.startDate)
    }

    @Test
    fun `颜色与提醒都保留`() {
        val c = course().copy(colorOverride = 0xFF3366CC.toInt(), remindEnabled = true, remindMinutes = 20, note = "带计算器")
        val parsed = TimetableJson.decode(TimetableJson.encode(listOf(c), Semester("2026-2027", "1", "")))
        val r = parsed.courses[0]
        assertEquals(0xFF3366CC.toInt(), r.colorOverride)
        assertTrue(r.remindEnabled)
        assertEquals(20, r.remindMinutes)
        assertEquals("带计算器", r.note)
    }

    @Test
    fun `不是课表的 JSON 会如实拒绝`() {
        val p = TimetableJson.decode("""{"hello":"world"}""")
        assertTrue(p.courses.isEmpty())
        assertTrue("要说清为什么读不了", p.note.contains("没有课表标记"))
    }

    @Test
    fun `根本不是 JSON 也不崩`() {
        val p = TimetableJson.decode("这不是 json")
        assertTrue(p.courses.isEmpty())
        assertTrue(p.note.isNotBlank())
    }

    @Test
    fun `更新的版本会说不认识`() {
        val text = """{"format":"haut-timetable","version":99,"courses":[]}"""
        val p = TimetableJson.decode(text)
        assertTrue(p.courses.isEmpty())
        assertTrue(p.note.contains("v99"))
    }

    @Test
    fun `没有名字或分段全非法的课被跳过并计数`() {
        val text = """
            {"format":"haut-timetable","version":1,"courses":[
              {"name":"","sections":[{"day":1,"startPeriod":1,"endPeriod":2}]},
              {"name":"坏分段","sections":[{"day":9,"startPeriod":3,"endPeriod":1}]},
              {"name":"好课","sections":[{"day":2,"startPeriod":3,"endPeriod":4,"weeks":"1-8","room":"B2"}]}
            ]}
        """.trimIndent()
        val p = TimetableJson.decode(text)
        assertEquals(1, p.courses.size)
        assertEquals("好课", p.courses[0].name)
        assertEquals(2, p.skipped)
    }

    @Test
    fun `重复导入同一份不会变成两份`() {
        val existing = listOf(course())
        val incoming = listOf(course(), course(name = "大学物理", sections = listOf(sec(3, 5, 6))))
        val fresh = TimetableJson.freshOnly(existing, incoming)
        assertEquals(1, fresh.size)
        assertEquals("大学物理", fresh[0].name)
    }

    @Test
    fun `分段顺序不同也算同一门课`() {
        val a = course(sections = listOf(sec(1, 1, 2), sec(3, 5, 6)))
        val b = course(sections = listOf(sec(3, 5, 6), sec(1, 1, 2)))
        assertEquals(TimetableJson.keyOf(a), TimetableJson.keyOf(b))
        assertTrue(TimetableJson.freshOnly(listOf(a), listOf(b)).isEmpty())
    }

    @Test
    fun `教室不同就是两门不同的安排`() {
        val a = course(sections = listOf(sec(1, 1, 2, room = "A101")))
        val b = course(sections = listOf(sec(1, 1, 2, room = "B202")))
        assertEquals(1, TimetableJson.freshOnly(listOf(a), listOf(b)).size)
    }
}
