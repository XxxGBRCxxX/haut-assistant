package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 摇杆与手绘的轨迹生成规则。
 *
 * 用户定的两条：
 *   摇杆 —— 拖动时按配速跑，**松手就停**
 *   手绘 —— **1 秒一个点**
 *
 * 这两条都是「手感」层面的约定，代码里看不出对不对，只有钉住才不会被后来的改动破坏。
 */
class RunLiveTest {

    private val base = RunLive.JoystickState(lat = 34.83, lng = 113.55)
    private val fixedRnd = Random(42)

    // ── 摇杆：松手就停 ──

    @Test
    fun `摇杆回中就不走 也不长点`() {
        val st = RunLive.joystickStep(base, 0.0, 0.0, paceSecPerKm = 360, rnd = fixedRnd)
        assertEquals("摇杆在中间不该长点", 0, st.points.size)
        assertEquals("距离不该变", 0.0, st.totalM, 1e-9)
        assertTrue("状态应该是停的", st.stopped)
    }

    @Test
    fun `摇杆回中之前走过的点保留`() {
        var st = RunLive.joystickStep(base, 1.0, 0.0, 360, rnd = fixedRnd)
        assertEquals(1, st.points.size)
        st = RunLive.joystickStep(st, 0.0, 0.0, 360, rnd = fixedRnd)
        assertEquals("停下之后点不增不减", 1, st.points.size)
        assertTrue(st.stopped)
    }

    @Test
    fun `摇杆很小的偏移也算松手`() {
        // 阈值 0.02，比这还小的抖动是手指按着没动的噪声
        val st = RunLive.joystickStep(base, 0.01, 0.01, 360, rnd = fixedRnd)
        assertTrue("这么小的偏移该当松手", st.stopped)
        assertEquals(0, st.points.size)
    }

    // ── 摇杆：按配速走 ──

    @Test
    fun `一秒走的距离等于配速折算`() {
        // 配速 6 分/公里 = 360 秒/公里 → 每秒 1000/360 ≈ 2.78 米
        val st = RunLive.joystickStep(base, 1.0, 0.0, 360, jitterM = 0.0, rnd = fixedRnd)
        assertEquals("一步一秒该走约 2.78 米", 1000.0 / 360, st.totalM, 1e-6)
        assertEquals(1, st.points.size)
        assertTrue(!st.stopped)
    }

    @Test
    fun `配速快就走得远`() {
        val slow = RunLive.joystickStep(base, 1.0, 0.0, 600, jitterM = 0.0, rnd = fixedRnd)
        val fast = RunLive.joystickStep(base, 1.0, 0.0, 300, jitterM = 0.0, rnd = fixedRnd)
        assertTrue("配速 5 分该比 10 分走得远", fast.totalM > slow.totalM)
    }

    @Test
    fun `十步就是十秒 累计距离也叠加`() {
        var st = base
        repeat(10) { st = RunLive.joystickStep(st, 0.0, 1.0, 360, jitterM = 0.0, rnd = fixedRnd) }
        assertEquals("十秒十个点", 10, st.points.size)
        assertEquals("十秒的距离", 10 * 1000.0 / 360, st.totalM, 1e-6)
        assertEquals("时间累计", 10.0, st.elapsedSec, 1e-6)
    }

    @Test
    fun `方向：往上推纬度变大`() {
        val st = RunLive.joystickStep(base, 0.0, 1.0, 360, jitterM = 0.0, rnd = fixedRnd)
        assertTrue("往北推纬度该变大", st.lat > base.lat)
        assertEquals("横向不该动", base.lng, st.lng, 1e-9)
    }

    @Test
    fun `方向：往右推经度变大`() {
        val st = RunLive.joystickStep(base, 1.0, 0.0, 360, jitterM = 0.0, rnd = fixedRnd)
        assertTrue("往东推经度该变大", st.lng > base.lng)
        assertEquals("纵向不该动", base.lat, st.lat, 1e-9)
    }

    @Test
    fun `斜着推不会更快`() {
        // 摇杆推到底 + 斜推，速度应该与正推一样（方向归一化）
        val straight = RunLive.joystickStep(base, 1.0, 0.0, 360, jitterM = 0.0, rnd = fixedRnd)
        val diag = RunLive.joystickStep(base, 1.0, 1.0, 360, jitterM = 0.0, rnd = fixedRnd)
        assertEquals("斜推不该走得更远", straight.totalM, diag.totalM, 1e-6)
    }

    @Test
    fun `平均配速能算出来`() {
        var st = base
        repeat(20) { st = RunLive.joystickStep(st, 1.0, 0.0, 360, jitterM = 0.0, rnd = fixedRnd) }
        val pace = st.avgPaceSecPerKm
        assertNotNull("走了 20 秒该算得出配速", pace)
        assertEquals("配速该接近设置的 360", 360.0, pace!!, 5.0)
    }

    @Test
    fun `距离太短时配速回 null 不编`() {
        val st = base.copy(totalM = 1.0, elapsedSec = 1.0)
        assertNull("不到 5 米算不出有意义配速", st.avgPaceSecPerKm)
    }

    // ── 手绘：1 秒一个点 ──

    @Test
    fun `手绘按秒采样 不是按像素`() {
        // 一秒里画了 10 个触点，只该留下 1 个点（+ 末点）
        val s = ArrayList<Triple<Float, Float, Long>>()
        for (i in 0..9) s.add(Triple(0.1f + i * 0.02f, 0.5f, i * 100L))
        val pts = RunLive.drawPath(s, 34.83, 113.55, 300.0)
        assertTrue("10 个触点挤在一秒内，采样后点数该很少，实际 " + pts.size, pts.size <= 3)
    }

    @Test
    fun `手绘跨三秒能采到多个点`() {
        val s = listOf(
            Triple(0.1f, 0.5f, 0L),
            Triple(0.3f, 0.5f, 1000L),
            Triple(0.5f, 0.5f, 2000L),
            Triple(0.7f, 0.5f, 3000L),
        )
        val pts = RunLive.drawPath(s, 34.83, 113.55, 300.0)
        assertTrue("四秒该有至少三个点，实际 " + pts.size, pts.size >= 3)
    }

    @Test
    fun `手绘不足两点回空`() {
        assertEquals(0, RunLive.drawPath(emptyList(), 34.83, 113.55, 300.0).size)
        assertEquals(0, RunLive.drawPath(listOf(Triple(0.5f, 0.5f, 0L)), 34.83, 113.55, 300.0).size)
    }

    @Test
    fun `手绘的点在原点附近`() {
        val s = listOf(Triple(0.5f, 0.5f, 0L), Triple(0.6f, 0.4f, 2000L))
        val pts = RunLive.drawPath(s, 34.83, 113.55, 300.0)
        assertTrue("点数够", pts.size >= 2)
        // 0.5,0.5 是画布正中，该正好落在原点
        assertEquals("中心点该在原点纬度", 34.83, pts[0].lat, 1e-6)
        assertEquals("中心点该在原点经度", 113.55, pts[0].lng, 1e-6)
    }

    @Test
    fun `手绘顺序乱也能按时间排`() {
        // 触点可能乱序（抬手指再按），采样前要排序
        val s = listOf(
            Triple(0.7f, 0.5f, 3000L),
            Triple(0.1f, 0.5f, 0L),
            Triple(0.4f, 0.5f, 1500L),
        )
        val pts = RunLive.drawPath(s, 34.83, 113.55, 300.0)
        assertTrue("该有点", pts.size >= 2)

        // 第一个点应该是 t=0 那个（x=0.1，最靠西）。
        //
        // **不能拿 pts.last() 比**：drawPath 现在会把轨迹补成封闭图形，
        // 末点被补成了起点本身，首尾经度相等，「首 < 尾」永远不成立。
        // 改用绝对位置判断 —— x=0.1 换算成经度大约是多少，直接看它。
        val westLng = 113.55 + (0.1 - 0.5) * 300.0 / (111320.0 * Math.cos(Math.toRadians(34.83)))
        assertEquals("第一个点该是 t=0 那个（最西）", westLng, pts[0].lng, 0.00005)
    }

    // ── 转成可上报的 Result ──

    @Test
    fun `点数不足时回 null`() {
        assertNull(RunLive.toResult(emptyList(), 360, 165))
        assertNull(RunLive.toResult(listOf(RunTrack.LatLng(34.83, 113.55)), 360, 165))
    }

    @Test
    fun `能算出 Result 且时长配速自洽`() {
        var st = base
        repeat(60) { st = RunLive.joystickStep(st, 1.0, 0.0, 360, jitterM = 0.2, rnd = fixedRnd) }
        val r = RunLive.toResult(st.points, 360, 165)
        assertNotNull("走了 60 秒该算得出来", r)
        assertTrue("距离该大于零", r!!.distanceM > 0)
        assertTrue("时长该大于零", r.durationS > 0)
        assertTrue("步数该大于零", r.stepCount > 0)
        assertEquals("分段数至少一", true, r.paceSegments.isNotEmpty())
    }

    @Test
    fun `给了步幅就按步幅算步数`() {
        var st = base
        repeat(30) { st = RunLive.joystickStep(st, 1.0, 0.0, 360, jitterM = 0.0, rnd = fixedRnd) }
        val withStride = RunLive.toResult(st.points, 360, 165, 1.0)
        val noStride = RunLive.toResult(st.points, 360, 165, 0.0)
        assertNotNull(withStride)
        assertNotNull(noStride)
        // 步幅 1 米时 步数 ≈ 距离
        assertEquals("步幅 1 米时步数该约等于距离", withStride!!.distanceM, withStride.stepCount.toDouble(), 2.0)
    }

    // ── 自查 ──

    @Test
    fun `点太少时自查会说出来`() {
        val a = RunLive.audit(emptyList(), 360)
        assertTrue(a.isNotEmpty())
        assertTrue(a[0].contains("不足两个"))
    }

    @Test
    fun `跳点会被自查抓到`() {
        // 人工造一个「一秒跳 500 米」的轨迹
        val pts = listOf(
            RunTrack.LatLng(34.83, 113.55),
            RunTrack.LatLng(34.8345, 113.55),   // 约 500 米
        )
        val a = RunLive.audit(pts, 360)
        assertTrue("该报跳点", a.any { it.contains("跳点") })
    }

    @Test
    fun `正常轨迹不报警`() {
        var st = base
        repeat(30) { st = RunLive.joystickStep(st, 1.0, 0.0, 360, jitterM = 0.2, rnd = fixedRnd) }
        val a = RunLive.audit(st.points, 360)
        assertEquals("正常轨迹不该有告警：" + a.joinToString("；"), 0, a.size)
    }

    @Test
    fun `drawPath 会补成封闭图形`() {
        // 用户手动画了个不闭合的三角（末点离起点 180 米）
        val s = listOf(
            Triple(0.1f, 0.5f, 0L),
            Triple(0.4f, 0.5f, 1500L),
            Triple(0.7f, 0.5f, 3000L),
        )
        val pts = RunLive.drawPath(s, 34.83, 113.55, 300.0)
        assertTrue("该有点", pts.size >= 3)
        val gap = com.haut.assistant.run.RunFence.haversine(
            pts.first().lat, pts.first().lng, pts.last().lat, pts.last().lng
        )
        assertTrue("末点应回到起点，实际差 $gap 米", gap < 1.0)
    }

}
