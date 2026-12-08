package com.haut.assistant.xxt

import org.json.JSONArray
import org.json.JSONObject

/**
 * 快捷定位点（2026-11-08 用户要求）：
 * 「定位签到弹出前台要求手动输出经纬度，同时支持用户保存/记录/修改快捷经纬度，
 *  点击后记录手机当前经纬度，并且支持设置备注」。
 *
 * ## 为什么要它
 * 学习通的定位签到只认请求里的 `latitude` / `longitude` / `address` 三个参数，
 * 跟手机真实在哪无关 —— 但**每次手输六位小数**既慢又容易打错。把常用的几个点存下来，
 * 以后一点就填好；需要时也能一键「记录当前位置」把当前 GPS 存成新点。
 *
 * ## 存哪儿
 * `filesDir/xxt_places.json`（一个账号一份，见 [QuickPlaces.fileNameOf]）。
 * 坐标按**字符串**存（签到接口要的就是字符串，4–6 位小数），不做浮点往返 —— 浮点会带出
 * `113.54999999999999` 这种尾巴，那个字符串直接发给服务端会很难看。
 */
data class QuickPlace(
    val id: String,
    /** 名字，界面上那一行显示的就是它（如「莲4号教学楼 303」）。 */
    val label: String,
    val lat: String,
    val lng: String,
    /** 备注：给「这个点是干什么的」留一句话，签到时不发出去。 */
    val note: String = "",
    /** 记录时刻（毫秒）。列表按它倒序 —— 最近用的在最上面。 */
    val createdAt: Long = 0L
) {
    /** 「34.8300, 113.5500」，列表里那一行小字。 */
    val coordText: String get() = lat + ", " + lng

    /** 界面上第二行：坐标 + 备注（备注为空就只有坐标）。 */
    val subtitle: String get() = if (note.isBlank()) coordText else coordText + " · " + note
}

object QuickPlaces {

    /** 一个账号一份文件。 */
    fun fileNameOf(accountId: Long): String = "xxt_places_$accountId.json"

    /** 最多存多少个（防手滑存一堆；超出时丢最旧的）。 */
    const val MAX = 30

    fun parse(json: String): List<QuickPlace> {
        if (json.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<QuickPlace>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optString("lat").trim()
            val lng = o.optString("lng").trim()
            // 坐标不像坐标的整条丢掉：宁可少一个点，也不要一个点上去就签到失败
            if (!looksLikeCoord(lat, 90.0) || !looksLikeCoord(lng, 180.0)) continue
            out.add(
                QuickPlace(
                    id = o.optString("id").ifBlank { "p" + i },
                    label = o.optString("label").ifBlank { "未命名地点" },
                    lat = lat,
                    lng = lng,
                    note = o.optString("note"),
                    createdAt = o.optLong("createdAt", 0L)
                )
            )
        }
        return out.sortedByDescending { it.createdAt }
    }

    fun encode(list: List<QuickPlace>): String {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("label", p.label)
                    .put("lat", p.lat)
                    .put("lng", p.lng)
                    .put("note", p.note)
                    .put("createdAt", p.createdAt)
            )
        }
        return arr.toString()
    }

    /** 新增（同 id 就替换，绝不产生两份同 id 的记录）。 */
    fun upsert(list: List<QuickPlace>, place: QuickPlace): List<QuickPlace> {
        val next = list.filter { it.id != place.id } + place
        return trim(next)
    }

    fun remove(list: List<QuickPlace>, id: String): List<QuickPlace> = list.filter { it.id != id }

    fun find(list: List<QuickPlace>, id: String): QuickPlace? = list.firstOrNull { it.id == id }

    /** 名字去重：同名的加 ` (2)`、` (3)`… —— 两个「图书馆」谁也认不出是哪个。 */
    fun uniqueLabel(list: List<QuickPlace>, wanted: String): String {
        val base = wanted.trim().ifBlank { "未命名地点" }
        if (list.none { it.label == base }) return base
        var i = 2
        while (i < 1000) {
            val candidate = base + " (" + i + ")"
            if (list.none { it.label == candidate }) return candidate
            i++
        }
        return base
    }

    /** 超出 [MAX] 时丢最旧的。 */
    private fun trim(list: List<QuickPlace>): List<QuickPlace> =
        list.sortedByDescending { it.createdAt }.take(MAX)

    /**
     * 把一次定位结果变成快捷点。
     *
     * 坐标取 **6 位小数**（与签到接口里 `lat` / `lng` 的写法一致，`String.format` 用 ROOT，
     * 免得某些地区的逗号小数点在请求里变成非法字符）。
     */
    fun fromLocation(
        id: String,
        label: String,
        lat: Double,
        lng: Double,
        note: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): QuickPlace = QuickPlace(
        id = id,
        label = label.trim().ifBlank { "未命名地点" },
        lat = String.format(java.util.Locale.ROOT, "%.6f", lat),
        lng = String.format(java.util.Locale.ROOT, "%.6f", lng),
        note = note.trim(),
        createdAt = nowMs
    )

    /** 手输的坐标能不能用（数字 + 在范围内 + 不是 0,0）。 */
    fun valid(lat: String, lng: String): Boolean {
        val la = lat.trim().toDoubleOrNull() ?: return false
        val ln = lng.trim().toDoubleOrNull() ?: return false
        if (la == 0.0 && ln == 0.0) return false          // 0,0 是「没定位到」的典型值，不能当签到点
        return la in -90.0..90.0 && ln in -180.0..180.0
    }

    /** 手输坐标的一句人话提示（空串 = 没问题）。 */
    fun problem(lat: String, lng: String): String {
        val la = lat.trim().toDoubleOrNull()
        val ln = lng.trim().toDoubleOrNull()
        return when {
            lat.isBlank() || lng.isBlank() -> "经纬度都要填"
            la == null || ln == null -> "经纬度要填数字（只写小数，不带度分秒）"
            la == 0.0 && ln == 0.0 -> "0, 0 是「没定位到」的值，不能拿去签到"
            la !in -90.0..90.0 -> "纬度要在 -90 到 90 之间"
            ln !in -180.0..180.0 -> "经度要在 -180 到 180 之间"
            else -> ""
        }
    }

    private fun looksLikeCoord(text: String, limit: Double): Boolean {
        val v = text.toDoubleOrNull() ?: return false
        if (v == 0.0) return false
        return v > -limit && v < limit
    }
}
