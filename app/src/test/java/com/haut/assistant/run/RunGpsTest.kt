package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GPS 质量序列（`run/RunGps.kt`）。
 *
 * 依据：2026-10-29 B站《闪动校园封禁机制》评论区两条经验（作者本人也在研究「减少账号通过 API 报 2999」）：
 * - 「封号，上黑榜大部分是因为 **GPS 信号没有或者不稳定**」；
 * - 「还会核对配速和步频…… 封号 **24 小时**」。
 *
 * 我们以前每个点都写 `satellites=18 / accuracy=2.4`，一路恒定 —— 那是模拟器指纹。
 */
class RunGpsTest {

    @Test
    fun `同一序号与种子永远给同一个读数（可复现）`() {
        val a = RunGps.at(37, 2, 7L)
        val b = RunGps.at(37, 2, 7L)
        assertEquals(a, b)
    }

    @Test
    fun `开阔处卫星数在 19 到 34 之间`() {
        val normal = (0 until 300).map { RunGps.at(it, 2, 7L) }.filter { !it.weak }
        assertTrue("一个正常点都没有", normal.isNotEmpty())
        for (r in normal) {
            assertTrue("卫星数越界：" + r.satellites, r.satellites in 19..34)
            assertTrue("精度越界：" + r.accuracy, r.accuracy in 3.0..6.0)
        }
    }

    @Test
    fun `弱信号段卫星掉到 4 到 8、精度 8 到 14 米`() {
        val weak = (0 until 600).map { RunGps.at(it, 2, 3L) }.filter { it.weak }
        assertTrue("三分钟里一段弱信号都没有", weak.isNotEmpty())
        for (r in weak) {
            assertTrue("弱信号卫星数越界：" + r.satellites, r.satellites in 4..8)
            assertTrue("弱信号精度越界：" + r.accuracy, r.accuracy in 7.0..13.0)
        }
    }

    @Test
    fun `卫星数不是一路恒定（至少出现三种取值）`() {
        val shapes = (0 until 600).map { RunGps.at(it, 2, 5L).satellites }.toSet()
        assertTrue("卫星数只出现了 " + shapes + " 这几种", shapes.size >= 3)
    }

    @Test
    fun `起跑前 20 秒偏弱（刚搜到星）`() {
        val first = RunGps.at(0, 2, 9L)
        assertTrue("第一个点不像刚定位上：" + first, first.weak)
    }

    @Test
    fun `采样间隔影响弱信号段的长度换算，但不崩`() {
        for (sec in listOf(1, 2, 5)) {
            val r = RunGps.at(120, sec, 11L)
            assertTrue("sec=" + sec + " 读数异常：" + r, r.satellites in 4..34)
        }
    }

    @Test
    fun `丢点率是少数（约百分之一点五）`() {
        val dropped = (0 until 2000).count { RunGps.dropped(it, 13L) }
        assertTrue("丢点太多：" + dropped, dropped in 10..80)
    }
}
