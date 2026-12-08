package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语音识别错误码（`VoiceErr`）的单测（2026-12-08）。
 *
 * 用户截图里那句「语音识别出错（代码 5），点麦克风再试」就是这一层要修的东西：
 * 代码 5 是「上一轮没收干净」，不是手机坏了 —— 所以它必须被当成**可自行重开**，
 * 而且重开前要先 cancel。
 */
class VoiceErrTest {

    @Test
    fun `代码 5 与 8 可重开且要先 cancel`() {
        assertTrue(VoiceErr.transient(VoiceErr.CLIENT))
        assertTrue(VoiceErr.transient(VoiceErr.RECOGNIZER_BUSY))
        assertTrue(VoiceErr.needsCancel(VoiceErr.CLIENT))
        assertTrue(VoiceErr.needsCancel(VoiceErr.RECOGNIZER_BUSY))
    }

    @Test
    fun `没听清可以重开但不用 cancel`() {
        assertTrue(VoiceErr.transient(VoiceErr.NO_MATCH))
        assertTrue(VoiceErr.transient(VoiceErr.SPEECH_TIMEOUT))
        assertFalse(VoiceErr.needsCancel(VoiceErr.NO_MATCH))
        assertFalse(VoiceErr.needsCancel(VoiceErr.SPEECH_TIMEOUT))
    }

    @Test
    fun `没权限与服务器错不重开`() {
        assertFalse(VoiceErr.transient(VoiceErr.INSUFFICIENT_PERMISSIONS))
        assertFalse(VoiceErr.transient(VoiceErr.SERVER))
        assertFalse(VoiceErr.transient(VoiceErr.NETWORK))
        assertFalse(VoiceErr.transient(VoiceErr.AUDIO))
    }

    @Test
    fun `重开延迟 client 比 no_match 长`() {
        assertEquals(250L, VoiceErr.retryDelayMs(VoiceErr.CLIENT))
        assertEquals(80L, VoiceErr.retryDelayMs(VoiceErr.NO_MATCH))
    }

    @Test
    fun `代码 5 的说法不再写「出错」`() {
        val d = VoiceErr.describe(VoiceErr.CLIENT)
        assertTrue(d.contains("重开"))
        assertFalse(d.contains("出错"))
    }

    @Test
    fun `没权限要说去哪开`() {
        val d = VoiceErr.describe(VoiceErr.INSUFFICIENT_PERMISSIONS)
        assertTrue(d.contains("权限"))
        assertTrue(d.contains("麦克风"))
    }

    @Test
    fun `认不出的代码带上原数字`() {
        assertTrue(VoiceErr.describe(99).contains("99"))
    }
}
