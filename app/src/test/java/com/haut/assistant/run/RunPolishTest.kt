package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 提交前润色的纯逻辑（`run/RunPolish.kt`）。 */
class RunPolishTest {

    /** 一条 2 公里左右的直线轨迹（纬度每点走 0.0003°，约 33 米）。 */
    private fun line(n: Int = 20, startLat: Double = 34.0, startLng: Double = 113.0): List<RunPolish.Pt> =
        (0 until n).map { i ->
            RunPolish.Pt(
                t = i * 12.0,
                lat = startLat + i * 0.0003,
                lng = startLng,
                speed = 2.8
            )
        }

    private fun lengthMeters(points: List<RunPolish.Pt>): Double = RunPolish.length(points)

    @Test
    fun `关掉润色就原样返回同一个列表`() {
        val src = line()
        assertSame(src, RunPolish.polish(src, enabled = false))
    }

    @Test
    fun `平滑保留首尾点`() {
        val src = line()
        val out = RunPolish.smooth(src)
        assertEquals(src.first(), out.first())
        assertEquals(src.last(), out.last())
        assertEquals(src.size, out.size)
    }

    @Test
    fun `平滑把一次跳点拉回来_且总里程基本不变`() {
        val src = line().toMutableList()
        // 第 10 个点突然跳到 200 米外（真实记录里的 GPS 瞬移）
        src[10] = src[10].copy(lat = src[10].lat + 0.0018)
        val before = lengthMeters(src)
        val out = RunPolish.smooth(src)
        val after = lengthMeters(out)
        val jumpBefore = abs(src[10].lat - (src[9].lat + src[11].lat) / 2.0)
        val jumpAfter = abs(out[10].lat - (out[9].lat + out[11].lat) / 2.0)
        assertTrue("跳点没被压小：$jumpBefore -> $jumpAfter", jumpAfter < jumpBefore)
        // 总里程回拉到 1% 以内（闪动按采样点累计距离算，差太多会被判「距离不符」）
        val diff = abs(after - before) / before
        assertTrue("里程差了 " + (diff * 100) + "%", diff <= RunPolish.LENGTH_TOL + 1e-9)
    }

    @Test
    fun `少于三个点不动`() {
        val two = line(2)
        assertEquals(two, RunPolish.smooth(two))
        assertEquals(emptyList<RunPolish.Pt>(), RunPolish.smooth(emptyList()))
    }

    @Test
    fun `速度被夹在走路下限与跑步上限之间`() {
        val src = listOf(
            RunPolish.Pt(0.0, 34.0, 113.0, 0.1),
            RunPolish.Pt(1.0, 34.0001, 113.0, 99.0),
            RunPolish.Pt(2.0, 34.0002, 113.0, 3.2)
        )
        val out = RunPolish.polish(src, enabled = true)
        assertEquals(RunPolish.MIN_SPEED, out[0].speed, 1e-9)
        assertEquals(RunPolish.MAX_SPEED, out[1].speed, 1e-9)
        assertEquals(3.2, out[2].speed, 1e-9)
    }

    @Test
    fun `按配速算总时长並夹在物理范围内`() {
        // 1 公里、目标配速 6 分/公里 = 360 秒
        assertEquals(360, RunPolish.fitSeconds(1000.0, 360.0))
        // 太快（1 公里 30 秒）超出上限 → 按 MAX_SPEED 兜住
        assertEquals((1000.0 / RunPolish.MAX_SPEED).toInt(), RunPolish.fitSeconds(1000.0, 30.0))
        // 太慢（1 公里 1 小时）超出下限 → 按 MIN_SPEED 兜住
        assertEquals((1000.0 / RunPolish.MIN_SPEED).toInt(), RunPolish.fitSeconds(1000.0, 3600.0))
        // 参数不合法回 0，绝不编一个数
        assertEquals(0, RunPolish.fitSeconds(0.0, 360.0))
        assertEquals(0, RunPolish.fitSeconds(1000.0, 0.0))
        assertTrue(RunPolish.fitSeconds(1.0, 1.0) >= 1)
    }

    @Test
    fun `一句话里有公里_用时与配速`() {
        val s = RunPolish.brief(2010.0, 672, steps = 1631, hour = 18)
        assertTrue(s, s.contains("2.01 公里"))
        assertTrue(s, s.contains("11 分 12 秒"))
        assertTrue(s, s.contains("共 1631 步"))
        assertTrue(s, s.contains("'"))
        assertTrue(s, s.endsWith("。"))
        // 不给步数就不提步数，不写「共 0 步」
        assertTrue(!RunPolish.brief(1000.0, 360, steps = 0).contains("步"))
    }

    @Test
    fun `时段分段按小时`() {
        assertEquals("早上", RunPolish.partOfDay(5))
        assertEquals("早上", RunPolish.partOfDay(8))
        assertEquals("上午", RunPolish.partOfDay(9))
        assertEquals("上午", RunPolish.partOfDay(10))
        assertEquals("中午", RunPolish.partOfDay(11))
        assertEquals("中午", RunPolish.partOfDay(13))
        assertEquals("下午", RunPolish.partOfDay(14))
        assertEquals("下午", RunPolish.partOfDay(16))
        assertEquals("傍晚", RunPolish.partOfDay(17))
        assertEquals("傍晚", RunPolish.partOfDay(18))
        assertEquals("晚上", RunPolish.partOfDay(19))
        assertEquals("晚上", RunPolish.partOfDay(4))
        assertEquals("晚上", RunPolish.partOfDay(0))
    }

    @Test
    fun `AI 提示词原样带上那句话`() {
        val base = RunPolish.brief(2000.0, 660, 1600, 7)
        assertTrue(RunPolish.aiPrompt(base).contains(base))
        assertTrue(RunPolish.aiPrompt(base).contains("只输出这一句"))
    }

    @Test
    fun `AI 返回空或只有引号时退回本地那句`() {
        val base = "傍晚在操场跑了 2.01 公里。"
        assertEquals(base, RunPolish.acceptAi("", base))
        assertEquals(base, RunPolish.acceptAi("   \n\t ", base))
        assertEquals(base, RunPolish.acceptAi("“”", base))
    }

    @Test
    fun `AI 返回取第一行_去前缀与引号_超长截断`() {
        val base = "本地"
        assertEquals("傍晚跑了 2 公里。", RunPolish.acceptAi("润色：傍晚跑了 2 公里。\n第二行", base))
        assertEquals("傍晚跑了 2 公里。", RunPolish.acceptAi("「傍晚跑了 2 公里。」", base))
        val long = "甲".repeat(200)
        val cut = RunPolish.acceptAi(long, base)
        assertEquals(120, cut.length)
        assertTrue(cut.endsWith("…"))
    }

    @Test
    fun `折线长度用米算`() {
        // 纬度差 0.001° ≈ 111.19 米
        val pts = listOf(
            RunPolish.Pt(0.0, 34.0, 113.0, 1.0),
            RunPolish.Pt(1.0, 34.001, 113.0, 1.0)
        )
        val d = RunPolish.length(pts)
        assertTrue("算出来 $d", d in 110.0..112.0)
        assertEquals(0.0, RunPolish.length(listOf(pts[0])), 1e-9)
    }
}
