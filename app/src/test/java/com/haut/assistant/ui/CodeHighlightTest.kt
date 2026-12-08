package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 代码块着色的纯逻辑（2026-12-01 用户给的官方界面截图里有彩色代码）。
 *
 * 最关键的一条：**拼接回去必须与原文逐字相等** —— 着色再好看，也不许吃字/改字。
 */
class CodeHighlightTest {

    private fun rebuild(line: String, lang: String): String =
        CodeHighlight.spansOfLine(line, lang).joinToString("") { it.text }

    @Test
    fun `着色不能改动任何一个字符`() {
        val samples = listOf(
            "def word_count(text: str):" to "python",
            "    return Counter(words).most_common(n)" to "python",
            "const a = `模板` // 注释" to "js",
            "val m = mapOf(\"k\" to 1)" to "kotlin",
            "if [ -f \"$1\" ]; then echo ok; fi" to "bash",
            "SELECT * FROM t WHERE id = 1 -- 说明" to "sql"
        )
        for ((line, lang) in samples) assertEquals(line, rebuild(line, lang))
    }

    @Test
    fun `关键字 字符串 注释 数字 各有各的类型`() {
        val spans = CodeHighlight.spansOfLine("def f(x=42):  # 说明", "python")
        assertTrue("def 是关键字", spans.any { it.kind == CodeHighlight.Kind.KEYWORD && it.text == "def" })
        assertTrue("f 是函数名", spans.any { it.kind == CodeHighlight.Kind.FUNC && it.text == "f" })
        assertTrue("42 是数字", spans.any { it.kind == CodeHighlight.Kind.NUMBER && it.text == "42" })
        assertTrue("# 后面整段是注释",
            spans.any { it.kind == CodeHighlight.Kind.COMMENT && it.text.trim() == "# 说明" })

        val js = CodeHighlight.spansOfLine("let s = \"你好\"; // hi", "js")
        assertTrue("let 是关键字", js.any { it.kind == CodeHighlight.Kind.KEYWORD && it.text == "let" })
        assertTrue("字符串连引号一起标", js.any { it.kind == CodeHighlight.Kind.STRING && it.text == "\"你好\"" })
        assertTrue("// 后面是注释", js.any { it.kind == CodeHighlight.Kind.COMMENT && it.text == "// hi" })
    }

    @Test
    fun `认不出的语言只标字符串注释数字，不瞎标关键字`() {
        assertEquals(emptySet<String>(), CodeHighlight.keywordsOf("brainfuck"))
        val spans = CodeHighlight.spansOfLine("foo(1) # bar", "brainfuck")
        // 这种语言不认 # 当注释（只有 py/sh 那类才是），所以 # 只是普通字符
        assertTrue(spans.none { it.kind == CodeHighlight.Kind.COMMENT })
        assertTrue(spans.any { it.kind == CodeHighlight.Kind.NUMBER })
    }

    @Test
    fun `逐行切分保持行数目`() {
        val code = "a\n\nb"
        assertEquals(3, CodeHighlight.spansOf(code, "python").size)
    }
}
