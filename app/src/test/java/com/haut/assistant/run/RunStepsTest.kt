package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 步数分段（`run/RunSteps.kt`）。
 *
 * 这一组对应现场那条「平的步频曲线」：以前提交时按时间比例把总步数平均摊，
 * 每段步数完全一样 → 记录详情里就是一条直线。现在按采样点自带的步数增量汇总，
 * 抖动才留得住；同时**总和必须等于总步数**（服务端会拿它和完赛的 totalStep 对）。
 */
class RunStepsTest {

    /** 造一条「前半段 140 步/分、后半段 160 步/分」的采样（2 秒一拍）。 */
    private fun samples(sampleSec: Int = 2, durationS: Int = 300, splitAt: Int = 150): List<RunTrack.Sample> {
        val out = ArrayList<RunTrack.Sample>()
        val base = 1_700_000_000_000L
        var steps = 0.0
        var t = 0
        while (t <= durationS) {
            val cad = if (t < splitAt) 140.0 else 160.0
            steps += cad / 60.0 * sampleSec
            val whole = Math.round(steps).toInt()
            val prev = Math.round(steps - cad / 60.0 * sampleSec).toInt()
            out.add(RunTrack.Sample(34.74, 113.62, base + t * 1000L, 3.0, (whole - prev).coerceAtLeast(0)))
            t += sampleSec
        }
        return out
    }

    @Test
    fun `各段步数之和等于总步数`() {
        val s = samples()
        val total = s.sumOf { it.steps }
        val segs = RunSteps.segments(s, total, 300, 60)
        val sum = segs.sumOf { (it["step"] as Int) }
        assertEquals("分段总和与总步数不一致", total, sum)
        assertEquals("最后一段的 endStep 应当等于总步数", total, segs.last()["endStep"] as Int)
    }

    @Test
    fun `步频有变化时分段不再是一条直线`() {
        val s = samples()
        val total = s.sumOf { it.steps }
        val segs = RunSteps.segments(s, total, 300, 60)
        val steps = segs.map { it["step"] as Int }
        val distinct = steps.toSet().size
        assertTrue("分段步数几乎全相同（" + steps + "），曲线还是平的", distinct >= 2)
        // 前半段（140 步/分）每 60 秒约 140 步，后半段约 160 步：最后一段应当明显更大
        assertTrue("后半段没有更快：" + steps, steps.last() > steps.first())
    }

    @Test
    fun `没有步数信息时退回均匀摊`() {
        val plain = (0..150).map { RunTrack.Sample(34.74, 113.62, 1_700_000_000_000L + it * 2000L, 3.0, 0) }
        val segs = RunSteps.segments(plain, 600, 300, 60)
        val steps = segs.map { it["step"] as Int }
        assertEquals(600, steps.sum())
        // 300 秒 = 5 段，600 步均匀摊就是每段 120（这一段钉的是「不再有起伏」的兜底行为）
        assertTrue("没有步数信息时应当均匀：" + steps, steps.all { it == steps.first() })
    }

    @Test
    fun `总步数与采样不一致时由分段校正`() {
        val s = samples()
        // 故意多报 7 步（模拟四舍五入差）
        val segs = RunSteps.segments(s, s.sumOf { it.steps } + 7, 300, 60)
        assertEquals(s.sumOf { it.steps } + 7, segs.sumOf { it["step"] as Int })
    }

    @Test
    fun `少报时从后往前扣，不出现负数`() {
        val s = samples()
        val want = s.sumOf { it.steps } - 20
        val segs = RunSteps.segments(s, want, 300, 60)
        assertEquals(want, segs.sumOf { it["step"] as Int })
        assertTrue("出现负步数：" + segs.map { it["step"] }, segs.all { (it["step"] as Int) >= 0 })
    }

    @Test
    fun `空采样也能给出一张合法的表`() {
        val segs = RunSteps.segments(emptyList(), 0, 60, 60)
        assertEquals(1, segs.size)
        assertEquals(0, segs[0]["startStep"] as Int)
        assertEquals(0, segs[0]["endStep"] as Int)
    }

    @Test
    fun `均匀摊（成功样例形态）：每段相同、最后一段补差、总和相等`() {
        val segs = RunSteps.segmentsEven(stepCount = 1000, durationS = 300, segSec = 60)
        assertEquals(5, segs.size)
        val steps = segs.map { it["step"] as Int }
        assertEquals(1000, steps.sum())
        // 前四段都是 200，最后一段补差（1000 - 800 = 200）
        assertEquals(java.util.List.of(200, 200, 200, 200, 200), steps)
        assertEquals(1000, segs.last()["endStep"] as Int)
        // 时序连续
        for (i in 1 until segs.size) {
            assertEquals(segs[i - 1]["endTime"], segs[i]["startTime"])
            assertEquals(segs[i - 1]["endStep"], segs[i]["startStep"])
        }
    }

    @Test
    fun `两种模式都能出表，且总和都等于总步数`() {
        val s = samples()
        val total = s.sumOf { it.steps }
        for (mode in RunSteps.Mode.values()) {
            val segs = RunSteps.forMode(mode, s, total, 300, 60)
            assertTrue(mode.name + " 没出段", segs.isNotEmpty())
            assertEquals(mode.name + " 总和不对", total, segs.sumOf { it["step"] as Int })
            assertEquals(mode.name + " 末段 endStep 不对", total, segs.last()["endStep"] as Int)
        }
    }

    @Test
    fun `均匀模式每段相同，抖动模式会起伏`() {
        val s = samples()
        val total = s.sumOf { it.steps }
        val even = RunSteps.forMode(RunSteps.Mode.EVEN, s, total, 300, 60).map { it["step"] as Int }
        assertEquals("均匀模式应当每段相同", 1, even.toSet().size)
        val jitter = RunSteps.forMode(RunSteps.Mode.JITTER, s, total, 300, 60).map { it["step"] as Int }
        assertTrue("抖动模式应当不止一种段值：" + jitter, jitter.toSet().size >= 2)
    }
}
