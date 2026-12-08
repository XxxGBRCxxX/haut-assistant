package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.32.0：公式渲染（用户截图里 `$$\int \ln x\,dx…$$` 原样显示）。
 *
 * 这里只测**切块**与**行内**两件事：真正落像素要进模拟器，而判据在纯逻辑里就能钉住。
 */
class MarkdownMathTest {

    @Test
    fun `独立公式被切成公式块，不再原样显示`() {
        val blocks = splitMathBlocks(
            mdBlocks("结论\n\$\$\\int \\ln x \\, dx = x\\ln x - x + C\$\$\n推导如下")
        )
        assertEquals(3, blocks.size)
        assertTrue(blocks[1] is MdBlock.Math)
        assertEquals("\\int \\ln x \\, dx = x\\ln x - x + C", (blocks[1] as MdBlock.Math).latex)
        assertTrue((blocks[0] as MdBlock.Text).text.contains("结论"))
        assertTrue((blocks[2] as MdBlock.Text).text.contains("推导如下"))
    }

    @Test
    fun `两个公式在一段文字里也能切开`() {
        val blocks = splitMathBlocks(mdBlocks("先 \$\$a^2\$\$ 再 \$\$b^2\$\$ 完"))
        assertEquals(5, blocks.size)
        assertTrue(blocks[1] is MdBlock.Math)
        assertTrue(blocks[3] is MdBlock.Math)
    }

    @Test
    fun `没有公式时原样返回，不会把普通文字弄丢`() {
        val raw = mdBlocks("就是一段普通的话，带一个 \$ 符号也行")
        val blocks = splitMathBlocks(raw)
        assertEquals(raw.size, blocks.size)
        assertTrue(blocks[0] is MdBlock.Text)
    }

    @Test
    fun `公式渲染成可读符号`() {
        assertEquals("(1)/(x)", com.haut.assistant.ai.MathText.render("\\frac{1}{x}"))
        assertTrue(com.haut.assistant.ai.MathText.render("\\sqrt{2}").contains("√"))
        assertTrue(com.haut.assistant.ai.MathText.render("\\alpha + \\beta").contains("α"))
    }
}
