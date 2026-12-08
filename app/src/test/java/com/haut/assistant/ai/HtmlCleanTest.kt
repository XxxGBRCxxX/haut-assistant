package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.79.0：气泡里的 HTML/CSS 清洗。 */
class HtmlCleanTest {

    @Test
    fun `整段 div 与 style 被清掉，只留文字`() {
        val raw = "<div style=\"font-family: Segoe UI; color:#666\"><h1>你的AI管家</h1><p>最新资讯</p></div>"
        val out = HtmlClean.clean(raw)
        assertTrue(out.contains("你的AI管家"))
        assertTrue(out.contains("最新资讯"))
        assertFalse(out.contains("<div"))
        assertFalse(out.contains("font-family"))
    }

    @Test
    fun `style 与 script 整块删`() {
        val raw = "前言\n<style>.a{color:red}</style>\n正文\n<script>var a=1</script>\n结尾"
        val out = HtmlClean.clean(raw)
        assertEquals("前言\n\n正文\n\n结尾", out)
    }

    @Test
    fun `代码围栏一个字不动`() {
        val raw = "看这段：\n```html\n<div style=\"color:red\">hi</div>\n```\n完"
        val out = HtmlClean.clean(raw)
        assertTrue(out.contains("<div style=\"color:red\">hi</div>"))
    }

    @Test
    fun `纯 CSS 行整行丢`() {
        val raw = "说明\ncolor: #666;\nfont-size: 11px;\n结束"
        assertEquals("说明\n结束", HtmlClean.clean(raw))
    }

    @Test
    fun `实体解码`() {
        assertEquals("a & b < c", HtmlClean.clean("a &amp; b &lt; c"))
    }

    // ── 2026-12-03：用户图 13 那两个洞 ──────────────────────────────

    @Test
    fun `跨行的开标签也删得掉`() {
        // 截图里就是这样：`<div style="margin-top: auto; padding-top:` 断在半行，下一行才是 `>`
        val raw = "正文一段\n</p><div style=\"margin-top: auto; padding-top:\n  12px;\">\n后面的字"
        val out = HtmlClean.clean(raw)
        assertFalse(out.contains("<div"))
        assertFalse(out.contains("padding-top"))
        assertTrue(out.contains("正文一段"))
        assertTrue(out.contains("后面的字"))
    }

    @Test
    fun `散落的 CSS 花括号与选择器行也丢`() {
        val raw = "说明\nbody {\n  margin: 0;\n}\n@media (max-width:600px) {\n结尾"
        val out = HtmlClean.clean(raw)
        assertFalse(out.contains("body"))
        assertFalse(out.contains("margin"))
        assertFalse(out.contains("@media"))
        assertTrue(out.contains("说明"))
        assertTrue(out.contains("结尾"))
    }

    @Test
    fun `forSpeech 不留下花括号里的东西`() {
        val raw = "开头 .box { color: red; width: 10px; } 结尾"
        val out = HtmlClean.forSpeech(raw)
        assertFalse(out.contains("color"))
        assertFalse(out.contains("{"))
        assertTrue(out.contains("开头"))
        assertTrue(out.contains("结尾"))
    }

    @Test
    fun `正文里的小于号不会被当成标签`() {
        assertEquals("1 < 2 且 3 > 2", HtmlClean.clean("1 < 2 且 3 > 2"))
    }
}
