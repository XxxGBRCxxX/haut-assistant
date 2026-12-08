package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中途暂停（跑 N 米停 T 秒）与「自动取消旧任务再跑一轮」的契约。
 *
 * 2026-10-27 之前暂停**根本没实现**：`Config.pauseAtM/pauseSec` 有字段、`simulate` 里有个没人用的
 * `paused` 变量，`Result.pauseCount/pauseTimesMs` 恒为 0 —— 界面上填了也白填。
 */
class RunPauseTest {

    private val center = RunTrack.LatLng(34.8337, 113.5470)
    private fun path() = RunTrack.buildPath(RunTrack.circle(center, 40.0), RunTrack.Config(targetDistanceM = 2000.0))

    private fun cfg(pauseAt: Double, pauseSec: Int) = RunTrack.Config(
        targetDistanceM = 2000.0,
        pauseAtM = pauseAt,
        pauseSec = pauseSec,
        seed = 7L
    )

    @Test
    fun `没有暂停时 pauseCount 与 pauseTimes 都是 0`() {
        val r = RunTrack.simulate(path(), cfg(0.0, 0), startMs = 1_700_000_000_000L)
        assertEquals(0, r.pauseCount)
        assertEquals(0L, r.pauseTimesMs)
    }

    @Test
    fun `跑 800 米停 60 秒：时长多 60 秒、里程不变、暂停数 1`() {
        val base = RunTrack.simulate(path(), cfg(0.0, 0), startMs = 1_700_000_000_000L)
        val paused = RunTrack.simulate(path(), cfg(800.0, 60), startMs = 1_700_000_000_000L)
        assertEquals(1, paused.pauseCount)
        assertEquals(60_000L, paused.pauseTimesMs)
        // 里程不变（暂停不计里程）
        assertEquals(base.distanceM, paused.distanceM, 1.0)
        // 时长至少多 60 秒（采样抖动 ±8%，给 6 秒余量）
        assertTrue(
            "时长没有把暂停算进去：" + paused.durationS + " vs " + base.durationS,
            paused.durationS - base.durationS >= 54
        )
    }

    @Test
    fun `暂停期间的点就地不动、步数为 0`() {
        val r = RunTrack.simulate(path(), cfg(600.0, 40), startMs = 1_700_000_000_000L)
        // 找出「连续两个点位置完全相同且 steps=0」的那一段
        var hold = 0
        for (i in 1 until r.samples.size) {
            val a = r.samples[i - 1]
            val b = r.samples[i]
            val same = Math.abs(a.lat - b.lat) < 1e-9 && Math.abs(a.lng - b.lng) < 1e-9
            if (same && b.steps == 0) hold++
        }
        assertTrue("没有找到静止段（原地插点没生效）", hold >= 3)
        // 静止段的点不该带步数
        assertTrue(r.samples.filter { it.steps < 0 }.isEmpty())
    }

    @Test
    fun `暂停超过 120 秒被夹到上限（服务端 suspendTime）`() {
        val r = RunTrack.simulate(path(), cfg(500.0, 600), startMs = 1_700_000_000_000L)
        assertEquals(RunTrack.MAX_PAUSE_SEC * 1000L, r.pauseTimesMs)
    }

    @Test
    fun `暂停点超过目标距离时不触发`() {
        val r = RunTrack.simulate(path(), cfg(5000.0, 60), startMs = 1_700_000_000_000L)
        assertEquals(0, r.pauseCount)
        assertEquals(0L, r.pauseTimesMs)
    }

    @Test
    fun `暂停点落在起点附近也能正常跑完`() {
        val r = RunTrack.simulate(path(), cfg(1.0, 20), startMs = 1_700_000_000_000L)
        assertEquals(1, r.pauseCount)
        assertTrue(r.samples.size > 100)
        assertTrue(r.durationS > 0)
    }

    @Test
    fun `暂停后步数曲线仍然总和正确（暂停不计步）`() {
        val r = RunTrack.simulate(path(), cfg(700.0, 30), startMs = 1_700_000_000_000L)
        val sum = r.samples.sumOf { it.steps }
        // 采样点是按拍切开的整数步，累加应落在总步数附近（±2%）
        assertEquals(r.stepCount.toDouble(), sum.toDouble(), r.stepCount * 0.02)
    }
}
