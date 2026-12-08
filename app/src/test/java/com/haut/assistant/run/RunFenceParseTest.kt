package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 围栏回包解析的测试。
 *
 * 这些字段名是从网页端（`07-shandong-run/lib/fence.js`）实测抄过来的：
 * **不同版本叫法不一样**，认错一个就拉不到围栏，而拉不到围栏时
 * 用户看到的只是「没拉到」—— 很难从界面判断是字段名变了还是真没围栏。
 */
class RunFenceParseTest {

    private fun p(lat: Double, lng: Double) = RunTrack.LatLng(lat, lng)

    /** 一个 100m 见方的围栏，顶点是 `[lng, lat]` 数组形态。 */
    private fun squareArray(): JSONArray {
        val a = JSONArray()
        a.put(JSONArray().put(113.5500).put(34.8300))
        a.put(JSONArray().put(113.5510).put(34.8300))
        a.put(JSONArray().put(113.5510).put(34.8309))
        a.put(JSONArray().put(113.5500).put(34.8309))
        return a
    }

    /** 同一个围栏，顶点是对象形态。 */
    private fun squareObjects(): JSONArray {
        val a = JSONArray()
        a.put(JSONObject().put("lat", 34.8300).put("lng", 113.5500))
        a.put(JSONObject().put("lat", 34.8300).put("lng", 113.5510))
        a.put(JSONObject().put("lat", 34.8309).put("lng", 113.5510))
        a.put(JSONObject().put("lat", 34.8309).put("lng", 113.5500))
        return a
    }

    // ── 顶点形态 ──

    @Test
    fun fencePointsOf_arrayForm_lngComesFirst() {
        val o = JSONObject().put("fenceList", squareArray())
        val pts = RunFence.fencePointsOf(o)
        assertEquals(4, pts.size)
        // 第一个点是 (34.83, 113.55) —— 顺序搞反会得到 (113.55, 34.83) 这种离谱坐标
        assertEquals(34.8300, pts[0].lat, 0.00001)
        assertEquals(113.5500, pts[0].lng, 0.00001)
    }

    @Test
    fun fencePointsOf_objectForm_readsLatLng() {
        val o = JSONObject().put("fenceList", squareObjects())
        val pts = RunFence.fencePointsOf(o)
        assertEquals(4, pts.size)
        assertEquals(34.8300, pts[0].lat, 0.00001)
    }

    @Test
    fun fencePointsOf_objectForm_acceptsLatitudeLongitude() {
        val a = JSONArray()
        a.put(JSONObject().put("latitude", 34.8300).put("longitude", 113.5500))
        a.put(JSONObject().put("latitude", 34.8300).put("longitude", 113.5510))
        a.put(JSONObject().put("latitude", 34.8309).put("longitude", 113.5510))
        val pts = RunFence.fencePointsOf(JSONObject().put("points", a))
        assertEquals(3, pts.size)
        assertEquals(34.8300, pts[0].lat, 0.00001)
    }

    @Test
    fun fencePointsOf_objectForm_acceptsXY() {
        val a = JSONArray()
        a.put(JSONObject().put("x", 113.5500).put("y", 34.8300))
        a.put(JSONObject().put("x", 113.5510).put("y", 34.8300))
        a.put(JSONObject().put("x", 113.5510).put("y", 34.8309))
        val pts = RunFence.fencePointsOf(JSONObject().put("polygon", a))
        assertEquals(3, pts.size)
        assertEquals(34.8300, pts[0].lat, 0.00001)
    }

    // ── 字段名兼容 ──

    @Test
    fun fencePointsOf_acceptsAllFiveFieldNames() {
        for (key in arrayOf("fenceList", "fencePoints", "points", "polygon", "areaList")) {
            val o = JSONObject().put(key, squareArray())
            val pts = RunFence.fencePointsOf(o)
            assertEquals("字段名 $key 应被认出来", 4, pts.size)
        }
    }

    @Test
    fun fencePointsOf_unknownFieldName_returnsEmpty() {
        val o = JSONObject().put("someWeirdField", squareArray())
        assertTrue("认不出的字段名应回空表，不能猜", RunFence.fencePointsOf(o).isEmpty())
    }

    @Test
    fun fencePointsOf_null_returnsEmpty() {
        assertTrue(RunFence.fencePointsOf(null).isEmpty())
    }

    @Test
    fun fencePointsOf_emptyObject_returnsEmpty() {
        assertTrue(RunFence.fencePointsOf(JSONObject()).isEmpty())
    }

    // ── cleanPolygon ──

    @Test
    fun cleanPolygon_tooFewPoints_returnsEmpty() {
        assertTrue(RunFence.cleanPolygon(listOf(p(34.83, 113.55), p(34.84, 113.56))).isEmpty())
    }

    @Test
    fun cleanPolygon_dropsDuplicateNeighbours() {
        val dup = listOf(
            p(34.8300, 113.5500),
            p(34.8300, 113.5500),   // 重复
            p(34.8300, 113.5510),
            p(34.8309, 113.5510),
            p(34.8309, 113.5500)
        )
        assertEquals(4, RunFence.cleanPolygon(dup).size)
    }

    @Test
    fun cleanPolygon_dropsClosingDuplicateVertex() {
        // 有些版本会把起点又写一遍在末尾
        val closed = listOf(
            p(34.8300, 113.5500),
            p(34.8300, 113.5510),
            p(34.8309, 113.5510),
            p(34.8309, 113.5500),
            p(34.8300, 113.5500)    // 跟首点重合
        )
        val out = RunFence.cleanPolygon(closed)
        assertEquals("末尾重复点应去掉", 4, out.size)
        assertFalse(
            "去重后首尾不该重合",
            RunFence.haversine(
                out.first().lat, out.first().lng, out.last().lat, out.last().lng
            ) < 0.5
        )
    }

    // ── 容差判定 ──

    @Test
    fun pointInPolygonTol_centerIsInside() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        assertTrue(RunFence.pointInPolygonTol(34.83045, 113.5505, poly))
    }

    @Test
    fun pointInPolygonTol_vertexExactlyOnBoundary_isInside() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        // 射线法对「正好在边上」的点结果不确定，容差判定必须把它算在内
        assertTrue(
            "顶点压在边界上要算在内（否则用户站在围栏边就判出界）",
            RunFence.pointInPolygonTol(34.8300, 113.5505, poly)
        )
    }

    @Test
    fun pointInPolygonTol_slightlyOutsideWithinTolerance_isInside() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        // 边界外约 1 米（纬度差 0.000009 ≈ 1 米）
        assertTrue(RunFence.pointInPolygonTol(34.829991, 113.5505, poly, tolM = 2.0))
    }

    @Test
    fun pointInPolygonTol_farOutside_isOutside() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        assertFalse(RunFence.pointInPolygonTol(34.8400, 113.5505, poly))
    }

    @Test
    fun pointInPolygonTol_zeroTolerance_behavesLikeStrict() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        // 容差 0 时，外面 1 米的点应判在外
        assertFalse(RunFence.pointInPolygonTol(34.829991, 113.5505, poly, tolM = 0.0))
    }

    // ── 解析出来的围栏本身要合理 ──

    @Test
    fun parsedFence_hasReasonableSize() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        val per = RunFence.perimeter(poly)
        // 91.4m × 2 + 99.8m × 2 ≈ 382 米
        assertTrue("周长应约 382 米，实际 $per", per in 370.0..395.0)
        assertEquals(4, poly.size)
    }

    @Test
    fun parsedFence_areaIsReasonable() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        val a = RunFence.area(poly)
        // 91.4 × 99.8 ≈ 9122
        assertTrue("面积应约 9100 平方米，实际 $a", a in 8900.0..9400.0)
    }

    @Test
    fun makeCheckpoints_fromParsedFence_allInside() {
        val poly = RunFence.fencePointsOf(JSONObject().put("fenceList", squareArray()))
        val cps = RunFence.makeCheckpoints(poly, count = 4, insetM = 12.0)
        assertEquals(4, cps.size)
        for (q in cps) {
            assertTrue(
                "按真实围栏算出的打卡点必须在围栏内：$q",
                RunFence.pointInPolygonTol(q.lat, q.lng, poly, tolM = 1.0)
            )
        }
    }
}
