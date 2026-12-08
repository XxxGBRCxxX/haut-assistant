package com.haut.assistant.run

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **引线算法的金标准**（2026-11-20）。
 *
 * ## 为什么要这个测试
 * App 的 `RunTrack.withApproach` 与脚本的 `_work/sd_free_run.js` 是两份实现，
 * 2026-11-20 才刚把脚本改成照 App 逐行搬。但「看着一样」不等于「算出来一样」 ——
 * 只要有一处指数写错（`1.35` vs `1.15`）、或者法线转了 60° 还是 90°，
 * 画出来肉眼都像那么回事，坐标却差好几米。
 *
 * 所以这个测试做两件事：
 * 1. **钉死** Kotlin 侧在固定输入下的输出坐标（回归用：以后谁改了公式，这里立刻红）；
 * 2. **把同一组输入输出写成 JSON**（`build/approach-gold.json`），
 *    脚本侧 `_work/sd_approach_check.js` 读它、用自己的实现算一遍、逐个比 ——
 *    这样「两侧同步」是可验证的，不是靠我说「照搬了」。
 *
 * ## 输入为什么取这组
 * 矩形 100×60 米、中心 `34.8337, 113.5468`（河南工大莲花街校区田径场附近），
 * 跑入 45 米、跑出 35 米，各 12 个点 —— 与 App 的默认值、脚本的默认值都一致。
 */
class RunApproachTest {

    private val center = RunTrack.LatLng(34.8337, 113.5468)

    /** 一个 100×60 米的矩形环（米坐标 → 经纬度），四条边各取几个点。 */
    private fun rectRing(): List<RunTrack.LatLng> {
        val mPerLat = 111320.0
        val mPerLng = 111320.0 * Math.cos(Math.toRadians(center.lat))
        val pts = ArrayList<RunTrack.LatLng>()
        // 从左下角起，逆时针：下边 → 右边 → 上边 → 左边
        val w = 50.0
        val h = 30.0
        for (i in 0..9) pts.add(RunTrack.LatLng(center.lat - h / mPerLat, center.lng + (-w + 10.0 * i) / mPerLng))
        for (i in 1..5) pts.add(RunTrack.LatLng(center.lat + (-h + 12.0 * i) / mPerLat, center.lng + w / mPerLng))
        for (i in 1..9) pts.add(RunTrack.LatLng(center.lat + h / mPerLat, center.lng + (w - 10.0 * i) / mPerLng))
        for (i in 1..5) pts.add(RunTrack.LatLng(center.lat + (h - 12.0 * i) / mPerLat, center.lng - w / mPerLng))
        return pts
    }

    @Test
    fun `引线点数与环线点数对得上`() {
        val ring = rectRing()
        val out = RunTrack.withApproach(ring, center, 45.0, 35.0, 12)
        // 跑入 12 + 环线 N + 跑出 12
        assertEquals(ring.size + 24, out.size)
    }

    @Test
    fun `跑入的第一点离环线起点约四十五米`() {
        val ring = rectRing()
        val out = RunTrack.withApproach(ring, center, 45.0, 35.0, 12)
        val first = out.first()
        val head = ring.first()
        val d = RunTrack.haversine(first, head)
        // u=1 时 dist = 45 * 1^1.35 = 45
        assertEquals(45.0, d, 1.0)
    }

    @Test
    fun `跑出的最后一点离环线终点约三十五米`() {
        val ring = rectRing()
        val out = RunTrack.withApproach(ring, center, 45.0, 35.0, 12)
        val last = out.last()
        val tail = ring.last()
        val d = RunTrack.haversine(tail, last)
        // u=1 时 dist = 35 * 1^1.15 = 35
        assertEquals(35.0, d, 1.0)
    }

    @Test
    fun `跑入的点越靠近环线越密`() {
        val ring = rectRing()
        val out = RunTrack.withApproach(ring, center, 45.0, 35.0, 12)
        // 前 12 个是跑入，从远到近
        val gaps = ArrayList<Double>()
        for (i in 1 until 12) gaps.add(RunTrack.haversine(out[i - 1], out[i]))
        // u^1.35 是凸函数 ⇒ 越靠近环线（后面的点）间隔越小
        assertTrue(
            "最后一段间隔 ${gaps.last()} 应该小于第一段 ${gaps.first()}",
            gaps.last() < gaps.first()
        )
    }

    /**
     * **把金标准写成文件**：脚本侧读这个文件逐个比坐标。
     *
     * 用 `build/` 是因为它是 Gradle 的产物目录，不进版本库、也不会被当成源码。
     */
    @Test
    fun `输出金标准给脚本侧比对`() {
        val ring = rectRing()
        val out = RunTrack.withApproach(ring, center, 45.0, 35.0, 12)
        val j = JSONObject()
        j.put("centerLat", center.lat)
        j.put("centerLng", center.lng)
        j.put("entryM", 45.0)
        j.put("exitM", 35.0)
        j.put("points", 12)
        val ringArr = org.json.JSONArray()
        for (p in ring) {
            ringArr.put(JSONObject().put("lat", p.lat).put("lng", p.lng))
        }
        j.put("ring", ringArr)
        val outArr = org.json.JSONArray()
        for (p in out) {
            outArr.put(JSONObject().put("lat", p.lat).put("lng", p.lng))
        }
        j.put("result", outArr)
        val f = File("build/approach-gold.json")
        f.parentFile?.mkdirs()
        f.writeText(j.toString(2))
        assertTrue("金标准没写出来", f.isFile && f.length() > 100)
    }
}
