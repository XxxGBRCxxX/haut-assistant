package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.81.0：协议层的重试判据 / SSE 行解析健壮性。 */
class AiRetryTest {

    @Test
    fun `瞬时失败值得重试`() {
        assertTrue(AiChat.retryable("AI 回了 HTTP 429：rate limit"))
        assertTrue(AiChat.retryable("发消息失败：timeout"))
        assertTrue(AiChat.retryable("发消息失败：Failed to connect to chat.haut.edu.cn"))
        assertTrue(AiChat.retryable("发消息失败：unexpected end of stream"))
        assertTrue(AiChat.retryable("AI 回了 HTTP 503：busy"))
    }

    @Test
    fun `业务失败不要重试`() {
        assertFalse(AiChat.retryable(""))
        assertFalse(AiChat.retryable("登录凭据过期了（HTTP 401）"))
        assertFalse(AiChat.retryable("AI 报错：invalid_param"))
        assertFalse(AiChat.retryable("学校网关（WAF）拦了这次请求"))
    }

    @Test
    fun `SSE 首行带 BOM 也能解析`() {
        val line = "\uFEFFdata: {\"event\":\"message\",\"answer\":\"你好\",\"conversation_id\":\"c1\"}"
        val ev = AiText.parseLine(line)
        assertTrue(ev != null)
        assertTrue(ev!!.answer == "你好")
        assertTrue(ev!!.conversationId == "c1")
    }
}
