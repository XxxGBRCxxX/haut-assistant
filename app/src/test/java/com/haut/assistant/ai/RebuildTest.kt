package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **一键重建上下文**（2026-12-04）。
 *
 * 名字与 key 都是给人看的：名字要能看出「从哪来」，key 必须是本机那种
 * `fork-…`（否则下一句又被当成服务端会话发出去，重建等于白做）。
 */
class RebuildTest {

    @Test
    fun `新会话名字带后缀`() {
        assertEquals("写散文（重建）", Rebuild.title("写散文"))
        assertEquals("新会话（重建）", Rebuild.title("   "))
    }

    @Test
    fun `太长的名字截短再加后缀`() {
        val long = "很".repeat(80)
        val t = Rebuild.title(long)
        assertTrue(t.endsWith(Rebuild.SUFFIX))
        assertTrue("截短之后不该比上限长太多", t.length <= Rebuild.TITLE_MAX + 1 + Rebuild.SUFFIX.length)
        assertTrue(t.contains("…"))
    }

    @Test
    fun `重建出来的key是本机会话`() {
        val plan = Rebuild.plan("写散文", 1_733_300_000_000L)
        assertEquals("fork-1733300000000", plan.key)
        // 关键：这个 key 不能被当成服务端 id 发出去
        assertTrue(ConvKey.isLocal(plan.key))
        assertEquals("", ConvKey.serverIdFor(plan.key))
    }

    @Test
    fun `撞了已有会话就换后缀`() {
        val taken = setOf("fork-1733300000000")
        val plan = Rebuild.plan("写散文", 1_733_300_000_000L, taken)
        assertEquals("fork-1733300000000-2", plan.key)
    }

    @Test
    fun `抄了几条要说清`() {
        assertTrue(Rebuild.note(6).contains("6 条本机记录"))
        assertTrue("必须说明服务端从零开始", Rebuild.note(6).contains("从零开始"))
        assertTrue(Rebuild.note(0).contains("空会话"))
    }
}
