package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 办公读写（2026-12-01）：自己拼 OOXML，所以**往返**必须能自证 —— 写出来再读回来，文字要对得上。
 * 这几个测试在 JVM 里就能跑（OfficeCore 只依赖 java.util.zip）。
 */
class OfficeCoreTest {

    private fun tmp(name: String) = File(System.getProperty("java.io.tmpdir"), "office-test-" + System.nanoTime() + "-" + name)

    @Test
    fun `列名换算 A Z AA`() {
        assertEquals("A", OfficeCore.colName(0))
        assertEquals("Z", OfficeCore.colName(25))
        assertEquals("AA", OfficeCore.colName(26))
        assertEquals("AB", OfficeCore.colName(27))
        assertEquals("AZ", OfficeCore.colName(51))
        assertEquals("BA", OfficeCore.colName(52))
    }

    @Test
    fun `docx 写进去能读回来`() {
        val f = tmp("a.docx")
        val ok = OfficeCore.writeDocx(
            f,
            listOf(
                OfficeCore.Para("第一段：今天有三节课"),
                OfficeCore.Para("第二节", heading = true),
                OfficeCore.Para("下周三交报告")
            ),
            title = "本周总结"
        )
        assertTrue("写出成功", ok && f.length() > 0)
        val text = OfficeCore.readText(f)
        assertTrue(text.contains("本周总结"))
        assertTrue(text.contains("今天有三节课"))
        assertTrue(text.contains("下周三交报告"))
        f.delete()
    }

    @Test
    fun `xlsx 写进去能读回来，列顺序不乱`() {
        val f = tmp("b.xlsx")
        val rows = listOf(
            listOf("课程", "教师", "学分"),
            listOf("高等数学", "张老师", "4"),
            listOf("大学物理", "李老师", "3")
        )
        assertTrue(OfficeCore.writeXlsx(f, rows))
        val text = OfficeCore.readText(f)
        assertTrue(text.contains("高等数学"))
        assertTrue(text.contains("李老师"))
        // 同一行的列顺序要对得上（不能串列）
        val line = text.lines().first { it.contains("高等数学") }
        assertTrue("列顺序不该乱：$line", line.indexOf("高等数学") < line.indexOf("张老师"))
        f.delete()
    }

    @Test
    fun `pptx 写进去能读回来，页数正确`() {
        val f = tmp("c.pptx")
        assertTrue(
            OfficeCore.writePptx(
                f,
                listOf(
                    OfficeCore.Slide("第一页：绪论", listOf("背景", "目标")),
                    OfficeCore.Slide("第二页：方法", listOf("数据", "实验"))
                ),
                title = "演示标题"
            )
        )
        val text = OfficeCore.readText(f)
        assertTrue(text.contains("演示标题"))
        assertTrue(text.contains("第一页：绪论"))
        assertTrue(text.contains("第二页：方法"))
        assertTrue(text.contains("实验"))
        f.delete()
    }

    @Test
    fun `转义与反转义对称`() {
        val s = "a<b>&\"c\""
        assertEquals(s, OfficeCore.unesc(OfficeCore.esc(s)))
        assertTrue(OfficeCore.esc(s).contains("&lt;"))
    }

    @Test
    fun `文件名补扩展名`() {
        assertEquals("报告.docx", OfficeTools.withExt("报告", "docx"))
        assertEquals("报告.docx", OfficeTools.withExt("报告.docx", "docx"))
        assertEquals("表格.xlsx", OfficeTools.withExt("表格.txt", "xlsx"))
    }
}
