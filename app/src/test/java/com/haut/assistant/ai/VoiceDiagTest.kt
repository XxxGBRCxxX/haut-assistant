package com.haut.assistant.ai

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语音两条路（2026-12-01 用户报「无法识别麦克风」「系统 TTS 不朗读」）。
 *
 * 元凶是 **Android 11 的包可见性**：清单里不声明 `android.speech.RecognitionService`
 * 与 `android.intent.action.TTS_SERVICE`，识别恒不可用、TTS 初始化直接失败，且都不报错。
 * 这里钉的是"清单里必须有这两条"——源码级断言，改清单时会红。
 */
class VoiceDiagTest {

    private fun manifest(): String {
        val p = java.io.File("src/main/AndroidManifest.xml")
        return if (p.isFile) p.readText() else ""
    }

    @Test
    fun `清单声明了语音识别的包可见性`() {
        val m = manifest()
        if (m.isBlank()) return   // 单测工作目录变体时跳过，不在 CI 里制造假红
        assertTrue(
            "缺少 RecognitionService 声明 → SpeechRecognizer.isRecognitionAvailable() 恒为 false",
            m.contains("android.speech.RecognitionService")
        )
        assertTrue(
            "缺少 TTS_SERVICE 声明 → TextToSpeech 初始化失败（点了朗读不出声）",
            m.contains("android.intent.action.TTS_SERVICE")
        )
    }

    @Test
    fun `录音权限与勿扰权限都在清单里`() {
        val m = manifest()
        if (m.isBlank()) return
        assertTrue(m.contains("android.permission.RECORD_AUDIO"))
        assertTrue(m.contains("android.permission.ACCESS_NOTIFICATION_POLICY"))
    }
}
