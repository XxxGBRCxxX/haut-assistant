package com.haut.assistant.run

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **环线本体的金标准**（2026-11-20）。
 *
 * ## 与 [RunApproachTest] 的分工
 * 那个管「跑入跑出那两截斜线」，这个管「环线本身怎么铺」。
 * 2026-11-20 先把引线同步了（53 个点差值为零），但环线还是两套算法：
 *   - App：`stadiumInFence` —— 从围栏包围盒算半径与直道，**迭代 14 次**直到整圈都落在围栏内；
 *   - 脚本：`sd_free_run.js` 的 `buildOval` —— 椭圆近似 + 事后迭代校正总距离。
 * 同一块操场，两边铺出来的形状不一样，交上去的轨迹自然不一样。
 *
 * ## 这个测试干什么
 * 1. 固定一组围栏输入，把 `stadiumInFence` 的输出坐标**写进 `build/ring-gold.json`**；
 * 2. 断言几条能肉眼验证的性质（点数、闭合、都在围栏内、不是一条直线）。
 *
 * 脚本侧 `_work/sd_ring_check.js` 读那份 JSON、用同样的算法算一遍、逐点比。
 */
class RunRingTest {

    /**
     * 一块 **东西 129 米 × 南北 217 米** 的围栏 —— 就是河南工大莲花街校区田径场的实测跨度
     * （2026-11-20 从 `school/querySchoolFences` 拉的：`lat 34.832596..34.834547`、
     * `lng 113.546152..113.547568`）。
     *
     * **方向不能搞反**：跑道的两个半圆吃的是「东西」那一维，直道吃「南北」。
     * 第一版我按 200×130 写，结果 `radius = 100 - 8 = 92` 已经超过南北半高 65，
     * 迭代 14 次缩到 52 时 `straight = 130 - 104 = 26` 又跌破下限，`stadiumInFence`
     * 直接回空表 —— 四个断言一起红。用真实的 129×217 才对得上。
     */
    private fun rectFence(): List<RunTrack.LatLng> {
        val cLat = 34.8337
        val cLng = 113.5468
        val mPerLat = 111320.0
        val mPerLng = 111320.0 * Math.cos(Math.toRadians(cLat))
        // 半宽 64.5 米（东西）、半高 108.5 米（南北）
        val halfW = 64.5
        val halfH = 108.5
        return listOf(
            RunTrack.LatLng(cLat - halfH / mPerLat, cLng - halfW / mPerLng),
            RunTrack.LatLng(cLat - halfH / mPerLat, cLng + halfW / mPerLng),
            RunTrack.LatLng(cLat - halfH / 2 / mPerLat, cLng + halfW / mPerLng),
            RunTrack.LatLng(cLat + halfH / mPerLat, cLng + halfW / mPerLng),
            RunTrack.LatLng(cLat + halfH / mPerLat, cLng - halfW / mPerLng),
            RunTrack.LatLng(cLat + halfH / 2 / mPerLat, cLng - halfW / mPerLng),
            RunTrack.LatLng(cLat, cLng - halfW / mPerLng)
        )
    }

    private val insetM = 8.0
    private val points = 120

    @Test
    fun `环线点数与请求一致`() {
        val ring = RunTrack.stadiumInFence(rectFence(), insetM, points, entryM = 0.0, exitM = 0.0)
        assertEquals(points, ring.size)
    }

    @Test
    fun `环线每个点都在围栏内`() {
        val fence = rectFence()
        val ring = RunTrack.stadiumInFence(fence, insetM, points, entryM = 0.0, exitM = 0.0)
        assertTrue(ring.isNotEmpty())
        val outside = ring.count { !RunFence.pointInPolygon(it.lat, it.lng, fence) }
        assertEquals("有 $outside 个点跑到围栏外了", 0, outside)
    }

    @Test
    fun `环线不是一个点也不是一条直线`() {
        val ring = RunTrack.stadiumInFence(rectFence(), insetM, points, entryM = 0.0, exitM = 0.0)
        var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE; var maxLng = -Double.MAX_VALUE
        for (p in ring) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lng < minLng) minLng = p.lng
            if (p.lng > maxLng) maxLng = p.lng
        }
        // 两个方向都要铺开（跑道是长条，不是一条线）
        assertTrue("南北跨度太小", (maxLat - minLat) * 111320.0 > 20.0)
        assertTrue("东西跨度太小", (maxLng - minLng) * 111320.0 * 0.82 > 20.0)
    }

    @Test
    fun `周长在四百米量级`() {
        val ring = RunTrack.stadiumInFence(rectFence(), insetM, points, entryM = 0.0, exitM = 0.0)
        val per = RunFence.perimeter(ring)
        // 129×217 的场地内缩 8 米后：半径约 56.5、直道约 104，
        // 一圈 = 2×104 + 2π×56.5 ≈ 563 米。
        // 比标准 400 米场大是正常的 —— 这是「整块围栏内铺满」，不是标准跑道。
        assertTrue("周长 $per 米不像操场", per in 300.0..650.0)
    }

    @Test
    fun `围栏太小时回空表`() {
        // 三个点挤在几米内，内缩 8 米后没有可用半径
        val cLat = 34.8337
        val cLng = 113.5468
        val tiny = listOf(
            RunTrack.LatLng(cLat, cLng),
            RunTrack.LatLng(cLat + 0.00001, cLng),
            RunTrack.LatLng(cLat, cLng + 0.00001)
        )
        val ring = RunTrack.stadiumInFence(tiny, 8.0, 120, entryM = 0.0, exitM = 0.0)
        assertTrue("这么小的围栏不该铺出环线", ring.isEmpty())
    }

    /** 把金标准写出来给脚本侧比对。 */
    @Test
    fun `输出环线金标准给脚本侧比对`() {
        val fence = rectFence()
        val ring = RunTrack.stadiumInFence(fence, insetM, points, entryM = 0.0, exitM = 0.0)
        val j = JSONObject()
        j.put("insetM", insetM)
        j.put("points", points)
        val fArr = org.json.JSONArray()
        for (p in fence) fArr.put(JSONObject().put("lat", p.lat).put("lng", p.lng))
        j.put("fence", fArr)
        val rArr = org.json.JSONArray()
        for (p in ring) rArr.put(JSONObject().put("lat", p.lat).put("lng", p.lng))
        j.put("result", rArr)
        val f = File("build/ring-gold.json")
        f.parentFile?.mkdirs()
        f.writeText(j.toString(2))
        assertTrue("金标准没写出来", f.isFile && f.length() > 100)
    }
}
