package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 轨迹引擎的用例。
 *
 * 这里盯的不是「像不像真人」，而是**算术上有没有破绽**：
 * 距离、时长、步数、步幅四样必须能互相推出来。任何一项对不上，
 * 机审一次除法就能发现（见 [RunTrack.audit]）。
 *
 * 全部纯逻辑，不出网、不碰 Android。
 */
class RunTrackTest {

    private val center = RunTrack.LatLng(34.8060, 113.5640)

    private fun cfg(
        dist: Double = 2000.0,
        pace: Int = 360,
        cadence: Int = 165
    ) = RunTrack.Config(
        targetDistanceM = dist,
        // 配速/步频/步幅在 4.44.0 前后改成了「区间」写法（min/max），定值就是两端相等
        paceMinSec = pace,
        paceMaxSec = pace,
        cadenceMin = cadence,
        cadenceMax = cadence
    )

    // ---------- 几何 ----------

    @Test
    fun `两点距离 经度一度在赤道上约等于 111 公里`() {
        val d = RunTrack.haversine(RunTrack.LatLng(0.0, 0.0), RunTrack.LatLng(0.0, 1.0))
        assertTrue("实际 $d", abs(d - 111195.0) < 500.0)
    }

    @Test
    fun `同一个点距离是 0`() {
        assertEquals(0.0, RunTrack.haversine(center, center), 1e-9)
    }

    @Test
    fun `画出来的圆周长接近 2πr`() {
        val ring = RunTrack.circle(center, 50.0)
        var len = 0.0
        for (i in 0 until ring.size) {
            len += RunTrack.haversine(ring[i], ring[(i + 1) % ring.size])
        }
        assertTrue("周长 $len，期望约 314", abs(len - 314.0) < 20.0)
    }

    @Test
    fun `内缩之后周长变小`() {
        val ring = RunTrack.circle(center, 60.0)
        val inner = RunTrack.insetRing(ring, 10.0)
        fun len(r: List<RunTrack.LatLng>): Double {
            var s = 0.0
            for (i in 0 until r.size) s += RunTrack.haversine(r[i], r[(i + 1) % r.size])
            return s
        }
        assertTrue("内缩后 ${len(inner)} 应小于 ${len(ring)}", len(inner) < len(ring))
    }

    // ---------- 五套数据的自洽 ----------

    @Test
    fun `时长由距离与配速推出来`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 1000L)
        // 2 km @ 6'00"/km = 720 秒。
        // **不再钉死 720**：采样间隔本身就带 ±8% 抖动（sampleSec 上有 nextGauss，
        // 真实手机的 GPS 也不是整 2 秒一个点），攒到里程终点会差一两秒 ——
        // 这是有意的「不像机器」，不是算错。要钉的是那条恒等式：
        // 时长 ≈ 距离 × 配速，误差 ≤1%（机审看的就是这个比例）。
        val expect = r.distanceM * 360.0 / 1000.0
        assertEquals("时长 ${r.durationS}s 与 ${expect}s 差太多", expect, r.durationS.toDouble(), 720.0 * 0.01)
    }

    @Test
    fun `步数由时长与步频推出来`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 0L)
        // 步数 = 时长 × 步频 / 60。同样只钉恒等式（±1%），不钉整数：
        // 时长本身带抖动，步数跟着走（1980 → 1981/1982 都正常）。
        val expect = r.durationS * 165.0 / 60.0
        assertEquals("步数 ${r.stepCount} 与 ${expect} 差太多", expect, r.stepCount.toDouble(), expect * 0.01)
    }

    @Test
    fun `步幅等于距离除步数`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 0L)
        assertEquals(r.distanceM / r.stepCount, r.strideM, 1e-9)
    }

    @Test
    fun `配速与步频推出来的步幅落在常见区间里`() {
        // 6'00" 配速 + 165 步/分：每步约 1.01 米，是正常跑步的步幅
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 0L)
        assertTrue("步幅 ${r.strideM}", r.strideM in 0.78..1.60)
    }

    @Test
    fun `平均配速回到设定值附近`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 0L)
        assertTrue("平均配速 ${r.avgPaceSecPerKm}", abs(r.avgPaceSecPerKm - 360) <= 2)
    }

    @Test
    fun `采样点按固定间隔排开`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 0L)
        val dt = r.samples[1].tMs - r.samples[0].tMs
        // 采样间隔**不是**整 2 秒：`sampleSec` 上挂了一个 ±8% 的高斯抖动
        // （真 GPS 也不是一秒不差地每 2 秒来一个点，整整齐齐反而是机器特征）。
        // 要钉的是：每个间隔都落在允许区间里，且整体均值仍是 2 秒左右。
        assertTrue("第一个间隔 ${dt}ms 越界", dt in 720L..2560L)
        var sum = 0L
        for (i in 2 until r.samples.size) {
            val gap = r.samples[i].tMs - r.samples[i - 1].tMs
            assertTrue("第 $i 个间隔 ${gap}ms 越界", gap in 720L..2560L)
            sum += gap
        }
        val avg = (sum + dt).toDouble() / (r.samples.size - 1)
        assertTrue("平均间隔 ${avg}ms 离 2000ms 太远", abs(avg - 2000.0) < 200.0)
    }

    @Test
    fun `分段数按每 200 米一段`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg(dist = 2000.0))
        val r = RunTrack.simulate(path, cfg(dist = 2000.0), startMs = 0L)
        assertEquals(10, r.paceSegments.size)
        assertEquals(10, r.stepSegments.size)
        assertEquals(10, r.strideSegments.size)
    }

    @Test
    fun `分段配速在基准上下小范围摆动`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 0L)
        for (p in r.paceSegments) {
            assertTrue("分段配速 $p", p in 340..380)
        }
    }

    @Test
    fun `分段步幅与整体步幅是同一个量级`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), startMs = 0L)
        for (s in r.strideSegments) {
            val m = s / 100.0
            assertTrue("分段步幅 $m", m in 0.7..1.8)
        }
    }

    // ---------- 不同参数 ----------

    @Test
    fun `跑得快 步幅更大`() {
        val ring = RunTrack.circle(center, 40.0)
        val slow = RunTrack.simulate(RunTrack.buildPath(ring, cfg(pace = 420)), cfg(pace = 420))
        val fast = RunTrack.simulate(RunTrack.buildPath(ring, cfg(pace = 300)), cfg(pace = 300))
        // 步频不变时配速越快，同样步数跑得更远 ⇒ 步幅变大
        assertTrue("慢 ${slow.strideM} 快 ${fast.strideM}", fast.strideM > slow.strideM)
    }

    @Test
    fun `目标距离超过路径能提供的长度时按实际取`() {
        // 半径 10 米的小圈、目标 5 公里：路径绕出来的长度有限，不能凭空造出距离
        val ring = RunTrack.circle(center, 10.0)
        val r = RunTrack.simulate(RunTrack.buildPath(ring, cfg(dist = 5000.0)), cfg(dist = 5000.0))
        assertTrue("实际距离 ${r.distanceM}", r.distanceM <= 5000.0 + 1.0)
        assertTrue(r.distanceM > 0)
    }

    @Test
    fun `同样的 seed 给同样的轨迹`() {
        val ring = RunTrack.circle(center, 40.0)
        val a = RunTrack.simulate(RunTrack.buildPath(ring, cfg()), cfg(), 0L)
        val b = RunTrack.simulate(RunTrack.buildPath(ring, cfg()), cfg(), 0L)
        assertEquals(a.samples.size, b.samples.size)
        assertEquals(a.samples[10].lat, b.samples[10].lat, 0.0)
    }

    // ---------- 机审自检 ----------

    @Test
    fun `默认参数的自检全过`() {
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), cfg())
        val r = RunTrack.simulate(path, cfg(), 0L)
        assertEquals(emptyList<String>(), RunTrack.audit(r))
    }

    @Test
    fun `配速过慢会被自检抓出来`() {
        val slow = cfg(pace = 900) // 15'00"/km，超出 10'00" 上限
        val path = RunTrack.buildPath(RunTrack.circle(center, 40.0), slow)
        val r = RunTrack.simulate(path, slow, 0L)
        assertTrue(RunTrack.audit(r).any { it.contains("配速") })
    }

    @Test
    fun `空路径不会崩 也不会编出数据`() {
        val r = RunTrack.simulate(emptyList(), cfg(), 0L)
        assertEquals(0, r.samples.size)
        assertEquals(0.0, r.distanceM, 0.0)
        assertTrue(RunTrack.audit(r).isNotEmpty())
    }
}
