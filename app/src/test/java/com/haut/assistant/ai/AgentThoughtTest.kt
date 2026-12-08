package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 深度思考（2026-12-01 用户：「没有深度思考的内容」）。
 *
 * Dify 的 `agent_thought` 事件里带着思考、工具、观察，以前整条被丢掉。
 * 这里钉解析：三种字段都要能取出来，普通增量事件不受影响。
 */
class AgentThoughtTest {

    @Test
    fun `agent_thought 的思考与工具都能解析`() {
        // 注：Kotlin 的 raw string 里 `\` 是**字面反斜杠**，不能用来续行（第一版就这么写，JSON 直接坏了）
        val line = "data: " + """{"event":"agent_thought","id":"t1","thought":"先看看课表里今天有几节",""" +
            """"tool":"app.gradequery","tool_input":"{\"term\":\"2026-1\"}",""" +
            """"observation":"查到了 3 门课","conversation_id":"c1"}"""
        val ev = AiText.parseLine(line)!!
        assertEquals("agent_thought", ev.event)
        assertTrue(ev.thought.contains("先看看课表"))
        assertEquals("app.gradequery", ev.tool)
        assertTrue(ev.toolInput.contains("2026-1"))
        assertTrue(ev.observation.contains("3 门课"))
        assertEquals("c1", ev.conversationId)
    }

    @Test
    fun `reasoning_content 这种非标准字段也认`() {
        val line = """data: {"event":"message","answer":"","reasoning_content":"让我想想这道题"}"""
        val ev = AiText.parseLine(line)!!
        assertEquals("让我想想这道题", ev.thought)
    }

    @Test
    fun `普通增量事件照旧`() {
        val ev = AiText.parseLine("""data: {"event":"message","answer":"明天第一节"}""")!!
        assertEquals("明天第一节", ev.answer)
        assertTrue(ev.thought.isEmpty())
        assertTrue(ev.tool.isEmpty())
    }

    @Test
    fun `空事件的处理`() {
        // 只有 event 名的（心跳/占位）：解析得出来，但 answer/思考/工具全空 —— 下游据此跳过
        val ping = AiText.parseLine("""data: {"event":"ping"}""")
        if (ping != null) {
            assertTrue(ping.answer.isEmpty())
            assertTrue(ping.thought.isEmpty())
            assertTrue(ping.tool.isEmpty())
        }
        // [DONE] 与非 data 行一律丢掉
        assertTrue(AiText.parseLine("data: [DONE]") == null)
        assertTrue(AiText.parseLine("event: message") == null)
    }

    /**
     * 2026-12-01 实测：这台服务器**不发 agent_thought**，发的是工作流节点事件
     * （`node_started` / `node_finished`，`data.title` 是中文节点名）。
     * 所以我们把节点名当"正在干什么"显示 —— 这条钉住解析。
     */
    @Test
    fun `工作流节点名能解析出来`() {
        val line = "data: " + """{"event":"node_started","conversation_id":"c","data":{"id":"x",""" +
            """"node_type":"code","title":"代码执行","index":1}}"""
        val ev = AiText.parseLine(line)!!
        assertEquals("node_started", ev.event)
        assertEquals("代码执行", ev.node)
    }

    @Test
    fun `节点完成事件也带标题`() {
        val line = "data: " + """{"event":"node_finished","data":{"title":"用户范围限制"}}"""
        val ev = AiText.parseLine(line)!!
        assertEquals("用户范围限制", ev.node)
    }
}
