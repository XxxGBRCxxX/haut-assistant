package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 单线字形（`run/StrokeFont.kt`）—— 「字转图算法」修复的核心。
 *
 * 2026-10-27 的问题是：文字走 Canvas 光栅化 → 取像素 → 最近邻排序，
 * 笔画有厚度就变成一团来回折的线。这里钉住新算法：**每个字符都有字形、点列连续、坐标在 0..1**。
 */
class StrokeFontTest {

    @Test
    fun `26 个字母与 10 个数字都有字形`() {
        for (c in 'A'..'Z') assertTrue("缺字形：" + c, StrokeFont.supports(c))
        for (c in '0'..'9') assertTrue("缺字形：" + c, StrokeFont.supports(c))
        assertTrue(StrokeFont.supports('-'))
        assertTrue(StrokeFont.supports('.'))
        assertTrue(StrokeFont.supports('/'))
        assertFalse("中文不该被认成有字形", StrokeFont.supports('河'))
    }

    @Test
    fun `整串字能排成一条点列且坐标都在 0 到 1 之间`() {
        val pts = StrokeFont.text("HAUT")
        assertTrue("HAUT 点太少：" + pts.size, pts.size >= 20)
        for ((x, y) in pts) {
            assertTrue("x 越界：" + x, x in 0f..1f)
            assertTrue("y 越界：" + y, y in 0f..1f)
        }
    }

    @Test
    fun `两个字符之间留出空隙：点分两簇`() {
        val pts = StrokeFont.text("AB")
        // 归一化后 A 占 [0, 0.219]，间隙 0.123，B 从 0.34 起（cellW=1、gap=0.28、totalW=2.28）
        val left = pts.count { it.first < 0.22f }
        val right = pts.count { it.first > 0.34f }
        val middle = pts.count { it.first >= 0.23f && it.first <= 0.33f }
        assertTrue("左边没有 A 的点", left > 0)
        assertTrue("右边没有 B 的点", right > 0)
        // 中间只允许「抬笔连线」穿过，点数应当远少于两侧
        assertTrue("中间不是空隙：" + middle + "（左 " + left + " 右 " + right + "）", middle < left + right)
    }

    @Test
    fun `点列基本连续：抬笔跳转次数有限`() {
        val pts = StrokeFont.text("HAUT")
        var jumps = 0
        var maxStep = 0.0
        for (i in 1 until pts.size) {
            val dx = (pts[i].first - pts[i - 1].first).toDouble()
            val dy = (pts[i].second - pts[i - 1].second).toDouble()
            val d = Math.hypot(dx, dy)
            if (d > 0.2) jumps++
            maxStep = Math.max(maxStep, d)
        }
        // HAUT 共 3+6+4+2 = 15 段笔画（H 3、A 2、U 1、T 2，按字形定义），
        // 抬笔跳转最多就是「段数 - 1」这个量级；这里给一个宽松上限，只挡住「一团乱线」
        assertTrue("抬笔跳转太多（" + jumps + " 次），不像一笔一笔写的", jumps <= 20)
        println("HAUT 点数=" + pts.size + " 跳转=" + jumps + " 最大跳=" + maxStep)
        // 打出最大的两次跳转，便于判断是不是字形定义里「抬笔」太长
        val pairs = (1 until pts.size).map { i -> Triple(i, pts[i - 1], pts[i]) }
            .sortedByDescending { (_, a, b) -> Math.hypot((b.first - a.first).toDouble(), (b.second - a.second).toDouble()) }
        for ((i, a, b) in pairs.take(3)) println("跳 " + i + ": " + a + " -> " + b)
        assertTrue("单跳 " + maxStep + " 过大", maxStep < 0.6)
    }

    @Test
    fun `数字与字母混排也认`() {
        val pts = StrokeFont.text("HAUT1956")
        assertTrue(pts.isNotEmpty())
        for ((x, y) in pts) assertTrue(x in 0f..1f && y in 0f..1f)
    }

    @Test
    fun `不认识的字符被跳过，不产生假点`() {
        val a = StrokeFont.text("HAUT")
        val b = StrokeFont.text("河HAUT南")
        assertEquals("中文应当被跳过（点列与纯 HAUT 相同）", a.size, b.size)
        assertEquals(emptyList<Pair<Float, Float>>(), StrokeFont.text("河南工业大学"))
    }

    @Test
    fun `小写自动转大写`() {
        assertEquals(StrokeFont.text("HAUT").size, StrokeFont.text("haut").size)
    }

    @Test
    fun `文字转轨迹优先走单线字形（不再走光栅化）`() {
        // fromText 需要 android（Canvas），这里只验它依赖的 StrokeFont 结果可直接当点列用
        val pts = StrokeFont.text("HAUT")
        assertTrue("单线字形点列少于 2 个，fromText 会退回光栅化", pts.size >= 2)
        // 单线字形的点不需要再排序：相邻点本身就很近（见上面的连续性用例）
        assertTrue(pts.first() != pts.last())
    }
}
