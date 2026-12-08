package com.haut.assistant.widget

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Weekday
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 桌面小组件要显示的结论 + 全部判定逻辑。
 *
 * 这个文件是小组件唯一的真相源，故意做到零 Android 依赖：
 * 只允许 import java 的时间类与工程自己的 model / time 引擎，
 * 这样 [WidgetPlanTest] 能直接跑它，不用 Robolectric、不用 instrumented 测试。
 *
 * 时间从哪来：由调用方把「当天 0 点起的分钟数」算好传进来（[compute] 的 nowMinutesOfDay），
 * 所以同一个 nowMinutesOfDay 在任何机器上都必须得到同样的结论。
 */
object WidgetPlan {

    /** 小组件显示的一句话结论。四种状态穷尽可判，界面按它分支渲染。 */
    sealed interface Showing {
        /**
         * 正在上课。[endText] 是下课时刻文字，[remainText] 是距离下课，
         * [nextText] 是这节之后紧接着的那节课（没有就空串，见 [nextTextAfter]）。
         */
        data class InClass(
            val name: String,
            val room: String,
            val endText: String,
            val remainText: String,
            val nextText: String = ""
        ) : Showing

        /**
         * 下一节课。[startText] 是上课时刻文字，[remainText] 是距离上课，
         * [nextText] 是这节课之后紧接着的那一节（没有就空串）。
         */
        data class BeforeClass(
            val name: String,
            val room: String,
            val startText: String,
            val remainText: String,
            val nextText: String = ""
        ) : Showing

        /**
         * 今天有课，但已经全部结束（[title] 固定是「今日课已全部上完」）。
         *
         * [nextText] 是**接下来最近的那节课**（`明天 08:30 高等数学 · A101`）。
         * 2026-11-30 加的：以前只有一句「今日课已全部上完」，
         * 用户还得自己进 App 看明天几点起 —— 小组件最大的用处恰恰是这一眼。
         */
        data class AllDone(val title: String, val nextText: String = "") : Showing

        /**
         * 今天没得显示。[reason] 必须说清是三件事里的哪一种：
         * 还没拉到课表（[REASON_EMPTY_TIMETABLE]）、还没登录（[REASON_NOT_LOGGED_IN]）、
         * 今天本来就没有课（[REASON_NO_CLASS_TODAY]）、课表没读出来（[REASON_LOAD_FAILED]）、
         * 时间规则坏了（[REASON_TIME_RULE_BAD]）。
         * 绝不允许把「拉不到」说成「今天没课」。
         */
        data class NoCourse(val reason: String, val nextText: String = "") : Showing
    }

    /**
     * **接下来最近的那节课**（2026-11-30）。
     *
     * 今天上完课、或者今天本来没课时，用来说明「下次什么时候」：
     * `明天 08:30 高等数学 · A101` / `周三 10:05 大学英语` / 一周内都没课就回空串。
     *
     * ## 三条边界
     * 1. **只往后看 7 天**（含今天剩余时段）：再往后的「下周一」对「现在干什么」没有指导意义，
     *    而且会把周末误报成「还有课」；
     * 2. **周次对不上就不算**：这门课这周不上，就不该出现在「下次」里；
     * 3. **认不出时间就跳过**这条分段，不拿 00:00 顶。
     */
    fun nextLesson(
        courses: List<Course>,
        week: Int,
        dayOfWeek: Int,
        rule: TimeEngine.TimeRule,
        roomOf: (CourseSection) -> String = { it.room },
        nowMinutesOfDay: Int = -1
    ): String {
        if (courses.isEmpty() || !rule.sane) return ""
        for (offset in 0..6) {
            val day = ((dayOfWeek - 1 + offset) % 7) + 1
            // 同一天：只要「还没开始」的段（现在正上着的那节由 InClass 负责）
            val cands = ArrayList<Triple<Course, CourseSection, Int>>()
            for (course in courses) {
                for (section in course.sections) {
                    if (!section.valid || section.day != day) continue
                    if (!weekMatches(section.weeks, week)) continue
                    val dayCourses = listOf(
                        TimeEngine.CourseTime(
                            key = keyOf(course, section, 0),
                            name = course.name,
                            startPeriod = section.startPeriod,
                            endPeriod = section.endPeriod,
                            override = course.override
                        )
                    )
                    val slot = TimeEngine.buildDay(dayCourses, rule)
                        .firstOrNull { it.startPeriod == section.startPeriod && it.endPeriod == section.endPeriod }
                        ?: continue
                    val startMin = TimeEngine.toMinutes(slot.start) ?: continue
                    if (offset == 0 && nowMinutesOfDay >= 0 && startMin <= nowMinutesOfDay) continue
                    cands.add(Triple(course, section, startMin))
                }
            }
            if (cands.isEmpty()) continue
            val best = cands.minByOrNull { it.third } ?: continue
            val room = roomOf(best.second).trim()
            val dayText = when (offset) {
                0 -> "今天"
                1 -> "明天"
                else -> (Weekday.of(best.second.day)?.label ?: ("第 " + best.second.day + " 天"))
            }
            val hh = (best.third / 60).toString().padStart(2, '0')
            val mm = (best.third % 60).toString().padStart(2, '0')
            return dayText + " " + hh + ":" + mm + " " +
                (best.first.name.trim().ifBlank { NAME_FALLBACK }) +
                (if (room.isBlank()) "" else " · " + room)
        }
        return ""
    }

    /** 课名为空时的回落文字。RemoteViews 里给空串会让那一行直接塌掉。 */
    const val NAME_FALLBACK: String = "未命名课程"

    /** 当天课程全部结束时的那句话。 */
    const val ALL_DONE_TITLE: String = "今日课已全部上完"

    const val REASON_NOT_LOGGED_IN: String = "还没登录，登录后小组件会显示课表"
    const val REASON_EMPTY_TIMETABLE: String = "还没拉到课表，去 App 里刷新一次就有了"
    const val REASON_NO_CLASS_TODAY: String = "今天没有课"
    const val REASON_LOAD_FAILED: String = "课表没读出来，点一下打开 App 再试"
    const val REASON_TIME_RULE_BAD: String = "上课时间规则读不出来，先去 App 里设置上课时间"

    /** 「下一节」那一行开头的字（[Showing.InClass.nextText] 与 [Showing.BeforeClass.nextText]）。 */
    const val PREFIX_NEXT: String = "下一节 "

    /** 0 = 小（约 2x2）、1 = 中（约 4x2）、2 = 大（约 4x4）、3 = 窄（约 1x2，只有窄卡会用）。 */
    const val LAYOUT_SMALL: Int = 0
    const val LAYOUT_MEDIUM: Int = 1
    const val LAYOUT_LARGE: Int = 2
    const val LAYOUT_NARROW: Int = 3

    /** 宽度到多少 dp 才不算「小」。 */
    const val WIDTH_FOR_MEDIUM_DP: Int = 180

    /**
     * 两列宽 = 110dp。Android 的换算固定是「N 格 = 70 * N - 30 dp」，
     * 所以 1 格 40dp、2 格 110dp、4 格 250dp（这些是系统给的最小宽度）。
     */
    const val WIDTH_FOR_TWO_CELLS_DP: Int = 110

    /** 四列宽 = 250dp（同一条换算：70 * 4 - 30）。「今日课程」那张卡声明的最小宽度。 */
    const val WIDTH_FOR_FOUR_CELLS_DP: Int = 250

    /** 高度到多少 dp（且宽度也够）才算「大」。 */
    const val HEIGHT_FOR_LARGE_DP: Int = 180

    /** 还没登录时的结论（外层先判账号，再进 [compute]）。 */
    fun notLoggedIn(): Showing = Showing.NoCourse(REASON_NOT_LOGGED_IN)

    /** 课表拉不到时的结论：照实说拉不到，不说成今天没课。 */
    fun loadFailed(): Showing = Showing.NoCourse(REASON_LOAD_FAILED)

    private data class Entry(
        val course: Course,
        val section: CourseSection,
        val startMin: Int,
        val endMin: Int,
        val startText: String,
        val endText: String
    )

    /**
     * 算出此刻该显示什么。
     *
     * 判定顺序与语义（全部有单测钉着）：
     * 1. [courses] 为空 = 还没拉到课表 → [Showing.NoCourse] + [REASON_EMPTY_TIMETABLE]。
     * 2. 有课但今天一节都没排（含周次不匹配）→ [REASON_NO_CLASS_TODAY]。
     * 3. [rule] 不合法（[TimeEngine.TimeRule.sane] 为假）→ [REASON_TIME_RULE_BAD]，
     *    绝不拿坏规则算出个看着像真的时刻。
     * 4. 正在上课：start 小于等于 now 且 now 小于 end；若数据脏导致多段重叠，取最先开始的那一个。
     * 5. 下一节课：start 大于 now 里最早开始的那一个。
     * 6. 今天有课且全部 end 小于等于 now → [Showing.AllDone]。
     *
     * [week] 小于等于 0 表示不按周次过滤（所有分段都算），与 App 里「0 = 每周都上」的语义一致；
     * [week] 大于 0 时按 [WeekParser] 解析分段周次，解析不出（空串或乱码）按「每周都上」处理，
     * 免得把用户明明在上着的课藏掉。
     *
     * 一天的起止时刻一律走 [TimeEngine.buildDay]（把当天所有分段拼成一个列表再排）——
     * 这样同一天的第 2 门课会按「上一门下课 + breakBetweenCourses」顺延，不是各算各的。
     *
     * @param dayOfWeek 1..7，周一 = 1（见 [dayOfWeekOf]）。
     * @param nowMinutesOfDay 当天 0 点起的分钟数，例如 08:30 传 510。
     * @param roomOf 房间文字的来源，默认取分段自己的 room；教室为空时返回空串。
     */
    fun compute(
        courses: List<Course>,
        week: Int,
        dayOfWeek: Int,
        nowMinutesOfDay: Int,
        rule: TimeEngine.TimeRule,
        roomOf: (CourseSection) -> String = { it.room }
    ): Showing {
        if (courses.isEmpty()) return Showing.NoCourse(REASON_EMPTY_TIMETABLE)

        val today = ArrayList<Pair<Course, CourseSection>>()
        for (course in courses) {
            for (section in course.sections) {
                if (!section.valid) continue
                if (section.day != dayOfWeek) continue
                if (!weekMatches(section.weeks, week)) continue
                today.add(course to section)
            }
        }
        if (today.isEmpty()) {
            return Showing.NoCourse(REASON_NO_CLASS_TODAY, nextLesson(courses, week, dayOfWeek, rule, roomOf))
        }
        if (!rule.sane) return Showing.NoCourse(REASON_TIME_RULE_BAD)

        // 同一门课在同一段里可能有多条分段，key 必须条条不同，否则回填课程时会张冠李戴，
        // 所以除课程号 / 星期 / 节次外再带上它在今天这批里的序号。
        val keys = ArrayList<String>(today.size)
        val courseTimes = ArrayList<TimeEngine.CourseTime>(today.size)
        for (index in today.indices) {
            val item = today[index]
            val key = keyOf(item.first, item.second, index)
            keys.add(key)
            courseTimes.add(
                TimeEngine.CourseTime(
                    key = key,
                    name = nameOf(item.first),
                    startPeriod = item.second.startPeriod,
                    endPeriod = item.second.endPeriod,
                    override = overrideOf(item.first)
                )
            )
        }

        val slots = TimeEngine.buildDay(courseTimes, rule)
        val bySlotKey = HashMap<String, Pair<Course, CourseSection>>(today.size * 2)
        for (index in today.indices) bySlotKey[keys[index]] = today[index]

        val entries = ArrayList<Entry>(slots.size)
        for (slot in slots) {
            val item = bySlotKey[slot.key] ?: continue
            val startMin = TimeEngine.toMinutes(slot.start) ?: continue
            val endMin = TimeEngine.toMinutes(slot.end) ?: continue
            entries.add(Entry(item.first, item.second, startMin, endMin, slot.start, slot.end))
        }
        // buildDay 会为每条 CourseTime 回一个 Slot，走到这里说明引擎给了认不出的时刻文字：
        // 照实说算不出来，不拿 0 时刻顶替。
        if (entries.isEmpty()) return Showing.NoCourse(REASON_TIME_RULE_BAD)

        var inClass: Entry? = null
        var next: Entry? = null
        for (entry in entries) {
            if (entry.startMin <= nowMinutesOfDay && nowMinutesOfDay < entry.endMin) {
                if (inClass == null || startedEarlier(entry, inClass)) inClass = entry
            } else if (entry.startMin > nowMinutesOfDay) {
                if (next == null || startedEarlier(entry, next)) next = entry
            }
        }

        val nowInClass = inClass
        if (nowInClass != null) {
            return Showing.InClass(
                name = nameOf(nowInClass.course),
                room = roomOf(nowInClass.section).trim(),
                endText = nowInClass.endText,
                remainText = remainText(nowInClass.endMin - nowMinutesOfDay),
                nextText = nextTextAfter(entries, nowInClass)
            )
        }
        val nowNext = next
        if (nowNext != null) {
            return Showing.BeforeClass(
                name = nameOf(nowNext.course),
                room = roomOf(nowNext.section).trim(),
                startText = nowNext.startText,
                remainText = remainText(nowNext.startMin - nowMinutesOfDay),
                nextText = nextTextAfter(entries, nowNext)
            )
        }
        return Showing.AllDone(
            ALL_DONE_TITLE,
            nextLesson(courses, week, dayOfWeek, rule, roomOf)
        )
    }

    /**
     * [after] 之后紧接着的那节课，写成「下一节 课名 10:25」；后面没有了就回空串。
     *
     * 回空串时界面把那一行整行藏起来 —— **绝不拿课名以外的东西顶上**，
     * 也不编一个时刻；「下一节」说不清的时候就不说。
     */
    private fun nextTextAfter(entries: List<Entry>, after: Entry): String {
        var found: Entry? = null
        for (entry in entries) {
            if (entry.startMin <= after.startMin) continue
            if (found == null || startedEarlier(entry, found)) found = entry
        }
        val next = found ?: return ""
        return PREFIX_NEXT + nameOf(next.course) + " " + next.startText
    }

    /**
     * 剩余时间文字：负数或 0 回「不到 1 分钟」（绝不回负数），
     * 60 回「还有 1 小时」，65 回「还有 1 小时 5 分钟」，25 回「还有 25 分钟」。
     */
    fun remainText(minutes: Int): String {
        if (minutes <= 0) return "不到 1 分钟"
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours <= 0 -> "还有 " + rest + " 分钟"
            rest == 0 -> "还有 " + hours + " 小时"
            else -> "还有 " + hours + " 小时 " + rest + " 分钟"
        }
    }

    /**
     * 该套哪张布局：宽度够（大于等于 [WIDTH_FOR_MEDIUM_DP]）且高度够（大于等于 [HEIGHT_FOR_LARGE_DP]）→ 大；
     * 只有宽度够 → 中；其余（含又窄又高）→ 小。
     */
    fun layoutFor(widthDp: Int, heightDp: Int): Int {
        if (widthDp >= WIDTH_FOR_MEDIUM_DP && heightDp >= HEIGHT_FOR_LARGE_DP) return LAYOUT_LARGE
        if (widthDp >= WIDTH_FOR_MEDIUM_DP) return LAYOUT_MEDIUM
        return LAYOUT_SMALL
    }

    /**
     * 【今日课程】那张卡（[CourseNowWidget]）该套哪张布局。
     *
     * 它声明的最小尺寸是 4x2（[WIDTH_FOR_FOUR_CELLS_DP] x [WIDTH_FOR_TWO_CELLS_DP]，即 250dp x 110dp），所以：
     * - 宽到四列且高到 [HEIGHT_FOR_LARGE_DP] → [LAYOUT_LARGE]（被拉到 4x4，多出底部提示行）；
     * - 宽到四列 → [LAYOUT_MEDIUM]（4x2 那张：课程名 + 教室 + 上课时刻 + 下一节）；
     * - 宽到两列 → [LAYOUT_SMALL]（被缩回两列宽，用 2x2 那张）；
     * - 比两列还窄（含桌面报 0）→ [LAYOUT_NARROW]，只留抬头 / 课程名 / 还剩多久，一行都不截。
     *
     * **界是 250dp / 110dp 而不是 [WIDTH_FOR_MEDIUM_DP] 那个 180dp**：先写错过一次，
     * 拿 180 当界的话四列宽（250dp）会被当成 2x2，用户把卡片拉宽一倍却什么都没多出来。
     *
     * 宽度不够时高度不看：又窄又高仍然用最紧的那张 —— 窄字排不下，多给的高度排不出更多话。
     */
    fun nowLayoutFor(widthDp: Int, heightDp: Int): Int {
        if (widthDp >= WIDTH_FOR_FOUR_CELLS_DP) return layoutFor(widthDp, heightDp)
        return if (widthDp >= WIDTH_FOR_TWO_CELLS_DP) LAYOUT_SMALL else LAYOUT_NARROW
    }

    /** 那一周的「今天」的星期号 1..7，周一 = 1；[epochDay] 用 LocalDate.toEpochDay()。 */
    fun dayOfWeekOf(epochDay: Long): Int = LocalDate.ofEpochDay(epochDay).dayOfWeek.value

    /**
     * 第几周。第一周周一当天回 1，第 8 天回 2；解析不出日期、或今天早于开学那天回 0（= 不按周次过滤）。
     * 接受 yyyy-MM-dd，也宽容 yyyy-M-d。
     */
    fun weekOf(firstMonday: String, today: String): Int {
        val start = parseDate(firstMonday) ?: return 0
        val now = parseDate(today) ?: return 0
        val days = ChronoUnit.DAYS.between(start, now)
        if (days < 0L) return 0
        return (days / 7L).toInt() + 1
    }

    private fun parseDate(text: String): LocalDate? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        try {
            return LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (e: Exception) {
            // 再宽容一次 yyyy-M-d，仍然不行就当没给。
        }
        return try {
            LocalDate.parse(trimmed, DateTimeFormatter.ofPattern("yyyy-M-d"))
        } catch (e: Exception) {
            null
        }
    }

    /** week 小于等于 0 不过滤；周次认不出（空串 / 乱码）按每周都上。 */
    private fun weekMatches(raw: String, week: Int): Boolean {
        if (week <= 0) return true
        val weeks = WeekParser.weeks(raw)
        if (weeks.isEmpty()) return true
        return weeks.contains(week)
    }

    private fun startedEarlier(a: Entry, b: Entry): Boolean {
        if (a.startMin != b.startMin) return a.startMin < b.startMin
        return a.endMin < b.endMin
    }

    private fun keyOf(course: Course, section: CourseSection, index: Int): String =
        course.id.toString() + "#" + section.day + "#" + section.startPeriod + "-" + section.endPeriod + "#" + index

    private fun nameOf(course: Course): String {
        val name = course.name.trim()
        return if (name.isEmpty()) NAME_FALLBACK else name
    }

    private fun overrideOf(course: Course): TimeEngine.CourseOverride? =
        if (course.override.empty) null else course.override
}
