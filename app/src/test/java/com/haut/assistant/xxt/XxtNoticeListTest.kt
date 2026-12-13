package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **收件箱解析的钉子**（2026-12-13）。
 *
 * 回包样本取自实测（`notice.chaoxing.com/pc/notice/getNoticeList`，98,933 字节、20 条），
 * 这里只留两条：一条作业（带 `attachment` 字符串套 JSON、`\r` 分行、截止时间），一条纯通知。
 */
class XxtNoticeListTest {

    private val sample = """
        {"status":true,"notices":{"lastPage":0,"lastGetId":"last-1","list":[
          {"uuid":"u1","title":"作业:《高等数学B（一）》第10次作业",
           "content":"课程名称：高等数学B（一）\r作业名称：第10次作业\r截止时间：2026-12-13 22:00",
           "sendTime":"2026-12-11 22:59:39","isread":0,"sourceType":14,
           "attachment":"[{\"att_web\":{\"examOrWork\":\"work\",\"url\":\"https://mooc1-api.chaoxing.com/examApi/intoexamorwork?x=1\"}}]"},
          {"uuid":"u2","title":"关于教务系统维护的通知",
           "content":"课程名称：\r各位同学：\r本周六维护。",
           "sendTime":"2026-12-10 09:00:00","isread":1,"sourceType":3,"attachment":""}
        ]}}
    """.trimIndent()

    @Test
    fun `解析两条`() {
        assertEquals(2, XxtNoticeList.parse(sample).size)
    }

    @Test
    fun `作业被认成作业且带地址`() {
        val n = XxtNoticeList.parse(sample).first()
        assertEquals("作业", n.kind)
        assertTrue(n.url.startsWith("https://mooc1-api.chaoxing.com/examApi/intoexamorwork"))
    }

    @Test
    fun `课程名从正文抠出来`() {
        assertEquals("高等数学B（一）", XxtNoticeList.parse(sample).first().course)
    }

    @Test
    fun `截止时间抠出来`() {
        assertEquals("2026-12-13 22:00", XxtNoticeList.parse(sample).first().deadline)
    }

    @Test
    fun `正文把回车换成换行`() {
        val c = XxtNoticeList.parse(sample).first().content
        assertFalse(c.contains('\r'))
        assertTrue(c.contains("\n"))
    }

    @Test
    fun `纯通知没有地址`() {
        val n = XxtNoticeList.parse(sample)[1]
        assertEquals("通知", n.kind)
        assertEquals("", n.url)
    }

    @Test
    fun `未读只数 isread 为 0 的`() {
        assertEquals(1, XxtNoticeList.unread(XxtNoticeList.parse(sample)))
    }

    @Test
    fun `汇总说清三类`() {
        val s = XxtNoticeList.summary(XxtNoticeList.parse(sample))
        assertTrue(s.contains("共 2 条"))
        assertTrue(s.contains("作业 1"))
        assertTrue(s.contains("未读 1"))
    }

    @Test
    fun `一行文字带截止`() {
        assertTrue(XxtNoticeList.line(XxtNoticeList.parse(sample).first()).contains("截止 2026-12-13 22:00"))
    }

    @Test
    fun `空串与坏 json 都回空表`() {
        assertTrue(XxtNoticeList.parse("").isEmpty())
        assertTrue(XxtNoticeList.parse("not json").isEmpty())
        assertTrue(XxtNoticeList.parse("{\"status\":false}").isEmpty())
    }

    @Test
    fun `没有标题的条目跳过`() {
        val j = """{"notices":{"list":[{"uuid":"x","title":"  "},{"uuid":"y","title":"有标题"}]}}"""
        val list = XxtNoticeList.parse(j)
        assertEquals(1, list.size)
        assertEquals("有标题", list[0].title)
    }

    @Test
    fun `截止时间没有就回空串 不编`() {
        val j = """{"notices":{"list":[{"uuid":"x","title":"普通通知","content":"没有时间"}]}}"""
        assertEquals("", XxtNoticeList.parse(j)[0].deadline)
    }

    @Test
    fun `短格式截止也认`() {
        val j = """{"notices":{"list":[{"uuid":"x","title":"作业","content":"截止时间：12-13 22:00"}]}}"""
        assertEquals("12-13 22:00", XxtNoticeList.parse(j)[0].deadline)
    }

    @Test
    fun `附件里写 exam 就是考试`() {
        assertEquals("考试", XxtNoticeList.kindOf("随便", "正文", "exam"))
        assertEquals("作业", XxtNoticeList.kindOf("随便", "正文", "work"))
        assertEquals("考试", XxtNoticeList.kindOf("期末考试安排", "", ""))
    }
}
