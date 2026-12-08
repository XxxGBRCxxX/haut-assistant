package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.ui.timetable.WeekLayout
import java.util.Calendar

/**
 * 「今日进度」卡片的算术与文案：此刻处于哪个阶段 + 今天的课程时间轴走到哪了。
 *
 * 这一层**只有算术与文案，没有界面**（连 `android.*` 都不引），所以能在 JVM 单测里
 * 逐条钉住「上课 / 等待上课 / 无课」「课间」「跨零点」「最后一节下课之后」「没有课表」。
 *
 * ## 阶段判定的口径：字面上就是三种
 * 1. [STAGE_IN_CLASS]「上课」：此刻落在今天某一段课的起止时间之间（含跨零点的夜课，
 *    也包括「昨天 23:30 上到今天 01:00」这种排在昨天名下的段）。
 * 2. [STAGE_WAITING]「等待上课」：此刻不在课上，但今天后面还有一段课没开始。
 * 3. [STAGE_FREE]「无课」：今天已经没有课了。再分三种说法（[FREE_TODAY] 今天没课 /
 *    [FREE_WEEK] 这一周都没课 / [FREE_DONE] 今天的课上完了）。
 *
 * **数据不全时不冒充「无课」**：没课表、不知道今天星期几、上课时间规则读不通时，
 * 阶段仍然落在这三种里（没有第四种含糊说法），但 [Phase.reason] 一定非空，
 * 界面上必须把这句话显示出来，而且这句话里明写「算不出今天上不上课」。
 *
 * 时间全部来自[你设置的上课时间][TimeEngine]（教务只给节次编号、没有真实钟点）。
 * 当天的课用 [WeekLayout.slotsOf] 逐天排 —— 与课表网格、与 [StatsChart] 同一套算法，
 * 不会出现「课表上看得见、这里说没课」这种自相矛盾。
 *
 * ## 进度条的口径（为什么这么画）
 * 轴向 = 今天第一节的**开始时刻** → 今天最后一节的**结束时刻**（跨零点的夜课算到第二天）。
 * 三个理由：
 * 1. **不画「00:00 → 24:00」那种全天轴**：上午 9 点它已经走了 37%，看着像「今天快过完了」，
 *    而课可能一节都还没开始，这是误导。
 * 2. **不画「已上课分钟 ÷ 今天总上课分钟」**：课间那条子会卡住不动（上课与课间看起来一样），
 *    而且早上一进页面永远是 0%，一眼看不出「现在到哪了」。
 * 3. 用「第一节到最后一节」这段课程时间当轴：条子会一直动，上课时还能一眼看出这节课
 *    大概上到哪儿了；轴的两端是真实钟点，配一句话写清「现在 HH:MM 走到了百分之几」。
 *    文字标注同时给「今天第 k 节 / 共 n 节」和百分比，不会只有一根没字的条。
 * 一个例外：凌晨还在上**昨天排的夜课**时，轴画的就是那一段夜课（见 [Phase.nightCarry]）——
 * 那时候今天本身可能一节都没有，不这么画就会出现「正在上课」配一根空条。
 *
 * ## 两处会数不准的地方（如实写在这里，也写在界面文案里）
 * 1. **节次数按「一段连堂占几个节次」累加**（第 1-2 节算 2 节）。同一天的课真要撞在一起
 *    （课表冲突），两段会被各算一遍 —— 这里不替用户消重，冲突本身该在课表页解决。
 * 2. 一天的课程是按**本机存着的课**排的，教务那边的调休、临时停课、换教室看不出来。
 */
object StatsPhaseText {

    /** 阶段一：正在上课 */
    const val STAGE_IN_CLASS = "上课"

    /** 阶段二：还没到下一节课 */
    const val STAGE_WAITING = "等待上课"

    /** 阶段三：今天没有课了（含「数据不全算不出来」，那种情况看 [Phase.reason]） */
    const val STAGE_FREE = "无课"

    /** 没课表：不许说成「今天没课」 */
    const val REASON_NO_TIMETABLE = "本机还没有课表，算不出今天上不上课 —— 不敢替你写「今天没课」"

    /** 不知道今天星期几 */
    const val REASON_NO_DAY = "今天的日期没读到，不知道是星期几，也算不出今天有没有课"

    /** 上课时间规则读不通 */
    const val REASON_RULE_BAD = "上课时间规则读不通（基准时间、单节时长或课间填得不对），现在算不出上没上课"

    /** 「无课」的说法之一：今天这一天没有课，别的日子有 */
    const val FREE_TODAY = "今天没课"

    /** 「无课」的说法之一：这一周（所选周次）里哪天都没有课 */
    const val FREE_WEEK = "这一周都没课"

    /** 「无课」的说法之一：今天的课已经上完了 */
    const val FREE_DONE = "今天的课上完了"

    /**
     * 今天的一节课（一段连续节次）。
     *
     * @param startMinutes / endMinutes 当天的分钟数（0..1439）。**跨零点的段 endMinutes 比
     *   startMinutes 小**（23:30 → 01:00 就是 1410 → 60），判断「下课了没有」要用 [endAbs]。
     */
    data class Span(
        val name: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val startMinutes: Int,
        val endMinutes: Int,
        val startText: String,
        val endText: String
    ) {
        /** 这一段连堂占几个节次（第 1-2 节算两个） */
        val periods: Int get() = (endPeriod - startPeriod + 1).coerceAtLeast(1)

        /** 下课时间跨到了第二天 */
        val wrapsMidnight: Boolean get() = endMinutes <= startMinutes

        /** 换算成「从今天 00:00 起」的绝对分钟：跨零点的一律加一天 */
        val endAbs: Int get() = if (wrapsMidnight) endMinutes + 1440 else endMinutes

        /** 「第 3-4 节」/「第 5 节」 */
        val periodLabel: String
            get() = if (endPeriod > startPeriod) "第 $startPeriod-$endPeriod 节" else "第 $startPeriod 节"

        /** 「08:30–10:05」 */
        val timeLabel: String get() = "$startText–$endText"
    }

    /** 此刻的阶段与文案 */
    data class Phase(
        /** 三种之一：[STAGE_IN_CLASS] / [STAGE_WAITING] / [STAGE_FREE] */
        val stage: String,
        /** 一句话主文案：「正在上：高等数学」「下一节：大学英语」「今天没课」 */
        val headline: String,
        /** 一句细节：「第 1-2 节 08:30–10:05，10:05 下课，还剩 65 分钟」 */
        val detail: String,
        /** 非空 = 数据不全，界面必须显示出来（别只显示一个「无课」） */
        val reason: String,
        /** 「无课」时的具体说法；数据不全时是空串 */
        val freeReason: String,
        val dayLabel: String,
        val nowMinutes: Int,
        /** 今天排出来的课，按开始时间排序 */
        val spans: List<Span>,
        /** 今天已经上完的节次数 */
        val donePeriods: Int,
        /** 今天一共几个节次 */
        val totalPeriods: Int,
        val inClass: Span?,
        val next: Span?,
        /** 上课时：还剩几分钟下课；其它情况是 0 */
        val remainMinutes: Int,
        /**
         * 正在上的这一节是**昨天排的、跨零点跨到现在的夜课**。
         *
         * 进度条据此把轴画成这一段夜课：不然凌晨 00:10 卡片会说「正在上：高等数学」，
         * 条却因为「今天没有课」一根都不画 —— 看着就像坏了。
         */
        val nightCarry: Boolean = false
    ) {
        val nowText: String get() = TimeEngine.toText(nowMinutes)

        /** 数据不全（没课表 / 不知道今天 / 时间规则读不通） */
        val missing: Boolean get() = reason.isNotEmpty()

        /** 今天的课已经全上完了 */
        val allDone: Boolean get() = totalPeriods > 0 && donePeriods >= totalPeriods

        /** 「今天第 k 节」里的 k；今天没有课时是 0 */
        val periodOrdinal: Int
            get() = if (totalPeriods <= 0) 0 else (donePeriods + 1).coerceAtMost(totalPeriods)
    }

    /** 进度条要的一切（口径见类注释） */
    data class Progress(
        /** 今天一段课都没有（或者算不出来）时是 false，界面就不画那根条，只写清楚为什么 */
        val hasAxis: Boolean,
        val fraction: Float,
        /** 0..100 */
        val percent: Int,
        /** 条上面那句：「今天第 3 节 / 共 8 节 · 42%」 */
        val caption: String,
        val axisStartText: String,
        val axisEndText: String,
        /** 口径说明，界面上一定跟着条一起显示 */
        val note: String
    )

    // ------------------------------------------------------------ 判阶段

    /**
     * 此刻处于哪个阶段。
     *
     * @param week 教学周，`<= 0` 表示不按周次过滤（与 [StatsChart.classMinutesByDay] 同口径）
     * @param dayOfWeek 工程口径的星期（1 = 周一 … 7 = 周日）；传 0 表示不知道今天
     * @param nowMinutes 此刻是当天的第几分钟（0..1439），超出会按天回绕
     */
    fun decide(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        dayOfWeek: Int,
        nowMinutes: Int
    ): Phase {
        val now = wrapDay(nowMinutes)
        val label = dayLabel(dayOfWeek)

        // 数据不全的三条：宁可说「算不出来」，也不替用户下一个「无课」的结论。
        val bigReason = when {
            courses.isEmpty() -> REASON_NO_TIMETABLE
            dayOfWeek !in 1..7 -> REASON_NO_DAY
            !rule.sane -> REASON_RULE_BAD
            else -> ""
        }
        if (bigReason.isNotEmpty()) {
            return Phase(
                stage = STAGE_FREE,
                headline = "算不出今天上不上课",
                detail = whyDetail(bigReason),
                reason = bigReason,
                freeReason = "",
                dayLabel = label,
                nowMinutes = now,
                // 这三种情况下一段课都不给界面：规则读不通时排出来的时间本身就是垃圾，
                // 给了它进度条就会画出一根假的
                spans = emptyList(),
                donePeriods = 0,
                totalPeriods = 0,
                inClass = null,
                next = null,
                remainMinutes = 0
            )
        }

        val todaySpans = spansOn(courses, rule, week, dayOfWeek)
        var totalPeriods = 0
        for (s in todaySpans) totalPeriods += s.periods

        // 课表里今天有课，却一段都排不出时间：只能说时间规则那边有问题，不能假装今天没课。
        if (todaySpans.isEmpty() && hasClassOn(courses, dayOfWeek, week)) {
            return Phase(
                stage = STAGE_FREE,
                headline = "算不出今天上不上课",
                detail = whyDetail(REASON_RULE_BAD),
                reason = REASON_RULE_BAD,
                freeReason = "",
                dayLabel = label,
                nowMinutes = now,
                spans = emptyList(),
                donePeriods = 0,
                totalPeriods = 0,
                inClass = null,
                next = null,
                remainMinutes = 0
            )
        }

        // 正在上的课：今天的段先看，再看「昨天排的、跨零点跨到现在的夜课」。
        var inClass: Span? = null
        var nightCarry = false
        for (s in todaySpans) {
            if (contains(s, now)) {
                inClass = s
                break
            }
        }
        if (inClass == null) {
            for (s in spansOn(courses, rule, week, prevDay(dayOfWeek))) {
                if (s.wrapsMidnight && now < s.endMinutes) {
                    inClass = s
                    nightCarry = true
                    break
                }
            }
        }

        // 下一节：今天开始时间比现在晚的第一段（todaySpans 已经按开始时间排好）
        var next: Span? = null
        for (s in todaySpans) {
            if (s.startMinutes > now) {
                next = s
                break
            }
        }

        var done = 0
        for (s in todaySpans) if (s.endAbs <= now) done += s.periods

        val current = inClass
        if (current != null) {
            val remain = remainTo(current, now)
            return Phase(
                stage = STAGE_IN_CLASS,
                headline = "正在上：${current.name}",
                detail = "${current.periodLabel} ${current.timeLabel}，${current.endText} 下课，" +
                    "还剩 ${remainText(remain)}",
                reason = "",
                freeReason = "",
                dayLabel = label,
                nowMinutes = now,
                spans = todaySpans,
                donePeriods = done,
                totalPeriods = totalPeriods,
                inClass = current,
                next = next,
                remainMinutes = remain,
                nightCarry = nightCarry
            )
        }

        val upcoming = next
        if (upcoming != null) {
            return Phase(
                stage = STAGE_WAITING,
                headline = "下一节：${upcoming.name}",
                detail = "${upcoming.periodLabel} ${upcoming.startText} 开始，" +
                    "还有 ${remainText(upcoming.startMinutes - now)}",
                reason = "",
                freeReason = "",
                dayLabel = label,
                nowMinutes = now,
                spans = todaySpans,
                donePeriods = done,
                totalPeriods = totalPeriods,
                inClass = null,
                next = upcoming,
                remainMinutes = 0
            )
        }

        // 无课：分「今天没课」「这一周都没课」「今天的课上完了」三种说清。
        val weekHasAny = hasClassInWeek(courses, week)
        val todayHasAny = hasClassOn(courses, dayOfWeek, week)
        val free = when {
            !todayHasAny && !weekHasAny -> FREE_WEEK
            !todayHasAny -> FREE_TODAY
            else -> FREE_DONE
        }
        val detail = when (free) {
            FREE_WEEK -> "这一周（${WeekLayout.weekLabel(week)}）里哪一天都没有课；" +
                "如果课表里明明有课，先看看右上角选的周次对不对。"
            FREE_DONE -> {
                val last = todaySpans[todaySpans.size - 1]
                "最后一节 ${last.name} ${last.endText} 就下课了，今天没有课了。"
            }
            else -> "今天是${label}，课表里这一天一段课都没有。"
        }
        return Phase(
            stage = STAGE_FREE,
            headline = free,
            detail = detail,
            reason = "",
            freeReason = free,
            dayLabel = label,
            nowMinutes = now,
            spans = todaySpans,
            donePeriods = done,
            totalPeriods = totalPeriods,
            inClass = null,
            next = null,
            remainMinutes = 0
        )
    }

    // ------------------------------------------------------------ 进度条

    /**
     * 今天的课程时间轴走到哪了（口径见类注释）。
     *
     * 今天一段课都没有、或者数据不全时 [Progress.hasAxis] 是 false：**不画那根条**，
     * 只把「为什么没有条」写清楚 —— 一根没有任何标注的空条比不画更让人误会。
     */
    fun progressOf(phase: Phase): Progress {
        // 凌晨还在上「昨天排的夜课」时，轴就画那一段：否则卡片说「正在上课」，
        // 条却因为「今天没有课」一根都不画，看着像坏了。
        val nightAxis = phase.nightCarry && phase.inClass != null
        val spans = if (nightAxis) listOfNotNull(phase.inClass) else phase.spans
        if (spans.isEmpty()) {
            val note = if (phase.missing) {
                "${phase.reason}；课表和上课时间读出来之前，这根条没有起点也没有终点。"
            } else {
                "今天一段课都没有，这根进度条没有起点也没有终点 —— 不是画不出来，是今天真没有课。"
            }
            return Progress(
                hasAxis = false,
                fraction = 0f,
                percent = 0,
                caption = "今天没有课，进度条不画",
                axisStartText = "",
                axisEndText = "",
                note = note
            )
        }

        var first = spans[0]
        var last = spans[0]
        for (s in spans) {
            if (s.startMinutes < first.startMinutes) first = s
            if (s.endAbs > last.endAbs) last = s
        }
        val axisStart = first.startMinutes
        val axisEnd = last.endAbs
        if (axisEnd <= axisStart) {
            return Progress(
                hasAxis = false,
                fraction = 0f,
                percent = 0,
                caption = "今天算出来的课程时间轴是空的，进度条不画",
                axisStartText = "",
                axisEndText = "",
                note = "课表里今天的起止时间算出来是同一个时刻，先把「上课时间」里今天的安排补对。"
            )
        }

        val now = phase.nowMinutes
        val crosses = axisEnd > 1440
        // 跨零点的夜课：凌晨那一段要平移到轴上（否则「现在」会跑到轴的最左边）
        val nowAbs = if (crosses && now < axisEnd - 1440) now + 1440 else now
        val clamped = nowAbs.coerceIn(axisStart, axisEnd)
        val fraction = ((clamped - axisStart).toFloat() / (axisEnd - axisStart).toFloat())
            .coerceIn(0f, 1f)
        val percent = Math.round(fraction * 100f)

        val caption = when {
            phase.allDone -> "今天 ${phase.totalPeriods} 节都上完了 · 100%"
            nightAxis -> "夜课进行中 · $percent%（昨晚 ${first.startText} 上的那一节，" +
                "${last.endText} 下课）"
            clamped <= axisStart -> "还没到第一节课（${first.startText} 开始）· 今天第 1 节 / " +
                "共 ${phase.totalPeriods} 节 · 0%"
            else -> "今天第 ${phase.periodOrdinal} 节 / 共 ${phase.totalPeriods} 节 · $percent%"
        }
        val crossNote = if (crosses) "，最后一节跨了零点（第二天 ${last.endText} 才下课）" else ""
        val note = if (nightAxis) {
            "进度条的口径：今天本身没有课，这条轴画的是昨天排的那一节夜课 ${first.startText} 到 " +
                "${last.endText}（跨了零点，一共 ${axisEnd - axisStart} 分钟）；现在是 ${phase.nowText}，" +
                "走到了 $percent%。"
        } else {
            "进度条的口径：从今天第一节 ${first.startText} 开始到最后一节 ${last.endText} 结束" +
                crossNote + "，这一段一共 ${axisEnd - axisStart} 分钟；现在是 ${phase.nowText}，" +
                "走到了 $percent%。"
        }
        return Progress(
            hasAxis = true,
            fraction = fraction,
            percent = percent,
            caption = caption,
            axisStartText = if (nightAxis) "昨晚 ${first.startText} 开始" else "第一节 ${first.startText}",
            axisEndText = if (nightAxis) "今天 ${last.endText} 下课" else "最后一节 ${last.endText}",
            note = note
        )
    }

    // ------------------------------------------------------------ 排课与判断

    /**
     * 某一天、某一周里的所有课，按开始时间排序。
     *
     * **一门课先按天裁一遍再交给 [WeekLayout.slotsOf]**：那个函数会按天各跑一次
     * [TimeEngine.buildDay]，把不属于这天的分段一起喂进去虽然不会算错，
     * 但裁干净了读起来更清楚（与 [StatsChart] 的写法一致）。
     */
    fun spansOn(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        day: Int
    ): List<Span> {
        if (day !in 1..7) return emptyList()
        val out = ArrayList<Span>()
        for (c in courses) {
            val onDay = ArrayList<CourseSection>(2)
            for (s in c.sections) {
                if (!s.valid || s.day != day) continue
                if (!occursAt(s.weeks, week)) continue
                onDay.add(s)
            }
            if (onDay.isEmpty()) continue
            for (slot in WeekLayout.slotsOf(c.copy(sections = onDay), rule)) {
                val start = TimeEngine.toMinutes(slot.start) ?: continue
                val end = TimeEngine.toMinutes(slot.end) ?: continue
                // 零长度的段不是一节课（认不出时间的那两条走 continue，绝不猜一个时间出来）
                if (end == start) continue
                out.add(
                    Span(
                        name = slot.name,
                        startPeriod = slot.startPeriod,
                        endPeriod = slot.endPeriod,
                        startMinutes = start,
                        endMinutes = end,
                        startText = slot.start,
                        endText = slot.end
                    )
                )
            }
        }
        out.sortWith(compareBy({ it.startMinutes }, { it.endMinutes }))
        return out
    }

    /** 这一门课在这一天有没有安排（不看能不能排出时间） */
    fun hasClassOn(courses: List<Course>, day: Int, week: Int): Boolean {
        if (day !in 1..7) return false
        for (c in courses) {
            for (s in c.sections) {
                if (s.valid && s.day == day && occursAt(s.weeks, week)) return true
            }
        }
        return false
    }

    /** 这一周里有没有任何一天排了课 */
    fun hasClassInWeek(courses: List<Course>, week: Int): Boolean {
        for (c in courses) {
            for (s in c.sections) {
                if (s.valid && occursAt(s.weeks, week)) return true
            }
        }
        return false
    }

    /**
     * 这一段课在这一周上不上。空周次 / 认不出的周次都算上（与课表网格一致），
     * `week <= 0` 表示还没设过周次，一律不过滤。
     */
    fun occursAt(weeks: String, week: Int): Boolean {
        if (week <= 0) return true
        val set = WeekParser.weeks(weeks)
        return set.isEmpty() || week in set
    }

    /** 「还剩 23 分钟」里的那个数：不足一分钟就不说 0，说「不到 1 分钟」 */
    fun remainText(minutes: Int): String = if (minutes <= 0) "不到 1 分钟" else "$minutes 分钟"

    /**
     * 界面上那个阶段标签。
     *
     * 数据不全时**不显示「无课」**（那是硬说），而是把缺的是哪一样直接写出来；
     * 其余情况原样回 [Phase.stage]（三种之一）。
     */
    fun stageLabel(phase: Phase): String = when (phase.reason) {
        REASON_NO_TIMETABLE -> "算不出来：没有课表"
        REASON_NO_DAY -> "算不出来：不知道今天"
        REASON_RULE_BAD -> "算不出来：时间规则读不通"
        else -> phase.stage
    }

    /** 工程口径的星期（1 = 周一 … 7 = 周日），与 [StatsChart] 里那个换算是同一套 */
    fun dayOfWeekOf(cal: Calendar): Int = ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1

    /** 此刻是当天的第几分钟（0..1439） */
    fun minutesOfDay(cal: Calendar): Int =
        cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

    // ------------------------------------------------------------ 小工具

    /**
     * 现在这一刻落不落在这段课里。
     *
     * 今天的跨零点段只认 `[开始, 24:00)` 这一半 —— 它过了零点的那一半属于**明天的**
     * 「昨天夜课」，由 [decide] 单独去看。不这么切的话，一门排在今晚 23:30 的课
     * 会在今天凌晨 00:30 就被说成「正在上」。
     */
    private fun contains(span: Span, now: Int): Boolean =
        if (span.wrapsMidnight) now >= span.startMinutes
        else now >= span.startMinutes && now < span.endMinutes

    /** 从现在到这段课下课还有几分钟（跨零点也算得对） */
    private fun remainTo(span: Span, now: Int): Int =
        if (now < span.endMinutes) span.endMinutes - now else (1440 - now) + span.endMinutes

    /** 数据不全时那句「接下来该干嘛」，别只说一句「没有数据」 */
    private fun whyDetail(reason: String): String = when (reason) {
        REASON_NO_TIMETABLE -> "本机还没有课表。先去课表页从教务拉一次课表，或者手动加一门课，再回来看这里。"
        REASON_NO_DAY -> "今天到底是星期几没读到，所以今天有没有课、现在上没上课都算不出来。"
        else -> "先去设置里把「上课时间」的基准时间、单节时长与课间填对，再回来看这里。"
    }

    private fun dayLabel(day: Int): String =
        if (day in 1..7) (Weekday.of(day)?.label ?: "第 $day 天") else "今天"

    private fun prevDay(day: Int): Int = if (day <= 1) 7 else day - 1

    private fun wrapDay(minutes: Int): Int = ((minutes % 1440) + 1440) % 1440
}
