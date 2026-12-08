package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 执行轨迹（2026-11-30）：分类、去重、截断、计划抽取。 */
class AgentTraceTest {

    private fun st(k: AgentTrace.Kind, t: String) = AgentTrace.Step(k, t)

    @Test
    fun `追加并按类型标注`() {
        var list = emptyList<AgentTrace.Step>()
        list = AgentTrace.add(list, st(AgentTrace.Kind.THINK, "先查成绩"))
        list = AgentTrace.add(list, st(AgentTrace.Kind.TOOL, "查成绩"))
        list = AgentTrace.add(list, st(AgentTrace.Kind.RESULT, "查到 20 门"))
        assertEquals(3, list.size)
        assertEquals("思考 · 先查成绩", AgentTrace.line(list[0]))
        assertEquals("调用 · 查成绩", AgentTrace.line(list[1]))
        assertEquals("结果 · 查到 20 门", AgentTrace.line(list[2]))
    }

    @Test
    fun `连续重复的同类同文合掉`() {
        var list = emptyList<AgentTrace.Step>()
        list = AgentTrace.add(list, st(AgentTrace.Kind.TOOL, "查课表"))
        list = AgentTrace.add(list, st(AgentTrace.Kind.TOOL, "查课表"))
        assertEquals(1, list.size)
    }

    @Test
    fun `不同类型同文不去重`() {
        var list = emptyList<AgentTrace.Step>()
        list = AgentTrace.add(list, st(AgentTrace.Kind.TOOL, "查课表"))
        list = AgentTrace.add(list, st(AgentTrace.Kind.RESULT, "查课表"))
        assertEquals(2, list.size)
    }

    @Test
    fun `限制长度只留最后几步`() {
        var list = emptyList<AgentTrace.Step>()
        for (i in 1..10) list = AgentTrace.add(list, st(AgentTrace.Kind.TOOL, "t$i"))
        assertEquals(3, AgentTrace.trim(list, 3).size)
        assertEquals("t10", AgentTrace.trim(list, 3).last().text)
    }

    @Test
    fun `计划抽取取工具块之前的文字`() {
        val answer = "我先查成绩，再算目标绩点。\n```tool\n{\"tool\":\"app.grades\"}\n```"
        val plan = AgentTrace.planTextOf(answer)
        assertTrue(plan.contains("先查成绩"))
        assertTrue(!plan.contains("```"))
    }

    @Test
    fun `没有工具块时整段算计划`() {
        assertEquals("直接回答", AgentTrace.planTextOf("直接回答"))
    }

    @Test
    fun `过长计划截断加省略号`() {
        val long = "啊".repeat(300)
        val plan = AgentTrace.planTextOf(long, 50)
        assertTrue(plan.length <= 51)
        assertTrue(plan.endsWith("…"))
    }

    @Test
    fun `空回答回空串`() {
        assertEquals("", AgentTrace.planTextOf(""))
        assertEquals("", AgentTrace.planTextOf("   "))
    }
}
