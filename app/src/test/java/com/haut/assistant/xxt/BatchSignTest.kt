package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 批量签到的结果与过滤（`xxt/BatchSign.kt`）——2026-11-19。
 *
 * 最要紧的一条：**「跳过（没有这门课）」不许写成「失败」** ——
 * 前者是「这人本来就不用签」，后者是「签的时候出问题了」，对用户是两件事。
 */
class BatchSignTest {

    private fun row(name: String, k: BatchSign.Kind, note: String = "") =
        BatchSign.Row(name = name, kind = k, note = note)

    @Test
    fun `成功的行写成功`() {
        assertEquals("张三 成功", BatchSign.line(row("张三", BatchSign.Kind.OK)))
    }

    @Test
    fun `跳过的行写没有这门课`() {
        assertEquals("李四 没有这门课", BatchSign.line(row("李四", BatchSign.Kind.SKIPPED_NO_COURSE)))
    }

    @Test
    fun `失败的行带上服务器原话`() {
        val s = BatchSign.line(row("王五", BatchSign.Kind.FAILED, "活动已结束"))
        assertTrue(s, s.contains("失败"))
        assertTrue(s, s.contains("活动已结束"))
    }

    @Test
    fun `汇总把跳过与失败分开数`() {
        val rows = listOf(
            row("A", BatchSign.Kind.OK),
            row("B", BatchSign.Kind.OK),
            row("C", BatchSign.Kind.SKIPPED_NO_COURSE),
            row("D", BatchSign.Kind.FAILED, "x")
        )
        val s = BatchSign.summary(rows)
        assertTrue(s, s.contains("4 个账号"))
        assertTrue(s, s.contains("成功 2 个"))
        assertTrue(s, s.contains("跳过 1 个"))
        assertTrue(s, s.contains("失败 1 个"))
    }

    @Test
    fun `全是成功时不提跳过与失败`() {
        val s = BatchSign.summary(listOf(row("A", BatchSign.Kind.OK)))
        assertTrue(s, !s.contains("跳过"))
        assertTrue(s, !s.contains("失败"))
    }

    @Test
    fun `没有账号时明说去加账号`() {
        assertTrue(BatchSign.summary(emptyList()).contains("账号"))
    }

    @Test
    fun `有这门课才签`() {
        assertTrue(BatchSign.shouldSign(setOf("c1", "c2"), "c2"))
        assertTrue(!BatchSign.shouldSign(setOf("c1"), "c9"))
    }

    @Test
    fun `目标课程为空时不签`() {
        // 主账号没反查出 courseId（活动列表里找不到）→ 宁可不签，也不要瞎签
        assertTrue(!BatchSign.shouldSign(setOf("c1"), ""))
    }

    @Test
    fun `名字空时用未命名`() {
        assertEquals("未命名 成功", BatchSign.line(row("", BatchSign.Kind.OK)))
    }
}