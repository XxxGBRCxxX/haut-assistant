package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「简单问题要 40 步」的修法（2026-12-01 用户截图：40 步 / 51 步）。
 *
 * 根因：工作流节点事件（`node_started` / `node_finished`，一次问答 9~16 个节点）
 * 被当成"步"计进「已完成分析（N 步）」与「本轮花费：共 N 步」。它们只是进度，不该算步。
 */
class StepCountTest {

    @Test
    fun `节点不算步`() {
        assertFalse(TraceText.countsAsStep(AgentTrace.Kind.NODE))
        assertTrue(TraceText.countsAsStep(AgentTrace.Kind.THINK))
        assertTrue(TraceText.countsAsStep(AgentTrace.Kind.TOOL))
        assertTrue(TraceText.countsAsStep(AgentTrace.Kind.RESULT))
        assertTrue(TraceText.countsAsStep(AgentTrace.Kind.ERROR))
    }

    @Test
    fun `一次问答的步骤数回到个位数`() {
        // 模拟一次真实回答：18 条节点事件 + 1 思考 + 1 工具 + 1 结果
        val list = ArrayList<AgentTrace.Step>()
        for (i in 1..18) {
            list.add(AgentTrace.Step(AgentTrace.Kind.NODE, "节点$i"))
        }
        list.add(AgentTrace.Step(AgentTrace.Kind.THINK, "先看看工作区"))
        list.add(AgentTrace.Step(AgentTrace.Kind.TOOL, "file.list"))
        list.add(AgentTrace.Step(AgentTrace.Kind.RESULT, "列到了 6 个文件夹"))
        val real = list.filter { TraceText.countsAsStep(it.kind) }
        assertEquals("真实步骤只有 3 步", 3, real.size)
        assertTrue("节点那一堆不该算", list.size - real.size == 18)
    }

    @Test
    fun `节点行有自己的图标前缀`() {
        val line = TraceText.stepLine(AgentTrace.Step(AgentTrace.Kind.NODE, "代码执行"))
        assertTrue(line.startsWith("◦"))
        assertTrue(line.contains("代码执行"))
    }
}
