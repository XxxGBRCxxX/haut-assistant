package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 朗读前的清洗（2026-12-03）。
 *
 * 用户图 13/15：AI 的回答里混着网页源码与 CSS，开「念出回答」之后 TTS 把
 * `<div style=…`、`margin-top` 一个字母一个字母念出来。这里钉住三件事：
 * 不念标签、不念 CSS、代码块只念一句说明。
 */
class AiSpeechTest {

    @Test
    fun `朗读不念 HTML 标签`() {
        val raw = "结论：能<br><div style=\"color:#666\">正文一段</div>结尾"
        val s = AiText.speakable(raw)
        assertFalse(s.contains("<div"))
        assertFalse(s.contains("style"))
        assertTrue(s.contains("结论"))
        assertTrue(s.contains("正文一段"))
    }

    @Test
    fun `朗读不念 CSS 声明`() {
        val raw = "先说结论\ncolor: #666;\nfont-size: 11px;\n然后这样"
        val s = AiText.speakable(raw)
        assertFalse(s.contains("color"))
        assertFalse(s.contains("font-size"))
        assertTrue(s.contains("先说结论"))
        assertTrue(s.contains("然后这样"))
    }

    @Test
    fun `代码块换成一句说明而不是逐行念`() {
        val raw = "看代码：\n```python\nprint(1)\nprint(2)\n```\n完"
        val s = AiText.speakable(raw)
        assertFalse(s.contains("print"))
        assertTrue(s.contains("这里有一段代码"))
    }

    @Test
    fun `流式显示不原样吐 Markdown 记号`() {
        val s = AiText.streamDisplay("2. **限制说明**：`code`")
        assertFalse(s.contains("**"))
        assertFalse(s.contains("`"))
        assertTrue(s.contains("限制说明"))
    }
}
