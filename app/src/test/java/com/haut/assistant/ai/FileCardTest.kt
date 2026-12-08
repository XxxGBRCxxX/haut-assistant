package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.42.0：文件卡片识别（用户报「文件卡片算法」要完善）。
 *
 * 两条边界：
 * - 「已保存到 note.txt」这种**裸文件名**要出卡片；
 * - 代码里的 `gen_js.py`、配置里的 `a/b` 不许出卡片。
 */
class FileCardTest {

    @Test
    fun `带文件动词的裸文件名要认`() {
        assertTrue(AiText.filesIn("已保存到 note.txt，直接打开就行").contains("note.txt"))
        assertTrue(AiText.filesIn("写入了 gen_js.py").contains("gen_js.py"))
        assertTrue(AiText.filesIn("文件 report.docx 放在下载里").contains("report.docx"))
    }

    @Test
    fun `随口提到的裸文件名不认`() {
        assertFalse(AiText.filesIn("回答里提到 note.txt 这个名字").contains("note.txt"))
        assertFalse(AiText.filesIn("这个字段叫 config.json").contains("config.json"))
    }

    @Test
    fun `代码里的标识符不许变成卡片`() {
        val code = "def gen_js():\n    return build('a/b')\nfoo.py"
        val files = AiText.filesIn(code)
        assertTrue("没有文件动词，代码里的东西都不该出卡片", files.isEmpty())
    }

    @Test
    fun `绝对路径与带目录的相对路径照旧认`() {
        val files = AiText.filesIn("写到 /sdcard/Download/x.log；另外 素材/图/1.jpg 也在")
        assertTrue(files.any { it.contains("/sdcard/Download/x.log") })
        assertTrue(files.any { it.contains("素材/图/1.jpg") })
    }

    @Test
    fun `路径尾巴不会被重复当成裸文件名`() {
        val files = AiText.filesIn("保存到 /sdcard/a/note.txt")
        assertTrue(files.contains("/sdcard/a/note.txt"))
        assertFalse("同一个文件只出现一次", files.count { it.endsWith("note.txt") } > 1)
    }

    @Test
    fun `最多六张卡片`() {
        val text = (1..10).joinToString("；") { "保存到 f$it.txt" }
        assertTrue(AiText.filesIn(text).size <= 6)
    }

    @Test
    fun `网址不当文件`() {
        assertTrue(AiText.filesIn("打开 https://a.cn/x.txt").none { it.startsWith("http") })
    }
}
