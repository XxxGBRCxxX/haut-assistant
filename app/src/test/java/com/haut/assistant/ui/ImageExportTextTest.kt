package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.InfoPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「生成图片」页那三行副标题的文案单测。
 *
 * 为什么要单测文案：本工程的硬约定之一是**「没读到」「确实没有」「拉不到」必须分开说**。
 * 这三种情况在这一页里分别对应 `null`、空列表、非空列表 —— 一旦有人把它们合并成
 * 「暂无数据」，这里会红。
 */
class ImageExportTextTest {

    private fun course(name: String) = Course(name = name)

    private fun grade(name: String) = Grade(kch = "K" + name.hashCode(), kcmc = name, xf = "3", cj = "85", jd = "3.5")

    // ---------------------------------------------------------------- 成绩行

    @Test
    fun `成绩还没从库里读出来时说正在读，不说没有成绩`() {
        val s = gradesSubtitle(null)
        assertTrue(s.contains("正在读"))
        assertTrue(s.contains("成绩"))
    }

    @Test
    fun `本机确实没有成绩时说的是先刷新一次，与正在读不一样`() {
        val s = gradesSubtitle(emptyList())
        // 文案里的入口名带书名号（「成绩查询」），断言得跟着原文走
        assertTrue(s.contains("先到「成绩查询」里刷新"))
        assertTrue(s != gradesSubtitle(null))
    }

    @Test
    fun `有成绩时报出真实门数`() {
        val s = gradesSubtitle(listOf(grade("甲"), grade("乙")))
        assertTrue(s.contains("2 门课"))
    }

    // ---------------------------------------------------------------- 学习统计行

    @Test
    fun `课表或成绩还在读时不说画不出来`() {
        val rule = TimeEngine.TimeRule()
        val s = statsSubtitle(null, listOf(grade("甲")), rule, 5)
        assertTrue(s.contains("正在读"))
        assertTrue(s != statsSubtitle(emptyList(), listOf(grade("甲")), rule, 5))
    }

    @Test
    fun `本机既没有课表也没有成绩时直说画不出统计`() {
        val s = statsSubtitle(emptyList(), emptyList(), TimeEngine.TimeRule(), 5)
        assertTrue(s.contains("画不出统计"))
    }

    @Test
    fun `有课有成绩时说清图里有什么`() {
        val s = statsSubtitle(listOf(course("甲")), listOf(grade("甲")), TimeEngine.TimeRule(), 5)
        assertTrue(s.contains("曲线"))
    }

    @Test
    fun `课表是空的但成绩有绩点时不算「两条曲线都没数据」`() {
        val s = statsSubtitle(emptyList(), listOf(grade("甲")), TimeEngine.TimeRule(), 5)
        assertTrue(s.contains("曲线"))
    }

    // ---------------------------------------------------------------- 教务页行

    @Test
    fun `教务页面还在读时不说没缓存过`() {
        assertTrue(infoSubtitle(null, null).contains("正在读"))
    }

    @Test
    fun `本机确实没缓存过教务页面时说的是先去刷新，与正在读不一样`() {
        val s = infoSubtitle(emptyList(), null)
        assertTrue(s.contains("还没缓存过"))
        assertTrue(s != infoSubtitle(null, null))
    }

    @Test
    fun `有缓存时报出那一页的名字`() {
        val p = InfoPage(key = "student_info", title = "个人信息", path = "/x.html", paragraphs = listOf("一句话"))
        assertTrue(infoSubtitle(listOf(p), p).contains("个人信息"))
    }

    @Test
    fun `缓存的页面没有标题时退回用 key 指认，不写一对空书名号`() {
        val p = InfoPage(key = "student_info", title = "  ", path = "/x.html", paragraphs = listOf("一句话"))
        val s = infoSubtitle(listOf(p), p)
        assertTrue(s.contains("student_info"))
        assertTrue(!s.contains("「」"))
    }

    @Test
    fun `缓存的那一页教务上什么都没有时说清没内容，不冒充有图`() {
        val p = InfoPage(key = "k", title = "空页", path = "/x.html")
        val s = infoSubtitle(listOf(p), p)
        assertTrue(s.contains("还没有内容"))
        assertTrue(s.contains("空页"))
    }

    @Test
    fun `最近看过的页面按 fetchedAt 挑，不是按列表顺序`() {
        val old = InfoPage(key = "old", title = "旧的", path = "/a.html", paragraphs = listOf("x"), fetchedAt = 100L)
        val fresh = InfoPage(key = "new", title = "新的", path = "/b.html", paragraphs = listOf("x"), fetchedAt = 900L)
        val pages = listOf(fresh, old)
        val recent = pages.maxByOrNull { it.fetchedAt }
        assertEquals("新的", recent?.title)
        assertTrue(infoSubtitle(pages, recent).contains("新的"))
    }
}
