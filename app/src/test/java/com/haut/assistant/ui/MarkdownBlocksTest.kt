package com.haut.assistant.ui

import com.haut.assistant.ai.AiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 富文本三件套的纯逻辑（2026-12-01 用户要求「支持 markdown / 代码块 / 文件卡片」）。
 *
 * 钉三件事：代码块切得开、文件路径认得准、朗读前把记号洗干净。
 */
class MarkdownBlocksTest {

    @Test
    fun `代码块与文字能切开，没闭合的围栏当代码`() {
        val md = "先看这段：\n```kotlin\nfun main() {}\n```\n结束"
        val blocks = mdBlocks(md)
        assertEquals(3, blocks.size)
        assertTrue((blocks[0] as MdBlock.Text).text.contains("先看这段"))
        val code = blocks[1] as MdBlock.Code
        assertEquals("kotlin", code.lang)
        assertTrue(code.code.contains("fun main"))
        assertTrue((blocks[2] as MdBlock.Text).text.contains("结束"))
        // 流式输出中途只有开头围栏：剩下的都当代码，不许丢
        val open = mdBlocks("看：\n```js\nconsole.log(1)")
        assertEquals(2, open.size)
        assertTrue((open[1] as MdBlock.Code).code.contains("console.log(1)"))
    }

    /**
     * 2026-12-01 用户要求：**只有完整路径才渲染文件卡片**，裸文件名不算
     * （列举协议文档时 `03-闪动校园协议.md` 会被当成文件卡片，点开又找不到）。
     */
    @Test
    fun `只有完整路径才出文件卡片`() {
        val text = "已写到 /sdcard/Download/hautws/note.txt；另外工作区里 素材/图/1.jpg 也在。" +
            "回答里提到 note.txt（裸名字）不该出卡片。"
        val files = AiText.filesIn(text)
        assertTrue("绝对路径要认", files.any { it.startsWith("/sdcard/") })
        assertTrue("带目录的相对路径也要认", files.any { it.contains("素材/图/1.jpg") })
        assertFalse("裸文件名不许出卡片", files.any { it == "note.txt" })
        assertTrue("纯文字里没有路径就回空表", AiText.filesIn("今天天气不错").isEmpty())
    }

    @Test
    fun `朗读前要把记号洗掉`() {
        val md = "## 结论\n\n**明天**第一节是 `高数`，详见 [文档](https://x.cn/a) 或 https://x.cn/b\n" +
            "```py\nprint(1)\nprint(2)\n```"
        val say = AiText.speakable(md)
        assertFalse(say.contains("**"))
        assertFalse(say.contains("##"))
        assertFalse(say.contains("`"))
        assertFalse("代码不念内容，只说有几行", say.contains("print(1)"))
        assertTrue(say.contains("这里有一段代码"))
        assertFalse("URL 不念", say.contains("https://"))
        assertTrue(say.contains("明天"))
    }

    @Test
    fun `模型不给围栏时，成串的代码行也要认成代码块`() {
        val md = "示例：统计单词次数\n" +
            "from collections import Counter\n\n" +
            "def word_count(text: str):\n" +
            "    words = text.lower().split()\n" +
            "    return Counter(words)\n\n" +
            "需要别的代码告诉我。"
        val blocks = mdBlocks(md)
        val codes = blocks.filterIsInstance<MdBlock.Code>()
        assertEquals("应有一块代码", 1, codes.size)
        assertTrue(codes[0].code.contains("def word_count"))
        assertTrue(blocks.filterIsInstance<MdBlock.Text>().any { it.text.contains("需要别的代码") })
    }

    @Test
    fun `中文句子里出现等号冒号不算代码`() {
        assertFalse(com.haut.assistant.ui.looksLikeCodeLine("结论：明天第一节是人工智能"))
        val blocks = mdBlocks("a = 1\n结论：这样不对\nb = 2")
        assertTrue(blocks.filterIsInstance<MdBlock.Code>().isEmpty())
    }
}
