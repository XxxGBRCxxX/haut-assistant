package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.54.0：最小 MCP 客户端（C11）——请求构建与回包解析。 */
class McpPlanTest {

    @Test
    fun `list 请求是 JSON-RPC`() {
        val req = McpPlan.listRequest(7)
        assertTrue(req.contains("\"jsonrpc\":\"2.0\""))
        assertTrue(req.contains("\"method\":\"tools/list\""))
        assertTrue(req.contains("\"id\":7"))
    }

    @Test
    fun `call 请求带工具名与参数对象`() {
        val req = McpPlan.callRequest(2, "get_weather", "{\"city\":\"郑州\"}")
        assertTrue(req.contains("tools/call"))
        assertTrue(req.contains("get_weather"))
        assertTrue(req.contains("郑州"))
    }

    @Test
    fun `参数不是对象时回空对象，不抛`() {
        val req = McpPlan.callRequest(1, "x", "not json")
        assertTrue(req.contains("\"arguments\":{}"))
    }

    @Test
    fun `解析 tools list`() {
        val resp = """{"jsonrpc":"2.0","id":1,"result":{"tools":[
            {"name":"get_weather","description":"查天气"},
            {"name":"add","description":""},
            {"description":"没有名字的丢掉"}
        ]}}"""
        val tools = McpPlan.parseTools(resp)
        assertEquals(2, tools.size)
        assertEquals("get_weather", tools[0].name)
    }

    @Test
    fun `解析 call 结果拼 content`() {
        val resp = """{"result":{"content":[{"type":"text","text":"晴 25 度"},{"type":"text","text":"风力 2 级"}]}}"""
        val (ok, text) = McpPlan.parseCall(resp)
        assertTrue(ok)
        assertTrue(text.contains("晴 25 度"))
        assertTrue(text.contains("风力 2 级"))
    }

    @Test
    fun `isError 与 error 都要如实报`() {
        val (ok1, t1) = McpPlan.parseCall("""{"result":{"isError":true,"content":[{"type":"text","text":"参数错了"}]}}""")
        assertFalse(ok1)
        assertTrue(t1.contains("参数错了"))
        val (ok2, t2) = McpPlan.parseCall("""{"error":{"message":"method not found"}}""")
        assertFalse(ok2)
        assertTrue(t2.contains("method not found"))
    }

    @Test
    fun `回包不是 JSON 时给原文`() {
        val (ok, text) = McpPlan.parseCall("<html>bad gateway</html>")
        assertFalse(ok)
        assertTrue(text.contains("bad gateway"))
    }
}
