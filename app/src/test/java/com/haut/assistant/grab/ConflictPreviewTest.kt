package com.haut.assistant.grab

import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 选课冲突预演（2026-11-30）。
 *
 * 两条判据缺一不可：**同一天 + 节次交叠 + 周次有交集**。
 * 只有节次交叠、周次错开的两门课**不算冲突** —— 那正是排课的正常做法。
 */
class ConflictPreviewTest {

    private fun c(name: String, day: Int, s: Int, e: Int, weeks: String = "", room: String = "A101") =
        Course(name = name, sections = listOf(
            CourseSection(day = day, startPeriod = s, endPeriod = e, weeks = weeks, room = room)
        ))

    @Test
    fun `同天同节同周要撞`() {
        val hits = ConflictPreview.check(listOf(c("高数", 1, 1, 2, "1-16")), 1, 1, 2, "1-16")
        assertEquals(1, hits.size)
        assertEquals("高数", hits[0].courseName)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16), hits[0].weeks)
    }

    @Test
    fun `不同天不撞`() {
        assertTrue(ConflictPreview.check(listOf(c("高数", 1, 1, 2)), 2, 1, 2, "").isEmpty())
    }

    @Test
    fun `节次不交叠不撞`() {
        // 已有 1-2 节，想选 3-4 节
        assertTrue(ConflictPreview.check(listOf(c("高数", 1, 1, 2)), 1, 3, 4, "").isEmpty())
    }

    @Test
    fun `部分交叠也算撞`() {
        // 已有 2-3 节，想选 3-4 节：第 3 节撞
        val hits = ConflictPreview.check(listOf(c("高数", 1, 2, 3)), 1, 3, 4, "")
        assertEquals(1, hits.size)
    }

    @Test
    fun `周次错开不撞`() {
        // 已有 1-8 周，想选 9-16 周：同一节也不撞
        assertTrue(ConflictPreview.check(listOf(c("高数", 1, 1, 2, "1-8")), 1, 1, 2, "9-16").isEmpty())
    }

    @Test
    fun `部分周撞时只报交集那几周`() {
        val hits = ConflictPreview.check(listOf(c("高数", 1, 1, 2, "1-8")), 1, 1, 2, "5-12")
        assertEquals(1, hits.size)
        assertEquals(listOf(5, 6, 7, 8), hits[0].weeks)
        val line = ConflictPreview.lineOf(hits[0])
        assertTrue(line, line.contains("第 5-8 周"))
    }

    @Test
    fun `空周次按每周算`() {
        val hits = ConflictPreview.check(listOf(c("高数", 1, 1, 2, "")), 1, 1, 2, "3-5")
        assertEquals(1, hits.size)
        // 一边是「每周」时，交集说不清是哪几周 → 报空表示每周
        assertTrue(hits[0].weeks.isEmpty())
        assertTrue(ConflictPreview.lineOf(hits[0]).contains("每周"))
    }

    @Test
    fun `非法输入回空`() {
        assertTrue(ConflictPreview.check(listOf(c("高数", 1, 1, 2)), 0, 1, 2, "").isEmpty())
        assertTrue(ConflictPreview.check(listOf(c("高数", 1, 1, 2)), 8, 1, 2, "").isEmpty())
        assertTrue(ConflictPreview.check(listOf(c("高数", 1, 1, 2)), 1, 3, 2, "").isEmpty())
    }

    @Test
    fun `一门课多段只报撞上的那一段`() {
        val course = Course(
            name = "英语",
            sections = listOf(
                CourseSection(day = 1, startPeriod = 1, endPeriod = 2),
                CourseSection(day = 3, startPeriod = 5, endPeriod = 6)
            )
        )
        val hits = ConflictPreview.check(listOf(course), 3, 5, 6, "")
        assertEquals(1, hits.size)
        assertEquals(5, hits[0].startPeriod)
    }

    @Test
    fun `周次压成紧凑写法`() {
        assertEquals("1-3", ConflictPreview.compactWeeks(listOf(1, 2, 3)))
        assertEquals("1-3,5", ConflictPreview.compactWeeks(listOf(1, 2, 3, 5)))
        assertEquals("1,2", ConflictPreview.compactWeeks(listOf(1, 2)))
        assertEquals("", ConflictPreview.compactWeeks(emptyList()))
    }

    @Test
    fun `总结说清撞了几段与是否只在部分周撞`() {
        val partial = ConflictPreview.check(listOf(c("高数", 1, 1, 2, "1-8")), 1, 1, 2, "5-12")
        assertTrue(ConflictPreview.summary(partial, "5-12").contains("只是这几周撞"))
        val empty = ConflictPreview.check(emptyList(), 1, 1, 2, "")
        assertTrue(ConflictPreview.summary(empty, "").contains("没有冲突"))
    }

    @Test
    fun `节次区间判定本身`() {
        assertTrue(ConflictPreview.overlap(1, 2, 2, 3))
        assertTrue(ConflictPreview.overlap(1, 4, 2, 3))
        assertFalse(ConflictPreview.overlap(1, 2, 3, 4))
    }

    // ---------- 2026-12-14：总结不许把「每周都撞」说成「只是这几周」 ----------

    @Test
    fun `每周都撞时不许说只是这几周`() {
        // 已有课周次为空 = 每周；待选的 5-12 周只是「想选的那门课」的周次
        val hits = ConflictPreview.check(listOf(c("高数", 1, 1, 2, "")), 1, 1, 2, "5-12")
        val text = ConflictPreview.summary(hits, "5-12")
        assertFalse(text.contains("只是这几周撞"))
        assertTrue(text, text.contains("每周都上"))
    }

    @Test
    fun `周次认不出时要人自己核一眼`() {
        val hits = ConflictPreview.check(listOf(c("形势与政策", 1, 1, 2, "见通知")), 1, 1, 2, "5-12")
        assertEquals(1, hits.size)
        assertTrue(hits[0].weeksUnknown)
        val text = ConflictPreview.summary(hits, "5-12")
        assertFalse("认不出时不能说其余周次可以上", text.contains("只是这几周撞"))
        assertTrue(text, text.contains("认不出"))
        assertTrue(ConflictPreview.lineOf(hits[0]).contains("认不出"))
    }

    @Test
    fun `待选那门课的周次认不出也算认不出`() {
        val hits = ConflictPreview.check(listOf(c("高数", 1, 1, 2, "1-16")), 1, 1, 2, "见通知")
        assertTrue(hits.isNotEmpty())
        assertTrue(hits[0].weeksUnknown)
    }

    @Test
    fun `两边周次都写清时才是只是这几周`() {
        val hits = ConflictPreview.check(listOf(c("高数", 1, 1, 2, "1-8")), 1, 1, 2, "5-12")
        assertFalse(hits[0].weeksUnknown)
        val text = ConflictPreview.summary(hits, "5-12")
        assertTrue(text, text.contains("只是这几周撞"))
        assertTrue(text, text.contains("其余周次可以上"))
    }

    @Test
    fun `每周与部分周混在一起时两句话都说`() {
        val list = listOf(
            c("高数", 1, 1, 2, ""),
            c("英语", 1, 1, 2, "1-8")
        )
        val hits = ConflictPreview.check(list, 1, 1, 2, "5-12")
        assertEquals(2, hits.size)
        val text = ConflictPreview.summary(hits, "5-12")
        assertTrue(text, text.contains("每周都上"))
        assertFalse(text.contains("其余周次可以上"))
    }
}
