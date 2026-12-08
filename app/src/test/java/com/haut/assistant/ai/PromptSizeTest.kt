package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **每轮实际发出去多少字**（2026-12-04）。
 *
 * 这几条钉的是「说真话」：没发过就说没有（`decode` 回 null）、
 * 为 0 的项不写进摘要、建议只在比例真够大时才给。
 */
class PromptSizeTest {

    @Test
    fun `四段分别量长度并求和`() {
        val p = PromptSize.of("提示词六十字", "", "上文", "问题")
        assertEquals(0, p.carry)
        assertEquals(2, p.context)
        assertEquals(2, p.question)
        assertEquals(p.seed + 2 + 2, p.total)
    }

    @Test
    fun `编码解码来回一致`() {
        val p = PromptSize.Parts(seed = 640, carry = 0, context = 320, question = 22)
        val rec = PromptSize.decode(PromptSize.encode(p, 1_733_300_000_000L))
        assertEquals(p, rec?.parts)
        assertEquals(1_733_300_000_000L, rec?.atMs)
    }

    @Test
    fun `没发过消息时回空而不是零`() {
        // 0,0,0,0 是「没有数据」，不是「发了 0 字」——界面据此说「还没发过」
        assertNull(PromptSize.decode(""))
        assertNull(PromptSize.decode("0,0,0,0,1733300000000"))
        assertNull(PromptSize.decode("乱写的"))
        assertNull(PromptSize.decode("640,0,0,22"))
        assertNull(PromptSize.decode("-1,0,0,22,1"))
        assertTrue(PromptSize.Parts().empty)
    }

    @Test
    fun `摘要只写有内容的那几段`() {
        val line = PromptSize.line(PromptSize.Parts(seed = 640, carry = 0, context = 320, question = 22))
        assertTrue(line.startsWith("上一轮共 982 字（"))
        assertTrue(line.contains("提示词 640"))
        assertTrue(line.contains("上文 320"))
        assertTrue(line.contains("问题 22"))
        assertTrue("0 的那项不该写出来", !line.contains("工具返回"))
    }

    @Test
    fun `摘要没数据时说清楚`() {
        assertTrue(PromptSize.line(PromptSize.Parts()).contains("还没有发过"))
    }

    @Test
    fun `提示词占大头才建议切换注入模式`() {
        val heavy = PromptSize.Parts(seed = 6400, carry = 0, context = 0, question = 20)
        assertTrue(PromptSize.hint(heavy).contains("只注入一次"))
        val light = PromptSize.Parts(seed = 100, carry = 0, context = 0, question = 20)
        assertEquals("", PromptSize.hint(light))
        // 提示词占八成但总量才一百多字：省不出来，不许反过来劝人改设置
        val tiny = PromptSize.Parts(seed = 140, carry = 0, context = 0, question = 20)
        assertEquals("", PromptSize.hint(tiny))
        assertEquals("", PromptSize.hint(PromptSize.Parts()))
    }

    @Test
    fun `工具返回占大头时说的是另一句`() {
        // 总量要够大才出建议（HINT_MIN_TOTAL），所以这里用真的工具返回量级
        val p = PromptSize.Parts(seed = 100, carry = 9_000, context = 0, question = 20)
        assertTrue(PromptSize.hint(p).contains("工具"))
        assertTrue(!PromptSize.hint(p).contains("只注入一次"))
    }

    @Test
    fun `百分比与取整不越界`() {
        assertEquals(64, PromptSize.pct(640, 1000))
        assertEquals(0, PromptSize.pct(5, 0))
        assertEquals(100, PromptSize.pct(1000, 1000))
        assertEquals(0, PromptSize.pct(-3, 100))
    }

    @Test
    fun `长数字按千位分组`() {
        assertEquals("0", PromptSize.num(0))
        assertEquals("999", PromptSize.num(999))
        assertEquals("1,234", PromptSize.num(1234))
        assertEquals("1,234,567", PromptSize.num(1_234_567))
        assertEquals("-12,345", PromptSize.num(-12_345))
    }

    @Test
    fun `时刻给不出就回空`() {
        assertEquals("", PromptSize.clock(0L))
        val s = PromptSize.clock(System.currentTimeMillis())
        assertEquals(5, s.length)
        assertTrue(s.contains(":"))
    }
}
