package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 表格识别（2026-12-01 用户要求「支持制表」）。
 *
 * 钉住三件事：GFM 表格能认出来、列数对不上时不瞎认、普通竖线文字不误判。
 */
class MdTableTest {

    @Test
    fun `标准表格切成表头与数据行`() {
        val md = "前一句\n| 文件 | 大小 |\n|---|---|\n| a.mp3 | 4.2 |\n| b.mp3 | 1.0 |\n后一句"
        val blocks = mdBlocks(md)
        val table = blocks.filterIsInstance<MdBlock.Table>().single()
        assertEquals(listOf("文件", "大小"), table.head)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("a.mp3", "4.2"), table.rows[0])
        // 表格前后的文字仍在
        assertTrue(blocks.filterIsInstance<MdBlock.Text>().any { it.text.contains("前一句") })
        assertTrue(blocks.filterIsInstance<MdBlock.Text>().any { it.text.contains("后一句") })
    }

    @Test
    fun `列数对不上或没有分隔行就当普通文字`() {
        val bad = mdBlocks("| a | b |\n|---|---|---|\n| 1 | 2 |")
        assertTrue(bad.filterIsInstance<MdBlock.Table>().isEmpty())

        val noSep = mdBlocks("| a | b |\n| 1 | 2 |")
        assertTrue(noSep.filterIsInstance<MdBlock.Table>().isEmpty())
    }

    @Test
    fun `表格行与分隔行的判据`() {
        assertTrue(isTableRow("| a | b |"))
        assertTrue(isTableSeparator("|---|---|"))
        assertTrue(isTableSeparator("| :-- | --: |"))
        assertTrue(!isTableSeparator("| a | b |"))
        assertEquals(listOf("a", "b"), tableCells("| a | b |"))
    }
}
