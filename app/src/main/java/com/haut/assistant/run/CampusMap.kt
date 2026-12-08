package com.haut.assistant.run

/**
 * 河南工业大学莲花街校区的**简化路网**。
 *
 * ## 这不是测绘数据
 *
 * 校区里的路网、建筑轮廓是按公开地图的方位关系**手绘简化**的：
 * 主干道走向、主要建筑的大致位置是对的，但**每条路的具体形状、宽度、
 * 建筑边界都不是实测值**。
 *
 * 拿它做什么：
 * - 看轨迹落在校区的哪个区域（南区还是北区、操场还是教学区）
 * - 判断绕圈有没有过分出界
 * - 跑之前大致知道起点在哪一片
 *
 * **不要**拿它做导航、量距离、或者跟真实地图对位置。
 * 界面上要写清楚这句话，别让人以为这是真地图。
 *
 * ## 坐标系
 *
 * 全部是 WGS-84 的 `(lat, lng)`，单位度。中心点 [CENTER_LAT] / [CENTER_LNG]
 * 取莲花街校区的中轴附近。
 *
 * ## 尺度
 *
 * 北纬 34.83°：纬度 1 度 ≈ 110.9 公里，经度 1 度 ≈ 91.4 公里。
 * 下面这些数字都是按这个换算的，改坐标时要一起改。
 *
 * ```
 * 南北：34.8266（南门）→ 34.8334（北门）  约 750 米
 * 东西：113.5450（西门）→ 113.5550（东门） 约 910 米
 * ```
 */
object CampusMap {

    /** 校区中心（中轴与东西主路的交叉口附近）。 */
    const val CENTER_LAT = 34.8300
    const val CENTER_LNG = 113.5500

    /** 道路类型。只用来决定线宽和颜色，不影响任何判定。 */
    enum class Kind {
        /** 主干道：能开车的那种，画粗一点 */
        MAIN,
        /** 支路 / 步道：画细一点 */
        PATH,
    }

    /**
     * 一条路。
     *
     * `pts` 是折线顶点，首尾不闭合（要闭合的话自己把首点加到末尾）。
     */
    data class Road(
        val name: String,
        val pts: List<RunTrack.LatLng>,
        val kind: Kind = Kind.MAIN,
    )

    /**
     * 一块建筑 / 场地。
     *
     * `outline` 是闭合轮廓（4 个点就是矩形）。
     * `label` 是画在中间的名字，留空就不画字。
     */
    data class Block(
        val label: String,
        val outline: List<RunTrack.LatLng>,
    )

    private fun p(lat: Double, lng: Double) = RunTrack.LatLng(lat, lng)

    /**
     * 路网。
     *
     * 结构是「一环 + 一纵 + 两横」：
     * - 外环：绕校区一圈
     * - 中轴：南门直通北门
     * - 东西主路：横穿中部
     * - 北横：生活区那条
     */
    val roads: List<Road> = listOf(
        // ── 外环（南门 → 东门 → 北门 → 西门 → 回南门）──
        Road(
            "外环",
            listOf(
                p(34.8266, 113.5468),   // 南门西侧
                p(34.8266, 113.5532),   // 南门东侧
                p(34.8334, 113.5532),   // 北门东侧
                p(34.8334, 113.5468),   // 北门西侧
                p(34.8266, 113.5468),   // 闭合
            ),
        ),

        // ── 中轴：南门 → 北门 ──
        Road(
            "中轴路",
            listOf(
                p(34.8266, 113.5500),
                p(34.8286, 113.5501),
                p(34.8300, 113.5500),   // 中心交叉口
                p(34.8316, 113.5499),
                p(34.8334, 113.5500),
            ),
        ),

        // ── 东西主路：横穿中部（西门 → 东门）──
        Road(
            "东西主路",
            listOf(
                p(34.8300, 113.5450),
                p(34.8300, 113.5480),
                p(34.8300, 113.5500),   // 与中轴交叉
                p(34.8300, 113.5524),
                p(34.8300, 113.5550),
            ),
        ),

        // ── 北横：生活区那条 ──
        Road(
            "北横路",
            listOf(
                p(34.8318, 113.5468),
                p(34.8318, 113.5500),
                p(34.8318, 113.5532),
            ),
            Kind.PATH,
        ),

        // ── 南横：教学区那条 ──
        Road(
            "南横路",
            listOf(
                p(34.8282, 113.5468),
                p(34.8282, 113.5500),
                p(34.8282, 113.5532),
            ),
            Kind.PATH,
        ),

        // ── 通往操场的支路（东侧）──
        Road(
            "操场路",
            listOf(
                p(34.8300, 113.5524),
                p(34.8312, 113.5540),
            ),
            Kind.PATH,
        ),

        // ── 通往图书馆的支路（西侧）──
        Road(
            "图书馆路",
            listOf(
                p(34.8300, 113.5480),
                p(34.8290, 113.5470),
            ),
            Kind.PATH,
        ),
    )

    /**
     * 主要建筑 / 场地。
     *
     * 只画最认得出的那几个 —— 画太多这块小画布就看不清轨迹了。
     */
    val blocks: List<Block> = listOf(
        // 操场（东侧，跑圈最常去的地方）
        Block(
            "操场",
            listOf(
                p(34.8298, 113.5538),
                p(34.8298, 113.5548),
                p(34.8312, 113.5548),
                p(34.8312, 113.5538),
            ),
        ),
        // 图书馆（中偏西南）
        Block(
            "图书馆",
            listOf(
                p(34.8286, 113.5466),
                p(34.8286, 113.5476),
                p(34.8294, 113.5476),
                p(34.8294, 113.5466),
            ),
        ),
        // 教学区（中部偏南，横跨中轴两侧）
        Block(
            "教学楼",
            listOf(
                p(34.8288, 113.5488),
                p(34.8288, 113.5512),
                p(34.8296, 113.5512),
                p(34.8296, 113.5488),
            ),
        ),
        // 宿舍区（北侧）
        Block(
            "宿舍",
            listOf(
                p(34.8322, 113.5472),
                p(34.8322, 113.5528),
                p(34.8330, 113.5528),
                p(34.8330, 113.5472),
            ),
        ),
        // 食堂（中偏西北）
        Block(
            "食堂",
            listOf(
                p(34.8312, 113.5472),
                p(34.8312, 113.5484),
                p(34.8320, 113.5484),
                p(34.8320, 113.5472),
            ),
        ),
    )

    /**
     * 出入口。跑进跑出最常用的几个点。
     */
    data class Gate(val name: String, val at: RunTrack.LatLng)

    val gates: List<Gate> = listOf(
        Gate("南门", p(34.8266, 113.5500)),
        Gate("北门", p(34.8334, 113.5500)),
        Gate("西门", p(34.8300, 113.5450)),
        Gate("东门", p(34.8300, 113.5550)),
    )

    /** 所有路网顶点的包围盒 `(minLat, minLng, maxLat, maxLng)`。 */
    fun bounds(): DoubleArray {
        var minLat = Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        fun take(q: RunTrack.LatLng) {
            if (q.lat < minLat) minLat = q.lat
            if (q.lat > maxLat) maxLat = q.lat
            if (q.lng < minLng) minLng = q.lng
            if (q.lng > maxLng) maxLng = q.lng
        }
        for (r in roads) for (q in r.pts) take(q)
        for (b in blocks) for (q in b.outline) take(q)
        for (g in gates) take(g.at)
        return doubleArrayOf(minLat, minLng, maxLat, maxLng)
    }

    /** 界面/设置里要显示的那句免责声明，只在这里写一次。 */
    const val DISCLAIMER = "校园路网是按方位关系手绘的简化图，不是测绘数据 —— 看位置关系可以，别拿来量距离。"
}
