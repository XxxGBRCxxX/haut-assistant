package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 流式合并（2026-12-01 用户报：回答一卡一卡、半天一段）。
 *
 * 钉住：攒够字数就吐、时间到了也吐、别攒丢、收尾要吐净。
 */
class StreamSinkTest {

    @Test
    fun `攒够字数就吐`() {
        val s = StreamSink(intervalMs = 1000, minChars = 10)
        assertNull("前 5 个字先攒着", s.push("12345", 0))
        val out = s.push("67890", 1)
        assertEquals("1234567890", out)
    }

    @Test
    fun `时间到了即使字少也吐`() {
        val s = StreamSink(intervalMs = 50, minChars = 100)
        assertNull(s.push("a", 0))
        assertEquals("ab", s.push("b", 60))
    }

    @Test
    fun `多次增量不丢字，收尾吐净`() {
        val s = StreamSink(intervalMs = 30, minChars = 4)
        val parts = ArrayList<String>()
        var t = 0L
        for (d in listOf("明天", "第一节", "是高数", "，记得早起")) {
            t += 20
            s.push(d, t)?.let { parts.add(it) }
        }
        assertEquals("明天第一节是高数，记得早起", s.finish())
        assertEquals("明天第一节是高数，记得早起", s.fullText())
    }

    @Test
    fun `reset 之后从头来`() {
        val s = StreamSink(intervalMs = 10, minChars = 2)
        s.push("abc", 0)
        s.reset()
        assertEquals("", s.fullText())
        assertEquals("de", s.push("de", 100))
    }
}
