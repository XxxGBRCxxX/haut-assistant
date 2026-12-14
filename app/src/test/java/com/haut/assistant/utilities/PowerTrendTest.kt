package com.haut.assistant.utilities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 宿舍用电趋势（2026-11-30）。
 *
 * 服务器没有历史曲线，全靠本机攒采样，所以「样本不足」与「缺的那天」必须老实说：
 * 缺的日子补 0 会让日均看着突然变低。
 */
class PowerTrendTest {

    private fun ms(y: Int, m: Int, d: Int): Long =
        LocalDate.of(y, m, d).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun s(y: Int, m: Int, d: Int, kwh: Double) = PowerTrend.Sample(ms(y, m, d), kwh)

    @Test
    fun `编解码往返`() {
        val list = listOf(s(2026, 11, 1, 2.5), s(2026, 11, 2, 3.0))
        val back = PowerTrend.decode(PowerTrend.encode(list))
        assertEquals(2, back.size)
        assertEquals(2.5, back[0].todayKwh, 1e-9)
    }

    @Test
    fun `坏段跳过`() {
        val list = PowerTrend.decode("bad;1,;0,5;${ms(2026, 11, 3)},2.2")
        assertEquals(1, list.size)
        assertEquals(2.2, list[0].todayKwh, 1e-9)
    }

    @Test
    fun `同一天覆盖旧值`() {
        val a = PowerTrend.Sample(ms(2026, 11, 5), 1.0)
        val b = PowerTrend.Sample(ms(2026, 11, 5) + 3_600_000L, 2.0)
        val list = PowerTrend.add(PowerTrend.add(emptyList(), a), b)
        assertEquals(1, list.size)
        assertEquals(2.0, list[0].todayKwh, 1e-9)
    }

    @Test
    fun `只有一天数据时不给平均`() {
        // **nowMs 必须固定**：以前这里没传 nowMs，等于把 2026-11-30 这条样本交给真实时钟判窗口 ——
        // 2026-12-14 12:04 一过 14 天窗口，样本被筛掉，这条断言就突然红了（上午跑还是绿的）。
        // 时间炸弹类测试的修法只有一种：把「现在」变成入参。
        val r = PowerTrend.report(listOf(s(2026, 11, 30, 2.0)), nowMs = ms(2026, 11, 30))
        assertFalse(r.ok)
        assertNull(r.averageKwh)
        assertTrue(PowerTrend.text(r).contains("还不够看趋势"))
    }

    @Test
    fun `样本全落在窗口外时说还没采样而不是给个假平均`() {
        // 同一份数据，把「现在」推到 20 天后：样本不在最近 14 天里 ⇒ 只能老实说没采样
        val r = PowerTrend.report(listOf(s(2026, 11, 30, 2.0)), nowMs = ms(2026, 12, 20))
        assertFalse(r.ok)
        assertNull(r.averageKwh)
        assertTrue(PowerTrend.text(r).contains("还没有采样"))
    }

    @Test
    fun `没有采样时说去查一次`() {
        val r = PowerTrend.report(emptyList())
        assertTrue(PowerTrend.text(r).contains("查一次水电"))
    }

    @Test
    fun `多天算日均与最高`() {
        val now = ms(2026, 11, 30)
        val list = listOf(s(2026, 11, 26, 2.0), s(2026, 11, 27, 4.0), s(2026, 11, 30, 3.0))
        val r = PowerTrend.report(list, recentDays = 14, nowMs = now)
        assertEquals(3, r.days)
        assertEquals(3.0, r.averageKwh!!, 1e-6)
        assertEquals(4.0, r.maxKwh!!, 1e-6)
        assertEquals("2026-11-27", r.maxDay)
        assertTrue(r.ok)
    }

    @Test
    fun `只算最近N天`() {
        val now = ms(2026, 11, 30)
        val list = listOf(s(2026, 11, 1, 99.0), s(2026, 11, 29, 2.0), s(2026, 11, 30, 4.0))
        val r = PowerTrend.report(list, recentDays = 7, nowMs = now)
        // 11-01 在 7 天之外，不参与（否则日均会被上个月的空调用电量拉歪）
        assertEquals(2, r.days)
        assertEquals(3.0, r.averageKwh!!, 1e-6)
    }

    @Test
    fun `月估算按均值乘三十`() {
        val now = ms(2026, 11, 30)
        val r = PowerTrend.report(listOf(s(2026, 11, 29, 2.0), s(2026, 11, 30, 4.0)), 14, now)
        assertEquals(90.0, r.monthEstimate!!, 1e-6)
    }

    @Test
    fun `文字里写清日均与最高`() {
        val now = ms(2026, 11, 30)
        val r = PowerTrend.report(listOf(s(2026, 11, 29, 2.0), s(2026, 11, 30, 4.0)), 14, now)
        val t = PowerTrend.text(r)
        assertTrue(t, t.contains("日均 3 度"))
        assertTrue(t, t.contains("最高 4 度"))
        assertTrue(t, t.contains("一个月约 90 度"))
    }

    @Test
    fun `柱状比例相对最大值`() {
        val now = ms(2026, 11, 30)
        val list = listOf(s(2026, 11, 29, 1.0), s(2026, 11, 30, 2.0))
        val ratios = PowerTrend.ratios(list, 14, now)
        assertEquals(2, ratios.size)
        assertEquals(0.5f, ratios[0], 1e-6f)
        assertEquals(1.0f, ratios[1], 1e-6f)
    }

    @Test
    fun `全零时不除零`() {
        val now = ms(2026, 11, 30)
        val ratios = PowerTrend.ratios(listOf(s(2026, 11, 30, 0.0)), 14, now)
        assertEquals(1, ratios.size)
        assertEquals(0f, ratios[0], 1e-6f)
    }
}
