package com.haut.assistant.venue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「抢场地」判据层（`VenueBook`）的单测（2026-12-08）。
 *
 * 这一层不联网，所以每条都能钉死：余量怎么算、满了怎么说、容量未知不许当 0、
 * 服务器拒绝的话怎么翻。
 */
class VenueBookTest {

    private fun slot(id: Long, st: String, et: String, cap: Int, alias: String = "") =
        VenueApi.Slot(id, st, et, cap, alias)

    @Test
    fun `remaining 正常相减`() {
        val r = VenueBook.Row(1, "18:00", "19:20", "", 24, 5)
        assertEquals(19, r.remaining)
        assertEquals(false, r.full)
    }

    @Test
    fun `remaining 超卖按 0`() {
        val r = VenueBook.Row(1, "18:00", "19:20", "", 4, 9)
        assertEquals(0, r.remaining)
        assertTrue(r.full)
    }

    @Test
    fun `容量未知时 remaining 是 -1 而不是 0`() {
        val r = VenueBook.Row(1, "18:00", "19:20", "", 0, 0)
        assertEquals(-1, r.remaining)
        assertTrue(r.unknown)
        assertTrue(!r.full)
    }

    @Test
    fun `rows 缺记录按 0 已约`() {
        val rows = VenueBook.rows(listOf(slot(11, "18:00", "19:20", 24), slot(12, "16:30", "17:50", 24)), mapOf(12L to 3))
        assertEquals(0, rows[0].booked)
        assertEquals(3, rows[1].booked)
        assertEquals(24, rows[0].remaining)
    }

    @Test
    fun `rows 保持服务器给的顺序`() {
        val rows = VenueBook.rows(
            listOf(slot(1, "16:30", "17:50", 10), slot(2, "18:00", "19:20", 10)),
            emptyMap()
        )
        assertEquals("16:30", rows[0].start)
        assertEquals("18:00", rows[1].start)
    }

    @Test
    fun `line 三种写法`() {
        assertEquals("18:00-19:20 乒乓球 · 剩 3/24", VenueBook.line(VenueBook.Row(1, "18:00", "19:20", "乒乓球", 24, 21)))
        assertEquals("18:00-19:20 · 已约满", VenueBook.line(VenueBook.Row(1, "18:00", "19:20", "", 24, 30)))
        assertEquals("18:00-19:20 · 余量不知道", VenueBook.line(VenueBook.Row(1, "18:00", "19:20", "", 0, 2)))
    }

    @Test
    fun `open 只留还有余量的`() {
        val rows = listOf(
            VenueBook.Row(1, "16:30", "17:50", "", 10, 10),
            VenueBook.Row(2, "18:00", "19:20", "", 10, 9),
            VenueBook.Row(3, "20:00", "21:00", "", 0, 0)
        )
        val o = VenueBook.open(rows)
        assertEquals(1, o.size)
        assertEquals(2L, o[0].intervalId)
    }

    @Test
    fun `firstOpen 取最早还能约的`() {
        val rows = listOf(
            VenueBook.Row(1, "16:30", "17:50", "", 10, 10),
            VenueBook.Row(2, "18:00", "19:20", "", 10, 9)
        )
        assertEquals(2L, VenueBook.firstOpen(rows)?.intervalId)
    }

    @Test
    fun `firstOpen 全满时回 null`() {
        assertNull(VenueBook.firstOpen(listOf(VenueBook.Row(1, "16:30", "17:50", "", 2, 2))))
    }

    @Test
    fun `summary 四种口径`() {
        assertEquals("今天这个场地没有放时段（可能是闭馆日，也可能要提前一天约）", VenueBook.summary(emptyList()))
        assertEquals("全部约满了", VenueBook.summary(listOf(VenueBook.Row(1, "16:30", "17:50", "", 2, 2))))
        assertEquals(
            "有余量读不出来，先刷新一次；读不出来就不替你约",
            VenueBook.summary(listOf(VenueBook.Row(1, "16:30", "17:50", "", 0, 0)))
        )
        assertEquals(
            "还能约 1 个时段",
            VenueBook.summary(listOf(VenueBook.Row(1, "16:30", "17:50", "", 2, 1), VenueBook.Row(2, "18:00", "19:20", "", 2, 2)))
        )
    }

    @Test
    fun `verdict 只说服务器的话`() {
        assertEquals("约上了", VenueBook.verdict(true, ""))
        assertEquals("预约成功", VenueBook.verdict(true, "预约成功"))
        assertEquals("没约上，服务器没说原因", VenueBook.verdict(false, ""))
        assertEquals("没约上：该时段已约满", VenueBook.verdict(false, "该时段已约满"))
    }

    @Test
    fun `advice 按失败原因给建议`() {
        assertEquals("去账号页重新登录一次学习通，再回来试", VenueBook.advice("登录已失效"))
        assertEquals("这个账号今天已经约过了，明天再来", VenueBook.advice("超过预约次数上限"))
        assertEquals("账号被限制了，得去场馆那边处理", VenueBook.advice("你在黑名单里"))
        assertEquals("换一个时段，或者等有人取消", VenueBook.advice("该时段已约满"))
        assertEquals("过一会儿再试；一直不行就去网页上约", VenueBook.advice("系统繁忙"))
    }

    @Test
    fun `账号与场地的默认值没被改错`() {
        assertEquals(17463L, VenueApi.ITEM_PINGPONG)
        assertEquals(17464L, VenueApi.ITEM_BADMINTON)
        assertEquals(11781L, VenueApi.DEFAULT_RESERVE_ID)
    }
    @Test
    fun `空余量的总结说的是看的那一天`() {
        assertTrue(VenueBook.summary(emptyList(), "明天").startsWith("明天"))
        assertTrue(VenueBook.summary(emptyList()).startsWith("今天"))
    }

}
