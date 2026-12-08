package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置图案（`run/RunPatterns.kt`）的形状契约。
 *
 * 这一组是 2026-10-27 用户截图反馈的直接产物：预览里的「五角星」是一堆放射状斜线 ——
 * 旧实现按**采样序号**交替内外半径（`if (i % 2 == 0)`），200 个点被切成 100 个尖角的齿轮。
 * 现在按「顶点 × 每边插值」生成，所以这里的断言不是「看着像」，而是可数的：
 * **半径序列的局部极大值必须正好 5 个**（齿轮实现会给出几十上百个）。
 */
class RunPatternsTest {

    private fun radius(p: Pair<Float, Float>): Double {
        val dx = p.first - 0.5
        val dy = p.second - 0.5
        return Math.sqrt(dx * dx + dy * dy)
    }

    /** 半径序列里「比左右都高、且明显在外圈」的峰有几个（按环统计：星形首尾闭合）。 */
    private fun peaks(pts: List<Pair<Float, Float>>, threshold: Double): Int {
        val r = pts.map { radius(it) }.toMutableList()
        // 首尾重合时去掉最后一个，避免同一个尖被算两次，也让环统计不漏边界
        if (r.size > 2) {
            val d = Math.abs(r.first() - r.last())
            if (d < 1e-4) r.removeAt(r.size - 1)
        }
        val n = r.size
        var count = 0
        for (i in 0 until n) {
            val prev = r[(i - 1 + n) % n]
            val next = r[(i + 1) % n]
            if (r[i] > threshold && r[i] >= prev && r[i] >= next) count++
        }
        return count
    }

    @Test
    fun `五角星正好有五个尖`() {
        val pts = RunPatterns.star(points = 5, n = 200)
        assertTrue("点太少：" + pts.size, pts.size > 100)
        assertEquals("尖的个数不对（齿轮实现会是一堆）", 5, peaks(pts, 0.30))
        // 所有点都落在归一化范围内
        for ((x, y) in pts) {
            assertTrue("x 越界：" + x, x in 0f..1f)
            assertTrue("y 越界：" + y, y in 0f..1f)
        }
    }

    @Test
    fun `尖数随参数变：六角星就是六个尖`() {
        assertEquals(6, peaks(RunPatterns.star(points = 6, n = 240), 0.30))
        assertEquals(3, peaks(RunPatterns.star(points = 3, n = 180), 0.30))
    }

    @Test
    fun `五角星首尾闭合（最后一笔回到第一笔起点）`() {
        val pts = RunPatterns.star()
        val a = pts.first()
        val b = pts.last()
        val d = Math.hypot((a.first - b.first).toDouble(), (a.second - b.second).toDouble())
        assertTrue("首尾差 " + d + "，没有闭合", d < 1e-3)
    }

    @Test
    fun `圆形是闭合的、半径基本恒定`() {
        val pts = RunPatterns.circle(n = 180, r = 0.4)
        assertEquals(180, pts.size)
        for (p in pts) assertEquals(0.4, radius(p), 0.01)
    }

    @Test
    fun `字母 HAUT 横向排开，宽度明显大于高度`() {
        val pts = RunPatterns.letters("HAUT")
        assertTrue("点太少：" + pts.size, pts.size >= 20)
        val minX = pts.minOf { it.first }
        val maxX = pts.maxOf { it.first }
        val minY = pts.minOf { it.second }
        val maxY = pts.maxOf { it.second }
        val w = maxX - minX
        val h = maxY - minY
        assertTrue("HAUT 应当横着排：宽 " + w + " 高 " + h, w > h)
    }

    @Test
    fun `新增的六个模板都能出点且在范围内`() {
        val six = mapOf(
            "三角" to RunPatterns.triangle(),
            "方形" to RunPatterns.square(),
            "菱形" to RunPatterns.diamond(),
            "箭头" to RunPatterns.arrow(),
            "音符" to RunPatterns.note(),
            "月牙" to RunPatterns.moon()
        )
        for ((name, pts) in six) {
            assertTrue(name + " 点太少：" + pts.size, pts.size >= 40)
            for ((x, y) in pts) {
                assertTrue(name + " 的 x 越界：" + x, x in -0.05f..1.05f)
                assertTrue(name + " 的 y 越界：" + y, y in -0.05f..1.05f)
            }
        }
    }

    @Test
    fun `闭合多边形模板首尾相接`() {
        for ((name, pts) in listOf(
            "三角" to RunPatterns.triangle(),
            "方形" to RunPatterns.square(),
            "菱形" to RunPatterns.diamond()
        )) {
            val a = pts.first()
            val b = pts.last()
            val d = Math.hypot((a.first - b.first).toDouble(), (a.second - b.second).toDouble())
            assertTrue(name + " 没闭合，首尾差 " + d, d < 1e-3)
        }
    }

    @Test
    fun `模板清单里没有重名、且都真的能出点`() {
        val names = RunPatterns.ALL.map { it.name }
        assertEquals("模板重名了：" + names, names.size, names.toSet().size)
        assertTrue("模板少于 12 个：" + names.size, names.size >= 12)
        for (p in RunPatterns.ALL) {
            assertTrue("模板「" + p.name + "」出不了点", p.build().size >= 10)
        }
    }

    @Test
    fun `日期图案能出点（数字走七段折线）`() {
        val pts = RunPatterns.datePattern()
        // 阈值不能按「四位数平均 ≥10 点」定：数字 1 只有两段（BC）× 4 点 = 8 点，
        // 于是 11/11、1/11、11/1 这种全是 1 的日期只有 32 点，原来写 >=40 会按日期偶发失败
        // （2026-11-11 实测撞上）。这里按「最少的那种日期也得出点」定 24。
        assertTrue("日期模板一个点都没有", pts.size >= 24)
        for ((x, y) in pts) {
            assertTrue(x in 0f..1f && y in 0f..1f)
        }
    }
}
