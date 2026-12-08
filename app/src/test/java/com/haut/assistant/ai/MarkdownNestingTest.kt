package com.haut.assistant.ai

import com.haut.assistant.ui.MdBlock
import com.haut.assistant.ui.mdBlocks
import com.haut.assistant.ui.splitMathBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-03 用户要求：Markdown 里允许嵌 HTML、嵌代码、嵌 LaTeX。
 * 这里钉住"切段"与"公式块"两条纯逻辑。
 */
class MarkdownNestingTest {

    // ── Markdown + HTML ─────────────────────────────────────────

    @Test
    fun `markdown 中间的 html 段被单独切出来`() {
        val raw = "上面一段 **说明**\n" +
            "<div style=\"padding:8px\"><h3>课表</h3><table><tr><td>高数</td></tr></table></div>\n" +
            "下面一段"
        val parts = AnswerClean.parts(raw)
        assertEquals(3, parts.size)
        assertTrue(parts[0] is AnswerClean.Part.Md)
        assertTrue(parts[1] is AnswerClean.Part.Html)
        assertTrue(parts[2] is AnswerClean.Part.Md)
        assertTrue((parts[1] as AnswerClean.Part.Html).html.contains("<table>"))
    }

    @Test
    fun `代码围栏里的 html 不会被提前切走`() {
        val raw = "看代码：\n```html\n<div class=\"a\"><p>hi</p></div>\n```\n完"
        val parts = AnswerClean.parts(raw)
        assertEquals(1, parts.size)
        assertTrue(parts[0] is AnswerClean.Part.Md)
    }

    @Test
    fun `forDisplay 保留 html 但把网页源码围栏藏掉`() {
        val raw = "正文\n```html\n<div style=\"x\"><p>a</p><p>b</p></div>\n```\n" +
            "<div style=\"padding:4px\"><h3>卡片</h3><p>内容</p></div>"
        val out = AnswerClean.forDisplay(raw, "今天有啥课")
        assertTrue(out, out.contains("网页源码已隐藏"))
        assertTrue(out, out.contains("<div style=\"padding:4px\">"))
    }

    // ── LaTeX 嵌套 ──────────────────────────────────────────────

    @Test
    fun `方括号独立公式也被切成公式块`() {
        val blocks = splitMathBlocks(mdBlocks("前文\n\\[\\int x dx\\]\n后文"))
        assertTrue(blocks.any { it is MdBlock.Math && it.latex.contains("int x") })
    }

    @Test
    fun `代码围栏与公式可以同时存在`() {
        val md = "推导：\n```python\nprint(1)\n```\n\n\$\$x^2\$\$\n\n结束"
        val blocks = mdBlocks(md)
        assertTrue(blocks.any { it is MdBlock.Code && it.code.contains("print(1)") })
        val withMath = splitMathBlocks(blocks)
        assertTrue(withMath.any { it is MdBlock.Math })
    }
}
