package com.haut.assistant.ui.common

import com.haut.assistant.run.RunPatterns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「点列 → 地面上的轨迹」的换算（`ui/common/TrackSizing.kt`）。
 *
 * 这组用例是用户两次截图（HAUT / 日期 都被画成细长竖条）的直接产物：
 * 界面上那一行「轨迹大小：宽 × 高」必须与形状本身的长宽比一致，
 * 不许把横排文字拉成竖条。
 */
class TrackSizingTest {

    private val span = 400.0
    private val lat = 34.7403
    private val lng = 113.6248

    @Test
    fun `横排字母铺出来就是横的：宽大于高`() {
        val pts = RunPatterns.letters("HAUT")
        assertTrue("字母点列为空", pts.isNotEmpty())
        val shaped = TrackSizing.normalizeAspect(pts)
        val ll = TrackSizing.toLatLng(shaped.points, lat, lng, span)
        val (w, h) = TrackSizing.extentMeters(ll)
        println("HAUT → 宽 " + Math.round(w) + " 米 × 高 " + Math.round(h) + " 米（归一化 " +
            String.format("%.2f", shaped.spanX) + " × " + String.format("%.2f", shaped.spanY) + "）")
        assertTrue("HAUT 应当横着：宽 " + w + " 高 " + h, w > h * 1.05)
        // 长边应当接近 span（留 6% 边距后约 0.88~1.0 倍）
        assertEquals(span, Math.max(w, h), span * 0.15)
    }

    @Test
    fun `日期图案也应当是横的`() {
        val pts = RunPatterns.datePattern()
        val minX = pts.minOfOrNull { it.first } ?: 0f
        val maxX = pts.maxOfOrNull { it.first } ?: 0f
        val minY = pts.minOfOrNull { it.second } ?: 0f
        val maxY = pts.maxOfOrNull { it.second } ?: 0f
        println("日期点列 " + pts.size + " 个，x " + String.format("%.2f", minX) + ".." +
            String.format("%.2f", maxX) + "，y " + String.format("%.2f", minY) + ".." + String.format("%.2f", maxY))
        val shaped = TrackSizing.normalizeAspect(pts)
        val ll = TrackSizing.toLatLng(shaped.points, lat, lng, span)
        val (w, h) = TrackSizing.extentMeters(ll)
        println("日期 → 宽 " + Math.round(w) + " 米 × 高 " + Math.round(h) + " 米")
        // 四位日期（四个七段数字横排）本来就接近方形：数字瘦高，四个并排之后宽略小或略大都正常。
        // 这里钉的是「不许变回竖条」——现场那次是 113 × 356（宽高比 0.32）。
        val ratio = w / h
        assertTrue("日期宽高比 " + ratio + " 太小，又成竖条了（宽 " + w + " 高 " + h + "）", ratio > 0.85)
        assertTrue("日期应当铺到接近轨迹大小：宽 " + w, w > 200)
    }

    @Test
    fun `归一化按较长边铺满，短边居中留白`() {
        // 一个 4:1 的横条
        val pts = listOf(0f to 0f, 0.8f to 0f, 0.8f to 0.2f, 0f to 0.2f)
        val shaped = TrackSizing.normalizeAspect(pts)
        assertEquals(1f, shaped.spanX, 1e-4f)
        assertEquals(0.25f, shaped.spanY, 1e-4f)
        // 短边居中：y 应当从 0.375 到 0.625
        val ys = shaped.points.map { it.second }
        assertEquals(0.375f, ys.min(), 1e-3f)
        assertEquals(0.625f, ys.max(), 1e-3f)
    }

    @Test
    fun `铺到地里之后宽高比与归一化一致`() {
        val pts = RunPatterns.letters("HAUT")
        val shaped = TrackSizing.normalizeAspect(pts)
        val ll = TrackSizing.toLatLng(shaped.points, lat, lng, span)
        val (w, h) = TrackSizing.extentMeters(ll)
        // 归一化里的长宽比（注意经度按 cos 修正过，两边都换成了米再比）
        assertEquals((shaped.spanX / shaped.spanY).toDouble(), w / h, 0.05)
    }

    @Test
    fun `空点列不崩、跨度为零`() {
        val shaped = TrackSizing.normalizeAspect(emptyList())
        assertTrue(shaped.points.isEmpty())
        val ll = TrackSizing.toLatLng(shaped.points, lat, lng, span)
        assertTrue(ll.isEmpty())
        val (w, h) = TrackSizing.extentMeters(ll)
        assertEquals(0.0, w, 1e-9)
        assertEquals(0.0, h, 1e-9)
    }

    @Test
    fun `单点也能铺（跨度为零，但不 NaN）`() {
        val shaped = TrackSizing.normalizeAspect(listOf(0.3f to 0.3f))
        val ll = TrackSizing.toLatLng(shaped.points, lat, lng, span)
        assertEquals(1, ll.size)
        val (w, h) = TrackSizing.extentMeters(ll)
        assertTrue("单点不该出现 NaN：" + w + "，" + h, w.isFinite() && h.isFinite())
    }

    @Test
    fun `轨迹大小越大，铺得越开`() {
        val pts = RunPatterns.circle()
        val small = TrackSizing.extentMeters(
            TrackSizing.toLatLng(TrackSizing.normalizeAspect(pts).points, lat, lng, 200.0)
        )
        val big = TrackSizing.extentMeters(
            TrackSizing.toLatLng(TrackSizing.normalizeAspect(pts).points, lat, lng, 800.0)
        )
        assertTrue("800 米应当比 200 米大得多", big.first > small.first * 3.0)
    }
}
