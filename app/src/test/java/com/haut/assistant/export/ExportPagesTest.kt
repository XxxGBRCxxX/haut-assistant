package com.haut.assistant.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导出分页与文件名的单测。
 *
 * 这两件事都出了名地容易「看起来对」：分页少一行在图片上就是整行字形被切掉，
 * 文件名里的 `/` 会让写文件直接抛异常。所以逐条钉住。
 */
class ExportPagesTest {

    private fun doc(title: String, lines: Int, footer: String = ""): ExportData.Doc =
        ExportData.Doc(
            title = title,
            subtitle = "2021 张三",
            sections = listOf(
                ExportData.Section(
                    heading = "总览",
                    lines = (1..lines).map { "第 $it 行" }
                )
            ),
            footer = footer
        )

    // ------------------------------------------------------------------ 宽度

    @Test
    fun `一行的字宽预算与表格排版用的是同一个数`() {
        assertEquals(ExportLayout.TEXT_TOTAL, ExportPages.WIDTH)
    }

    // ------------------------------------------------------------------ 行

    @Test
    fun `回车换行被归一成一个换行`() {
        val d = ExportData.Doc(
            title = "成绩单",
            sections = listOf(ExportData.Section(heading = "说明", lines = listOf("第一行\r\n第二行")))
        )
        val lines = ExportPages.lines(d)
        assertTrue(lines.any { it == "第一行" })
        assertTrue(lines.any { it == "第二行" })
        assertFalse(lines.any { it.contains('\r') })
    }

    @Test
    fun `单独的 回车 也当成换行`() {
        val d = ExportData.Doc(
            title = "成绩单",
            sections = listOf(ExportData.Section(heading = "说明", lines = listOf("甲\r乙")))
        )
        assertTrue(ExportPages.lines(d).any { it == "乙" })
    }

    // ------------------------------------------------------------------ 分页

    @Test
    fun `空文档不给出一页空白`() {
        assertTrue(ExportPages.pages(ExportData.Doc(title = "")).let { it.isEmpty() || it.first().all { l -> l.isBlank() } })
    }

    @Test
    fun `短文档只有一页`() {
        val pages = ExportPages.pages(doc("成绩单", 5))
        assertEquals(1, pages.size)
    }

    @Test
    fun `首页容量比后续页大`() {
        assertTrue(ExportPages.LINES_FIRST_PAGE > ExportPages.LINES_PER_PAGE)
    }

    @Test
    fun `长文档分成多页且一行都不丢`() {
        val n = 200
        val d = doc("成绩单", n)
        val pages = ExportPages.pages(d)
        assertTrue("应该不止一页", pages.size >= 2)
        assertTrue("首页不该超过容量", pages.first().size <= ExportPages.LINES_FIRST_PAGE)
        for (p in pages.drop(1)) {
            assertTrue("续页不该超过容量", p.size <= ExportPages.LINES_PER_PAGE)
        }
        // 内容一行都不能丢：把「第 N 行」全部收集起来，应该 1..n 一个不少。
        val seen = pages.flatten().mapNotNull { line ->
            val m = Regex("^第 (\\d+) 行$").find(line.trim())
            m?.groupValues?.get(1)?.toIntOrNull()
        }.toSet()
        for (i in 1..n) assertTrue("第 $i 行不见了", seen.contains(i))
    }

    @Test
    fun `只有一项内容也给一页`() {
        val d = ExportData.Doc(
            title = "成绩单",
            sections = listOf(ExportData.Section(heading = "说明", lines = listOf("就这一行")))
        )
        assertTrue(ExportPages.pages(d).isNotEmpty())
    }

    // ------------------------------------------------------------------ 页眉

    @Test
    fun `首页不画续页标头`() {
        assertEquals("", ExportPages.headerOf(doc("成绩单", 3), 0))
    }

    @Test
    fun `续页标头带标题与续字`() {
        val h = ExportPages.headerOf(doc("成绩单", 3), 1)
        assertTrue(h.contains("成绩单"))
        assertTrue(h.contains(ExportPages.CONTINUATION))
    }

    @Test
    fun `没有标题时续页标头也不空括号`() {
        assertEquals(ExportPages.CONTINUATION, ExportPages.headerOf(ExportData.Doc(title = ""), 2))
    }

    // ------------------------------------------------------------------ 文件名

    @Test
    fun `斜杠与冒号被换掉`() {
        assertEquals("计算机_网络_2023", ExportPages.sanitize("计算机/网络:2023"))
    }

    @Test
    fun `空白压成一个下划线且首尾不留`() {
        assertEquals("成绩 单".replace(" ", "_"), ExportPages.sanitize("  成绩 单  "))
    }

    @Test
    fun `全是非法字符时得到空串`() {
        assertEquals("", ExportPages.sanitize("///:::"))
    }

    @Test
    fun `文件名带时间戳与扩展名`() {
        assertEquals("成绩单-20260214-1035.pdf", ExportPages.fileName("成绩单", "20260214-1035", "pdf"))
    }

    @Test
    fun `标题为空时用保底名字`() {
        assertEquals("导出-20260214.png", ExportPages.fileName("", "20260214", "png"))
    }

    @Test
    fun `时间戳为空时不留下多余的下划线`() {
        assertEquals("成绩单.pdf", ExportPages.fileName("成绩单", "", "pdf"))
    }

    @Test
    fun `超长标题被截断`() {
        val name = ExportPages.fileName("课".repeat(200), "20260214", "pdf")
        assertTrue("主干不该无限长", name.length <= 70)
        assertTrue(name.endsWith(".pdf"))
    }

    @Test
    fun `标题里的换行不会进文件名`() {
        val name = ExportPages.fileName("成绩单\n第二行", "1", "pdf")
        assertFalse(name.contains('\n'))
    }
}
