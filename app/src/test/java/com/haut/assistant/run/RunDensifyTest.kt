package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 轨迹点加密（`run/RunDensify.kt`）—— 2026-10-28 用户要求「点密度也对齐」。
 *
 * 基准：Node 端到端跑通 `status 1` 那次是 **465 毫秒一个点**（672 秒 1446 点）；
 * App 的 `simulate` 是 2 秒一个点（680 秒约 340 点）。这里钉住加密后的形态。
 */
class RunDensifyTest {

    /** 造一条 2 秒一个点、共 [n] 个的采样。 */
    private fun samples(n: Int = 340, base: Long = 1_700_000_000_000L): List<RunTrack.Sample> =
        (0 until n).map { i ->
            RunTrack.Sample(
                lat = 34.8337 + i * 1e-5,
                lng = 113.5467 + i * 1e-5,
                tMs = base + i * 2000L,
                acc = 3.0,
                steps = 2
            )
        }

    @Test
    fun `加密后相邻间隔不超过 465 毫秒`() {
        val dense = RunDensify.densify(samples())
        assertTrue("点数没变多：" + dense.size, dense.size > 340)
        var worst = 0L
        for (i in 1 until dense.size) {
            worst = Math.max(worst, dense[i].tMs - dense[i - 1].tMs)
        }
        // 允许略大于目标间隔：2 秒段四舍五入成 4 个点 → 间隔 500ms（与成功样例 465ms 同一量级）
        assertTrue("最大间隔 " + worst + " 太大", worst <= RunDensify.DEFAULT_GAP_MS + 60)
    }

    @Test
    fun `首尾点原样保留`() {
        val s = samples()
        val dense = RunDensify.densify(s)
        assertEquals(s.first().tMs, dense.first().tMs)
        assertEquals(s.last().tMs, dense.last().tMs)
        assertEquals(s.first().lat, dense.first().lat, 1e-12)
        assertEquals(s.last().lng, dense.last().lng, 1e-12)
    }

    @Test
    fun `插值点落在原相邻两点之间（不跑偏）`() {
        val s = samples(n = 5)
        val dense = RunDensify.densify(s)
        for (p in dense) {
            assertTrue(
                "点跑到区间外：" + p.lat,
                p.lat >= 34.8337 - 1e-9 && p.lat <= 34.8337 + 4 * 1e-5 + 1e-9
            )
        }
    }

    @Test
    fun `插值点不带步数（步数在 stepList 里单独算）`() {
        val dense = RunDensify.densify(samples(n = 10))
        // 原点是 steps=2，插值点是 0
        assertTrue("插值点不该带步数", dense.count { it.steps == 0 } >= dense.size - 10)
    }

    @Test
    fun `间隔已经足够密时不再加密`() {
        val fine = (0 until 100).map { i ->
            RunTrack.Sample(34.8, 113.5, 1_700_000_000_000L + i * 400L, 3.0, 0)
        }
        val dense = RunDensify.densify(fine)
        assertEquals("已经比 465 密，不该再插", fine.size, dense.size)
    }

    @Test
    fun `点数上限兜住`() {
        val huge = (0 until 5000).map { i ->
            RunTrack.Sample(34.8, 113.5, 1_700_000_000_000L + i * 5000L, 3.0, 0)
        }
        val dense = RunDensify.densify(huge)
        assertTrue("没有设上限：" + dense.size, dense.size <= RunDensify.MAX_POINTS)
    }

    @Test
    fun `20 分钟 2005 米的实际形态：加密后点数量级与成功样例一致`() {
        // 672 秒、2 秒一个点 → 337 个；加密到 465ms 应约 1446 个
        val s = samples(n = 337)
        val dense = RunDensify.densify(s)
        val spanSec = (s.last().tMs - s.first().tMs) / 1000.0
        val expect = spanSec * 1000 / RunDensify.DEFAULT_GAP_MS
        assertEquals("点数量级不对：" + dense.size + " vs " + expect, expect, dense.size.toDouble(), expect * 0.2)
    }
}
