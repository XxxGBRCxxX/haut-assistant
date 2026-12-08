package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多步任务循环的账本（2026-11-30 第三批）。
 *
 * 钉三件事：上一步的结果**不许被覆盖**、太长时**保留最近那部分并说明**、
 * 步数用完**不许说「做完了」**。
 */
class AgentLoopTest {

    @Test
    fun `上一步的结果会累积而不是覆盖`() {
        var carry = AgentLoop.carryOf("", "第一步：查到三门课")
        carry = AgentLoop.carryOf(carry, "第二步：GPA 3.42")
        assertTrue(carry.contains("第一步"))
        assertTrue(carry.contains("第二步"))
        assertTrue("两条之间要有分隔", carry.contains("---"))
    }

    @Test
    fun `超长只保留最近的那一段并写明省略`() {
        val first = "A".repeat(4000)
        val second = "B".repeat(4000)
        val carry = AgentLoop.carryOf(first, second, max = 1000)
        assertTrue("要写明较早的省略了", carry.startsWith(AgentLoop.OMITTED_HINT))
        assertTrue("最近的这一步要在", carry.contains("B"))
        assertFalse("最早的那一步可以丢", carry.contains("A"))
        assertTrue(carry.length <= 1200)
    }

    @Test
    fun `空结果不往账本里塞空行`() {
        assertEquals("第一步", AgentLoop.carryOf("第一步", "   "))
        assertEquals("第一步", AgentLoop.carryOf("", " 第一步 "))
    }

    @Test
    fun `步数边界`() {
        assertTrue(AgentLoop.canContinue(0))
        assertTrue(AgentLoop.canContinue(AgentLoop.MAX_ROUNDS - 1))
        assertFalse(AgentLoop.canContinue(AgentLoop.MAX_ROUNDS))
        assertEquals("第 3/" + AgentLoop.MAX_ROUNDS + " 步", AgentLoop.stepHead(3))
        assertTrue("长流程至少 12 步", AgentLoop.MAX_ROUNDS >= 12)
    }

    @Test
    fun `没做完就说没做完`() {
        val t = AgentLoop.exhausted()
        assertTrue(t.contains("没做完"))
        assertTrue(t.contains(AgentLoop.MAX_ROUNDS.toString()))
        assertFalse("不许假装成功", t.contains("已完成"))
    }

    @Test
    fun `拒绝要作为一条结果告诉模型`() {
        val t = AgentLoop.rejected("file.delete")
        assertTrue(t.contains("没有同意"))
        assertTrue(t.contains("file.delete"))
        assertTrue("不许让它重试同一步", t.contains("不要重试"))
    }
}
