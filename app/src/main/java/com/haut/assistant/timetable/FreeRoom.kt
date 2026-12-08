package com.haut.assistant.timetable

import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course

/**
 * **自习找空教室**（2026-11-30）。
 *
 * ## 数据只来自本机课表，所以口径必须说清
 * 教务没有「空教室查询」接口（`InfoApi` 的目录里没有这一项，实测那十六个页面也没有）。
 * 所以这里做的是**反推**：把你课表里出现过的教室按「这天这几节有没有课」列出来。
 *
 * ⚠️ 这只回答了「**我知道的教室里**哪些这节没人上课」——
 * 它不知道全校有哪些教室，也不知道别的班的课（课表里只有你自己的）。
 * 所以界面上这句话必须原样显示，不能让人以为「列表空了就是全校都空」。
 */
object FreeRoom {

    /** 一段占用。 */
    data class Busy(
        val courseName: String,
        val startPeriod: Int,
        val endPeriod: Int,
        /** 周次原文（空 = 每周）。 */
        val weeks: String
    )

    /** 一间教室在某个时段的状况。 */
    data class RoomStatus(val room: String, val busy: List<Busy>) {
        val free: Boolean get() = busy.isEmpty()
    }

    /** 口径说明（界面上必须显示）。 */
    const val SCOPE_WHY =
        "只按你课表里出现过的教室反推：教务没有空教室查询接口，" +
            "这一页也不知道别的班的课。列表空只说明这些教室这节没你的课，不代表全校都空。"

    /** 课表里出现过的全部教室（去空白、去重、排序）。 */
    fun knownRooms(courses: List<Course>): List<String> =
        courses.flatMap { c -> c.sections.map { it.room.trim() } }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()

    /**
     * 某个时段每间教室的状况。
     *
     * @param week 教学周；`<= 0` 表示不按周次过滤（空周次本来就算每周）
     */
    fun statusAt(
        courses: List<Course>,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        week: Int
    ): List<RoomStatus> {
        if (day !in 1..7 || startPeriod < 1 || endPeriod < startPeriod) return emptyList()
        val map = LinkedHashMap<String, MutableList<Busy>>()
        for (room in knownRooms(courses)) map[room] = ArrayList()
        for (c in courses) {
            for (s in c.sections) {
                val room = s.room.trim()
                if (room.isEmpty() || s.day != day) continue
                // 节次区间要真的交叠才算占用
                if (!(startPeriod <= s.endPeriod && s.startPeriod <= endPeriod)) continue
                // 周次：空 = 每周；不是这一周就不算占用
                if (week > 0 && s.weeks.isNotBlank() && week !in WeekParser.weeks(s.weeks)) continue
                map.getOrPut(room) { ArrayList() }.add(
                    Busy(c.name, s.startPeriod, s.endPeriod, s.weeks)
                )
            }
        }
        return map.map { (room, busy) -> RoomStatus(room, busy) }
    }

    /** 这个时段空着的教室。 */
    fun freeRooms(
        courses: List<Course>,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        week: Int
    ): List<String> = statusAt(courses, day, startPeriod, endPeriod, week)
        .filter { it.free }
        .map { it.room }

    /** 一行：`教三楼305 · 空` / `教三楼305 · 高等数学（3-4 节）`。 */
    fun lineOf(st: RoomStatus): String {
        if (st.free) return st.room + " · 空"
        val who = st.busy.joinToString("、") { it.courseName + "（" + it.startPeriod + "-" + it.endPeriod + " 节）" }
        return st.room + " · " + who
    }

    /** 一句总结：`6 间里 4 间空着`。 */
    fun summary(list: List<RoomStatus>): String {
        if (list.isEmpty()) return "课表里没有教室信息（教务没给教室，或者你还没拉过课表）"
        val free = list.count { it.free }
        return list.size.toString() + " 间里 " + free + " 间空着"
    }
}
