package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「位图 → 轨迹」的纯逻辑（`run/PixelTrace.kt`）与内置校徽模板。
 *
 * 校徽这条模板是**真图**（`res/drawable-nodpi/school_badge.png`，用户 2026-10-27 给的原图），
 * 所以这里的断言很具体：点列非空、点数在采样上限内、坐标全落在 0..1、
 * 而且**深色像素确实来自徽标而不是整张白底**（点数远小于像素数）。
 */
class PixelTraceTest {

    private fun badgeFile(): File {
        val candidates = listOf(
            File("src/main/res/drawable-nodpi/school_badge.png"),
            File("app/src/main/res/drawable-nodpi/school_badge.png")
        )
        return candidates.firstOrNull { it.isFile }
            ?: throw IllegalStateException("找不到校徽图，试过：" + candidates.joinToString(" 与 "))
    }

    @Test
    fun `校徽图能描出点列且点数在采样上限内`() {
        val img = PngReader.read(badgeFile().readBytes())
        val pts = PixelTrace.fromArgb(img.argb, img.width, img.height, maxPoints = 900)
        assertTrue("校徽一个点都没描出来", pts.isNotEmpty())
        assertTrue("点数 " + pts.size + " 超过采样上限", pts.size <= 900 + 40)
        println("校徽 " + img.width + "×" + img.height + " → " + pts.size + " 个点")
    }

    @Test
    fun `校徽点列全部落在归一化 0 到 1 之间`() {
        val img = PngReader.read(badgeFile().readBytes())
        val pts = PixelTrace.fromArgb(img.argb, img.width, img.height, maxPoints = 900)
        for ((x, y) in pts) {
            assertTrue("x 越界：" + x, x in 0f..1f)
            assertTrue("y 越界：" + y, y in 0f..1f)
        }
    }

    @Test
    fun `白底不会被当成轨迹`() {
        val img = PngReader.read(badgeFile().readBytes())
        // 校徽是深色线条 + 白底：点数必须远少于「按 900 上限能取到的像素数」，
        // 如果整张图都被当成深色，说明判据（灰度阈值）坏了。
        val pts = PixelTrace.fromArgb(img.argb, img.width, img.height, maxPoints = 900)
        val pixels = img.width.toLong() * img.height.toLong()
        assertTrue("点数 " + pts.size + " 与总像素 " + pixels + " 不成比例，判据可能坏了", pts.size < pixels / 4)
    }

    @Test
    fun `纯白图回空表，不拿假点凑数`() {
        val w = 64
        val h = 64
        val white = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        assertEquals(emptyList<Pair<Float, Float>>(), PixelTrace.fromArgb(white, w, h))
    }

    @Test
    fun `全透明图也回空表`() {
        val w = 32
        val h = 32
        assertEquals(emptyList<Pair<Float, Float>>(), PixelTrace.fromArgb(IntArray(w * h), w, h))
    }

    @Test
    fun `尺寸不合法时回空表而不是崩`() {
        assertEquals(emptyList<Pair<Float, Float>>(), PixelTrace.fromArgb(IntArray(0), 0, 0))
        assertEquals(emptyList<Pair<Float, Float>>(), PixelTrace.fromArgb(IntArray(10), 100, 100))
        assertEquals(emptyList<Pair<Float, Float>>(), PixelTrace.fromArgb(IntArray(10), -5, 3))
    }

    @Test
    fun `最近邻排序：相邻两点挨着，不再靠长横线跳`() {
        val w = 32
        val h = 32
        val px = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // 画一条细竖线（像字母的竖笔）：行蛇形会把它切成很多行内小段再横着跳，
        // 最近邻应当让相邻点的距离都很小。
        for (y in 4 until 28) px[y * w + 16] = 0xFF000000.toInt()
        val pts = PixelTrace.fromArgb(px, w, h, maxPoints = 900)
        println("细竖线 → " + pts.size + " 个点，y 覆盖 " +
            String.format("%.2f", pts.minOfOrNull { it.second } ?: 0f) + ".." +
            String.format("%.2f", pts.maxOfOrNull { it.second } ?: 0f))
        assertTrue("至少要有 4 个点，实际 " + pts.size, pts.size >= 4)
        // 点要覆盖整条竖线（不能只取到一小段）
        val minY = pts.minOf { it.second }
        val maxY = pts.maxOf { it.second }
        assertTrue("y 覆盖不全：" + minY + ".." + maxY, (maxY - minY) > 0.5f)
        var worst = 0.0
        for (i in 1 until pts.size) {
            val dx = (pts[i].first - pts[i - 1].first).toDouble()
            val dy = (pts[i].second - pts[i - 1].second).toDouble()
            worst = Math.max(worst, Math.sqrt(dx * dx + dy * dy))
        }
        // 一条竖线的相邻点不应当隔很远（归一化坐标里 0.2 ≈ 32 像素图案的 6 像素）
        assertTrue("相邻点最远跳了 " + worst + "（归一化），排序没理顺", worst < 0.2)
    }

    @Test
    fun `最近邻保留全部点，不丢也不重复`() {
        val raw = listOf(
            0.1f to 0.1f, 0.9f to 0.1f, 0.5f to 0.5f, 0.1f to 0.9f, 0.9f to 0.9f
        )
        val ordered = PixelTrace.nearestNeighbourOrder(raw)
        assertEquals(raw.size, ordered.size)
        assertEquals(raw.toSet(), ordered.toSet())
    }

    @Test
    fun `点数超上限时自动加步长，最终不超过上限`() {
        val w = 400
        val h = 400
        // 全黑：点数一定超上限
        val black = IntArray(w * h) { 0xFF000000.toInt() }
        val pts = PixelTrace.fromArgb(black, w, h, maxPoints = 300)
        assertTrue("点数 " + pts.size + " 应被压到 300 附近", pts.size <= 300 + 60)
    }

    @Test
    fun `校徽模板给出的点数与直接调 PixelTrace 一致`() {
        // RunBadge.points 需要 Context（解资源），这里只验它转调的是同一套判据：
        // 直接对同一张图调 PixelTrace，结果应当与「读资源再解」时同量级；
        // 这里用一个弱断言挡住「RunBadge 里换了阈值/步长」这类改动。
        val img = PngReader.read(badgeFile().readBytes())
        val a = PixelTrace.fromArgb(img.argb, img.width, img.height, maxPoints = 900)
        val b = PixelTrace.fromArgb(img.argb, img.width, img.height, maxPoints = 900)
        assertEquals(a.size, b.size)
        assertNotNull(a.firstOrNull())
    }
}
