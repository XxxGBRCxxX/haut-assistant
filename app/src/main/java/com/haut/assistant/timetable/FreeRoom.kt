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
        val weeks: String,
        /**
         * 这一段是**因为周次认不出**才算进来的（2026-12-14）。
         *
         * 旧实现把「周次认不出」当成「这一周不上」，于是教室被说成空着 ——
         * 学生推门进去撞一屋子人。现在反过来：认不出就按**有课**算，
         * 但必须在界面上说清这是「不敢说空」，不是「确实有课」。
         */
        val weeksUnknown: Boolean = false
    )

    /** 一间教室在某个时段的状况。 */
    data class RoomStatus(val room: String, val busy: List<Busy>) {
        /** 有课（或者说不清）。注意：真正「空」只有 [free] 为真的时候。 */
        val free: Boolean get() = busy.isEmpty()

        /** 里面有没有「周次认不出、按有课算」的那几段。 */
        val unsure: Boolean get() = busy.any { it.weeksUnknown }
    }

    /** 口径说明（界面上必须显示）。 */
    const val SCOPE_WHY =
        "只按你课表里出现过的教室反推：教务没有空教室查询接口，" +
            "这一页也不知道别的班的课。列表空只说明这些教室这节没你的课，不代表全校都空。" +
            "周次写得认不出的课按「有课」算 —— 宁可少报一间空的，也不让你推门撞上一屋子人。"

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
                // 周次三态：不上就跳过；认不出**不许**跳过（旧实现在这里把教室说成空的）
                var unknown = false
                when (WeekParser.fit(s.weeks, week)) {
                    WeekParser.Fit.NO -> continue
                    WeekParser.Fit.UNKNOWN -> unknown = true
                    WeekParser.Fit.YES -> Unit
                }
                map.getOrPut(room) { ArrayList() }.add(
                    Busy(c.name, s.startPeriod, s.endPeriod, s.weeks, unknown)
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
        val who = st.busy.joinToString("、") { b ->
            b.courseName + "（" + b.startPeriod + "-" + b.endPeriod + " 节" +
                (if (b.weeksUnknown) "，周次认不出，按有课算" else "") + "）"
        }
        return st.room + " · " + who
    }

    /**
     * 一句总结：`6 间里 4 间空着`。
     *
     * 「周次认不出」的那几间单独数出来说一句 —— 它们既不在「空」里，也不该让人
     * 以为是「确实有人上课」。**这两个数加起来不必等于总数**，因为一门课两种都不是。
     */
    fun summary(list: List<RoomStatus>): String {
        if (list.isEmpty()) return "课表里没有教室信息（教务没给教室，或者你还没拉过课表）"
        val free = list.count { it.free }
        val unsure = list.count { it.unsure }
        val base = list.size.toString() + " 间里 " + free + " 间空着"
        if (unsure == 0) return base
        return base + "；另有 " + unsure + " 间周次认不出，按有课算（不敢说它空）"
    }
}
