package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拆圈规则（2026-11-20）。用户给的三个例子逐条钉住：
 *
 * ```
 * 2000 / 400 → 第1圈 第2圈 第3圈 第4圈 第5圈
 * 1800 / 400 → 第1圈 第2圈 第3圈 第4圈 最后200米
 * 2005 / 400 → 第1圈 … 第5圈（最后 5 米不单列）
 * ```
 */
class RunLapPlanTest {

    private fun labels(target: Double, lane: Double) =
        RunLapPlan.plan(target, lane).map { it.label }

    @Test
    fun `整除时只有整圈`() {
        val laps = RunLapPlan.plan(2000.0, 400.0)
        assertEquals(5, laps.size)
        assertEquals(listOf("第1圈", "第2圈", "第3圈", "第4圈", "第5圈"), laps.map { it.label })
        assertTrue(laps.none { it.isPartial })
        assertEquals(2000.0, laps.sumOf { it.distanceM }, 1e-6)
    }

    @Test
    fun `有余数时末尾单列一段`() {
        val laps = RunLapPlan.plan(1800.0, 400.0)
        assertEquals(5, laps.size)
        assertEquals(
            listOf("第1圈", "第2圈", "第3圈", "第4圈", "最后200米"),
            laps.map { it.label }
        )
        // 1800 = 4*400 + 200 ⇒ 最后一段 200 米
        // 注意：1800/400 = 4.5，full=4，rest=200
        assertEquals(200.0, laps.last().distanceM, 1e-6)
    }

    @Test
    fun `余数太小不单列`() {
        // 2005 / 400 = 5 圈 余 5 米 —— 5 米是 GPS 噪声量级，不单列
        val laps = RunLapPlan.plan(2005.0, 400.0)
        assertEquals(5, laps.size)
        assertTrue(laps.none { it.isPartial })
        // 那 5 米并进最后一圈，总和仍是 2005
        assertEquals(2005.0, laps.sumOf { it.distanceM }, 1e-6)
        assertEquals(405.0, laps.last().distanceM, 1e-6)
    }

    @Test
    fun `目标不足一圈时只有全程一段`() {
        val laps = RunLapPlan.plan(300.0, 400.0)
        assertEquals(1, laps.size)
        assertTrue(laps[0].isPartial)
        assertEquals(300.0, laps[0].distanceM, 1e-6)
        assertTrue(laps[0].label.startsWith("全程"))
    }

    @Test
    fun `非法输入回空表`() {
        assertTrue(RunLapPlan.plan(0.0, 400.0).isEmpty())
        assertTrue(RunLapPlan.plan(2000.0, 0.0).isEmpty())
        assertTrue(RunLapPlan.plan(-1.0, 400.0).isEmpty())
    }

    @Test
    fun `圈数有上限`() {
        // 10000 / 400 = 25 圈，超过 MAX_LAPS 就截断，多出来的并进最后一圈
        val laps = RunLapPlan.plan(10000.0, 400.0)
        assertTrue(laps.size <= RunLapPlan.MAX_LAPS)
        assertEquals(10000.0, laps.sumOf { it.distanceM }, 1e-6)
    }

    @Test
    fun `每一段的起止距离能对上`() {
        val laps = RunLapPlan.plan(1800.0, 400.0)
        // 第 0 段 0..400
        val (a0, b0) = RunLapPlan.rangeOf(laps, 0)
        assertEquals(0.0, a0, 1e-6)
        assertEquals(400.0, b0, 1e-6)
        // 第 2 段 800..1200
        val (a2, b2) = RunLapPlan.rangeOf(laps, 2)
        assertEquals(800.0, a2, 1e-6)
        assertEquals(1200.0, b2, 1e-6)
        // 最后一段接到 1800
        val last = RunLapPlan.rangeOf(laps, laps.size - 1)
        assertEquals(1800.0, last.second, 1e-6)
    }

    @Test
    fun `汇总文字说清几圈几米`() {
        val s1 = RunLapPlan.summary(RunLapPlan.plan(2000.0, 400.0), 400.0)
        assertTrue(s1.contains("5 圈"))
        assertTrue(s1.contains("2000"))
        val s2 = RunLapPlan.summary(RunLapPlan.plan(1800.0, 400.0), 400.0)
        assertTrue(s2.contains("4 圈"))
        assertTrue(s2.contains("最后200米"))
    }

    @Test
    fun `标准四百米跑道跑两公里是五圈`() {
        // 用户原话：「如2km 400m自动计算跑几圈」
        assertEquals(5, RunLapPlan.plan(2000.0, 400.0).size)
    }
}
