package com.haut.assistant.core.time

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 课表时间引擎：把教务系统只给出的「节次编号」换算成真实的起止时刻。
 *
 * ## 为什么要这一层
 * 正方教务的课表接口只回节次（第 3-4 节），不回时间。而河南工业大学不同楼、
 * 不同学期、夏令时/冬令时的作息都可能不同，所以必须让用户能改：
 *
 *   1. 全局一套默认规则；
 *   2. 单门课程可以单独覆盖（例如某门课老师固定提前 10 分钟下课）；
 *   3. 用户还能直接给整张课表指定某节课的绝对时间（[TimeRule.fixedSlots]）。
 *
 * ## 默认规则（河南工业大学本科作息，共 11 节）
 *   · 每一节 45 分钟
 *   · **上午 08:30 起**：第 1 节 08:30、第 2 节 09:20（连堂歇 5 分钟）、
 *     第 3 节 10:25（第 2→3 节之间是 20 分钟大课间）、第 4 节 11:15（歇 5 分钟）
 *     ⇒ 第 4 节 12:00 下课
 *   · **下午 14:30 起**：第 5 节 14:30、第 6 节 15:20、第 7 节 16:25（20 分钟大课间）、
 *     第 8 节 17:15 ⇒ 第 8 节 18:00 下课
 *   · **晚上 19:30 起**：第 9 节 19:30、第 10 节 20:20（歇 5 分钟）、
 *     第 11 节 21:20（第 10→11 节之间 15 分钟）⇒ 第 11 节 22:05 放学
 *
 * ## 关键约定：节次时间是**一张固定的表**，不是从上一门课往后顺延
 * 教务只给节次（第 3-4 节）、不给时刻，而**同一个节次在任何一天都是同一时刻**
 * （第 3 节永远是 10:25）。所以这里只为每个节次算一个自然起点（[naturalStart]），
 * 课表格子、左侧时间栏、导出图片、上课提醒全部用这同一张表。
 *
 * 曾经的做法是「下一门课 = 上一门课结束 + 20 分钟」，那会让「第 1 节一门课、
 * 第 2 节另一门课」的课表把第 2 节画到 09:35（教务的节次表写的是 09:20），
 * 与左侧时间栏自相矛盾。**20 分钟大课间已经写在这张表里了**（第 2→3、第 6→7 节），
 * 不需要也不允许再靠顺延去补。
 *
 * [buildDay] 现在只做两件事：把同一天的课按节次排序、逐门课算起止时刻；
 * 单独算一门课用 [slotRange]，两者对同一门课给出同一个结果。
 */
object TimeEngine {

    /** 一个学期一共排几节（河南工业大学本科作息：11 节） */
    const val PERIOD_COUNT = 11

    /** 上午最后 / 下午最后 / 晚上最后的节次；超过就是跨段 */
    private const val MORNING_LAST = 4
    private const val AFTERNOON_LAST = 8

    /**
     * 时间规则。所有字段都是分钟/布尔，没有平台依赖，可以在 JVM 单测里直接跑。
     *
     * @param baseMorning 上午基准开始时间，"HH:mm"
     * @param baseAfternoon 下午基准开始时间
     * @param baseEvening 晚上基准开始时间
     * @param durationMinutes 单节课时长（分钟）
     * @param breakInCourse 同一次课连堂时，两节之间的休息（分钟）
     * @param breakBetweenCourses 大课间的时长（分钟）：第 2→3 节、第 6→7 节之间
     * @param eveningTailGap 晚上第 10→11 节之间的间隔（分钟）。第 11 节偶尔才排，
     *   按 19:30 开始、22:05 放学推出来只能是 15 分钟（第 10 节 21:05 下课）
     * @param fixedSlots 用户直接指定的绝对时间，键是节次号；指定了就不再按公式推
     */
    data class TimeRule(
        val baseMorning: String = "08:30",
        val baseAfternoon: String = "14:30",
        val baseEvening: String = "19:30",
        val durationMinutes: Int = 45,
        val breakInCourse: Int = 5,
        val breakBetweenCourses: Int = 20,
        val eveningTailGap: Int = 15,
        val fixedSlots: Map<Int, String> = emptyMap()
    ) {
        fun baseOf(period: Int): String = when {
            period <= MORNING_LAST -> baseMorning
            period <= AFTERNOON_LAST -> baseAfternoon
            else -> baseEvening
        }

        /** 这个节次所在的「半天段」序号，用来判断两节之间是不是跨午休 */
        fun blockOf(period: Int): Int = when {
            period <= MORNING_LAST -> 0
            period <= AFTERNOON_LAST -> 1
            else -> 2
        }

        /** 规则本身是否可用。不可用时界面必须提示而不是照算。 */
        val sane: Boolean
            get() = durationMinutes in 5..180 &&
                breakInCourse in 0..60 &&
                breakBetweenCourses in 0..120 &&
                eveningTailGap in 0..60 &&
                toMinutes(baseMorning) != null &&
                toMinutes(baseAfternoon) != null &&
                toMinutes(baseEvening) != null
    }

    /** 单门课程的覆盖项。null 表示跟随全局规则。 */
    data class CourseOverride(
        val startTime: String? = null,
        val endTime: String? = null,
        val durationMinutes: Int? = null,
        val breakInCourse: Int? = null,
        val breakBetweenCourses: Int? = null
    ) {
        val empty: Boolean
            get() = startTime == null && endTime == null && durationMinutes == null &&
                breakInCourse == null && breakBetweenCourses == null

        /** 把覆盖项叠到全局规则上 */
        fun apply(global: TimeRule): TimeRule = TimeRule(
            baseMorning = startTime ?: global.baseMorning,
            baseAfternoon = startTime ?: global.baseAfternoon,
            baseEvening = startTime ?: global.baseEvening,
            durationMinutes = durationMinutes ?: global.durationMinutes,
            breakInCourse = breakInCourse ?: global.breakInCourse,
            breakBetweenCourses = breakBetweenCourses ?: global.breakBetweenCourses,
            eveningTailGap = global.eveningTailGap,
            fixedSlots = global.fixedSlots
        )
    }

    /** 一次课（课程的一段连续节次） */
    data class CourseTime(
        val key: String,
        val name: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val override: CourseOverride? = null
    ) {
        val periods: List<Int>
            get() = if (endPeriod >= startPeriod) (startPeriod..endPeriod).toList() else listOf(startPeriod)
    }

    /** 算出来的时间段 */
    data class Slot(
        val key: String,
        val name: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val start: String,
        val end: String,
        /** 覆盖了全局规则的课，界面上要标一下，否则用户会以为设置没生效 */
        val custom: Boolean
    )

    // ---------------------------------------------------------------- 基础工具

    /** "8:30" / "08:30" -> 510；认不出回 null（**不猜**） */
    fun toMinutes(hhmm: String): Int? {
        val m = Regex("""^\s*(\d{1,2})\s*[:：]\s*(\d{1,2})\s*$""").find(hhmm) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val mi = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || mi !in 0..59) return null
        return h * 60 + mi
    }

    /** 510 -> "08:30"。越界会先按天回绕，不抛异常。 */
    fun toText(minutes: Int): String {
        val wrapped = ((minutes % 1440) + 1440) % 1440
        val h = wrapped / 60
        val m = wrapped % 60
        return "%02d:%02d".format(h, m)
    }

    // ---------------------------------------------------------------- 单门课

    /**
     * 单独算一门课的节次时间（不需要知道同一天还有没有别的课）。
     *
     * 起点 = 这门课自己指定的绝对时间，否则就是这一节的**自然起点**
     * （见 [naturalStart]：同一节次在任何一天都是同一时刻）。
     */
    fun slotRange(course: CourseTime, global: TimeRule): Slot {
        val rule = course.override?.apply(global) ?: global
        val overrideStart = course.override?.startTime?.let { toMinutes(it) }
        val explicitEnd = course.override?.endTime?.let { toMinutes(it) }
        val custom = course.override?.empty == false

        val start = overrideStart ?: naturalStart(course.startPeriod, rule)

        val end = when {
            explicitEnd != null && explicitEnd > start -> explicitEnd
            else -> start + teachingMinutes(course.periods.first(), course.periods.last(), rule)
        }
        return Slot(
            key = course.key,
            name = course.name,
            startPeriod = course.startPeriod,
            endPeriod = course.endPeriod,
            start = toText(start),
            end = toText(end),
            custom = custom
        )
    }

    /**
     * 一次课从第 [fromPeriod] 节上到第 [toPeriod] 节一共占多少分钟。
     *
     * 直接用固定表相减：终点那一节的开始时刻 − 起点那一节的开始时刻 + 一节时长。
     * 连堂中间夹着的课间（5 / 20 / 15 分钟）因此都被算进去，而且与课表左侧时间栏、
     * 导出图片永远对得上。跨半天段（第 4-5 节）也照此算 —— 那中间是午饭，
     * 本来就是这张表上的两个时刻，不需要另立一条规则。
     */
    fun teachingMinutes(fromPeriod: Int, toPeriod: Int, rule: TimeRule): Int {
        if (toPeriod <= fromPeriod) return rule.durationMinutes
        return naturalStart(toPeriod, rule) - naturalStart(fromPeriod, rule) + rule.durationMinutes
    }

    // ---------------------------------------------------------------- 全天

    /**
     * 一天的课算成一张时间表（按节次排序）。
     *
     * 规则只有两条：
     *   1. 每门课的起点 = 它自己指定的绝对时间，否则 = 这一节的**自然起点**
     *      （[naturalStart]：固定表，同一节次在任何一天都是同一时刻）；
     *   2. 课程自己指定了结束时间且更早，不强行拉长（老师提前下课是常态）。
     *
     * **不再有「下一门课 = 上一门课结束 + 20 分钟」这条顺延规则**：20 分钟大课间
     * 已经写在节次表里了（第 2→3、第 6→7 节）。顺延会把「第 1 节一门课、
     * 第 2 节另一门课」的第 2 节推到 09:35，而左侧时间栏写的是 09:20 ——
     * 同一页上两个答案，用户只会以为课表算错了。
     *
     * 返回按开始时间排序的列表；传空回空。
     */
    fun buildDay(courses: List<CourseTime>, global: TimeRule): List<Slot> {
        if (courses.isEmpty()) return emptyList()
        val ordered = courses.sortedWith(compareBy({ it.startPeriod }, { it.endPeriod }))
        val out = ArrayList<Slot>(ordered.size)

        for (c in ordered) {
            val rule = c.override?.apply(global) ?: global
            val explicitStart = c.override?.startTime?.let { toMinutes(it) }
            val explicitEnd = c.override?.endTime?.let { toMinutes(it) }
            val custom = c.override?.empty == false

            // fixedSlots 单独指定过就听它的（在 naturalStart 里），否则按节次表推
            val start = explicitStart ?: naturalStart(c.startPeriod, rule)

            val naturalEnd = start + teachingMinutes(c.periods.first(), c.periods.last(), rule)
            val end = if (explicitEnd != null && explicitEnd > start) explicitEnd else naturalEnd

            out.add(
                Slot(
                    key = c.key,
                    name = c.name,
                    startPeriod = c.startPeriod,
                    endPeriod = c.endPeriod,
                    start = toText(start),
                    end = toText(end),
                    custom = custom
                )
            )
        }
        return out
    }

    /**
     * 教务节次的**自然起点**（这一节本来该在几点开始）。
     *
     * 从本半天段的基准时间起，逐节累加「单节时长 + 该处的课间」：
     *   · 上午 / 下午：段内第 1 个间隔（1→2、5→6）与第 3 个（3→4、7→8）是
     *     [TimeRule.breakInCourse]（5 分钟），第 2 个间隔（2→3、6→7）是
     *     [TimeRule.breakBetweenCourses]（20 分钟大课间）；
     *   · 晚上：第 9→10 节是 [TimeRule.breakInCourse]，第 10→11 节是
     *     [TimeRule.eveningTailGap]（15 分钟）。
     *
     * [TimeRule.fixedSlots] 里给这一节单独指定过时间就听它的。
     * 节次号小于段首（例如第 0 节）一律落到段首，不产生越界时间。
     */
    fun naturalStart(period: Int, rule: TimeRule): Int {
        val fixed = rule.fixedSlots[period]
        if (fixed != null) toMinutes(fixed)?.let { return it }
        val block = rule.blockOf(period)
        var t = toMinutes(blockBase(block, rule)) ?: 0
        for (i in 0 until (period - blockFirst(block))) {
            t += rule.durationMinutes + gapAt(block, i, rule)
        }
        return t
    }

    /** 这一节之前、同一半天段内的第 [index] 个课间有多长（0 = 段内第 1→2 节之间） */
    private fun gapAt(block: Int, index: Int, rule: TimeRule): Int = when {
        index < 0 -> 0
        block == 2 && index >= 1 -> rule.eveningTailGap
        index == 1 -> rule.breakBetweenCourses
        else -> rule.breakInCourse
    }

    /** 本半天段的第 1 节是第几节（上午 1、下午 5、晚上 9） */
    private fun blockFirst(block: Int): Int = when (block) {
        0 -> 1
        1 -> MORNING_LAST + 1
        else -> AFTERNOON_LAST + 1
    }

    /** 本半天段的基准时间原文 */
    private fun blockBase(block: Int, rule: TimeRule): String = when (block) {
        0 -> rule.baseMorning
        1 -> rule.baseAfternoon
        else -> rule.baseEvening
    }

    /**
     * 全表节次时间的「标准答案」：从第 1 节一路推到 maxPeriod。
     * 课表页的左侧时间栏用它；没有课的空节次也要显示时间，所以不能只算有课的。
     */
    fun buildSlots(maxPeriod: Int, rule: TimeRule): Map<Int, Pair<String, String>> {
        val out = LinkedHashMap<Int, Pair<String, String>>()
        for (p in 1..maxOf(1, maxPeriod)) {
            val s = naturalStart(p, rule)
            out[p] = toText(s) to toText(s + rule.durationMinutes)
        }
        return out
    }

    // ---------------------------------------------------------------- 今天与周次

    /** 今天（本机时区）。抽出来是为了让「今天是几号」只有一个出口，单测也能塞固定日期。 */
    fun today(zone: ZoneId = ZoneId.systemDefault()): LocalDate = LocalDate.now(zone)

    /**
     * 今天落在第几周。判据是纯粹的日期减法：
     *   第 1..7 天 = 第 1 周、第 8..14 天 = 第 2 周，依此类推（第一周周一当天回 1）。
     *
     * 认不出日期、今天早于第一周周一、或算出来超出 [WeekParser.MAX_WEEKS] 时**回 0**。
     * 0 一律表示「算不出来」：课表页据此**什么都不做**（保持用户当前看的周次），
     * 不许把它当成第 0 周显示，也不许拿它去覆盖用户的选择。
     *
     * 与 [CalendarScreenText.mondayOfWeek][com.haut.assistant.ui.CalendarScreenText.mondayOfWeek]
     * 互为逆运算 —— 那里是第一周的周一 + (week-1) 周，这里是日期差 ÷ 7 + 1，
     * 所以「先算周一再反推周次」必然回到原来那个数（有单测钉着）。
     */
    fun weekOf(firstMondayIso: String, today: LocalDate): Int {
        val start = parseDay(firstMondayIso) ?: return 0
        val days = ChronoUnit.DAYS.between(start, today)
        if (days < 0L) return 0
        val week = (days / 7L).toInt() + 1
        return if (week in 1..WeekParser.MAX_WEEKS) week else 0
    }

    /**
     * 这一天所在那一周的周一（ISO 日期，`yyyy-MM-dd`）。
     *
     * 用在校历那条路上：教务只给「学期从哪天到哪天」，把它换算成「第一周的周一」
     * 才能算今天是第几周（[weekOf]）。学期第一天本来就是周一时，回的就是它自己。
     *
     * 认不出那一天时**回空串**（不猜、也不回今天）—— 上层据此保持原样，
     * 而不是把用户丢到一个编出来的周次上。
     */
    fun mondayOf(iso: String): String {
        val day = parseDay(iso) ?: return ""
        val monday = day.with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return monday.format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    /** 认 yyyy-MM-dd，也宽容 yyyy-M-d；认不出回 null（不猜）。 */
    private fun parseDay(text: String): LocalDate? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        try {
            return LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (e: Exception) {
            // 再宽容一次 yyyy-M-d；仍然不行就当没给。
        }
        return try {
            LocalDate.parse(trimmed, DateTimeFormatter.ofPattern("uuuu-M-d"))
        } catch (e: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------- 冲突检测

    data class Conflict(val a: Slot, val b: Slot, val dayOfWeek: Int, val weeks: Set<Int>)

    /**
     * 同一天、同一周内时间重叠的两门课。教务服务端也会校验，但本地课表
     * （用户自己加课、改时间之后）服务端不知道，所以这一条必须本地算。
     *
     * @param byDay 星期几(1..7) -> 当天课程
     * @param weeksOf 课程 key -> 该课上哪些周
     */
    fun conflicts(
        byDay: Map<Int, List<CourseTime>>,
        weeksOf: Map<String, Set<Int>>,
        global: TimeRule
    ): List<Conflict> {
        val out = ArrayList<Conflict>()
        for ((day, list) in byDay) {
            val slots = buildDay(list, global)
            for (i in slots.indices) {
                for (j in i + 1 until slots.size) {
                    val a = slots[i]
                    val b = slots[j]
                    val sharedWeeks = (weeksOf[a.key] ?: emptySet()) intersect (weeksOf[b.key] ?: emptySet())
                    if (sharedWeeks.isEmpty()) continue
                    val aStart = toMinutes(a.start) ?: continue
                    val aEnd = toMinutes(a.end) ?: continue
                    val bStart = toMinutes(b.start) ?: continue
                    val bEnd = toMinutes(b.end) ?: continue
                    if (aStart < bEnd && bStart < aEnd) {
                        out.add(Conflict(a, b, day, sharedWeeks))
                    }
                }
            }
        }
        return out
    }
}
