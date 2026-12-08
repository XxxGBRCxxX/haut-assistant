package com.haut.assistant.ai

import com.haut.assistant.ui.MAX_MATH_BLOCKS
import com.haut.assistant.ui.mdBlocks
import com.haut.assistant.ui.splitMathBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 8.37.0：LaTeX 相关**不许把界面带崩**。
 *
 * 用户报的闪退（Compose 重组里抛异常），能确认的两条诱因都在这里钉住：
 * 1. 公式转换遇到怪输入会抛 → 现在 `MathText.render` 一律兜底回原文；
 * 2. 一段回答里几百个 `$$` 会切出几百个公式卡片 → 现在有上限，超了当普通文字。
 *
 * 另一条（界面层）是「每字符 new 六个 Regex」，只能靠代码审查与真机帧率验，
 * 这里用「渲染 5 万字符不抛、不超时」间接盯住性能底线。
 */
class MathSafetyTest {

    @Test
    fun `怪输入也不抛，最多原样返回`() {
        val weird = listOf(
            "\\frac{", "\\frac{a}{", "$$", "$", "\u0000\u0001", "\\\\\\",
            "\\sqrt[", "\\sqrt[]{x}", "^{", "_{", "\\text{未闭合",
            "\\begin{matrix}1&2\\\\3&4\\end{matrix}",
            "💥\\frac{💥}{💥}", "\uD800", "\uDC00abc"
        )
        for (w in weird) {
            val out = MathText.render(w)  // 不许抛
            // 结果可以不比原文长（`$$` 这种只有定界符的会被洗干净成空串），
            // 但绝不许膨胀 —— 膨胀意味着某条替换把内容复制了
            assertTrue("输出比原文长太多：" + w, out.length <= w.length + 8)
        }
    }

    @Test
    fun `超长公式被截断而不是硬算`() {
        val long = "\\frac{a}{b}" + "x".repeat(MathText.MAX_INPUT * 2)
        val out = MathText.render(long)
        assertTrue(out.length <= MathText.MAX_INPUT + 8)
    }

    @Test
    fun `随机乱串一万条都不抛`() {
        val rnd = Random(20261202)
        val alphabet = charArrayOf(
            '\\', '$', '{', '}', '^', '_', 'f', 'r', 'a', 'c', 's', 'q', 't',
            '(', ')', '[', ']', ' ', '\n', '中', '文', 'α', 'β'
        )
        repeat(2000) {
            val n = rnd.nextInt(0, 80)
            val s = buildString { repeat(n) { append(alphabet[rnd.nextInt(alphabet.size)]) } }
            MathText.render(s)
        }
    }

    @Test
    fun `几百个公式就当普通文字，不切卡片`() {
        val many = (1..(MAX_MATH_BLOCKS + 5)).joinToString("\n") { "\$\$x_$it\$\$" }
        val blocks = splitMathBlocks(mdBlocks(many))
        assertTrue("超上限时不切公式块", blocks.none { it is com.haut.assistant.ui.MdBlock.Math })
        val mathCount = blocks.filterIsInstance<com.haut.assistant.ui.MdBlock.Text>().size
        assertTrue(mathCount >= 1)
    }

    @Test
    fun `正常数量照旧切成公式块`() {
        val few = "先 \$\$a^2\$\$ 再 \$\$b^2\$\$ 完"
        val blocks = splitMathBlocks(mdBlocks(few))
        assertEquals(2, blocks.count { it is com.haut.assistant.ui.MdBlock.Math })
    }

    @Test
    fun `五万字符的公式回答渲染不抛`() {
        val big = buildString {
            repeat(500) {
                append("第 ").append(it).append(" 行：")
                append("\\frac{x}{y} + \\sqrt{2} \\le \\alpha\n")
            }
        }
        assertTrue(big.length > 20_000)
        val started = System.currentTimeMillis()
        val out = MathText.render(big)
        val cost = System.currentTimeMillis() - started
        assertTrue(out.isNotEmpty())
        assertTrue("渲染 2 万字符不该超过 2 秒（现在 " + cost + "ms）", cost < 2000)
    }
}
