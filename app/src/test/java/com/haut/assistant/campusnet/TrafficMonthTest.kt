package com.haut.assistant.campusnet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 校园网流量月报（2026-11-30）。
 *
 * 核心口径：服务器只给**累计量**，没有月账单接口，所以月用量 = 本月最后一条 − 本月第一条。
 * 样本不足时回 null —— 拿 0 冒充「这个月没用流量」是错的。
 */
class TrafficMonthTest {

    /** 把本地日期转成毫秒（用系统时区，与代码里 SimpleDateFormat 一致）。 */
    private fun ms(y: Int, m: Int, d: Int, h: Int = 12): Long =
        LocalDate.of(y, m, d).atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `编解码往返`() {
        val list = listOf(
            TrafficMonth.Sample(ms(2026, 11, 1), 1000L),
            TrafficMonth.Sample(ms(2026, 11, 2), 2000L)
        )
        val text = TrafficMonth.encode(list)
        val back = TrafficMonth.decode(text)
        assertEquals(2, back.size)
        assertEquals(1000L, back[0].sumBytes)
        assertEquals(2000L, back[1].sumBytes)
    }

    @Test
    fun `坏段跳过不影响好段`() {
        val list = TrafficMonth.decode("bad;,,;0,50;${ms(2026, 11, 3)},300")
        assertEquals(1, list.size)
        assertEquals(300L, list[0].sumBytes)
    }

    @Test
    fun `同一天只留最后一条`() {
        val a = TrafficMonth.Sample(ms(2026, 11, 5, 8), 100L)
        val b = TrafficMonth.Sample(ms(2026, 11, 5, 20), 200L)
        val list = TrafficMonth.add(TrafficMonth.add(emptyList(), a), b)
        assertEquals(1, list.size)
        assertEquals(200L, list[0].sumBytes)
    }

    @Test
    fun `不同天都留着`() {
        val list = TrafficMonth.add(
            TrafficMonth.add(emptyList(), TrafficMonth.Sample(ms(2026, 11, 5), 100L)),
            TrafficMonth.Sample(ms(2026, 11, 6), 200L)
        )
        assertEquals(2, list.size)
    }

    @Test
    fun `超上限丢最旧的`() {
        var list = emptyList<TrafficMonth.Sample>()
        for (d in 1..8) list = TrafficMonth.add(list, TrafficMonth.Sample(ms(2026, 11, d), d * 10L), max = 5)
        assertEquals(5, list.size)
        // 留下的是最后 5 天（4..8）
        assertEquals(40L, list.first().sumBytes)
    }

    @Test
    fun `本月用量是月末减月初`() {
        val list = listOf(
            TrafficMonth.Sample(ms(2026, 11, 1), 1000L),
            TrafficMonth.Sample(ms(2026, 11, 10), 5000L),
            TrafficMonth.Sample(ms(2026, 11, 20), 9000L),
            TrafficMonth.Sample(ms(2026, 10, 30), 500L)   // 上个月的不算进来
        ).sortedBy { it.atMs }
        val r = TrafficMonth.report(list, "2026-11")
        assertEquals(8000L, r.usedBytes)      // 9000 - 1000
        assertEquals(3, r.samples)
        assertEquals(3, r.observedDays)
    }

    @Test
    fun `只有一条样本时月用量为 null`() {
        val list = listOf(TrafficMonth.Sample(ms(2026, 11, 1), 1000L))
        val r = TrafficMonth.report(list, "2026-11")
        assertNull(r.usedBytes)
        assertFalse(r.ok)
        assertTrue(TrafficMonth.text(r).contains("不够算"))
    }

    @Test
    fun `完全没有采样时说去查一次`() {
        val r = TrafficMonth.report(emptyList(), "2026-11")
        assertNull(r.usedBytes)
        assertTrue(TrafficMonth.text(r).contains("还没攒到采样"))
    }

    @Test
    fun `累计量回落时标记数据不连续`() {
        val list = listOf(
            TrafficMonth.Sample(ms(2026, 11, 1), 9000L),
            TrafficMonth.Sample(ms(2026, 11, 2), 1000L)   // 回落：换了账号或服务器重置
        )
        val r = TrafficMonth.report(list, "2026-11")
        assertTrue(r.resetSeen)
        assertEquals(0L, r.usedBytes)
        assertTrue(TrafficMonth.text(r).contains("不连续"))
    }

    @Test
    fun `日均按观测天数算`() {
        assertEquals(1000L, TrafficMonth.dailyAverage(5000L, 5))
        assertNull(TrafficMonth.dailyAverage(null, 5))
        assertNull(TrafficMonth.dailyAverage(5000L, 0))
    }

    @Test
    fun `月份天数认得对`() {
        assertEquals(30, TrafficMonth.daysIn("2026-11"))
        assertEquals(31, TrafficMonth.daysIn("2026-12"))
        assertEquals(28, TrafficMonth.daysIn("2026-02"))
        assertEquals(0, TrafficMonth.daysIn("坏"))
    }

    @Test
    fun `月报那句把用量观测天数与日均都写上`() {
        val list = listOf(
            TrafficMonth.Sample(ms(2026, 11, 1), 0L),
            TrafficMonth.Sample(ms(2026, 11, 2), 1024L * 1024 * 1024),
            TrafficMonth.Sample(ms(2026, 11, 3), 2L * 1024 * 1024 * 1024)
        )
        val text = TrafficMonth.text(TrafficMonth.report(list, "2026-11"))
        assertTrue(text, text.contains("本月 2.0 GB"))
        assertTrue(text, text.contains("观测 3 天"))
        assertTrue(text, text.contains("日均"))
    }
}
