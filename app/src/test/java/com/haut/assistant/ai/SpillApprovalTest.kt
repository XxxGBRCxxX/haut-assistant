package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 落盘分页与审批预览的纯逻辑测试（2026-12-14）。
 *
 * 只测不碰 Context 的部分：切页、页数、说明文字、参数预览、文件名安全化。
 */
class SpillApprovalTest {

    @Test
    fun slice_startsAtOffset() {
        assertEquals("cdef", Spill.slice("abcdefgh", 2, 4))
    }

    @Test
    fun slice_clampsPastEnd() {
        assertEquals("fgh", Spill.slice("abcdefgh", 5, 100))
    }

    @Test
    fun slice_offsetBeyondLengthIsEmpty() {
        assertEquals("", Spill.slice("abc", 10, 4))
    }

    @Test
    fun slice_emptyText() {
        assertEquals("", Spill.slice("", 0, 10))
    }

    @Test
    fun slice_nonPositiveLimitUsesDefaultPage() {
        val text = "x".repeat(Spill.PAGE + 10)
        assertEquals(Spill.PAGE, Spill.slice(text, 0, 0).length)
    }

    @Test
    fun pageCount_roundsUp() {
        assertEquals(1, Spill.pageCount(1))
        assertEquals(1, Spill.pageCount(Spill.PAGE))
        assertEquals(2, Spill.pageCount(Spill.PAGE + 1))
    }

    @Test
    fun pageCount_zeroIsZeroPages() {
        assertEquals(0, Spill.pageCount(0))
    }

    @Test
    fun notice_carriesPathAndTotal() {
        val n = Spill.notice("/data/spill/a.txt", 51234)
        assertTrue(n.contains("/data/spill/a.txt"))
        assertTrue(n.contains("51234"))
        assertTrue(n.contains("spill.read"))
    }

    @Test
    fun safeTool_keepsDotsAndReplacesOthers() {
        assertEquals("file.write", Spill.safeTool("file.write"))
        assertEquals("a_b_c", Spill.safeTool("a b/c"))
        assertEquals("phone_tap", Spill.safeTool("phone:tap"))
    }

    @Test
    fun previewOf_collapsesNewlines() {
        assertEquals("a b c", Approval.previewOf("a\nb\r\nc"))
    }

    @Test
    fun previewOf_truncatesAt120() {
        val p = Approval.previewOf("x".repeat(200))
        assertEquals(118, p.length)  // 117 + 省略号
        assertTrue(p.endsWith("…"))
    }

    @Test
    fun previewOf_shortArgUntouched() {
        assertEquals("{\"a\":1}", Approval.previewOf("{\"a\":1}"))
    }

    @Test
    fun askEnabledKeyIsStable() {
        // 偏好键一旦改了，用户之前点过的「不再问」就全丢
        assertEquals("ai_ask_write", Approval.KEY_ASK_WRITE)
    }
}
