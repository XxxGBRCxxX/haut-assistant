package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-03：协议里的 `answer` 是模型文本，可能整段照抄网页源码。
 * 这里钉住「不要代码就藏、要代码就留」。
 */
class AnswerCleanTest {

    private val html = "<div style=\"font-family: Segoe UI; margin: 0 auto\">你的AI管家</div>"

    @Test
    fun `不要代码时网页源码被清掉`() {
        val out = AnswerClean.clean(html, "今天有啥课")
        assertFalse(out, out.contains("<div"))
        assertFalse(out, out.contains("font-family"))
        assertTrue(out, out.contains("你的AI管家"))
    }

    @Test
    fun `没围栏的 CSS 也清掉`() {
        val raw = "结论：31 条。\nmargin: 0 auto;\nbackground-color: #f9f9f9;\n结束"
        val out = AnswerClean.clean(raw, "有几个签到")
        assertFalse(out, out.contains("margin"))
        assertFalse(out, out.contains("background-color"))
        assertTrue(out, out.contains("结论"))
    }

    @Test
    fun `不要代码时网页源码围栏整块藏掉`() {
        val raw = "看这个：\n```html\n<div class=\"box\"><p>hi</p></div>\n```\n完"
        val out = AnswerClean.clean(raw, "今天有啥课")
        assertFalse(out, out.contains("<div"))
        assertFalse(out, out.contains("<p>"))
        assertTrue(out, out.contains("网页源码已隐藏"))
    }

    @Test
    fun `要代码时围栏原样保留`() {
        val raw = "```html\n<div class=\"box\"><p>hi</p></div>\n```"
        val out = AnswerClean.clean(raw, "帮我写一段 HTML")
        assertTrue(out, out.contains("<div class=\"box\">"))
        assertTrue(AnswerClean.wantsCode("帮我调一下 CSS 样式"))
        assertFalse(AnswerClean.wantsCode("今天有啥课"))
    }

    @Test
    fun `普通 Python 代码块不受影响`() {
        val raw = "```python\nprint('hi < 3')\n```"
        val out = AnswerClean.clean(raw, "今天有啥课")
        assertTrue(out, out.contains("print('hi < 3')"))
    }

    // ── HTML 渲染入口（2026-12-03） ───────────────────────────────

    @Test
    fun `完整的 html 文档会被认出来`() {
        val doc = "<html><body><style>.a{color:red}</style><div class=\"a\">你好</div></body></html>"
        assertEquals(doc, AnswerClean.htmlOf(doc))
        assertTrue(AnswerClean.looksLikeHtmlDocument(doc))
    }

    @Test
    fun `html 围栏里的内容也能渲染`() {
        val raw = "给你：\n```html\n<div><style>p{color:red}</style><p>hi</p></div>\n```\n完"
        val html = AnswerClean.htmlOf(raw)
        assertTrue(html != null && html.contains("<p>hi</p>"))
    }

    @Test
    fun `正文里的小于号不算 html`() {
        assertNull(AnswerClean.htmlOf("1 < 2，3 > 2"))
        assertNull(AnswerClean.htmlOf("a < b 且 c < d"))
        assertFalse(AnswerClean.looksLikeHtmlDocument("今天有啥课"))
    }

    @Test
    fun `一段 html ui 也能认出来`() {
        val ui = "<div style=\"padding:8px\"><h3>课表</h3><table><tr><td>高数</td></tr></table></div>"
        assertTrue(AnswerClean.looksLikeHtmlDocument(ui))
        assertEquals(ui, AnswerClean.htmlOf(ui))
    }

    // ── Markdown 保留（2026-12-03 用户要求） ──────────────────────

    @Test
    fun `markdown 记号不被删掉`() {
        val md = "## 结论\n\n**重点**：`x = 1`\n\n$$\\int x dx$$"
        val out = AnswerClean.markdown(md)
        assertTrue(out, out.contains("## 结论"))
        assertTrue(out, out.contains("**重点**"))
        assertTrue(out, out.contains("`x = 1`"))
        assertTrue(out, out.contains("$$"))
    }

    @Test
    fun `markdown 清洗只删工具调用块`() {
        val raw = "先说结论\n```tool\n{\"tool\":\"app.dayplan\"}\n```\n后面"
        val out = AnswerClean.markdown(raw)
        assertFalse(out, out.contains("```tool"))
        assertFalse(out, out.contains("app.dayplan"))
        assertTrue(out, out.contains("先说结论"))
        assertTrue(out, out.contains("后面"))
    }

    @Test
    fun `markdown 里夹的 html 仍然清掉`() {
        val out = AnswerClean.markdown("**结论**<div style=\"x\">噪声</div>")
        assertTrue(out, out.contains("**结论**"))
        assertFalse(out, out.contains("<div"))
    }
}
