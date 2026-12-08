package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 作业与课表对齐、考勤统计（2026-11-30）。
 *
 * 对齐这件事**宁可不显示，也不能挂错课**：把高数作业挂到物理课上，
 * 用户按它去交作业会交错。所以长度差 > 4 一律不算命中。
 */
class XxtAlignTest {

    // ────────────────────────── 归一化与匹配 ──────────────────────────

    @Test
    fun `归一化去掉括号与空白`() {
        assertEquals("高等数学a", XxtAlign.normalize("高等数学A(2026秋)"))
        assertEquals("高等数学a", XxtAlign.normalize(" 高等数学 A （2026秋） "))
        assertEquals("", XxtAlign.normalize(""))
    }

    @Test
    fun `完全相同就命中`() {
        val i = XxtAlign.matchIndex("材料专业导论A", listOf("大学英语", "材料专业导论A", "高等数学"))
        assertEquals(1, i)
    }

    @Test
    fun `括号差异不影响`() {
        val i = XxtAlign.matchIndex("高等数学A(2026秋)", listOf("高等数学A"))
        assertEquals(0, i)
    }

    @Test
    fun `长度差太大不算命中`() {
        // 「物理」不能吃到「物理化学实验」的作业
        assertNull(XxtAlign.matchIndex("物理", listOf("物理化学实验")))
    }

    @Test
    fun `名字完全无关回 null`() {
        assertNull(XxtAlign.matchIndex("心理健康教育", listOf("高等数学", "大学英语")))
    }

    @Test
    fun `多个候选时取更接近的那个`() {
        val i = XxtAlign.matchIndex("材料专业导论", listOf("材料专业导论A", "材料专业导论AB实验"))
        assertEquals(0, i)
    }

    @Test
    fun `空名字回 null`() {
        assertNull(XxtAlign.matchIndex("", listOf("高等数学")))
        assertNull(XxtAlign.matchIndex("  ", listOf("高等数学")))
    }

    @Test
    fun `空课表回 null`() {
        assertNull(XxtAlign.matchIndex("高等数学", emptyList()))
    }

    // ────────────────────────── 课程作业概况 ──────────────────────────

    @Test
    fun `概况写清未交数与总数`() {
        val tasks = listOf(
            XxtWorkText.Task(name = "a", status = "未交"),
            XxtWorkText.Task(name = "b", status = "已交" .let { "已完成" }),
            XxtWorkText.Task(name = "c", status = "未完成")
        )
        val line = XxtAlign.courseTaskLine(tasks)
        assertTrue(line, line.contains("未交 2 项"))
        assertTrue(line, line.contains("共 3 项"))
    }

    @Test
    fun `都交了就说都交了`() {
        val tasks = listOf(XxtWorkText.Task(name = "a", status = "已完成"))
        assertTrue(XxtAlign.courseTaskLine(tasks).contains("都交了"))
    }

    @Test
    fun `没有作业时不编`() {
        assertTrue(XxtAlign.courseTaskLine(emptyList()).contains("没有"))
    }

    // ────────────────────────── 考勤（本机日志） ──────────────────────────

    private fun entry(at: Long, course: String, ok: Int, fail: Int = 0) =
        XxtLog.Entry(atMs = at, activeId = "a", courseName = course, ok = ok, fail = fail)

    @Test
    fun `考勤按场次与人次分开统计`() {
        val list = listOf(
            entry(1000, "高等数学", ok = 3),
            entry(2000, "高等数学", ok = 2, fail = 1),
            entry(3000, "大学英语", ok = 4)
        )
        val a = XxtAlign.attendance(list)
        assertEquals(3, a.sessions)
        assertEquals(9, a.okCount)
        assertEquals(1, a.failCount)
        assertEquals(3000L, a.lastAtMs)
        assertTrue(a.hasData)
    }

    @Test
    fun `按课程分组并按场次排序`() {
        val list = listOf(
            entry(1000, "A", 1), entry(2000, "A", 1), entry(3000, "B", 1)
        )
        val a = XxtAlign.attendance(list)
        assertEquals("A", a.byCourse[0].first)
        assertEquals(2, a.byCourse[0].second)
    }

    @Test
    fun `可以只统计本学期`() {
        val list = listOf(entry(1000, "A", 1), entry(5000, "A", 1))
        assertEquals(1, XxtAlign.attendance(list, fromMs = 2000).sessions)
    }

    @Test
    fun `没有课程名的不进分组但不丢统计`() {
        val list = listOf(entry(1000, "", 2))
        val a = XxtAlign.attendance(list)
        assertEquals(1, a.sessions)
        assertTrue(a.byCourse.isEmpty())
    }

    @Test
    fun `空日志回空结果`() {
        val a = XxtAlign.attendance(emptyList())
        assertEquals(0, a.sessions)
        assertTrue(!a.hasData)
    }

    @Test
    fun `口径说明不许说成出勤率`() {
        assertTrue(XxtAlign.ATTENDANCE_WHY.contains("本机日志"))
        assertTrue(!XxtAlign.ATTENDANCE_WHY.contains("出勤率"))
    }
}
