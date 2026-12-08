package com.haut.assistant.run

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 围栏几何与打卡点生成。
 *
 * 从网页端（`07-shandong-run/lib/fence.js`）搬过来的，算法逐行对齐 ——
 * 两边算出来的打卡点必须落在同一个位置，否则提交的轨迹和网页端生成的对不上。
 *
 * ## 为什么这些要单独一个文件
 *
 * 闪动那条链路里「在不在围栏里」「打卡点在哪」是**判分依据**，
 * 不是画图辅助。把它们和界面代码混在一起，改界面时容易顺手改坏判定。
 *
 * ## 坐标系
 *
 * 一律 WGS-84 的 `(lat, lng)`，单位度。距离换算用 `metersPerDeg` 按纬度修正 ——
 * 郑州（北纬 34.8°）经度每度约 91 公里、纬度每度约 111 公里，
 * 直接用 111 算经度方向会偏差 20%，围栏边界就会算错。
 */
object RunFence {

    private const val R_EARTH = 6371000.0

    private fun toRad(d: Double) = d * Math.PI / 180.0

    /** 球面距离（米）。 */
    fun haversine(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val p1 = toRad(lat1)
        val p2 = toRad(lat2)
        val dp = toRad(lat2 - lat1)
        val dl = toRad(lng2 - lng1)
        val a = sin(dp / 2).let { it * it } +
            cos(p1) * cos(p2) * sin(dl / 2).let { it * it }
        return 2 * R_EARTH * atan2(sqrt(a), sqrt(1 - a))
    }

    /** 经度/纬度各 1 度等于多少米（按纬度修正）。 */
    fun metersPerDeg(lat: Double): Pair<Double, Double> {
        val mLat = 111132.92 - 559.82 * cos(2 * toRad(lat)) + 1.175 * cos(4 * toRad(lat))
        val mLng = 111412.84 * cos(toRad(lat)) - 93.5 * cos(3 * toRad(lat))
        return mLat to mLng
    }

    /**
     * 射线法：点是否在多边形内。
     *
     * `poly` 首尾不要求闭合 —— 这里按下标循环取 `j = i-1`，
     * 传进来的最后一个点和第一个点会被当成一条边。
     */
    fun pointInPolygon(lat: Double, lng: Double, poly: List<RunTrack.LatLng>): Boolean {
        if (poly.size < 3) return false
        var inside = false
        val n = poly.size
        var j = n - 1
        for (i in 0 until n) {
            val yi = poly[i].lat
            val xi = poly[i].lng
            val yj = poly[j].lat
            val xj = poly[j].lng
            if ((yi > lat) != (yj > lat)) {
                val xCross = (xj - xi) * (lat - yi) / (yj - yi) + xi
                if (lng < xCross) inside = !inside
            }
            j = i
        }
        return inside
    }

    /** 多边形的几何中心（顶点平均，不是质心）。 */
    fun centroid(poly: List<RunTrack.LatLng>): RunTrack.LatLng? {
        if (poly.isEmpty()) return null
        var la = 0.0
        var ln = 0.0
        for (p in poly) {
            la += p.lat
            ln += p.lng
        }
        return RunTrack.LatLng(la / poly.size, ln / poly.size)
    }

    /** 周长（米）。 */
    fun perimeter(poly: List<RunTrack.LatLng>): Double {
        if (poly.size < 2) return 0.0
        var s = 0.0
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            s += haversine(a.lat, a.lng, b.lat, b.lng)
        }
        return s
    }

    /**
     * 把多边形朝几何中心收缩 `d` 米。
     *
     * 用途：真实围栏的边界是栏杆，站上去会被判「出界」。
     * 生成轨迹时要往里收几十米，保证整条线都在里面。
     */
    fun shrinkTowardCentroid(poly: List<RunTrack.LatLng>, d: Double): List<RunTrack.LatLng> {
        val c = centroid(poly) ?: return poly
        val res = ArrayList<RunTrack.LatLng>(poly.size)
        for (p in poly) {
            val dist = haversine(c.lat, c.lng, p.lat, p.lng)
            if (dist <= d || dist < 1e-9) {
                // 顶点离中心比要收的还近：缩不动，原样保留（不硬造重合点）
                res.add(p)
                continue
            }
            val t = (dist - d) / dist
            res.add(RunTrack.LatLng(
                c.lat + (p.lat - c.lat) * t,
                c.lng + (p.lng - c.lng) * t
            ))
        }
        return res
    }

    /**
     * 沿多边形边界等距取 `count` 个点。
     *
     * 返回的每一点都在边上 —— 用来画「打卡点」。
     * 起点放在第一条边的开始处（下标 0 的顶点）。
     */
    fun samplePerimeter(poly: List<RunTrack.LatLng>, count: Int): List<RunTrack.LatLng> {
        if (poly.size < 2 || count <= 0) return emptyList()
        val total = perimeter(poly)
        if (total < 1e-6) return emptyList()

        val out = ArrayList<RunTrack.LatLng>(count)
        for (k in 0 until count) {
            out.add(pointAtS(poly, total * k / count) ?: continue)
        }
        return out
    }

    /** 从起点沿周长走 `s` 米后的点。 */
    fun pointAtS(poly: List<RunTrack.LatLng>, s: Double): RunTrack.LatLng? {
        if (poly.size < 2) return null
        var left = s
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val seg = haversine(a.lat, a.lng, b.lat, b.lng)
            if (seg < 1e-9) continue
            if (left <= seg) {
                val t = left / seg
                return RunTrack.LatLng(
                    a.lat + (b.lat - a.lat) * t,
                    a.lng + (b.lng - a.lng) * t
                )
            }
            left -= seg
        }
        return poly.lastOrNull()
    }

    /**
     * 生成打卡点：先在边界上等距取点，再朝中心内缩 `insetM` 米。
     *
     * `insetM = 0` 就是贴在边界上（不推荐，容易判出界）。
     */
    fun makeCheckpoints(
        poly: List<RunTrack.LatLng>,
        count: Int,
        insetM: Double = 15.0
    ): List<RunTrack.LatLng> {
        val edge = samplePerimeter(poly, count)
        if (edge.isEmpty()) return emptyList()
        if (insetM <= 0.0) return edge
        val c = centroid(poly) ?: return edge
        return edge.map { p ->
            val dist = haversine(c.lat, c.lng, p.lat, p.lng)
            if (dist <= insetM || dist < 1e-9) p
            else {
                val t = (dist - insetM) / dist
                RunTrack.LatLng(c.lat + (p.lat - c.lat) * t, c.lng + (p.lng - c.lng) * t)
            }
        }
    }

    /** 点到多边形边界的最短距离（米）。点在内部时也照常返回正数。 */
    fun distanceToPolygon(lat: Double, lng: Double, poly: List<RunTrack.LatLng>): Double {
        if (poly.size < 2) return Double.MAX_VALUE
        var best = Double.MAX_VALUE
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val d = distanceToSegment(lat, lng, a.lat, a.lng, b.lat, b.lng)
            if (d < best) best = d
        }
        return best
    }

    /** 点到线段的最短距离（米）。用平面近似，校园尺度内误差可忽略。 */
    private fun distanceToSegment(
        lat: Double, lng: Double,
        lat1: Double, lng1: Double,
        lat2: Double, lng2: Double
    ): Double {
        val (mLat, mLng) = metersPerDeg(lat)
        // 换成以 (lat, lng) 为原点的米制平面
        val x1 = (lng1 - lng) * mLng
        val y1 = (lat1 - lat) * mLat
        val x2 = (lng2 - lng) * mLng
        val y2 = (lat2 - lat) * mLat
        val dx = x2 - x1
        val dy = y2 - y1
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-12) return hypot(x1, y1)
        var t = -(x1 * dx + y1 * dy) / len2
        t = max(0.0, min(1.0, t))
        return hypot(x1 + dx * t, y1 + dy * t)
    }

    /**
     * 把一条手绘折线补成**封闭图形**。
     *
     * 用户手绘时抬手那一刻往往离起点还有一段距离，直接提交会被判「没回起点」。
     * 这里做两件事：
     *
     * 1. **补回起点**：如果末点离起点超过 `closeM` 米，补一条直线回到起点
     * 2. **去共线冗余**：连续三点几乎在一条直线上时，中间那个点删掉
     *    （手绘采样密，冗余点多会让提交的轨迹点数虚高）
     *
     * 已经闭合（末点≈起点）时不会重复补点。
     *
     * @param closeM 末点离起点多少米以内算「已经闭合」，默认 8 米
     * @return 闭合后的折线；输入点太少（<3）时原样返回
     */
    fun closePolygon(points: List<RunTrack.LatLng>, closeM: Double = 8.0): List<RunTrack.LatLng> {
        if (points.size < 3) return points

        val out = ArrayList<RunTrack.LatLng>(points.size + 1)
        // ① 先去重复点（手绘会采到几乎相同的相邻点）
        for (p in points) {
            val last = out.lastOrNull()
            if (last == null ||
                haversine(last.lat, last.lng, p.lat, p.lng) >= 1.0
            ) {
                out.add(p)
            }
        }
        if (out.size < 3) return points

        // ② 先去共线冗余
        //
        // **顺序很重要**：不能先补起点再删共线点 ——
        // 补上去的那个点与首个点重合，删共线时会被当成冗余删掉，
        // 结果就是「闭合了但末点还在 100 米外」。
        // removeCollinear 回的是只读 List，要补点得先转成可变的
        val slim = ArrayList(removeCollinear(out))

        // ③ 补回起点（放在最后，保证不会被删）
        val first = slim.first()
        val last = slim.last()
        if (haversine(last.lat, last.lng, first.lat, first.lng) > closeM) {
            slim.add(RunTrack.LatLng(first.lat, first.lng))
        }
        return slim
    }

    /**
     * 删掉「几乎在一条直线上」的中间点。
     *
     * 判据：中间点到两端连线的距离 < 1.5 米。
     * 这条线本身只有几米长时不动它（否则小圈会被削成三角形）。
     */
    private fun removeCollinear(poly: List<RunTrack.LatLng>, tolM: Double = 1.5): List<RunTrack.LatLng> {
        if (poly.size < 4) return poly
        val keep = ArrayList<RunTrack.LatLng>(poly.size)
        val n = poly.size
        // **第一个点无条件保留**：调用方（手绘）期望起点不变，
        // 删掉它会让「第一个点是最早那个采样」这个约定失效。
        keep.add(poly[0])
        for (i in 1 until n) {
            val prev = poly[(i - 1 + n) % n]
            val cur = poly[i]
            val next = poly[(i + 1) % n]
            val segLen = haversine(prev.lat, prev.lng, next.lat, next.lng)
            if (segLen < 3.0) {
                keep.add(cur)     // 太短的段不动
                continue
            }
            val d = distanceToSegment(cur.lat, cur.lng, prev.lat, prev.lng, next.lat, next.lng)
            if (d >= tolM) keep.add(cur)
        }
        return if (keep.size >= 3) keep else poly
    }

    /** 多边形面积（平方米）。鞋带公式 + 纬度修正。 */
    fun area(poly: List<RunTrack.LatLng>): Double {
        if (poly.size < 3) return 0.0
        val c = centroid(poly) ?: return 0.0
        val (mLat, mLng) = metersPerDeg(c.lat)
        var s = 0.0
        val n = poly.size
        for (i in 0 until n) {
            val a = poly[i]
            val b = poly[(i + 1) % n]
            val x1 = (a.lng - c.lng) * mLng
            val y1 = (a.lat - c.lat) * mLat
            val x2 = (b.lng - c.lng) * mLng
            val y2 = (b.lat - c.lat) * mLat
            s += x1 * y2 - x2 * y1
        }
        return abs(s) / 2.0
    }
    /**
     * 从围栏回包里把顶点抠出来。
     *
     * **不同版本的字段名不一样** —— 网页端（`07-shandong-run/lib/fence.js`）
     * 实测见过 `fenceList` / `fencePoints` / `points`，另外还有 `polygon` /
     * `areaList`。五种都试一遍，认不出就回空表（**不猜、不硬造**）。
     *
     * 每个顶点的形态也见过两种：
     * - `[lng, lat]` 的数组（**注意顺序：经度在前**）
     * - `{lat, lng}` 或 `{latitude, longitude}` 或 `{x, y}` 的对象
     */
    fun fencePointsOf(obj: org.json.JSONObject?): List<RunTrack.LatLng> {
        if (obj == null) return emptyList()

        var cand: org.json.JSONArray? = null
        for (k in arrayOf("fenceList", "fencePoints", "points", "polygon", "areaList")) {
            val a = obj.optJSONArray(k)
            if (a != null) {
                cand = a
                break
            }
        }
        if (cand == null) return emptyList()

        val out = ArrayList<RunTrack.LatLng>(cand.length())
        for (i in 0 until cand.length()) {
            val v = cand.opt(i)
            when (v) {
                is org.json.JSONArray -> {
                    // 数组形态：经度在前、纬度在后
                    if (v.length() >= 2) {
                        val lng = v.optDouble(0, Double.NaN)
                        val lat = v.optDouble(1, Double.NaN)
                        if (!lat.isNaN() && !lng.isNaN()) out.add(RunTrack.LatLng(lat, lng))
                    }
                }
                is org.json.JSONObject -> {
                    val lat = firstNum(v, "lat", "latitude", "y")
                    val lng = firstNum(v, "lng", "longitude", "lon", "x")
                    if (!lat.isNaN() && !lng.isNaN()) out.add(RunTrack.LatLng(lat, lng))
                }
            }
        }
        return cleanPolygon(out)
    }

    private fun firstNum(o: org.json.JSONObject, vararg keys: String): Double {
        for (k in keys) {
            if (o.has(k) && !o.isNull(k)) {
                val d = o.optDouble(k, Double.NaN)
                if (!d.isNaN()) return d
            }
        }
        return Double.NaN
    }

    /**
     * 去掉相邻的重复顶点、以及首尾重复（顶点列表可能把起点又写了一遍）。
     *
     * 少于 3 个点算不出多边形，直接回空表 —— 让调用方知道「这不是个围栏」。
     */
    fun cleanPolygon(raw: List<RunTrack.LatLng>): List<RunTrack.LatLng> {
        if (raw.size < 3) return emptyList()
        val out = ArrayList<RunTrack.LatLng>(raw.size)
        for (q in raw) {
            val last = out.lastOrNull()
            if (last == null || haversine(last.lat, last.lng, q.lat, q.lng) >= 0.5) {
                out.add(q)
            }
        }
        // 首尾重复就去掉尾巴
        if (out.size >= 2) {
            val a = out.first()
            val b = out.last()
            if (haversine(a.lat, a.lng, b.lat, b.lng) < 0.5) out.removeAt(out.size - 1)
        }
        return if (out.size >= 3) out else emptyList()
    }

    /**
     * 带容差的「在围栏内」判定。
     *
     * 顶点正好压在边界上时射线法结果不确定（可能算成在外），
     * 所以再给 [tolM] 米的容差：离边界这么近也算在内。
     *
     * 默认 2 米 —— 与网页端的 `pointInPolygonTol` 一致。
     */
    fun pointInPolygonTol(
        lat: Double, lng: Double,
        poly: List<RunTrack.LatLng>,
        tolM: Double = 2.0
    ): Boolean {
        if (pointInPolygon(lat, lng, poly)) return true
        return distanceToPolygon(lat, lng, poly) <= tolM
    }
}
