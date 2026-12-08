package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 云端反馈与对话记录的纯逻辑（2026-12-03）。
 *
 * **朗读那条 API 已经删掉了**（用户要求「仅使用系统 tts 朗读，不使用 api」）：
 * `/api/text-to-audio`、`TtsAudio.parseSse`、`ui/TtsPlayer` 一起下线，
 * 所以这里只剩「对话记录第 6 段 `message_id` 的编解码与老数据兼容」。
 */
class TtsFeedbackTest {

    @Test
    fun `message_id 能存能读`() {
        val m = ConvStore.Msg("c1", "AI", "答", "THINK|x", "/a.png", "msg-123")
        val back = ConvStore.decode(ConvStore.encode(listOf(m))).first()
        assertEquals("msg-123", back.msgId)
        assertEquals("/a.png", back.files)
        assertEquals("THINK|x", back.trace)
    }

    @Test
    fun `老的五段数据读出来 msgId 为空`() {
        val line = "c1\u0001AI\u0001答\u0001TRACE\u0001/x.png"
        val m = ConvStore.decode(line).first()
        assertEquals("/x.png", m.files)
        assertEquals("", m.msgId)
    }
}
