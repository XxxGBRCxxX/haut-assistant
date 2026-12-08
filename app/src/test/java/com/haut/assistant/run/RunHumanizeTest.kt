package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「像真跑出来的」步频形态（`run/RunHumanize.kt`）。
 *
 * 基准是官方 App 三条真实记录的详情页（2026-10-29 用户截图）：
 *
 * | 记录 | 里程 | 用时 | 总步数 | 平均步频 | 曲线 |
 * |---|---|---|---|---|---|
 * | 10/24 | 2.005 km | 11:12 | 1631 | 146 | 中段起伏，末段掉到 84 |
 * | 10/21 | 2.002 km | 11:12 | 1917 | 171 | 前段稳 ~175，末段掉到 90 |
 * | 10/16 | 2.028 km | 11:25 | 1900 | 166 | 中段起伏，末段掉到 60 |
 */
class RunHumanizeTest {

    /** 672 秒 / 60 秒一段 = 12 段（官方那条 11:12 的记录就是这个段数）。 */
    private val nSeg = 12

    @Test
    fun `每段步数之和精确等于总步数（三条真实记录都不许差一步）`() {
        for (total in listOf(1466, 1631, 1900, 1917)) {
            val steps = RunHumanize.cadence(nSeg, total, seed = 42L)
            assertEquals("总步数对不上：$total", total, steps.sum())
            assertEquals(nSeg, steps.size)
        }
    }

    @Test
    fun `开头一段低于中段（刚开始跑，步频没上来）`() {
        val steps = RunHumanize.cadence(nSeg, 1631, seed = 7L)
        val mid = steps.drop(nSeg / 3).take(nSeg / 3).average()
        assertTrue("开头 " + steps.first() + " 不比中段 " + mid + " 低", steps.first() < mid)
    }

    @Test
    fun `最后一段明显低于中段（收尾掉速，官方记录 146→84）`() {
        val steps = RunHumanize.cadence(nSeg, 1631, seed = 7L)
        val mid = steps.drop(nSeg / 3).take(nSeg / 3).average()
        val tail = steps.last()
        assertTrue("末段 " + tail + " 没掉下来（中段 " + mid + "）", tail < mid * 0.8)
    }

    @Test
    fun `中段有起伏（不是一条平线）`() {
        val steps = RunHumanize.cadence(nSeg, 1917, seed = 11L)
        val mid = steps.drop(2).take(nSeg - 4)
        val maxDiff = mid.zipWithNext { a, b -> Math.abs(a - b) }.max()
        assertTrue("中段相邻段一模一样：变了 $maxDiff", maxDiff > 0)
    }

    @Test
    fun `同一份种子可复现，换种子会变`() {
        val a = RunHumanize.cadence(nSeg, 1631, seed = 5L).toList()
        val b = RunHumanize.cadence(nSeg, 1631, seed = 5L).toList()
        val c = RunHumanize.cadence(nSeg, 1631, seed = 6L).toList()
        assertEquals(a, b)
        assertTrue("换种子没变化", a != c)
    }

    @Test
    fun `只有一段时全给这一段`() {
        assertEquals(listOf(1631), RunHumanize.cadence(1, 1631, 1L).toList())
    }

    @Test
    fun `总步数为 0 时全 0，不崩`() {
        val steps = RunHumanize.cadence(nSeg, 0, 1L)
        assertEquals(0, steps.sum())
    }

    @Test
    fun `总步数比段数还少也能算出来（极端情况）`() {
        val steps = RunHumanize.cadence(12, 5, 1L)
        assertEquals(5, steps.sum())
    }

    @Test
    fun `换算成步每分钟要落在官方记录那个量级（140到175）`() {
        // 672 秒 = 11 段 60 秒 + 末段 12 秒；按**真实秒数**加权才不会被末段拖偏
        val secs = IntArray(nSeg) { s -> Math.min(672, (s + 1) * 60) - s * 60 }
        val steps = RunHumanize.cadence(secs, 1631, seed = 3L)
        assertEquals(1631, steps.sum())
        // 全段平均 = 总步数 ÷ 总分钟
        val avgAll = 1631 * 60.0 / 672.0
        assertTrue("平均步频 $avgAll 不在 140–175", avgAll in 140.0..175.0)
        // 稳定的中段（60 秒一段）应该贴近 150–175
        val mid = steps.drop(2).take(nSeg - 4)
        val midAvg = mid.average()
        assertTrue("中段步频 $midAvg 不在 145–180", midAvg in 145.0..180.0)
        // 末段（12 秒）按秒换算后也应落在合理区间，而不是虚高
        val tailPerMin = steps.last() * 60.0 / secs.last()
        assertTrue("末段步频 $tailPerMin 虚高或过低", tailPerMin in 30.0..160.0)
    }

    @Test
    fun `stepList 的 startStep 与 endStep 首尾相接、无空隙`() {
        val list = RunSteps.segmentsHuman(1631, 672, 60, seed = 9L)
        assertEquals(nSeg, list.size)
        var prevEnd = 0
        for (m in list) {
            val start = m["startStep"] as Int
            val end = m["endStep"] as Int
            assertEquals("第 " + m["index"] + " 段起点没接上", prevEnd, start)
            assertTrue("第 " + m["index"] + " 段步数为负", (m["step"] as Int) >= 0)
            prevEnd = end
        }
        assertEquals("合计不等于总步数", 1631, prevEnd)
    }

    @Test
    fun `配速快的段，步频也要更高（评论区实证：配速高步频低照样封）`() {
        // 六段：首段是起步爬升、末段是收尾掉速，所以只比中间那两段
        // 第 2 段快（3.4 m/s ≈ 4'54"）、第 3 段慢（2.6 m/s ≈ 6'25"）
        val secs = IntArray(6) { 60 }
        val speeds = doubleArrayOf(3.0, 3.4, 2.6, 3.0, 3.0, 3.0)
        val steps = RunHumanize.cadence(secs, 600, seed = 21L, speeds = speeds)
        assertEquals(600, steps.sum())
        val fast = steps[1].toDouble()
        val slow = steps[2].toDouble()
        assertTrue("快段步数 $fast 没有高于慢段 $slow（配速-步频不自洽）", fast > slow)
    }

    @Test
    fun `HUMAN 与 EVEN 的总和一致，只有分布不同`() {
        val human = RunSteps.forMode(RunSteps.Mode.HUMAN, emptyList(), 1631, 672, 60, seed = 4L)
        val even = RunSteps.forMode(RunSteps.Mode.EVEN, emptyList(), 1631, 672, 60)
        assertEquals(1631, human.sumOf { it["step"] as Int })
        assertEquals(1631, even.sumOf { it["step"] as Int })
        assertTrue("两种模式分出来居然一模一样", human.map { it["step"] } != even.map { it["step"] })
    }
}
