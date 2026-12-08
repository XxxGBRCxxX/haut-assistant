package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学习通签到日志（`xxt/XxtLog.kt`）——2026-11-19。
 *
 * 重点是「批量签完之后能回顾」：谁签上了、谁跳过、谁失败。
 */
class XxtLogTest {

    private fun row(name: String, k: BatchSign.Kind, note: String = "") =
        BatchSign.Row(name = name, kind = k, note = note)

    @Test
    fun `从批量结果汇总出日志条目`() {
        val rows = listOf(
            row("张三", BatchSign.Kind.OK),
            row("李四", BatchSign.Kind.OK),
            row("王五", BatchSign.Kind.SKIPPED_NO_COURSE),
            row("赵六", BatchSign.Kind.FAILED, "活动已结束")
        )
        val e = XxtLog.of(1000L, "26111917451590201", "高等数学", rows)
        assertEquals(2, e.ok)
        assertEquals(1, e.skip)
        assertEquals(1, e.fail)
        assertEquals(4, e.lines.size)
        assertTrue(e.lines[0].contains("张三"))
    }

    @Test
    fun `编解码往返不掉字段`() {
        val e = XxtLog.Entry(
            atMs = 1000L, activeId = "123", courseName = "英语",
            ok = 1, skip = 2, fail = 3, lines = listOf("A 成功", "B 没有这门课")
        )
        val back = XxtLog.parse(XxtLog.encode(e))!!
        assertEquals(1000L, back.atMs)
        assertEquals("123", back.activeId)
        assertEquals("英语", back.courseName)
        assertEquals(1, back.ok)
        assertEquals(2, back.skip)
        assertEquals(3, back.fail)
        assertEquals(2, back.lines.size)
        assertEquals("A 成功", back.lines[0])
    }

    @Test
    fun `坏行回 null 不崩`() {
        assertEquals(null, XxtLog.parse(""))
        assertEquals(null, XxtLog.parse("不是 JSON"))
        assertEquals(null, XxtLog.parse("""{"a":"1"}"""))
    }

    @Test
    fun `时间没有就不认`() {
        assertEquals(null, XxtLog.parse("""{"t":0,"a":"1"}"""))
    }

    @Test
    fun `标题带时间课程与活动号`() {
        val e = XxtLog.Entry(atMs = 0L, activeId = "999", courseName = "物理")
        val title = XxtLog.title(e)
        assertTrue(title, title.contains("物理"))
        assertTrue(title, title.contains("999"))
    }

    @Test
    fun `课程名为空时说未知课程`() {
        val e = XxtLog.Entry(atMs = 0L, activeId = "1")
        assertTrue(XxtLog.title(e), XxtLog.title(e).contains("未知课程"))
    }

    @Test
    fun `副标题只提非零的项`() {
        val e = XxtLog.Entry(atMs = 0L, activeId = "1", ok = 3)
        val s = XxtLog.subtitle(e)
        assertTrue(s, s.contains("成功 3 个"))
        assertTrue(s, !s.contains("跳过"))
        assertTrue(s, !s.contains("失败"))
    }

    @Test
    fun `明细最多存二十行`() {
        val rows = (1..30).map { row("号" + it, BatchSign.Kind.OK) }
        val e = XxtLog.of(1L, "1", "", rows)
        assertEquals(30, e.lines.size)
        // encode 时截到 20
        val back = XxtLog.parse(XxtLog.encode(e))!!
        assertEquals(20, back.lines.size)
    }
}