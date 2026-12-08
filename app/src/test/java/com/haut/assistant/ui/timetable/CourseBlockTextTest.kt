package com.haut.assistant.ui.timetable

import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课块上「学分 · 学时」那一行的单测。
 *
 * 这里钉的是**口径**（不是实现细节）：学分怎么写字、学时按什么算、
 * 算不出来时写什么。口径错了会被同学抄到纸上一整学期，所以每一条都写清理由。
 */
class CourseBlockTextTest {

    private fun sec(
        day: Int = 1,
        from: Int = 1,
        to: Int = 2,
        weeks: String = "1-16"
    ) = CourseSection(day = day, startPeriod = from, endPeriod = to, weeks = weeks)

    // ------------------------------------------------------------------ 学分

    @Test
    fun `学分整数不写成 5点0 学分`() {
        assertEquals("5 学分", CourseBlockText.creditText("5.0"))
        assertEquals("5 学分", CourseBlockText.creditText("5"))
    }

    @Test
    fun `学分小数保留一位`() {
        assertEquals("3.5 学分", CourseBlockText.creditText("3.5"))
        assertEquals("3.5 学分", CourseBlockText.creditText("3.50"))
        assertEquals("0.5 学分", CourseBlockText.creditText("0.5"))
    }

    @Test
    fun `两位小数的学分不会被写错`() {
        assertEquals("3.25 学分", CourseBlockText.creditText("3.25"))
        assertEquals("1.5 学分", CourseBlockText.creditText("1.50"))
    }

    @Test
    fun `学分是空串时一个字都不写`() {
        assertEquals("", CourseBlockText.creditText(""))
        assertEquals("", CourseBlockText.creditText("   "))
    }

    @Test
    fun `学分里已经带学分两个字就不再重复`() {
        assertEquals("5 学分", CourseBlockText.creditText("5 学分"))
        assertEquals("考查 学分", CourseBlockText.creditText("考查 学分"))
    }

    @Test
    fun `学分认不出数字时原样加学分而不是丢掉`() {
        assertEquals("5.0(考查) 学分", CourseBlockText.creditText("5.0(考查)"))
        assertEquals("4(实践) 学分", CourseBlockText.creditText("4(实践)"))
    }

    @Test
    fun `零学分的原文照写不吞掉`() {
        // 0 不是有效学分，但教务真给了这个数就得照说 —— 界面不改数据
        assertNull(CourseBlockText.numberOf("0"))
        assertEquals("0 学分", CourseBlockText.creditText("0"))
    }

    // ------------------------------------------------------------------ 学时

    @Test
    fun `一门课两段各两节就是每周四学时`() {
        val s = listOf(sec(day = 1, from = 1, to = 2), sec(day = 3, from = 3, to = 4))
        assertEquals("4 学时/周", CourseBlockText.hoursText(s))
    }

    @Test
    fun `同一门上到后半学期节数变少就给区间`() {
        // 前 8 周每周 4 节（1-2 节 + 3-4 节），第 9 周起只剩前两节
        val s = listOf(
            sec(day = 1, from = 1, to = 2, weeks = "1-16"),
            sec(day = 1, from = 3, to = 4, weeks = "1-8")
        )
        assertEquals("2–4 学时/周", CourseBlockText.hoursText(s))
        assertEquals(2 to 4, CourseBlockText.weeklyHours(s))
    }

    @Test
    fun `学时区间用的是区间连接号不是减号`() {
        val s = listOf(
            sec(day = 1, from = 1, to = 2, weeks = "1-16"),
            sec(day = 1, from = 3, to = 4, weeks = "1-8")
        )
        val text = CourseBlockText.hoursText(s)
        assertTrue(text, text.contains("–"))
        assertFalse(text, text.contains("-"))
    }

    @Test
    fun `认不出的周次按每周都上算`() {
        // WeekParser 认不出时回空集合，课表格子就是这么画的，学时也必须跟着这么算
        val s = listOf(sec(day = 1, from = 1, to = 2, weeks = "这学期"))
        assertEquals("2 学时/周", CourseBlockText.hoursText(s))
    }

    @Test
    fun `空周次串等于每周都上`() {
        val s = listOf(sec(day = 1, from = 1, to = 2, weeks = ""))
        assertEquals("2 学时/周", CourseBlockText.hoursText(s))
    }

    @Test
    fun `只有一周有课也只算那一周`() {
        val s = listOf(sec(day = 5, from = 5, to = 6, weeks = "3"))
        assertEquals("2 学时/周", CourseBlockText.hoursText(s))
    }

    @Test
    fun `无效分段不参与学时`() {
        // 星期几越界（教务脏数据）的那一段课表上画不出来，学时里也不能算
        val s = listOf(sec(day = 9, from = 1, to = 2), sec(day = 2, from = 1, to = 2))
        assertEquals("2 学时/周", CourseBlockText.hoursText(s))
    }

    @Test
    fun `没有分段就没有学时那句话`() {
        assertEquals("", CourseBlockText.hoursText(emptyList()))
        assertEquals("", CourseBlockText.hoursText(listOf(sec(day = 9))))
        assertNull(CourseBlockText.weeklyHours(emptyList()))
    }

    @Test
    fun `每周学时按周算而不是把各段直接相加`() {
        // 两段同一时段、分属不同周次：任一周里都只有 2 节，相加成 4 就错了
        val s = listOf(
            sec(day = 1, from = 1, to = 2, weeks = "1-8"),
            sec(day = 1, from = 1, to = 2, weeks = "9-16")
        )
        assertEquals("2 学时/周", CourseBlockText.hoursText(s))
    }

    // ------------------------------------------------------------ 拼成一行

    @Test
    fun `学分与学时拼成一行`() {
        val s = listOf(sec(day = 1, from = 1, to = 2))
        assertEquals("5 学分 · 2 学时/周", CourseBlockText.subtitle("5.0", s))
    }

    @Test
    fun `只有学分时只写学分`() {
        assertEquals("5 学分", CourseBlockText.subtitle("5.0", emptyList()))
    }

    @Test
    fun `只有学时时只写学时`() {
        val s = listOf(sec(day = 1, from = 1, to = 2))
        assertEquals("2 学时/周", CourseBlockText.subtitle("", s))
    }

    @Test
    fun `两样都没有就是空串不给空行`() {
        assertEquals("", CourseBlockText.subtitle("", emptyList()))
    }

    @Test
    fun `口径说明里写明学时是本地算的`() {
        val note = CourseBlockText.hoursNote()
        assertTrue(note, note.contains("本地") || note.contains("这里不拿"))
        assertTrue(note, note.contains("一节 = 1 学时"))
    }
}
