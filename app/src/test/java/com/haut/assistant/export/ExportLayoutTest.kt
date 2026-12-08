package com.haut.assistant.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 排版纯逻辑的单测（JVM，不碰 Android）。
 *
 * 这里钉的是**导出物会不会缺字、错列、把内容吃掉**这类毛病 ——
 * 它们不会崩溃、只会安静地少一块内容，用户拿到一张少了教室列的课表根本不知道。
 */
class ExportLayoutTest {

    private val t = ExportData.Table(
        headers = listOf("课程", "学分", "成绩"),
        rows = listOf(
            listOf("高等数学", "5", "87"),
            listOf("大学物理", "3", "92")
        )
    )

    // ------------------------------------------------------------------ 宽度

    @Test
    fun charWidth_asciiIsOne() {
        assertEquals(1, ExportLayout.charWidth('a'))
        assertEquals(1, ExportLayout.charWidth('7'))
    }

    @Test
    fun charWidth_chineseIsTwo() {
        assertEquals(2, ExportLayout.charWidth('课'))
        assertEquals(2, ExportLayout.charWidth('。'))
    }

    @Test
    fun charWidth_controlIsZero() {
        assertEquals(0, ExportLayout.charWidth('\n'))
        assertEquals(0, ExportLayout.charWidth('\u0007'))
    }

    @Test
    fun widthOf_countsWholeString() {
        assertEquals(4, ExportLayout.widthOf("ab课"))
        assertEquals(0, ExportLayout.widthOf(""))
    }

    /**
     * emoji 在 UTF-16 里是两个代理码元，各算 1、合起来 2 —— 与它在屏幕上占的格子一致。
     * 这一条防的是「有人好心把代理码元也算成 2」，那会让每个 emoji 白占两倍宽度。
     */
    @Test
    fun widthOf_emojiCountsTwo() {
        assertEquals(2, ExportLayout.widthOf("\uD83D\uDE00"))
    }

    // ------------------------------------------------------------------ 折行

    @Test
    fun wrap_zeroLimitKeepsEverything() {
        assertEquals(listOf("高等数学"), ExportLayout.wrap("高等数学", 0))
    }

    @Test
    fun wrap_emptyKeepsOneEmptyLine() {
        assertEquals(listOf(""), ExportLayout.wrap("", 20))
    }

    @Test
    fun wrap_hardNewlineIsForced() {
        assertEquals(listOf("第一行", "第二行"), ExportLayout.wrap("第一行\n第二行", 20))
    }

    @Test
    fun wrap_exactFitIsOneLine() {
        assertEquals(listOf("高等数学"), ExportLayout.wrap("高等数学", 8))
    }

    @Test
    fun wrap_chineseBreaksByWidth() {
        // 8 个字宽 = 4 个汉字
        assertEquals(listOf("高等数学", "大学物理"), ExportLayout.wrap("高等数学大学物理", 8))
    }

    @Test
    fun wrap_neverDropsCharacters() {
        val src = "高等数学大学物理概率论与数理统计"
        val joined = ExportLayout.wrap(src, 6).joinToString("")
        assertEquals(src, joined)
    }

    @Test
    fun wrap_prefersSpaceForEnglish() {
        val lines = ExportLayout.wrap("data structures and algorithms", 18)
        assertEquals("data structures", lines[0])
        assertTrue(lines.all { ExportLayout.widthOf(it) <= 18 })
    }

    /** 列宽被压到 1、内容却全是两字宽的汉字时，也必须每次吃掉一个字，不许原地打转。 */
    @Test
    fun wrap_neverLoopsWhenCharWiderThanLimit() {
        val lines = ExportLayout.wrap("课程表", 1)
        assertEquals(3, lines.size)
    }

    @Test
    fun wrap_trimsTrailingSpaces() {
        val lines = ExportLayout.wrap("abc     def", 8)
        assertTrue(lines.none { it.endsWith(" ") })
        assertEquals("abcdef", lines.joinToString("").replace(" ", ""))
    }

    // ------------------------------------------------------------------ 列宽

    @Test
    fun columnWidths_sumIsAlwaysTotal() {
        for (total in listOf(6, 10, 39, 78, 120, 400)) {
            val w = ExportLayout.columnWidths(t.headers, t.rows, total)
            assertEquals("total=$total", total, w.sum())
        }
    }

    @Test
    fun columnWidths_tinyTotalStillSumsExactly() {
        val w = ExportLayout.columnWidths(t.headers, t.rows, 5)
        assertEquals(5, w.sum())
        assertEquals(3, w.size)
    }

    @Test
    fun columnWidths_zeroTotalIsAllZero() {
        assertEquals(listOf(0, 0, 0), ExportLayout.columnWidths(t.headers, t.rows, 0))
    }

    @Test
    fun columnWidths_noColumnsIsEmpty() {
        assertTrue(ExportLayout.columnWidths(emptyList(), emptyList(), 40).isEmpty())
    }

    @Test
    fun columnWidths_followsContentLength() {
        val table = ExportData.Table(
            headers = listOf("A", "课程名称很长很长"),
            rows = emptyList()
        )
        val w = ExportLayout.columnWidths(table.headers, table.rows, 60)
        assertTrue("长的那列应该更宽：$w", w[1] > w[0])
    }

    /** 同一份数据两次导出必须长得一样，否则用户会以为成绩变了。 */
    @Test
    fun columnWidths_isDeterministic() {
        val a = ExportLayout.columnWidths(t.headers, t.rows, 61)
        val b = ExportLayout.columnWidths(t.headers, t.rows, 61)
        assertEquals(a, b)
    }

    @Test
    fun columnWidths_coversRaggedRows() {
        val table = ExportData.Table(headers = listOf("一"), rows = listOf(listOf("一", "二", "三")))
        assertEquals(3, ExportLayout.columnWidths(table.headers, table.rows, 30).size)
    }

    // ------------------------------------------------------------------ 补齐

    @Test
    fun pad_padsToWidth() {
        assertEquals("课   ", ExportLayout.pad("课", 5))
    }

    @Test
    fun pad_neverTruncates() {
        assertEquals("高等数学", ExportLayout.pad("高等数学", 2))
    }

    // ------------------------------------------------------------------ 表格

    @Test
    fun tableLines_headerThenSeparatorThenRows() {
        val w = ExportLayout.columnWidths(t.headers, t.rows, 30)
        val lines = ExportLayout.tableLines(t, w)
        assertEquals(4, lines.size)
        assertNotNull(lines[0])
        assertNull("表头下面要有一条分隔线", lines[1])
        assertEquals("课程", lines[0]!![0])
    }

    /**
     * 某个格子折成多行时，同一逻辑行的**其它格子要按行高补齐**，
     * 不能把后面的内容提前怼到第一行去 —— 那正是导出表格错位的来源。
     */
    @Test
    fun tableLines_wrappedCellPadsSiblings() {
        val table = ExportData.Table(
            headers = listOf("课程", "教室"),
            rows = listOf(listOf("高等数学大学物理", "教三楼305"))
        )
        val lines = ExportLayout.tableLines(table, listOf(8, 12))
        val body = lines.filterNotNull().drop(1)
        assertEquals(2, body.size)
        // 折成两行的那个格子：第一行 8 个字，第二行是剩下的。
        // 这里原来断言的是 body[1][0] == "" —— 弄反了：空的是**没折行**的那一格
        // （教室只占第一行），折行那一格的第二行当然有内容。
        assertEquals("高等数学", body[0][0].trim())
        assertEquals("大学物理", body[1][0].trim())
        assertEquals("教三楼305", body[0][1].trim())
        assertEquals("", body[1][1].trim())
    }

    @Test
    fun ascii_hasBoxAndAllRows() {
        val w = ExportLayout.columnWidths(t.headers, t.rows, 40)
        val lines = ExportLayout.ascii(t, w)
        assertTrue(lines.first().startsWith("+"))
        assertTrue(lines.any { it.contains("高等数学") })
        assertTrue(lines.any { it.contains("大学物理") })
    }

    // ------------------------------------------------------------------ 分页

    @Test
    fun paginate_zeroIsNoPages() {
        assertTrue(ExportLayout.paginate(0, 10, 12).isEmpty())
    }

    @Test
    fun paginate_splitsByCapacity() {
        val pages = ExportLayout.paginate(25, 10, 12)
        assertEquals(3, pages.size)
        assertEquals(10, pages[0].count())
        assertEquals(25, pages.sumOf { it.count() })
    }

    @Test
    fun paginate_zeroCapacityStillMakesProgress() {
        val pages = ExportLayout.paginate(3, 0, 0)
        assertEquals(3, pages.size)
        assertEquals(3, pages.sumOf { it.count() })
    }

    /**
     * 一条记录占 3 行时，不许在它中间翻页（否则第二页开头是半条记录）。
     *
     * 这里用 9 条：最后一页如果被 `keepTogether` 往回退到 0 条会变成死循环，
     * 所以实现里对「退到 i 之前」有兜底；9 条能整除 3，是三页整齐的情形。
     */
    @Test
    fun paginate_keepsGroupTogether() {
        val pages = ExportLayout.paginate(9, 4, 4) { 3 }
        for (p in pages) assertEquals("页内条数应是 3 的倍数：$p", 0, p.count() % 3)
        assertEquals(9, pages.sumOf { it.count() })
        assertEquals(3, pages.size)
    }

    /** 总数不是组大小整数倍时，只要求**前面的页**整组，最后一页放剩下的。 */
    @Test
    fun paginate_lastPageMayBeShort() {
        val pages = ExportLayout.paginate(10, 4, 4) { 3 }
        assertEquals(10, pages.sumOf { it.count() })
        for (p in pages.dropLast(1)) assertEquals(0, p.count() % 3)
    }

    // ------------------------------------------------------------------ 纯文本

    @Test
    fun plain_hasTitleSectionsAndFooter() {
        val doc = ExportData.Doc(
            title = "成绩单",
            subtitle = "2021001　大二上",
            sections = listOf(
                ExportData.Section(heading = "总览", lines = listOf("课程条数：2")),
                ExportData.Section(heading = "大二上", table = t)
            ),
            footer = "以教务系统为准"
        )
        val s = ExportLayout.plain(doc)
        assertTrue(s.startsWith("成绩单"))
        assertTrue(s.contains("总览"))
        assertTrue(s.contains("课程条数：2"))
        assertTrue(s.contains("高等数学"))
        assertTrue(s.endsWith("以教务系统为准"))
        assertFalse("末尾不该留空行", s.endsWith("\n"))
    }
}
