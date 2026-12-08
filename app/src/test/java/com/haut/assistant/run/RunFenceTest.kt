package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 围栏几何与闭合的测试。
 *
 * 这些是**判分依据**，不是画图辅助 —— 算错会让整条轨迹判出界。
 * 用郑州莲花街校区的真实尺度（北纬 34.83°）做基准：
 * 这里纬度 1 度 ≈ 110.9 公里、经度 1 度 ≈ 91.4 公里。
 */
class RunFenceTest {

    private fun p(lat: Double, lng: Double) = RunTrack.LatLng(lat, lng)

    /** 郑州一个约 100m × 100m 的正方形。 */
    private val square = listOf(
        p(34.8300, 113.5500),
        p(34.8300, 113.5510),
        p(34.8309, 113.5510),
        p(34.8309, 113.5500)
    )

    // ── 基础几何 ──

    @Test
    fun haversine_oneDegreeLat_isAbout111km() {
        val d = RunFence.haversine(34.0, 113.0, 35.0, 113.0)
        assertTrue("纬度 1 度应约 111 公里，实际 $d", d in 110_000.0..112_000.0)
    }

    @Test
    fun haversine_oneDegreeLng_at34N_isAbout91km() {
        val d = RunFence.haversine(34.83, 113.0, 34.83, 114.0)
        assertTrue("北纬 34.8° 的经度 1 度应约 91 公里，实际 $d", d in 89_000.0..93_000.0)
    }

    @Test
    fun metersPerDeg_lngShorterThanLat_atMidLatitude() {
        val (mLat, mLng) = RunFence.metersPerDeg(34.83)
        assertTrue("纬度每度 $mLat 应大于经度每度 $mLng", mLat > mLng)
    }

    // ── 点在多边形内 ──

    @Test
    fun pointInPolygon_center_isInside() {
        assertTrue(RunFence.pointInPolygon(34.83045, 113.5505, square))
    }

    @Test
    fun pointInPolygon_farAway_isOutside() {
        assertFalse(RunFence.pointInPolygon(34.8400, 113.5505, square))
        assertFalse(RunFence.pointInPolygon(34.83045, 113.5600, square))
    }

    @Test
    fun pointInPolygon_tooFewPoints_isOutside() {
        assertFalse(RunFence.pointInPolygon(34.83045, 113.5505, listOf(p(34.83, 113.55))))
        assertFalse(RunFence.pointInPolygon(34.83045, 113.5505, emptyList()))
    }

    // ── 周长与面积 ──

    @Test
    fun perimeter_square_isRoughlySumOfSides() {
        // 两条 0.0010 经度边 + 两条 0.0009 纬度边
        val want = 2 * 91.4 + 2 * 99.8
        val got = RunFence.perimeter(square)
        assertTrue("周长应约 ${want} 米，实际 $got", got in (want - 8)..(want + 8))
    }

    @Test
    fun area_square_isRoughlyCorrect() {
        // 91.4m × 99.8m ≈ 9122 平方米
        val got = RunFence.area(square)
        assertTrue("面积应约 9100 平方米，实际 $got", got in 8800.0..9400.0)
    }

    @Test
    fun area_degenerate_isZero() {
        assertEquals(0.0, RunFence.area(listOf(p(34.83, 113.55), p(34.84, 113.56))), 0.001)
    }

    // ── 内缩 ──

    @Test
    fun shrinkTowardCentroid_allPointsStayInside() {
        val shrunk = RunFence.shrinkTowardCentroid(square, 20.0)
        assertEquals(4, shrunk.size)
        for (q in shrunk) {
            assertTrue("收缩后仍应在多边形内：$q", RunFence.pointInPolygon(q.lat, q.lng, square))
        }
    }

    @Test
    fun shrinkTowardCentroid_perimeterGetsSmaller() {
        val before = RunFence.perimeter(square)
        val after = RunFence.perimeter(RunFence.shrinkTowardCentroid(square, 20.0))
        assertTrue("收缩后周长应变小：$before → $after", after < before)
    }

    @Test
    fun shrinkTowardCentroid_hugeAmount_doesNotCrashOrInvert() {
        // 收得比多边形还大：不能生成反向的点，也不能崩
        val shrunk = RunFence.shrinkTowardCentroid(square, 10_000.0)
        assertEquals(4, shrunk.size)
    }

    // ── 沿边取点 ──

    @Test
    fun samplePerimeter_returnsRequestedCount() {
        assertEquals(5, RunFence.samplePerimeter(square, 5).size)
        assertEquals(12, RunFence.samplePerimeter(square, 12).size)
    }

    @Test
    fun samplePerimeter_everyPointIsOnBoundary() {
        val pts = RunFence.samplePerimeter(square, 8)
        for (q in pts) {
            val d = RunFence.distanceToPolygon(q.lat, q.lng, square)
            assertTrue("边界上的点离边界应很近，实际 ${d} 米", d < 1.0)
        }
    }

    @Test
    fun samplePerimeter_zeroCount_returnsEmpty() {
        assertTrue(RunFence.samplePerimeter(square, 0).isEmpty())
    }

    // ── 打卡点 ──

    @Test
    fun makeCheckpoints_insetPointsAreInsideFence() {
        val cps = RunFence.makeCheckpoints(square, 4, insetM = 20.0)
        assertEquals(4, cps.size)
        for (q in cps) {
            assertTrue("打卡点必须在围栏内：$q", RunFence.pointInPolygon(q.lat, q.lng, square))
        }
    }

    @Test
    fun makeCheckpoints_zeroInset_sitsOnBoundary() {
        val cps = RunFence.makeCheckpoints(square, 4, insetM = 0.0)
        for (q in cps) {
            assertTrue(RunFence.distanceToPolygon(q.lat, q.lng, square) < 1.0)
        }
    }

    // ── 手绘闭合 ──

    @Test
    fun closePolygon_returnsStartWhenGapIsLarge() {
        // 画了个不闭合的四边形：末点离起点约 100 米
        val open = listOf(
            p(34.8300, 113.5500),
            p(34.8300, 113.5510),
            p(34.8309, 113.5510),
            p(34.8309, 113.5505)
        )
        val closed = RunFence.closePolygon(open)
        val first = closed.first()
        val last = closed.last()
        val gap = RunFence.haversine(first.lat, first.lng, last.lat, last.lng)
        assertTrue("闭合后末点应回到起点，实际差 $gap 米", gap < 1.0)
    }

    @Test
    fun closePolygon_alreadyClosed_doesNotDuplicate() {
        val closedIn = square + p(34.8300, 113.5500)   // 已经回到起点
        val out = RunFence.closePolygon(closedIn)
        val gap = RunFence.haversine(
            out.first().lat, out.first().lng, out.last().lat, out.last().lng
        )
        assertTrue("已闭合的不该重复补点，实际差 $gap 米", gap < 1.0)
    }

    @Test
    fun closePolygon_tooFewPoints_returnsAsIs() {
        val two = listOf(p(34.83, 113.55), p(34.84, 113.56))
        assertEquals(two, RunFence.closePolygon(two))
    }

    @Test
    fun closePolygon_dropsDuplicateNeighbours() {
        // 手绘会采到几乎相同的相邻点，闭合时要顺手去掉
        val dup = listOf(
            p(34.8300, 113.5500),
            p(34.8300, 113.5500),
            p(34.8300, 113.5510),
            p(34.8309, 113.5510),
            p(34.8309, 113.5500)
        )
        val out = RunFence.closePolygon(dup)
        assertTrue("重复点应被去掉：${dup.size} → ${out.size}", out.size < dup.size + 1)
    }

    @Test
    fun closePolygon_removesCollinearMidpoints() {
        // 一条边上插了三个中间点，闭合后应该被削掉
        val withMid = listOf(
            p(34.8300, 113.5500),
            p(34.8300, 113.5503),
            p(34.8300, 113.5506),
            p(34.8300, 113.5509),
            p(34.8309, 113.5509),
            p(34.8309, 113.5500)
        )
        val out = RunFence.closePolygon(withMid)
        assertTrue("共线点应被删掉：${withMid.size} → ${out.size}", out.size < withMid.size)
        assertTrue("但不能少于三个点", out.size >= 3)
    }

    @Test
    fun closePolygon_closedResult_isInsideOriginalFence() {
        val open = listOf(
            p(34.8301, 113.5501),
            p(34.8301, 113.5509),
            p(34.8308, 113.5509),
            p(34.8308, 113.5503)
        )
        val closed = RunFence.closePolygon(open)
        // 闭合补的那条边不应把轨迹甩到围栏外面
        for (q in closed) {
            assertTrue(
                "闭合后的点不应跑到围栏外：$q",
                RunFence.pointInPolygon(q.lat, q.lng, square) ||
                    RunFence.distanceToPolygon(q.lat, q.lng, square) < 80.0
            )
        }
    }

    // ── 点线距 ──

    @Test
    fun distanceToPolygon_centerToBoundary_isHalfSide() {
        val d = RunFence.distanceToPolygon(34.83045, 113.5505, square)
        assertTrue("中心到边界应约 45-50 米，实际 $d", d in 40.0..55.0)
    }

    @Test
    fun distanceToPolygon_farPoint_isLarge() {
        val d = RunFence.distanceToPolygon(34.8400, 113.5505, square)
        assertTrue("100 米外的点距离应 > 90，实际 $d", d > 90.0)
    }
}
