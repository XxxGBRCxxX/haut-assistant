package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject

/**
 * **在一所学校有多个田径场时，挑出离用户最近的那个**（2026-11-20）。
 *
 * ## 为什么必须这么做
 * 河南工大有两个校区各有田径场，服务端 `school/querySchoolFences` 一次回**三个**：
 *
 * | fenceCode | 校区 | 中心 |
 * |---|---|---|
 * | `25102709430055779` | 嵩山校区 | `34.740308, 113.624753` |
 * | `25102714500067960` | 莲花街校区 田径场1 | `34.833746, 113.546768` |
 * | `25102714510067974` | 莲花街校区 田径场2 | `34.833644, 113.548201` |
 *
 * 而旧代码是这么写的：
 *
 * ```kotlin
 * // 取第一个围栏 —— 一个学校通常只有一个阳光跑围栏
 * val first = arr.optJSONObject(0)
 * ```
 *
 * **这个假设在河南工大是错的。** 数组第一个是**嵩山校区**，而页面默认起跑坐标是
 * **莲花街校区**（`34.833746, 113.546768`）—— 两者相差约 **12 公里**。
 * 于是每一个轨迹点的 `offFenceDisM` 都是几千米，服务端一看就知道
 * 「这个人在围栏外跑了 2 公里」，回 1112 那条兜底文案。
 *
 * ## 挑法
 * 按**围栏中心**（服务端给的 `lat`/`lng`，没有就用顶点平均值）到用户的**球面距离**
 * 取最小。都不近（比如用户人在外地）时仍然回最近的那个 —— 不假装「没有可用场地」，
 * 因为服务端只认这三个，用户最终还是要选一个。
 */
object RunFencePick {

    /** 一个候选场地。 */
    data class Candidate(
        val fenceCode: String,
        val fenceName: String,
        val campus: String,
        val centerLat: Double,
        val centerLng: Double,
        val points: List<RunTrack.LatLng>,
        /** 离用户的距离（米）；由 [nearest] 填。 */
        val distanceM: Double = 0.0
    ) {
        /** 给人看的一行，例如「莲花街校区 · 田径场1（1.2 公里）」。 */
        fun display(): String {
            val where = if (campus.isBlank()) fenceName else campus + " · " + fenceName
            val d = when {
                distanceM < 1000 -> Math.round(distanceM).toString() + " 米"
                else -> String.format(java.util.Locale.ROOT, "%.1f", distanceM / 1000.0) + " 公里"
            }
            return where + "（" + d + "）"
        }
    }

    /** 把服务端那个数组解析成候选列表（顶点不足 3 个的丢掉 —— 那不是个面）。 */
    fun candidates(arr: JSONArray?): List<Candidate> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<Candidate>(arr.length())
        for (i in 0 until arr.length()) {
            val o: JSONObject = arr.optJSONObject(i) ?: continue
            val pts = RunFence.fencePointsOf(o)
            if (pts.size < 3) continue
            var lat = o.optDouble("lat", Double.NaN)
            var lng = o.optDouble("lng", Double.NaN)
            if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) {
                // 服务端没给中心就用顶点平均值 —— 比「当成 0,0」强得多
                lat = pts.sumOf { it.lat } / pts.size
                lng = pts.sumOf { it.lng } / pts.size
            }
            out.add(
                Candidate(
                    fenceCode = o.optString("fenceCode"),
                    fenceName = o.optString("fenceName"),
                    campus = o.optString("subSchoolName"),
                    centerLat = lat,
                    centerLng = lng,
                    points = pts
                )
            )
        }
        return out
    }

    /**
     * 按离 `(lat, lng)` 的球面距离排序，最近的在前。
     *
     * 用户位置拿不到（NaN / 0,0）时**原样返回** —— 不排序、不猜，
     * 调用方自己决定要不要退回第一个。
     */
    fun nearest(
        list: List<Candidate>,
        lat: Double,
        lng: Double
    ): List<Candidate> {
        if (list.isEmpty()) return emptyList()
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return list
        val me = RunTrack.LatLng(lat, lng)
        return list
            .map { c ->
                c.copy(
                    distanceM = RunTrack.haversine(me, RunTrack.LatLng(c.centerLat, c.centerLng))
                )
            }
            .sortedBy { it.distanceM }
    }

    /** 起跑点：围栏第一个顶点（服务端就是这么给的，用它最稳）。 */
    fun startPointOf(c: Candidate): RunTrack.LatLng? = c.points.firstOrNull()
}
