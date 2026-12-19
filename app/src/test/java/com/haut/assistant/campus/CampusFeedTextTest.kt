package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 校园资讯解析（2026-12-19）：公开页面模板固定样例，不联网。 */
class CampusFeedTextTest {

    @Test
    fun `通知标题里的日期会被拆出来并还原相对地址`() {
        val html = """
            <div class="list">
              <a href="../info/1114/16081.htm">2026年12月15日我校召开本科生院工作会议</a>
              <a href="../content.jsp?urltype=news.NewsContentUrl&wbtreeid=1114&wbnewsid=16071">2026年12月11日关于开展教材选用工作的通知</a>
              <a href="/about.htm">学校简介</a>
              <a href="/more.htm">更多通知列表请点击查看</a>
            </div>
        """.trimIndent()
        val items = CampusFeedText.parseNotices(
            html, "https://jwc.haut.edu.cn/index/jxdt.htm", "教务处", 10
        )
        assertEquals(2, items.size)
        assertEquals("我校召开本科生院工作会议", items[0].title)
        assertEquals("2026-12-15", items[0].date)
        assertEquals("https://jwc.haut.edu.cn/info/1114/16081.htm", items[0].url)
        assertEquals("关于开展教材选用工作的通知", items[1].title)
        assertEquals("2026-12-11", items[1].date)
        assertTrue(items[1].url.contains("wbnewsid=16071"))
    }

    @Test
    fun `通知解析反转义并跳过导航`() {
        val html = """
            <a href="/info/1.htm">关于做好2026年&#x5BD2;&#x5047;学生工作的通知</a>
            <a href="/index.htm">学校首页</a>
            <a href="/info/2.htm">关于2026年&#x51AC;&#x5B63;选课安排的通知</a>
        """.trimIndent()
        val items = CampusFeedText.parseNotices(html, "https://xgb.haut.edu.cn/", "学工部", 10)
        assertEquals(2, items.size)
        assertEquals("关于做好2026年寒假学生工作的通知", items[0].title)
        assertEquals("关于2026年冬季选课安排的通知", items[1].title)
    }

    @Test
    fun `校招列表解析标题场地时间与状态`() {
        val html = """
            <div class="talk campustalk inner-content">
              <a class="inner-list" href="/module/campustalkdetail/id-6b19fffe3e21dbecf502e3ee/nid-8781">
                <div class="infoTips">
                  <p class="tipName"> 2027&#x5C4A;&#x8C6A;&#x58EB;&#x96C6;&#x56E2;&#xA0;&#xB7;&#xA0;&#x8C6A;&#x9EA6;&#x661F;&#x751F;&#x6821;&#x56ED;&#x62DB;&#x8058;&#x5BA3;&#x8BB2;&#x4F1A;</p>
                  <p class="tipPlace">举办场地 ： &#x79D1;&#x521B;&#x4E2D;&#x5FC3;&#x697C; &#x4E00;&#x697C;112&#x5BA4;</p>
                  <p class="tipTime">举办时间 ： 2026-12-24 16:30 — 2026-12-24 18:30</p>
                  <p class="tipState">当前状态 ： <span class="notStart">未开始</span></p>
                </div>
              </a>
            </div>
        """.trimIndent()
        val jobs = CampusFeedText.parseJobs(html, "https://job.haut.edu.cn/module/campustalk/nid-8781", 10)
        assertEquals(1, jobs.size)
        val j = jobs[0]
        assertEquals("2027届豪士集团 · 豪麦星生校园招聘宣讲会", j.title)
        assertEquals("科创中心楼 一楼112室", j.place)
        assertEquals("2026-12-24 16:30 — 2026-12-24 18:30", j.time)
        assertEquals("未开始", j.state)
        assertEquals("https://job.haut.edu.cn/module/campustalkdetail/id-6b19fffe3e21dbecf502e3ee/nid-8781", j.url)
    }

    @Test
    fun `数字实体与命名实体解码`() {
        assertEquals("A&B·2027届",
            CampusFeedText.decodeEntities("A&amp;B&middot;2027&#x5C4A;"))
        assertEquals("科创中心", CampusFeedText.decodeEntities("&#x79D1;&#x521B;&#x4E2D;&#x5FC3;"))
    }

    @Test
    fun `日期识别支持多种写法`() {
        assertEquals("2026-12-15", CampusFeedText.dateOf("2026年12月15日会议"))
        assertEquals("2026-09-01", CampusFeedText.dateOf("2026.9.1 通知"))
        assertEquals("", CampusFeedText.dateOf("没有日期"))
    }

    @Test
    fun `上级目录相对地址规范化`() {
        assertEquals(
            "https://jwc.haut.edu.cn/info/1114/16081.htm",
            CampusNewsText.absolute("https://jwc.haut.edu.cn/index/jxdt.htm", "../info/1114/16081.htm")
        )
        assertEquals(
            "https://xgb.haut.edu.cn/info/1.htm",
            CampusNewsText.absolute("https://xgb.haut.edu.cn/", "./info/1.htm")
        )
    }
}
