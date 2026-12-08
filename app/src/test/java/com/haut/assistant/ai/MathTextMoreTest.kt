package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-03：LaTeX 再补一点（重音/向量/环境/集合符号）。 */
class MathTextMoreTest {

    @Test
    fun `上划线与向量`() {
        val bar = MathText.render("\\overline{x}+\\bar{y}")
        assertTrue(bar, bar.contains("\u0304"))
        assertFalse(bar, bar.contains("overline"))
        val vec = MathText.render("\\vec{v}")
        assertTrue(vec, vec.contains("\u20D7"))
    }

    @Test
    fun `cases 环境摊平但不留 begin end`() {
        val s = MathText.render("\\begin{cases} x & x>0 \\\\ -x & x<0 \\end{cases}")
        assertFalse(s, s.contains("begin"))
        assertFalse(s, s.contains("end"))
        assertTrue(s, s.contains("x>0"))
        assertTrue(s, s.contains(";"))
    }

    @Test
    fun `集合与逻辑符号`() {
        val s = MathText.render("A \\subseteq B \\wedge x \\in \\emptyset")
        assertTrue(s, s.contains("⊆"))
        assertTrue(s, s.contains("∧"))
        assertTrue(s, s.contains("∅"))
    }
}
