package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.36.0：思考流程的「降噪」——用户截图里一屏十几行
 * 「开始 / 开始·完成 / 代码执行 / 代码执行·完成…」，一次问答刷出 16 行。
 */
class TraceNoiseTest {

    private fun start(t: String) = AgentTrace.Step(AgentTrace.Kind.NODE, t)

    @Test
    fun `完成事件就地改上一条，不新增行`() {
        var list = emptyList<AgentTrace.Step>()
        list = AgentTrace.node(list, "代码执行")
        list = AgentTrace.node(list, "代码执行 · 完成")
        assertEquals(1, list.size)
        assertEquals("代码执行 · 完成", list[0].text)
    }

    @Test
    fun `同名节点连续出现只留一条`() {
        var list = emptyList<AgentTrace.Step>()
        list = AgentTrace.node(list, "知识检索")
        list = AgentTrace.node(list, "知识检索")
        assertEquals(1, list.size)
    }

    @Test
    fun `没见过来完成事件也不凭空补一行`() {
        val list = AgentTrace.node(emptyList(), "知识检索 · 完成")
        assertTrue(list.isEmpty())
    }

    @Test
    fun `模型名与开始结束算噪音`() {
        assertTrue(AgentTrace.isNoise("DeepSeekv4.1-flash-1017"))
        assertTrue(AgentTrace.isNoise("gpt-4o"))
        assertTrue(AgentTrace.isNoise("开始"))
        assertTrue(AgentTrace.isNoise("结束"))
        assertFalse(AgentTrace.isNoise("代码执行"))
        assertFalse(AgentTrace.isNoise("知识检索"))
        // 「解析」带数字但不是模型名，别误伤
        assertFalse(AgentTrace.isNoise("条件分支 4"))
    }

    @Test
    fun `噪音节点进不来`() {
        var list = emptyList<AgentTrace.Step>()
        list = AgentTrace.node(list, "DeepSeekv4.1-flash-1017")
        list = AgentTrace.node(list, "开始")
        assertTrue(list.isEmpty())
    }

    @Test
    fun `步数只数工具，节点单独算`() {
        val list = listOf(
            AgentTrace.Step(AgentTrace.Kind.NODE, "代码执行"),
            AgentTrace.Step(AgentTrace.Kind.TOOL, "第 1/12 步 查课表"),
            AgentTrace.Step(AgentTrace.Kind.RESULT, "3 门课"),
            AgentTrace.Step(AgentTrace.Kind.NODE, "知识检索")
        )
        assertEquals(1, AgentTrace.answerSteps(list))
        assertEquals(2, AgentTrace.nodeCount(list))
    }

    @Test
    fun `compact 把重复节点并掉、噪音丢掉`() {
        val list = listOf(
            start("开始"),
            start("代码执行"),
            start("代码执行 · 完成"),
            start("代码执行"),
            AgentTrace.Step(AgentTrace.Kind.TOOL, "查课表"),
            AgentTrace.Step(AgentTrace.Kind.TOOL, "查课表"),
            start("DeepSeekv4.1-flash-1017")
        )
        val out = AgentTrace.compact(list)
        assertEquals(2, out.size)
        assertEquals("代码执行 · 完成", out[0].text)
        assertEquals(AgentTrace.Kind.TOOL, out[1].kind)
    }

    @Test
    fun `nodeKey 去掉完成后缀`() {
        assertEquals("代码执行", AgentTrace.nodeKey("代码执行 · 完成"))
        assertEquals("代码执行", AgentTrace.nodeKey("代码执行"))
        assertEquals("获取当前时间", AgentTrace.nodeKey("获取当前时间 · 完成"))
    }
}
