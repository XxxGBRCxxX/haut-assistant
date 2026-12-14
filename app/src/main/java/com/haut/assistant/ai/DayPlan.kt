package com.haut.assistant.ai

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday

/**
 * **某一天的全部课**（2026-12-01 用户要求）。
 *
 * 用户原话：「告诉我明天的课表（读取已有课表数据、判断今天是哪一天、输出今天有什么课）」。
 * [NextClass] 只回「第一节课」，这里回**整天**，按上课时间从早到晚排好。
 *
 * ## 判据（与课表页同一套）
 * - 星期几由调用方给（1=周一 … 7=周日），本文件不读系统时钟 —— 时钟在 [whenDayOf] 里算，
 *   两者分开之后「明天算不算跨周」这种事能单测；
 * - 只看**这一周**上的课（空周次 = 每周，与课表一致）；
 * - 时间取 [TimeEngine] 算出来的真实起止（自定义上课时间也生效）；
 * - 一门课在某天可能有多段，**按开始时间排**，不按课程顺序。
 */
object DayPlan {

    /** 把 `whenText` 说成人话（写进回答开头，省得模型自己再换算一遍）。 */
    fun relLabel(whenText: String): String {
        val k = whenText.trim().lowercase()
        return when {
            k.isEmpty() || k == "today" || k == "今天" -> "今天"
            k == "tomorrow" || k == "明天" -> "明天"
            else -> ""
        }
    }

    /** `whenText` 的取值：today / tomorrow / monday…sunday / 周X / 1…7。 */
    fun whenDayOf(whenText: String, today: Int): Int? {
        val k = whenText.trim().lowercase()
        val base = if (today in 1..7) today else 1
        if (k.isEmpty() || k == "today" || k == "今天") return base
        if (k == "tomorrow" || k == "明天") return base % 7 + 1
        val names = listOf(
            "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"
        )
        names.indexOf(k).let { if (it >= 0) return it + 1 }
        val cn = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        cn.indexOf(k).let { if (it >= 0) return it + 1 }
        cn.indexOf(k.replace("星期", "周")).let { if (it >= 0) return it + 1 }
        val n = k.toIntOrNull()
        if (n != null && n in 1..7) return n
        // 认不出就回 null，让调用方如实说「不知道你说的是哪天」，不猜
        return null
    }

    /** 某天的全部课，按开始时间从早到晚。 */
    fun lessonsOn(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        day: Int
    ): List<NextClass.Lesson> {
        if (day !in 1..7 || !rule.sane) return emptyList()
        val out = ArrayList<NextClass.Lesson>()
        for (c in courses) {
            for (s in c.sections) {
                if (!s.valid || s.day != day) continue
                // 认不出的周次按「会上」算（WeekParser.mayOccur）：漏一课比多列一课贵得多
                if (week > 0 && !WeekParser.mayOccur(s.weeks, week)) continue
                val slot = TimeEngine.buildDay(
                    listOf(
                        TimeEngine.CourseTime(
                            key = c.id.toString() + "#" + s.slotKey,
                            name = c.name,
                            startPeriod = s.startPeriod,
                            endPeriod = s.endPeriod,
                            override = c.override
                        )
                    ),
                    rule
                ).firstOrNull { it.startPeriod == s.startPeriod && it.endPeriod == s.endPeriod } ?: continue
                out.add(
                    NextClass.Lesson(
                        name = c.name,
                        day = s.day,
                        startPeriod = s.startPeriod,
                        endPeriod = s.endPeriod,
                        start = slot.start,
                        end = slot.end,
                        room = s.room.trim(),
                        teacher = s.teacher.trim().ifBlank { c.teacher.trim() }
                    )
                )
            }
        }
        return out.sortedWith(compareBy({ it.start.ifBlank { "99:99" } }, { it.startPeriod }))
    }

    /**
     * 回答那一段话。
     *
     * @param day 1..7
     * @param lessons [lessonsOn] 的结果
     * @param week 当前周（>0 时会写进「按第 N 周算」，让用户知道这份课表是哪一周的）
     */
    fun answer(day: Int, lessons: List<NextClass.Lesson>, week: Int, rel: String = ""): String {
        val weekday = Weekday.of(day)?.label ?: ("第" + day + "天")
        // 用户说「明天」时把「明天（周三）」一起写出来（2026-12-01 模拟器实测）：
        // 只写「周三」的话，模型会自己再换算一次，算错就把对的答案说成「没查到」。
        val label = if (rel.isBlank()) weekday else rel + "（" + weekday + "）"
        val weekNote = if (week > 0) "（按第 " + week + " 周的课表算）" else ""
        if (lessons.isEmpty()) return label + "没有课" + weekNote + "。"
        val sb = StringBuilder()
        sb.append(label).append("一共 ").append(lessons.size).append(" 节").append(weekNote).append("：\n")
        for ((i, l) in lessons.withIndex()) {
            sb.append(i + 1).append(". ").append(l.line())
            if (l.teacher.isNotBlank()) sb.append("，").append(l.teacher).append(" 老师")
            sb.append("\n")
        }
        return sb.toString().trimEnd()
    }
}
