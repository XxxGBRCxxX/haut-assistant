package com.haut.assistant.ai

import com.haut.assistant.net.NetLog
import com.haut.assistant.net.NetReplay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.48.0：cURL 复现（E4）、子代理写权限（C5）。 */
class Wave5Test {

    private fun entry(headers: Map<String, String> = mapOf("Content-Type" to "application/json")) = NetLog.Entry(
        seq = 1, at = 0L, via = "测试", method = "POST",
        url = "https://example.com/api/x?a=1", status = 200, ms = 12,
        reqHeaders = headers, reqBody = "{\"q\":\"你好\"}", respBody = "", error = ""
    )

    @Test
    fun `cURL 生成方法与地址`() {
        val c = NetReplay.curl(entry())
        assertTrue(c.contains("curl -X POST"))
        assertTrue(c.contains("https://example.com/api/x?a=1"))
        assertTrue(c.contains("--data-raw"))
    }

    @Test
    fun `凭据头不导出`() {
        val c = NetReplay.curl(entry(mapOf("Cookie" to "a=1", "Authorization" to "Bearer x", "Accept" to "*/*")))
        assertFalse("Cookie 的值不该出现", c.contains("Cookie: a=1"))
        assertFalse(c.contains("Bearer x"))
        assertTrue(c.contains("<省略"))
        assertTrue(c.contains("Accept"))
    }

    @Test
    fun `子代理默认不能写文件`() {
        assertFalse(SubAgentPlan.toolAllowed("file.write"))
        assertFalse(SubAgentPlan.toolAllowed("file.patch"))
        assertTrue(SubAgentPlan.toolAllowed("file.read"))
    }

    @Test
    fun `显式开写权限后只放出四个工具`() {
        assertTrue(SubAgentPlan.toolAllowed("file.write", write = true))
        assertTrue(SubAgentPlan.toolAllowed("file.multi", write = true))
        assertFalse("点屏幕永远不行", SubAgentPlan.toolAllowed("phone.tap", write = true))
        assertFalse("开应用也要拦", SubAgentPlan.toolAllowed("app.open", write = true))
    }

    @Test
    fun `工具清单按写权限过滤`() {
        val all = listOf(
            AgentSpec.Tool("file.read", "读", AgentSpec.Effect.READ, AgentSpec.Tier.NO_ROOT),
            AgentSpec.Tool("file.write", "写", AgentSpec.Effect.WRITE, AgentSpec.Tier.NO_ROOT)
        )
        assertFalse(SubAgentPlan.toolNames(all).contains("file.write"))
        assertTrue(SubAgentPlan.toolNames(all, write = true).contains("file.write"))
    }
}
