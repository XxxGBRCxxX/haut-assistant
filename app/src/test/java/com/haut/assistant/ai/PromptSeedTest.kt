package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-03：能力表只注入一次 + 回执校验。 */
class PromptSeedTest {

    @Test
    fun `新会话与没注过的旧会话都要注入`() {
        assertTrue(PromptSeed.shouldSeed(newConversation = true, seededOnce = false, messagesSinceSeed = 0))
        assertTrue(PromptSeed.shouldSeed(newConversation = false, seededOnce = false, messagesSinceSeed = 0))
    }

    @Test
    fun `刚注过就不再发`() {
        assertFalse(PromptSeed.shouldSeed(newConversation = false, seededOnce = true, messagesSinceSeed = 0))
        assertFalse(PromptSeed.shouldSeed(newConversation = false, seededOnce = true, messagesSinceSeed = 7))
    }

    @Test
    fun `隔八条补注一次`() {
        assertTrue(PromptSeed.shouldSeed(newConversation = false, seededOnce = true, messagesSinceSeed = 8))
    }

    @Test
    fun `B 模式每条都注入`() {
        assertTrue(
            PromptSeed.shouldSeed(
                newConversation = false, seededOnce = true, messagesSinceSeed = 0, everyMessage = true
            )
        )
        assertFalse(
            PromptSeed.shouldSeed(
                newConversation = false, seededOnce = true, messagesSinceSeed = 0, everyMessage = false
            )
        )
    }

    @Test
    fun `确认语不能像提示词注入`() {
        val s = PromptSeed.checkInstruction()
        assertTrue(s.contains("协议已加载"))
        assertFalse("不要出现 inject", s.contains("inject", true))
        assertFalse("不要出现 校验", s.contains("校验"))
    }

    @Test
    fun `确认标记能认出来也能删掉`() {
        val ans = "好的。\n协议已加载"
        assertTrue(PromptSeed.verified(ans))
        assertEquals("好的。", PromptSeed.stripCheck(ans))
    }

    @Test
    fun `没有确认标记不算通过`() {
        assertFalse(PromptSeed.verified("好的。"))
        assertFalse(PromptSeed.verified("协议已加载过，但这次没有单独一行"))
    }

    @Test
    fun `留痕的 json 形状对`() {
        val js = PromptSeed.ackJson("abc-123", true)
        assertEquals("{\"injected\":true,\"v\":1,\"verified\":true,\"conv\":\"abc-123\"}", js)
    }
}
