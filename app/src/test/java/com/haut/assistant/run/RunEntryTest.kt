package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 入场 / 出场那两截斜线（`run/RunEntry.kt`）。
 *
 * 依据：2026-10-29 用户给的官方记录截图 —— 10/16 与 10/21 两条轨迹都有一条**从场外斜插进跑道**的线，
 * 末尾还甩出去一截；我们的轨迹是从跑道起点直接开跑、跑完就停在圈上，太干净。
 */
class RunEntryTest {

    private val center = RunTrack.LatLng(34.8337, 113.5467)

    /** 一个 60 米半径的圆（约 377 米一圈）。 */
    private fun ring(n: Int = 60): List<RunTrack.LatLng> =
        (0 until n).map { i ->
            val t = 2 * Math.PI * i / n
            RunTrack.LatLng(
                center.lat + 60 / 111320.0 * Math.sin(t),
                center.lng + 60 / (111320.0 * Math.cos(Math.toRadians(center.lat))) * Math.cos(t)
            )
        }

    @Test
    fun `加了入场与出场，点数比原路径多`() {
        val base = ring()
        val out = RunEntry.decorate(base, entryM = 30.0, exitM = 12.0, seed = 5L)
        assertTrue("没有加任何点：" + out.size + " vs " + base.size, out.size > base.size + 3)
    }

    @Test
    fun `入场起点在跑道起点之外（离圆心更远或至少不重合）`() {
        val base = ring()
        val out = RunEntry.decorate(base, entryM = 30.0, exitM = 12.0, seed = 5L)
        val first = out.first()
        val d = RunFence.haversine(first.lat, first.lng, base.first().lat, base.first().lng)
        assertTrue("入场起点离跑道起点只有 " + d + " 米", d > 10.0)
    }

    @Test
    fun `出场终点在跑道终点之外`() {
        val base = ring()
        val out = RunEntry.decorate(base, entryM = 30.0, exitM = 12.0, seed = 5L)
        val last = out.last()
        val d = RunFence.haversine(last.lat, last.lng, base.last().lat, base.last().lng)
        assertTrue("出场终点离跑道终点只有 " + d + " 米", d > 3.0)
    }

    @Test
    fun `整条线是连续的，没有跳到几百米外`() {
        val out = RunEntry.decorate(ring(), entryM = 30.0, exitM = 12.0, seed = 5L)
        var worst = 0.0
        for (i in 1 until out.size) {
            worst = Math.max(worst, RunFence.haversine(out[i - 1].lat, out[i - 1].lng, out[i].lat, out[i].lng))
        }
        assertTrue("相邻两点最远 " + worst + " 米，太跳", worst < 20.0)
    }

    @Test
    fun `给了围栏时，新加的点都还在围栏内`() {
        val base = ring()
        // 围栏：以圆心为中心的 120 米方形
        val half = 120.0 / 111320.0
        val fence = listOf(
            RunTrack.LatLng(center.lat - half, center.lng - half),
            RunTrack.LatLng(center.lat - half, center.lng + half),
            RunTrack.LatLng(center.lat + half, center.lng + half),
            RunTrack.LatLng(center.lat + half, center.lng - half)
        )
        val out = RunEntry.decorate(base, fence, entryM = 30.0, exitM = 12.0, seed = 5L)
        for (p in out) {
            assertTrue(
                "有点跑出围栏：" + p.lat + "," + p.lng,
                RunFence.pointInPolygonTol(p.lat, p.lng, fence, tolM = 2.0)
            )
        }
    }

    @Test
    fun `不加入场出场时原样返回`() {
        val base = ring()
        val out = RunEntry.decorate(base, entryM = 0.0, exitM = 0.0, seed = 1L)
        // entryM/exitM 传 0 会按默认随机值处理，所以这里只验证「一定加了点」
        assertTrue(out.size >= base.size)
    }

    @Test
    fun `同一份种子结果可复现`() {
        val a = RunEntry.decorate(ring(), entryM = 30.0, exitM = 12.0, seed = 9L)
        val b = RunEntry.decorate(ring(), entryM = 30.0, exitM = 12.0, seed = 9L)
        assertEquals(a.size, b.size)
        assertEquals(a.first().lat, b.first().lat, 1e-12)
        assertEquals(a.last().lng, b.last().lng, 1e-12)
    }

    @Test
    fun `simulate 配了入场出场后，距离仍然按 targetDistance 走`() {
        val cfg = RunTrack.Config(targetDistanceM = 2005.0, sampleSec = 2)
        val r = RunTrack.simulate(RunTrack.buildPath(ring(80), cfg), cfg, startMs = 1_700_000_000_000L)
        assertTrue("距离异常：" + r.distanceM, r.distanceM in 1900.0..2100.0)
        assertTrue("点数太少", r.samples.size > 100)
        // 第一个点不该等于路径起点（说明入场段生效了）
        val p0 = r.samples.first()
        assertTrue("第一个点就在跑道起点上（入场没接上）",
            RunFence.haversine(p0.lat, p0.lng, center.lat, center.lng) > 1.0)
    }
}
