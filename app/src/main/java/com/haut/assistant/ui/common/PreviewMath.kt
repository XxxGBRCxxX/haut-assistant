package com.haut.assistant.ui.common

/**
 * 轨迹预览的「铺满画布」算术（**纯逻辑**，可单测）。
 *
 * 用户 2026-10-27 的原话：「预览图只显示绘制的轨迹结果/大小，无需带地图，支持修改轨迹大小」。
 * 要做到「只看轨迹」，就不能再用校园地图那套固定比例的映射 —— 一条 400 米的锯齿落在一公里
 * 视野里只剩一个小点（现场截图就是这样）。这里改成**按轨迹自身外接框等比铺满**：
 *
 * 1. 经度先按 `cos(lat)` 收一下（北纬 34.8° 上 1° 经度只有 0.82 个 1° 纬度，不修正会横向拉长）；
 * 2. 取 min/max 得到外接框；
 * 3. 用「宽/高里更紧的那一边」定比例，保证**形状不被拉伸**；
 * 4. 居中放置并留 [padding] 边距；
 * 5. 退化情形（只有一个点、或某个方向跨度为 0）给一个安全值，**不除零、不给 NaN**。
 */
object PreviewMath {

    /**
     * 映射参数：`screenX = offX + (lng * cosLat) * scale`，`screenY = offY - lat * scale`（y 轴向下）。
     *
     * @param scale 每度对应多少像素
     * @param spanXM 外接框宽度（米，已按 cos 修正）
     * @param spanYM 外接框高度（米）
     */
    data class Fit(
        val scale: Double,
        val offX: Double,
        val offY: Double,
        val cosLat: Double,
        val spanXM: Double,
        val spanYM: Double
    ) {
        /** 经度 → 画布 x。 */
        fun x(lng: Double): Float = (offX + lng * cosLat * scale).toFloat()

        /** 纬度 → 画布 y（注意方向：纬度越大越靠上）。 */
        fun y(lat: Double): Float = (offY - lat * scale).toFloat()
    }

    /** 一度纬度对应的米数（WGS84 平均值；本项目只用于显示与估算，不参与提交）。 */
    const val METERS_PER_DEG_LAT = 111_320.0

    /**
     * 计算铺满参数。
     *
     * @param lats 纬度列表（与 [lngs] 一一对应）
     * @param lngs 经度列表
     * @param width 画布宽（像素）
     * @param height 画布高（像素）
     * @param padding 四周留白（像素）
     * @return 铺满参数；点为空或画布尺寸非法时回 null（由界面画「还没有轨迹」）
     */
    fun fit(
        lats: List<Double>,
        lngs: List<Double>,
        width: Float,
        height: Float,
        padding: Float = 12f
    ): Fit? {
        if (lats.isEmpty() || lngs.isEmpty() || lats.size != lngs.size) return null
        if (width <= 2f || height <= 2f) return null

        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        for (i in lats.indices) {
            val la = lats[i]
            val ln = lngs[i]
            if (!la.isFinite() || !ln.isFinite()) continue
            if (la < minLat) minLat = la
            if (la > maxLat) maxLat = la
            if (ln < minLng) minLng = ln
            if (ln > maxLng) maxLng = ln
        }
        if (minLat > maxLat || minLng > maxLng) return null

        val midLat = (minLat + maxLat) / 2.0
        val cosLat = Math.cos(Math.toRadians(midLat)).coerceIn(0.2, 1.0)
        // 米制的跨度（用来显示「轨迹多大」）
        val spanYM = (maxLat - minLat) * METERS_PER_DEG_LAT
        val spanXM = (maxLng - minLng) * METERS_PER_DEG_LAT * cosLat

        // 只有一个点（或所有点重合）：直接把点摆在画布正中。
        // 别拿 1e-9 当跨度去除 —— 那会把点推到边上（单测里 300 变成 112 就是这么来的）。
        if ((maxLat - minLat) < 1e-12 && (maxLng - minLng) < 1e-12) {
            return Fit(
                scale = 1.0,
                offX = width / 2.0 - minLng * cosLat,
                offY = height / 2.0 + minLat,
                cosLat = cosLat,
                spanXM = 0.0,
                spanYM = 0.0
            )
        }

        // 画布可用区域
        val availW = (width - padding * 2f).coerceAtLeast(1f).toDouble()
        val availH = (height - padding * 2f).coerceAtLeast(1f).toDouble()

        // 度数跨度（横向用修正后的等效经度）
        val dLng = ((maxLng - minLng) * cosLat).coerceAtLeast(1e-9)
        val dLat = (maxLat - minLat).coerceAtLeast(1e-9)

        val scale = Math.min(availW / dLng, availH / dLat)
        // 居中：把内容在可用区域里摆正
        val usedW = dLng * scale
        val usedH = dLat * scale
        val padX = padding + (availW - usedW) / 2.0
        val padY = padding + (availH - usedH) / 2.0

        // screenX = padX + (lng - minLng) * cosLat * scale
        // screenY = padY + (maxLat - lat) * scale
        return Fit(
            scale = scale,
            offX = padX - minLng * cosLat * scale,
            offY = padY + maxLat * scale,
            cosLat = cosLat,
            spanXM = spanXM,
            spanYM = spanYM
        )
    }

    /** 把度数跨度换算成米（纬度方向）。 */
    fun metersOf(latSpanDeg: Double): Double = Math.abs(latSpanDeg) * METERS_PER_DEG_LAT

    /** 把「米」换算成纬度跨度。 */
    fun latSpanOf(meters: Double): Double = Math.abs(meters) / METERS_PER_DEG_LAT

    /** 把「米」换算成经度跨度（按该纬度的 cos 修正）。 */
    fun lngSpanOf(meters: Double, atLat: Double): Double {
        val c = Math.cos(Math.toRadians(atLat)).coerceIn(0.2, 1.0)
        return Math.abs(meters) / (METERS_PER_DEG_LAT * c)
    }
}
