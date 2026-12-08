package com.haut.assistant.ui.common

import com.haut.assistant.run.RunTrack

/**
 * 「归一化点列 → 经纬度轨迹」的**纯逻辑**（可单测）。
 *
 * 从 `RunFreePage.applyNormalized` 里抽出来，原因是这块连着出了两次问题（用户 2026-10-27 两次截图）：
 * 1. 直接把 0..1 点列铺到方形范围 → 横排文字被拉成竖条（HAUT 170 米 × 329 米）；
 * 2. 归一化与预览两处的换算各写一份 → 图上比例和下面那行数字对不上。
 *
 * 现在的约定只有一条：**先按点列自身外接框等比归一到 0..1（居中），再线性映射到
 * 「轨迹大小」那个方形米制范围**。三步都在这一个文件里，界面与预览共用。
 */
object TrackSizing {

    /** 归一化后的点列 + 它在「归一化空间」里的跨度（都是 0..1，长边占满）。 */
    data class Shaped(val points: List<Pair<Float, Float>>, val spanX: Float, val spanY: Float)

    /**
     * 把任意归一化点列等比缩放并居中到 0..1 的方形里。
     *
     * 用**较长的一边**当边长：短边留白居中，形状不拉伸。空表原样返回。
     */
    fun normalizeAspect(pts: List<Pair<Float, Float>>): Shaped {
        if (pts.isEmpty()) return Shaped(emptyList(), 0f, 0f)
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for ((x, y) in pts) {
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        val spanX = (maxX - minX).coerceAtLeast(1e-6f)
        val spanY = (maxY - minY).coerceAtLeast(1e-6f)
        val side = Math.max(spanX, spanY)
        val offX = (1f - spanX / side) / 2f
        val offY = (1f - spanY / side) / 2f
        val out = pts.map { (x, y) ->
            ((x - minX) / side + offX) to ((y - minY) / side + offY)
        }
        return Shaped(out, spanX / side, spanY / side)
    }

    /**
     * 归一化点列 → 经纬度（铺在「以 [lat]/[lng] 为中心、边长 [spanMeters] 米」的方形里）。
     *
     * @param pad 四周留白（占跨度的比例，默认 0.06，与原来一致）
     */
    fun toLatLng(
        shaped: List<Pair<Float, Float>>,
        lat: Double,
        lng: Double,
        spanMeters: Double,
        pad: Double = 0.06
    ): List<RunTrack.LatLng> {
        if (shaped.isEmpty()) return emptyList()
        val half = spanMeters / 2.0
        val dLat = PreviewMath.latSpanOf(half)
        val dLng = PreviewMath.lngSpanOf(half, lat)
        val latLo = lat - dLat + dLat * 2 * pad
        val latHi = lat + dLat - dLat * 2 * pad
        val lngLo = lng - dLng + dLng * 2 * pad
        val lngHi = lng + dLng - dLng * 2 * pad
        return shaped.map { (nx, ny) ->
            // 归一化 y 向下、纬度向北，所以要翻过来
            RunTrack.LatLng(
                lat = latHi - (latHi - latLo) * ny,
                lng = lngLo + (lngHi - lngLo) * nx
            )
        }
    }

    /** 点列在地面上占的「宽 × 高」（米），经度按中点纬度做 cos 修正。 */
    fun extentMeters(points: List<RunTrack.LatLng>): Pair<Double, Double> {
        if (points.isEmpty()) return 0.0 to 0.0
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        for (p in points) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lng < minLng) minLng = p.lng
            if (p.lng > maxLng) maxLng = p.lng
        }
        val midLat = (minLat + maxLat) / 2.0
        val h = PreviewMath.metersOf(maxLat - minLat)
        val w = PreviewMath.metersOf(maxLng - minLng) *
            Math.cos(Math.toRadians(midLat)).coerceIn(0.2, 1.0)
        return w to h
    }
}
