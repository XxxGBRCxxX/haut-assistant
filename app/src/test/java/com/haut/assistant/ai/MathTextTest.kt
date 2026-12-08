package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数学表达式（2026-12-01 用户要求「支持生成数学表达式等」）。
 *
 * 我们做的是 **LaTeX → 可读文本**（不是真排版），所以这里钉的是"转出来的样子对不对"。
 */
class MathTextTest {

    @Test
    fun `分式变成带括号的一行`() {
        assertEquals("(a)/(b)", MathText.render("\\frac{a}{b}"))
        assertEquals("(x+1)/(2)", MathText.render("\\frac{x+1}{2}"))
    }

    @Test
    fun `根号`() {
        assertEquals("√(2)", MathText.render("\\sqrt{2}"))
        assertEquals("∛(8)", MathText.render("\\sqrt[3]{8}"))
        assertEquals("√(x+1)", MathText.render("\\sqrt{x+1}"))
    }

    @Test
    fun `上下标优先转 Unicode`() {
        assertEquals("x²", MathText.render("x^{2}"))
        assertEquals("a₁", MathText.render("a_{1}"))
        assertEquals("x²", MathText.render("x^2"))
        // 转不了的（汉字）保留原样，不硬凑
        assertTrue(MathText.render("x^{中文}").contains("^("))
    }

    @Test
    fun `常见符号与希腊字母`() {
        assertEquals("α×β ≤ γ", MathText.render("\\alpha \\times \\beta \\le \\gamma"))
        assertEquals("∑", MathText.render("\\sum"))
        assertEquals("∫", MathText.render("\\int"))
        assertEquals("π", MathText.render("\\pi"))
    }

    @Test
    fun `排版命令被去掉、换行保留`() {
        val t = MathText.render("\\left( x \\right) \\\\ y")
        assertTrue("括号要留：" + t, t.contains("("))
        assertTrue("换行要留：" + t, t.contains("\n"))
        assertTrue("排版命令要没：" + t, !t.contains("left"))
        assertTrue("排版命令要没：" + t, !t.contains("right"))
    }

    @Test
    fun `不认识的命令把名字留下而不是吞掉`() {
        val t = MathText.render("\\foobar x")
        assertTrue("要能看出有个命令没渲染：$t", t.contains("foobar"))
    }

    @Test
    fun `行内公式拆分`() {
        val parts = MathText.splitInline("面积是 $\\pi r^{2}$ 吧")
        assertEquals(3, parts.size)
        assertEquals("面积是 ", parts[0].first)
        assertTrue(parts[1].second)
        assertEquals("π r²", parts[1].first)
        assertTrue(!parts[2].second)
    }

    @Test
    fun `语言标签识别`() {
        assertTrue(MathText.isMathLang("math"))
        assertTrue(MathText.isMathLang("LaTeX"))
        assertTrue(!MathText.isMathLang("kotlin"))
    }

    @Test
    fun `价格里的美元不被当公式`() {
        // `$5` 不成对 → 不算行内公式，也不该被渲染
        assertTrue(!MathText.hasInlineMath("这个 " + '$' + "5 块钱"))
        assertTrue(MathText.hasInlineMath("公式 " + '$' + "x^2" + '$' + " 在这里"))
    }
}
