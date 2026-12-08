package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 请求体的集合包装（`run/SdJson.kt`）。
 *
 * 这一条是 2026-10-27 真机事故的直接产物：自由跑完赛把 `List<Map>` 直接塞进 `JSONObject.put`，
 * Android 的 `put` **不包装集合**，序列化出来是 `[{index=1, lat=34.74…}]`（Map.toString()），
 * 服务端一律回 1002「参数不合法」。下面的用例钉住「必须是真 JSON」。
 */
class SdJsonTest {

    @Test
    fun `Map 与 List 转出来是真 JSON，不是 toString`() {
        val pois = listOf(
            linkedMapOf<String, Any?>(
                "index" to 1, "lat" to 34.7403, "lng" to 113.6248,
                "accuracy" to 3.5, "state" to 1
            ),
            linkedMapOf<String, Any?>(
                "index" to 2, "lat" to 34.7404, "lng" to 113.6249,
                "accuracy" to 3.6, "state" to 1
            )
        )
        val body = JSONObject().apply { put("pois", jsonSafe(pois)) }
        val text = body.toString()

        // 1. 绝不能出现 Map.toString() 那种「=」连接
        assertFalse("数组里还是 Map.toString()：" + text, text.contains("index=1"))
        assertFalse("数组里还是 Map.toString()：" + text, text.contains("lat=34"))

        // 2. 必须能被 org.json 解回来，且元素是对象、字段是数字
        val back = JSONObject(text)
        val arr = back.getJSONArray("pois")
        assertEquals(2, arr.length())
        val first = arr.getJSONObject(0)
        assertEquals(1, first.getInt("index"))
        assertEquals(34.7403, first.getDouble("lat"), 1e-9)
        assertEquals(1, first.getInt("state"))
    }

    @Test
    fun `普通标量原样通过`() {
        assertEquals("750", jsonSafe("750"))
        assertEquals(750, jsonSafe(750))
        assertEquals(2.5, jsonSafe(2.5))
        assertEquals(true, jsonSafe(true))
        assertEquals(JSONObject.NULL, jsonSafe(null))
    }

    @Test
    fun `嵌套一层也能转`() {
        val nested = linkedMapOf<String, Any?>(
            "outer" to listOf(linkedMapOf<String, Any?>("a" to 1, "b" to listOf(1, 2, 3)))
        )
        val json = JSONObject().apply { for ((k, v) in nested) put(k, jsonSafe(v)) }
        val arr = JSONObject(json.toString()).getJSONArray("outer")
        val inner = arr.getJSONObject(0)
        assertEquals(1, inner.getInt("a"))
        assertEquals(3, inner.getJSONArray("b").length())
    }

    @Test
    fun `IntArray 也当数组发（abnormalCodes 那种写法）`() {
        val body = JSONObject().apply { put("abnormalCodes", jsonSafe(intArrayOf(7001))) }
        val arr = JSONObject(body.toString()).getJSONArray("abnormalCodes")
        assertEquals(1, arr.length())
        assertEquals(7001, arr.getInt(0))
    }

    @Test
    fun `自由跑完赛的完整体能原样往返`() {
        // 与 SdApi.finishFreeRun 同形：三个数字 + 三个数组
        val payload = linkedMapOf<String, Any?>(
            "runRecordCode" to "26102717362968974",
            "distance" to 750,
            "duration" to 259,
            "totalStep" to 614,
            "stepInterval" to 60,
            "paceInterval" to 50,
            "status" to 2,
            "pois" to listOf(linkedMapOf<String, Any?>("index" to 1, "lat" to 34.74, "lng" to 113.62)),
            "stepList" to listOf(linkedMapOf<String, Any?>("index" to 0, "step" to 600)),
            "paceList" to listOf(linkedMapOf<String, Any?>("index" to 1, "distance" to 750))
        )
        val body = JSONObject()
        for ((k, v) in payload) body.put(k, jsonSafe(v))
        val text = body.toString()
        assertTrue("distance 应该是数字而不是字符串：" + text, text.contains("\"distance\":750"))
        val back = JSONObject(text)
        assertEquals(750, back.getInt("distance"))
        assertEquals(259, back.getInt("duration"))
        assertEquals(614, back.getInt("totalStep"))
        val pois = back.getJSONArray("pois")
        assertEquals(1, pois.getJSONObject(0).getInt("index"))
        // 数组元素的键必须能被 JSONObject 取到（Map.toString() 时就取不到）
        assertTrue(pois.getJSONObject(0).has("lat"))
    }
}
