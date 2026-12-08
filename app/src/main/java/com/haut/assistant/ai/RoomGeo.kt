package com.haut.assistant.ai

import com.haut.assistant.data.prefs.Prefs
import android.content.Context

/**
 * **教室 → 经纬度**（2026-12-02 用户要求「高数在 4136，AI 确定 4136 经纬度后签到」）。
 *
 * ## 为什么需要用户先教一次
 * 学校没有公开的「教室号 → 坐标」表，本机也不能凭空算 —— 4136 在四号楼三层还是四层，
 * 只有走过的人知道。**编一个坐标去签到，结果就是「不在签到范围」**，还查不出为什么。
 * 所以这里存一张**用户/老师傅维护的小表**：第一次说「4136 是 34.83,113.55」，
 * 以后同一间教室直接用。
 *
 * ## 存法
 * 偏好里一行一间：`房间\u0001纬度\u0001经度\u0001备注`。认不出的行直接丢（不猜）。
 * 纯逻辑（除读写偏好外零 android 依赖），单测钉着。
 */
object RoomGeo {

    /** 一条坐标。 */
    data class Spot(val room: String, val lat: Double, val lng: Double, val note: String = "") {
        /** 一句话：`4136（四号楼 3 层）· 34.83012, 113.55031`。 */
        val line: String
            get() = room + (if (note.isBlank()) "" else "（" + note + "）") + " · " +
                String.format(java.util.Locale.US, "%.5f, %.5f", lat, lng)
    }

    /** 最多记多少间（够整学期用；再多偏好文件会很脏）。 */
    const val MAX = 60

    fun encode(list: List<Spot>): String = list.take(MAX).joinToString("\n") { s ->
        s.room.replace("\u0001", " ") + "\u0001" + s.lat + "\u0001" + s.lng + "\u0001" +
            s.note.replace("\u0001", " ").replace("\n", " ")
    }

    fun decode(raw: String): List<Spot> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Spot>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val f = line.split("\u0001")
            if (f.size < 3) continue
            val room = f[0].trim()
            val lat = f[1].toDoubleOrNull()
            val lng = f[2].toDoubleOrNull()
            if (room.isEmpty() || lat == null || lng == null) continue
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) continue
            out.add(Spot(room, lat, lng, f.getOrElse(3) { "" }.trim()))
        }
        return out.take(MAX)
    }

    /** 同一间教室覆盖，不冒第二条。 */
    fun upsert(list: List<Spot>, spot: Spot): List<Spot> {
        val without = list.filter { it.room != spot.room }
        return (without + spot).takeLast(MAX)
    }

    /**
     * 找一间：先精确、再「包含」。
     *
     * 用户说「4136 教室」「4136（高数）」都要能命中 `4136`；反过来表里写
     * 「四号楼4136」也要能被「4136」找到。两边都做包含匹配，取最短的那个。
     */
    fun find(list: List<Spot>, room: String): Spot? {
        val q = room.trim()
        if (q.isEmpty()) return null
        list.firstOrNull { it.room == q }?.let { return it }
        return list.filter { it.room.contains(q) || q.contains(it.room) }
            .minByOrNull { it.room.length }
    }

    // ── 读写偏好（薄薄一层） ──

    fun load(ctx: Context): List<Spot> = decode(Prefs.roomGeo(ctx))

    fun save(ctx: Context, list: List<Spot>) = Prefs.setRoomGeo(ctx, encode(list))

    fun put(ctx: Context, spot: Spot): List<Spot> {
        val next = upsert(load(ctx), spot)
        save(ctx, next)
        return next
    }
}
