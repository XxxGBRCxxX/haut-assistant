package com.haut.assistant.ai

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 明天第一节课 / 今天下一节（2026-11-30）。 */
class NextClassTest {

    private val rule = TimeEngine.TimeRule()

    private fun c(name: String, vararg sec: CourseSection) =
        Course(id = 1, name = name, sections = sec.toList(), teacher = "李四")

    private fun sec(day: Int, s: Int, e: Int, room: String = "教三楼305", weeks: String = "") =
        CourseSection(day = day, startPeriod = s, endPeriod = e, room = room, weeks = weeks)

    @Test
    fun `明天第一节取最早的那节`() {
        val courses = listOf(
            c("大学英语", sec(2, 3, 4)),
            c("高等数学B", sec(2, 1, 2)),
            c("体育", sec(3, 1, 2))
        )
        // 今天是周一（1）→ 明天是周二（2）
        val l = NextClass.tomorrowFirst(courses, rule, week = 5, today = 1)
        assertTrue(l != null)
        assertEquals("高等数学B", l!!.name)
        assertEquals("周二", l.dayLabel)
        assertEquals("教三楼305", l.room)
        assertTrue(l.start.isNotBlank())
        assertTrue(l.line().contains("08:30"))
    }

    @Test
    fun `明天没课时回 null`() {
        val courses = listOf(c("高数", sec(1, 1, 2)))
        assertNull(NextClass.tomorrowFirst(courses, rule, week = 5, today = 1))
    }

    @Test
    fun `周日之后是周一`() {
        val courses = listOf(c("周一课", sec(1, 1, 2)))
        val l = NextClass.tomorrowFirst(courses, rule, week = 5, today = 7)
        assertTrue(l != null)
        assertEquals("周一课", l!!.name)
    }

    @Test
    fun `周次对不上不算`() {
        val courses = listOf(c("只上1到8周", sec(2, 1, 2, weeks = "1-8")))
        assertNull(NextClass.tomorrowFirst(courses, rule, week = 12, today = 1))
        assertTrue(NextClass.tomorrowFirst(courses, rule, week = 5, today = 1) != null)
    }

    @Test
    fun `同一天多段取最早`() {
        val courses = listOf(c("下午课", sec(2, 5, 6)), c("早课", sec(2, 1, 2)))
        val l = NextClass.tomorrowFirst(courses, rule, week = 5, today = 1)
        assertEquals("早课", l!!.name)
    }

    @Test
    fun `今天下一节跳过已开始的`() {
        val courses = listOf(c("第一节", sec(1, 1, 2)), c("第五节", sec(1, 5, 6)))
        val l = NextClass.firstOn(courses, rule, week = 5, day = 1, afterPeriod = 2)
        assertEquals("第五节", l!!.name)
    }

    @Test
    fun `没有教室时说教务没给`() {
        val courses = listOf(c("无教室课", sec(2, 1, 2, room = "")))
        val l = NextClass.tomorrowFirst(courses, rule, week = 5, today = 1)!!
        assertTrue(l.line().contains("教务没给"))
    }

    @Test
    fun `回答那句写清课名时间与地点`() {
        val courses = listOf(c("高等数学B", sec(2, 1, 2)))
        val l = NextClass.tomorrowFirst(courses, rule, week = 5, today = 1)!!
        val text = NextClass.answer(l, "明天（周二）第一节课")
        assertTrue(text, text.contains("高等数学B"))
        assertTrue(text, text.contains("08:30"))
        assertTrue(text, text.contains("教三楼305"))
    }

    @Test
    fun `非法星期回 null`() {
        assertNull(NextClass.firstOn(listOf(c("x", sec(1, 1, 2))), rule, 1, 0))
        assertNull(NextClass.firstOn(listOf(c("x", sec(1, 1, 2))), rule, 1, 8))
    }

    /**
     * 「明天第一节什么课」（2026-12-01 用户点名的那句）：要自己算明天是周几、第几周。
     */
    @Test
    fun `明天第一节要带周几与第几周，周日回绕进下一周`() {
        val rule = TimeEngine.TimeRule()
        fun sec(day: Int, start: Int, end: Int, weeks: String = "") = CourseSection(
            day = day, startPeriod = start, endPeriod = end, weeks = weeks, room = "A101"
        )
        val c = Course(id = 1, name = "高等数学B", sections = listOf(sec(3, 1, 2), sec(1, 1, 2)))
        val courses = listOf(c)
        // 今天是周二(2) → 明天周三(3)，第 12 周
        val tue = NextClass.tomorrowFirstAnswer(courses, rule, 12, 2)
        assertTrue(tue != null)
        assertTrue(tue!!.contains("明天（周三"))
        assertTrue(tue.contains("第 12 周"))
        assertTrue(tue.contains("高等数学B"))
        // 今天是周日(7) → 明天周一(1)，且进入下一周（第 13 周）
        val sun = NextClass.tomorrowFirstAnswer(courses, rule, 12, 7)
        assertTrue(sun != null)
        assertTrue(sun!!.contains("明天（周一"))
        assertTrue(sun.contains("第 13 周"))
        // 明天没课就回 null（工具会如实说查不到，不拿今天的课冒充）
        val empty = NextClass.tomorrowFirstAnswer(emptyList(), rule, 12, 2)
        assertNull(empty)
    }
    @Test
    fun `周次认不出的那节课不会被漏掉`() {
        // 旧写法 `week !in WeekParser.weeks(...)` 会把「见通知」当成不上，直接 continue
        val courses = listOf(c("信号与系统", sec(2, 1, 2, weeks = "见通知")))
        val l = NextClass.tomorrowFirst(courses, rule, week = 5, today = 1)
        assertTrue(l != null)
        assertEquals("信号与系统", l!!.name)
    }

    @Test
    fun `周次确实不含这一周就跳过`() {
        val courses = listOf(c("数值分析", sec(2, 1, 2, weeks = "1-4")))
        assertNull(NextClass.tomorrowFirst(courses, rule, week = 5, today = 1))
    }
}
