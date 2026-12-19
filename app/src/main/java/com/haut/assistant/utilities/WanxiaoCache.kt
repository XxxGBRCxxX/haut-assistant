package com.haut.assistant.utilities

import com.haut.assistant.net.api.WanxiaoApi
import org.json.JSONArray
import org.json.JSONObject

/** 水电只读数据的本地缓存编解码；缓存文件由 [com.haut.assistant.data.HourlyCache] 管理。 */
object WanxiaoCache {
    fun roomsKey(sid: String): String = "wanxiao_rooms_$sid"
    fun waterKey(sid: String, verify: String): String = "wanxiao_water_${sid}_$verify"

    fun encodeRooms(rooms: List<WanxiaoApi.Room>): String {
        val arr = JSONArray()
        for (r in rooms) {
            arr.put(JSONObject().put("name", r.name).put("verify", r.verify).put("odd", r.odd).put("use", r.use))
        }
        return arr.toString()
    }

    fun decodeRooms(text: String): List<WanxiaoApi.Room>? = runCatching {
        val arr = JSONArray(text)
        val out = ArrayList<WanxiaoApi.Room>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val verify = o.optString("verify")
            if (verify.isBlank()) continue
            out.add(WanxiaoApi.Room(o.optString("name").ifBlank { verify }, verify, o.optString("odd"), o.optString("use")))
        }
        out
    }.getOrNull()

    fun encodeWater(w: WanxiaoApi.Water): String {
        val o = JSONObject()
            .put("room", w.room).put("verify", w.verify).put("device", w.device)
            .put("remainKwh", w.remainKwh ?: JSONObject.NULL)
            .put("todayKwh", w.todayKwh ?: JSONObject.NULL)
            .put("price", w.price)
            .put("boughtKwh", w.boughtKwh ?: JSONObject.NULL)
            .put("accode", w.accode).put("ecardAcc", w.ecardAcc)
        o.put("week", pairs(w.week))
        o.put("month", pairs(w.month))
        return o.toString()
    }

    fun decodeWater(text: String): WanxiaoApi.Water? = runCatching {
        val o = JSONObject(text)
        WanxiaoApi.Water(
            room = o.optString("room"),
            verify = o.optString("verify"),
            device = o.optString("device"),
            remainKwh = dbl(o, "remainKwh"),
            todayKwh = dbl(o, "todayKwh"),
            price = o.optString("price"),
            boughtKwh = dbl(o, "boughtKwh"),
            week = readPairs(o.optJSONArray("week")),
            month = readPairs(o.optJSONArray("month")),
            accode = o.optString("accode"),
            ecardAcc = o.optString("ecardAcc")
        )
    }.getOrNull()

    private fun pairs(list: List<Pair<String, String>>): JSONArray {
        val arr = JSONArray()
        for ((a, b) in list) arr.put(JSONArray().put(a).put(b))
        return arr
    }

    private fun readPairs(arr: JSONArray?): List<Pair<String, String>> {
        if (arr == null) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONArray(i) ?: continue
            out.add(p.optString(0) to p.optString(1))
        }
        return out
    }

    private fun dbl(o: JSONObject, key: String): Double? =
        if (!o.has(key) || o.isNull(key)) null else runCatching { o.getDouble(key) }.getOrNull()
}
