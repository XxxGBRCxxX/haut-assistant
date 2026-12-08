package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提交前自检（`run/SubmitAudit.kt`）。
 *
 * 服务端不过只回一句 `1112 网络可能异常`，什么都看不出来。这里把「我们自己能验证的」全验掉：
 * 距离/时长/步数/配速/分段合计，以及「起跑目标 − 实际距离」是否在服务端允许的 0–50 米内。
 */
class SubmitAuditTest {

    private val base = 1_700_000_000_000L

    /** 造一份合规的 Result：672 秒、2005 米、1671 步（配速 335）。 */
    private fun good(): RunTrack.Result {
        val n = 337
        val samples = (0 until n).map { i ->
            RunTrack.Sample(
                lat = 34.8337 + i * 1e-5,
                lng = 113.5467 + i * 1e-5,
                tMs = base + i * 2000L,
                acc = 2.7,
                steps = 5
            )
        }
        return RunTrack.Result(
            samples = samples,
            distanceM = 2005.0,
            durationS = 672,
            stepCount = 1671,
            strideM = 1.2,
            paceSegments = emptyList(),
            stepSegments = emptyList(),
            strideSegments = emptyList()
        )
    }

    @Test
    fun `合规的 Result 没有任何问题`() {
        val problems = SubmitAudit.check(good(), targetDistanceM = 2003)
        assertTrue("不该有问题：" + SubmitAudit.describe(problems), problems.isEmpty())
    }

    @Test
    fun `采样点不足会报`() {
        val r = good().copy(samples = emptyList())
        val p = SubmitAudit.check(r, 2003)
        assertTrue(p.any { it.field == "samples" })
    }

    @Test
    fun `duration 与首尾点时间差不再拦（4_66 也差两秒，实测能过）`() {
        // 2026-10-29 18:54 现场：首尾点 680 秒 / duration 682 秒，被自检挡在门口，请求没发出去。
        // 4.66（用户实测正常）同样有这点差 ⇒ 不检查。
        val r = good().copy(durationS = 682)
        val p = SubmitAudit.check(r, 2008)
        assertTrue("不该因 duration 被拦：" + SubmitAudit.describe(p), p.isEmpty())
    }

    @Test
    fun `配速超范围会报（130 秒每公里太快）`() {
        val r = good().copy(durationS = 261, samples = good().samples.map { it.copy(tMs = 0) }.mapIndexed { i, s ->
            s.copy(tMs = base + i * 780L)
        })
        val p = SubmitAudit.check(r, 2003)
        assertTrue("应当报 pace：" + SubmitAudit.describe(p), p.any { it.field == "pace" })
    }

    @Test
    fun `步数为 0 会报`() {
        val p = SubmitAudit.check(good().copy(stepCount = 0), 2003)
        assertTrue(p.any { it.field == "totalStep" })
    }

    @Test
    fun `步幅不合理会报`() {
        // 2005 米 / 100 步 = 20 米一步，显然不对
        val p = SubmitAudit.check(good().copy(stepCount = 100), 2003)
        assertTrue("应当报 stride：" + SubmitAudit.describe(p), p.any { it.field == "stride" })
    }

    @Test
    fun `起跑目标 = 实际加 5（4_66 的写法）不算不合规`() {
        // 2026-10-28 用户装 4.93 后，自检就是在这里把自己拦下来的：
        // 目标 2010 / 实际 2005 → 差值 −5，而 4.66 正是这么发且实测正常。
        val p = SubmitAudit.check(good(), targetDistanceM = 2010)
        assertTrue("+5 不该被拦：" + SubmitAudit.describe(p), p.isEmpty())
    }

    @Test
    fun `起跑目标比实际大 60 米也不再拦（只档 200 米以上的离谱值）`() {
        val p = SubmitAudit.check(good(), targetDistanceM = 2065)
        assertTrue("60 米不该被拦：" + SubmitAudit.describe(p), p.isEmpty())
        val p2 = SubmitAudit.check(good(), targetDistanceM = 2600)
        assertTrue("差 595 米应当被拦：" + SubmitAudit.describe(p2), p2.any { it.field == "targetDistance" })
    }

    @Test
    fun `起跑目标比实际小 105 米也不拦（记录里本来就是估的）`() {
        val p = SubmitAudit.check(good(), targetDistanceM = 1900)
        assertTrue("105 米不该被拦：" + SubmitAudit.describe(p), p.isEmpty())
    }

    @Test
    fun `距离超范围会报`() {
        assertTrue(SubmitAudit.check(good().copy(distanceM = 100.0), 98).any { it.field == "distance" })
        assertTrue(SubmitAudit.check(good().copy(distanceM = 30000.0), 29998).any { it.field == "distance" })
    }

    @Test
    fun `segmentEven 的合计永远等于总步数（自检不会误报）`() {
        for (step in listOf(1, 100, 1671, 5000)) {
            val segs = RunSteps.segmentsEven(step, 672, 60)
            assertEquals(step, segs.sumOf { it["step"] as Int })
        }
    }

    @Test
    fun `describe 会列出每一条`() {
        val r = good().copy(samples = emptyList(), stepCount = 0)
        val text = SubmitAudit.describe(SubmitAudit.check(r, 2003))
        assertTrue(text.contains("samples"))
        assertTrue(text.contains("totalStep"))
        assertTrue(text.startsWith("提交前自检发现"))
    }
}
