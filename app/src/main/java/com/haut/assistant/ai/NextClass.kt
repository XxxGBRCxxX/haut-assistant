package com.haut.assistant.ai

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday

/**
 * **下一节课 / 明天第一节课**（2026-11-30 用户要求）。
 *
 * 用户原话：「支持询问明天第一节课是什么，直接返回明天第一节课程（如高等数学B 几点到几点 在xx上）」。
 *
 * ## 判据
 * - 只看**这一周**上的课（空周次 = 每周，与课表一致）；
 * - 「今天下一节」= 今天还没开始的那些里最早的一节；
 * - 「明天第一节课」= 目标日期最早开始的那一节；
 * - 一门课在某天可能有多段（周一 1-2 节 + 5-6 节），**按节次先后算**，不按课程顺序。
 *
 * 时间取 [TimeEngine] 算出来的真实起止（与课表页同源），所以自定义上课时间也生效。
 */
object NextClass {

    /** 一节课。 */
    data class Lesson(
        val name: String,
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val start: String,
        val end: String,
        val room: String,
        val teacher: String
    ) {
        val dayLabel: String get() = Weekday.of(day)?.label ?: ("第" + day + "天")

        /** 一句话：`高等数学B 08:30 到 10:05，在教三楼305 上`。 */
        fun line(): String {
            val sb = StringBuilder(name)
            if (start.isNotBlank() && end.isNotBlank()) sb.append(" ").append(start).append(" 到 ").append(end)
            else sb.append(" 第 ").append(startPeriod).append("-").append(endPeriod).append(" 节")
            if (room.isNotBlank()) sb.append("，在").append(room).append(" 上")
            else sb.append("（教室教务没给）")
            return sb.toString()
        }
    }

    /**
     * 某天的最早一节。
     *
     * @param day 1..7；[afterPeriod] 给了就只算「节次大于它」的（用来跳过今天已上过的）
     */
    fun firstOn(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        day: Int,
        afterPeriod: Int = 0
    ): Lesson? {
        if (day !in 1..7 || !rule.sane) return null
        val out = ArrayList<Lesson>()
        for (c in courses) {
            for (s in c.sections) {
                if (!s.valid || s.day != day) continue
                if (afterPeriod > 0 && s.startPeriod <= afterPeriod) continue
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
                ).firstOrNull { it.startPeriod == s.startPeriod && it.endPeriod == s.endPeriod }
                    ?: continue
                out.add(
                    Lesson(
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
        // 按开始时间排；时间认不出就按节次排
        return out.minWithOrNull(
            compareBy({ it.start.ifBlank { "99:99" } }, { it.startPeriod })
        )
    }

    /** 明天第一节课（今天是 day，+1 回绕到 1）。 */
    fun tomorrowFirst(courses: List<Course>, rule: TimeEngine.TimeRule, week: Int, today: Int): Lesson? {
        val d = ((today - 1 + 1) % 7) + 1
        return firstOn(courses, rule, week, d)
    }

    /** 今天还没开始的最早一节。 */
    fun todayNext(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        today: Int,
        nowPeriod: Int
    ): Lesson? = firstOn(courses, rule, week, today, afterPeriod = nowPeriod)

    /**
     * 「明天第一节什么课」的完整回答（2026-12-01 用户要求）。
     *
     * 用户原话：「当问到『明天第一节什么课』的时候，自动判断明天是第几周的周几，
     * 显示那一天的第一节是什么课」。
     *
     * 这里把三件事一次算清：**明天是周几**（今天是周日要回绕到周一）、**明天属于第几周**
     * （周日之后进下一周，`week + 1`）、以及那一节是哪门课。
     * 算不出来就回 null，让工具如实说「查不到」，不拿今天的课冒充。
     */
    fun tomorrowFirstAnswer(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        today: Int
    ): String? {
        val day = if (today in 1..7) today % 7 + 1 else 1
        // 周日（today=7）的明天是周一，同时进入下一周
        val nextWeek = if (today == 7 && week > 0) week + 1 else week
        val lesson = firstOn(courses, rule, nextWeek, day) ?: return null
        val weekText = if (nextWeek > 0) "，" + "第 " + nextWeek + " 周" else ""
        return "明天（" + lesson.dayLabel + weekText + "）第 1 节：" + lesson.line()
    }

    /** 回答用的一句：`明天（周三）第一节课：高等数学B 08:30 到 10:05，在教三楼305 上`。 */
    fun answer(lesson: Lesson, prefix: String): String =
        prefix + "：" + lesson.line()
}
