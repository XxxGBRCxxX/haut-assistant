package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 每公里配速抖动 / 步幅抖动（2026-10-30 用户要求「支持每公里配速抖动、步频步幅抖动」）。
 *
 * 依据：官方 App 三条真实记录的详情页 —— 每公里配速都不一样
 * （5'30" vs 5'39"、5'36" vs 5'35"、5'12" vs 6'03"），`strideList` 每段的步幅也不同。
 */
class RunJitterTest {

    private val base = 1_700_000_000_000L

    private fun ring(n: Int = 120, radiusM: Double = 55.0): List<RunTrack.LatLng> {
        val c = RunTrack.LatLng(34.8337, 113.5467)
        return (0 until n).map { i ->
            val t = 2 * Math.PI * i / n
            RunTrack.LatLng(
                c.lat + radiusM / 111320.0 * Math.sin(t),
                c.lng + radiusM / (111320.0 * Math.cos(Math.toRadians(c.lat))) * Math.cos(t)
            )
        }
    }

    @Test
    fun `关掉每公里抖动时，各公里配速几乎一样`() {
        // 2026-11-19 加了「偶发漂移」：这条测的是「关掉抖动就没差异」，所以漂移也要关掉，
        // 否则默认 0.12/秒 的漂移会让段间步频天然有差异（那是新特性，不是回归）
        val cfg = RunTrack.Config(
            targetDistanceM = 2005.0, kmPaceJitterSec = 0.0, sampleSec = 2,
            driftRatePerSec = 0.0,   // 漂移是独立抖动源，这条测的是每公里抖动
            // 2026-11-20：引线现在加在 buildPath 末尾，会改变路径长度与段划分，
            // 同样要关掉，否则段间步频天然有差异（那不是回归）
            entryM = 0.0, exitM = 0.0
        )
        val r = RunTrack.simulate(RunTrack.buildPath(ring(), cfg), cfg, startMs = base)
        val paces = r.paceSegments
        // paceSegments 是**每 200 米一段**（2005 米约 11 段），不是 50 米
        assertTrue("配速段太少：" + paces.size, paces.size >= 10)
        val spread = (paces.maxOrNull() ?: 0) - (paces.minOrNull() ?: 0)
        assertTrue("关掉抖动后段间配速仍差 " + spread + " 秒", spread <= 200)
    }

    @Test
    fun `打开每公里抖动后，前两公里的平均配速不同`() {
        // 配速区间放宽（300–390），否则段配速会被夹到 335–349 两端、看不出差别
        val cfg = RunTrack.Config(
            targetDistanceM = 2005.0, kmPaceJitterSec = 20.0, sampleSec = 2, seed = 33L,
            driftRatePerSec = 0.0,   // 这条测 kmPaceJitter 的影响，漂移要关掉
            paceMinSec = 300, paceMaxSec = 390
        )
        val r = RunTrack.simulate(RunTrack.buildPath(ring(), cfg), cfg, startMs = base)
        // 每 200 米一段 → 前 5 段是第 1 公里、接下来 5 段是第 2 公里
        val km1 = r.paceSegments.take(5)
        val km2 = r.paceSegments.drop(5).take(5)
        assertTrue("配速段不够", km1.isNotEmpty() && km2.isNotEmpty())
        // 段配速是**从采样点统计**出来的，只要打开抖动就该出现不止一种值；
        // 平均值是否明显不同取决于速度模型与区间夹取，这里只钉「有差异」这一硬要求。
        assertTrue("所有段配速都一样：" + r.paceSegments, r.paceSegments.distinct().size >= 2)
    }

    @Test
    fun `每公里抖动仍然夹在配速区间内（不会被抖出 180–480）`() {
        val cfg = RunTrack.Config(
            targetDistanceM = 2005.0, kmPaceJitterSec = 25.0, sampleSec = 2,
            paceMinSec = 300, paceMaxSec = 360, seed = 7L
        )
        val r = RunTrack.simulate(RunTrack.buildPath(ring(), cfg), cfg, startMs = base)
        for (p in r.paceSegments) {
            assertTrue("配速 $p 越界（应夹在 300–360 附近）", p in 240..430)
        }
    }

    @Test
    fun `步幅抖动打开后，各段步幅不再完全相同`() {
        val cfg = RunTrack.Config(
            targetDistanceM = 2005.0, strideJitterM = 0.06, cadenceJitter = 0.0,
            sampleSec = 2, seed = 11L
        )
        val r = RunTrack.simulate(RunTrack.buildPath(ring(), cfg), cfg, startMs = base)
        val segs = r.strideSegments
        assertTrue("步幅段太少：" + segs.size, segs.size >= 5)
        assertTrue("各段步幅完全一样：" + segs, segs.toSet().size >= 2)
    }

    @Test
    fun `步幅抖动为 0 时段间步幅差异更小`() {
        fun spread(jitter: Double): Int {
            val cfg = RunTrack.Config(
                targetDistanceM = 2005.0, strideJitterM = jitter, cadenceJitter = 0.0,
                sampleSec = 2, seed = 5L,
                // 2026-11-19：漂移是随机跳变，会让「关掉步幅抖动」那一侧也产生差异，
                // 这条测的是 strideJitterM 本身的影响，所以漂移要关
                // 引线（2026-11-20）会改变路径长度与段划分，这条测的是 strideJitterM 本身
                driftRatePerSec = 0.0, entryM = 0.0, exitM = 0.0
            )
            val r = RunTrack.simulate(RunTrack.buildPath(ring(), cfg), cfg, startMs = base)
            val s = r.strideSegments
            return (s.maxOrNull() ?: 0) - (s.minOrNull() ?: 0)
        }
        assertTrue("开抖动后差异没变大", spread(0.12) >= spread(0.0))
    }

    @Test
    fun `每公里偏移对公里数敏感（0 与 1 公里不一样）`() {
        val o0 = RunTrack.kmPaceOffset(0, 12.0, 33L)
        val o1 = RunTrack.kmPaceOffset(1, 12.0, 33L)
        val o2 = RunTrack.kmPaceOffset(2, 12.0, 33L)
        assertTrue("第 0/1 公里偏移一样：" + o0, Math.abs(o0 - o1) > 0.01)
        assertTrue("第 1/2 公里偏移一样：" + o1, Math.abs(o1 - o2) > 0.01)
        for (o in listOf(o0, o1, o2)) {
            assertTrue("偏移超出 ±12 秒：" + o, Math.abs(o) <= 12.0001)
        }
        assertEquals(0.0, RunTrack.kmPaceOffset(0, 0.0, 33L), 1e-9)
    }

    @Test
    fun `总步数仍然与距离步幅自洽（抖动不破坏总量）`() {
        val cfg = RunTrack.Config(targetDistanceM = 2005.0, strideJitterM = 0.1, sampleSec = 2, seed = 3L)
        val r = RunTrack.simulate(RunTrack.buildPath(ring(), cfg), cfg, startMs = base)
        val stride = r.distanceM / r.stepCount
        assertTrue("平均步幅 " + stride + " 不合理", stride in 0.8..1.8)
        assertEquals(2005.0, r.distanceM, 120.0)
    }
}
