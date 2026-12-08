package com.haut.assistant.xueshi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 学时自动化解析（2026-11-30）。 */
class XsAutoTest {

    @Test
    fun `按行分段并归类`() {
        val text = """
            - 团日活动七一讲话 1学时
            - 校庆音乐会 2学时
            - 心理委员点赞 2学时
        """.trimIndent()
        val o = XsAuto.parse(text)
        assertEquals(3, o.drafts.size)
        assertEquals(XsCategory.IDEOLOGY, o.drafts[0].category)
        // titleOf 按空格截断，所以只断言开头
        assertTrue(o.drafts[0].title.startsWith("团日活动"))
        assertEquals(1.0, o.drafts[0].hours!!, 1e-9)
        assertTrue(o.drafts[0].ready)
    }

    @Test
    fun `没写学时的段不丢但标记要人工填`() {
        val o = XsAuto.parse("参加了志愿活动但没写学时")
        assertEquals(1, o.drafts.size)
        assertEquals(null, o.drafts[0].hours)
        assertTrue(!o.drafts[0].ready)
        assertTrue(XsAuto.summary(o).contains("没写学时"))
    }

    @Test
    fun `材料按活动名前四字挂上`() {
        val o = XsAuto.parse(
            "团日活动七一讲话 1学时\n校庆音乐会 2学时",
            listOf("团日活动七一讲话1.jpg", "校庆音乐会2.jpg", "无关截图.png")
        )
        assertEquals(listOf("团日活动七一讲话1.jpg"), o.drafts[0].materials)
        assertEquals(listOf("校庆音乐会2.jpg"), o.drafts[1].materials)
        assertEquals(listOf("无关截图.png"), o.orphans)
    }

    @Test
    fun `一份材料不会挂到两条上`() {
        val o = XsAuto.parse("团日活动七一讲话 1学时\n团日活动七一讲话 2学时", listOf("团日活动七一讲话1.jpg"))
        val attached = o.drafts.sumOf { it.materials.size }
        assertEquals(1, attached)
    }

    @Test
    fun `转条目只收能入库的`() {
        val o = XsAuto.parse("团日活动 1学时\n没写学时的活动")
        val entries = XsAuto.toEntries(o)
        assertEquals(1, entries.size)
        assertEquals(1.0, entries[0].hours, 1e-9)
    }

    @Test
    fun `空文本回空`() {
        val o = XsAuto.parse("   \n\n")
        assertTrue(o.drafts.isEmpty())
        assertTrue(XsAuto.summary(o).contains("没有解析"))
    }

    @Test
    fun `总结数清可直接入库与没挂材料`() {
        val o = XsAuto.parse("团日活动 1学时\n校庆音乐会 2学时", listOf("别的.jpg"))
        val s = XsAuto.summary(o)
        assertTrue(s, s.contains("2 条"))
        assertTrue(s, s.contains("可直接入库"))
        assertTrue(s, s.contains("没挂上"))
    }

    // ------------------------------------------------------------ 第二批（2026-11-30）

    @Test
    fun `切条与挂材料可以分开做`() {
        // 先只切条：材料是空的
        val drafts = XsAuto.draftsOf(
            """
            - 团日活动七一讲话 1学时
            - 校庆音乐会 2学时
            """.trimIndent()
        )
        assertEquals(2, drafts.size)
        assertTrue(drafts.all { it.materials.isEmpty() })

        // 再挂材料：不会把已有的类别/学时重算一遍
        val o = XsAuto.attach(drafts, listOf("团日活动七一讲话1.jpg", "对不上的.png"))
        assertEquals(XsCategory.IDEOLOGY, o.drafts[0].category)
        assertEquals(listOf("团日活动七一讲话1.jpg"), o.drafts[0].materials)
        assertEquals(listOf("对不上的.png"), o.orphans)
    }

    @Test
    fun `再挂一批材料不会覆盖已经挂上的`() {
        val first = XsAuto.attach(
            XsAuto.draftsOf("团日活动七一讲话 1学时"),
            listOf("团日活动七一讲话1.jpg")
        )
        val second = XsAuto.attach(first.drafts, listOf("团日活动七一讲话2.jpg"))
        assertEquals(
            listOf("团日活动七一讲话1.jpg", "团日活动七一讲话2.jpg"),
            second.drafts[0].materials
        )
    }

    @Test
    fun `人改过的类别与学时带着一条实话`() {
        val d = XsAuto.draftsOf("团日活动 1学时").first().recategory(XsCategory.ART)
        assertEquals(XsCategory.ART, d.category)
        assertTrue("依据该改成实话", d.why.contains("自己改"))

        val noHours = XsAuto.draftsOf("参加了活动没写学时").first()
        assertTrue(!noHours.ready)
        val filled = noHours.rehours(1.5)
        assertTrue("填了学时就能入库", filled.ready)
        assertEquals(1.5, filled.hours!!, 1e-9)
        assertTrue(filled.why.contains("自己填"))

        // 填 0 仍然不算能入库（等于没填）
        assertTrue(!noHours.rehours(0.0).ready)
    }

    @Test
    fun `不是每一条都能变成条目`() {
        val d = XsAuto.draftsOf("参加了活动没写学时").first()
        assertEquals(null, XsAuto.entryOf(d))
        val ok = XsAuto.entryOf(XsAuto.draftsOf("团日活动 1学时").first(), listOf("/img/1.jpg"))
        assertTrue(ok != null)
        assertEquals(listOf("/img/1.jpg"), ok!!.images)
        assertTrue(ok.note.contains("1 份材料"))
    }

    @Test
    fun `可编辑预览的总结也数得清`() {
        val drafts = XsAuto.draftsOf(
            """
            - 团日活动 1学时
            - 没写学时的活动
            """.trimIndent()
        )
        val s = XsAuto.summary(drafts, listOf("没对上的.jpg"))
        assertTrue(s, s.contains("认出 2 条"))
        assertTrue(s, s.contains("1 条可直接入库"))
        assertTrue(s, s.contains("要人工填"))
        assertTrue(s, s.contains("1 份材料没挂上"))
    }
}
