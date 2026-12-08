package com.haut.assistant.venue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抢场地的判据（2026-12-08）。
 *
 * 这些用例钉的都是**没有协议也能先定死的那部分**：什么时候试、什么话算成功、
 * 什么样的地址才准带 Cookie 出去。
 */
class VenueGrabTest {

    @Test
    fun `计划按间隔排开`() {
        val plan = VenueGrab.plan(fireAt = 1_000_000L, attempts = 5)
        assertEquals(5, plan.size)
        for (i in 1 until plan.size) {
            val gap = plan[i] - plan[i - 1]
            // 抖动是加在每一次上的，所以相邻间隔会在 1200±300 之间浮动
            assertTrue("间隔应大于 900ms，实际 $gap", gap > VenueGrab.INTERVAL_MS - VenueGrab.JITTER_MS)
            assertTrue("间隔应小于 1500ms，实际 $gap", gap < VenueGrab.INTERVAL_MS + VenueGrab.JITTER_MS)
            assertTrue("必须递增", plan[i] > plan[i - 1])
        }
    }

    @Test
    fun `第一次就在放号时刻`() {
        assertEquals(1_000_000L, VenueGrab.attemptAt(0, 1_000_000L, 5))
    }

    @Test
    fun `越界与窗口外回 null`() {
        assertNull(VenueGrab.attemptAt(-1, 0L, 5))
        assertNull(VenueGrab.attemptAt(5, 0L, 5))
        // 200 次远远超出 90 秒窗口 → 计划会被窗口截断
        val plan = VenueGrab.plan(0L, attempts = 200)
        assertTrue(plan.isNotEmpty())
        assertTrue("最后一次应在窗口内", plan.last() <= VenueGrab.WINDOW_MS)
        assertTrue("不能排满 200 次", plan.size < 200)
    }

    @Test
    fun `抖动是确定性的`() {
        assertEquals(VenueGrab.jitter(7), VenueGrab.jitter(7))
        assertTrue(VenueGrab.jitter(0) == 0L)
        assertTrue(VenueGrab.jitter(3) < VenueGrab.JITTER_MS)
    }

    @Test
    fun `登录页判成登录失效`() {
        val html = "<html><head><title>用户登录</title></head>" +
            "<body>请先登录 <a href=\"https://passport2.chaoxing.com/login?refer=x\">去登录</a></body></html>"
        assertEquals(VenueGrab.Verdict.NEED_LOGIN, VenueGrab.verdictOf(html))
    }

    @Test
    fun `已经约过要先于新成功判`() {
        assertEquals(VenueGrab.Verdict.ALREADY, VenueGrab.verdictOf("您已预约成功"))
    }

    @Test
    fun `约满与成功各归各`() {
        assertEquals(VenueGrab.Verdict.FULL, VenueGrab.verdictOf("{\"msg\":\"今日已约满\"}"))
        assertEquals(VenueGrab.Verdict.FULL, VenueGrab.verdictOf("该时段无可用场地"))
        assertEquals(VenueGrab.Verdict.BOOKED, VenueGrab.verdictOf("{\"msg\":\"预约成功\"}"))
        assertEquals(VenueGrab.Verdict.BOOKED, VenueGrab.verdictOf("提交成功"))
    }

    @Test
    fun `失败可再试 空回包也可再试`() {
        assertEquals(VenueGrab.Verdict.RETRY, VenueGrab.verdictOf("{\"msg\":\"系统繁忙，提交失败\"}"))
        assertEquals(VenueGrab.Verdict.RETRY, VenueGrab.verdictOf(""))
        assertEquals(VenueGrab.Verdict.RETRY, VenueGrab.verdictOf(null))
    }

    @Test
    fun `认不出就是认不出 不许当成功`() {
        assertEquals(VenueGrab.Verdict.UNKNOWN_PAGE, VenueGrab.verdictOf("<html>场馆列表</html>"))
        assertTrue(!VenueGrab.Verdict.retryable(VenueGrab.Verdict.UNKNOWN_PAGE))
        assertTrue(VenueGrab.Verdict.retryable(VenueGrab.Verdict.RETRY))
    }

    @Test
    fun `地址只认 office 的 https`() {
        assertEquals(
            "https://office.chaoxing.com/front/web/venue/appoint",
            VenueGrab.normalizeUrl("office.chaoxing.com/front/web/venue/appoint")
        )
        assertEquals(
            "https://office.chaoxing.com/front/web/venue/appoint",
            VenueGrab.normalizeUrl("https://office.chaoxing.com")
        )
        assertNull(VenueGrab.normalizeUrl("http://office.chaoxing.com/front/x"))
        assertNull(VenueGrab.normalizeUrl(""))
        assertNull(VenueGrab.normalizeUrl("not a url"))
        // 场馆预约不一定挂在 office 上（office 的根现在 301 到 cxlowcode），别的 https 站也要能探
        assertEquals(
            "https://venue.example.edu.cn/appoint?x=1",
            VenueGrab.normalizeUrl("venue.example.edu.cn/appoint?x=1")
        )
    }

    @Test
    fun `带查询串时保留`() {
        val u = VenueGrab.normalizeUrl("https://office.chaoxing.com/front/web/venue/appoint?venueId=12")
        assertEquals("https://office.chaoxing.com/front/web/venue/appoint?venueId=12", u)
    }

    @Test
    fun `每种结论都有话说`() {
        for (v in VenueGrab.Verdict.entries) {
            val line = VenueGrab.resultLine(v, 3)
            assertTrue("结论 ${v.name} 没有文案", line.isNotBlank())
        }
    }
}
