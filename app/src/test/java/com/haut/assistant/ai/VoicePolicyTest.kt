package com.haut.assistant.ai

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-03 语音重构的纯策略：错误分类、退避、去重、音量归一。 */
class VoicePolicyTest {

    @Test
    fun `没听到与忙要分开`() {
        assertEquals(VoicePolicy.Kind.SILENT, VoicePolicy.kindOf(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals(VoicePolicy.Kind.SILENT, VoicePolicy.kindOf(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals(VoicePolicy.Kind.BUSY, VoicePolicy.kindOf(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertEquals(VoicePolicy.Kind.BUSY, VoicePolicy.kindOf(SpeechRecognizer.ERROR_CLIENT))
        assertEquals(VoicePolicy.Kind.FATAL, VoicePolicy.kindOf(SpeechRecognizer.ERROR_AUDIO))
        assertEquals(
            VoicePolicy.Kind.FATAL,
            VoicePolicy.kindOf(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        )
    }

    @Test
    fun `退避是 300 600 1200 封顶`() {
        assertEquals(300L, VoicePolicy.retryDelay(1))
        assertEquals(600L, VoicePolicy.retryDelay(2))
        assertEquals(1200L, VoicePolicy.retryDelay(3))
        assertEquals(1200L, VoicePolicy.retryDelay(9))
    }

    @Test
    fun `同一句 partial 不重复回调`() {
        assertTrue(VoicePolicy.samePartial("今天有啥课", "今天有啥课"))
        assertTrue(VoicePolicy.samePartial("  今天有啥课 ", "今天有啥课"))
        assertFalse(VoicePolicy.samePartial("今天有啥", "今天有啥课"))
        // 空串永远不算"同句"（识别器会给空 partial）
        assertFalse(VoicePolicy.samePartial("", ""))
    }

    @Test
    fun `音量归一到 0 到 1`() {
        assertEquals(0f, VoicePolicy.levelOf(-20f), 0.001f)
        assertEquals(1f, VoicePolicy.levelOf(20f), 0.001f)
        val mid = VoicePolicy.levelOf(4f)
        assertTrue("mid=$mid", mid in 0f..1f)
    }

    @Test
    fun `每种错误都有一句人话`() {
        for (e in listOf(
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_SERVER,
            999
        )) {
            assertTrue(VoicePolicy.messageOf(e).isNotBlank())
        }
    }
}
