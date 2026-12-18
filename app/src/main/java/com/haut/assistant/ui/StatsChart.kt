package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.data.repo.GpaStat
import com.haut.assistant.ui.timetable.WeekLayout
import java.util.Calendar
import java.util.Locale

/**
 * 「学习统计」要画的两条曲线的算术部分。
 *
 * 这一层**只有算术，没有界面**（连 `android.*` 都不引），所以能在 JVM 单测里逐条钉住，
 * 也方便以后给桌面小组件复用同一套口径。
 *
 * ## 两组数据各自的「做不到什么」，都写在 [Series.note] 里带到界面上
 * 1. **上课时长**：按**用户自己设的上课时间**算（[TimeEngine]），不是教务的钟点 ——
 *    教务只给节次编号，没有真实时间。所以调休、临时停课、换教室、实训周全都看不出来；
 *    也只能统计**本机存着**的课（没拉过课表就是 0）。
 * 2. **绩点**：按**本机缓存的成绩**算，口径完全交给 [GpaStat]（缓考、免修、考查课不参与）。
 *    算不出绩点的学期**不进曲线**，但会在 [Series.note] 里报个数 —— 直接少一个学期
 *    而不吭声，用户会以为成绩丢了。
 *
 * ## 一个刻意的口径选择：「有没有课」按段判断，不按课判断
 * 课表网格画格子用的是 [WeekLayout.occursIn]：**周次空着或者认不出，就当每周都有**
 * （宁可多显示，不可少显示）。统计也用同一套判断，否则会出现「课表上看得见、
 * 统计里算 0 分钟」这种自相矛盾 —— 那比数字不准更让人不信任。
 * 注意 [Course.occursInWeek] 现在的口径与之一致（空周次与认不出的周次都按「会上」算），
 * 两边不再互相矛盾；真正需要反着来的是找空教室（`timetable/FreeRoom.kt`，未认出按有课）。
 */
object StatsChart {

    /** 一条曲线上的一个点 */
    data class Point(
        /** 横轴短标签：「周一」…「周日」「今天」「第一学期」 */
        val label: String,
        /** 纵轴数值。上课时长是分钟，绩点是分数 */
        val value: Float,
        /** 人话的数值：「3 小时 10 分」「3.42」。图上要分钟口径就用 [pointLabel] */
        val valueText: String,
        /** 展开明细时的一整句：「7 月 8 日 周二：3 节课，共 4 小时（240 分钟）」 */
        val detail: String,
        /**
         * **精确分钟数**（2026-11-30 加）。
         *
         * 纵轴改成小时以后，[value] 只保留一位小数（95 分钟 → 1.6 小时），
         * 再从小时乘回分钟就变成 96 —— 差 1 分钟。核账的场合（明细括号、
         * 汇总那行）必须用这个原值，不能拿四舍五入过的乘回来。
         *
         * 非上课时长曲线（绩点）留 0。
         */
        val minutes: Int = 0
    )

    /** 一条曲线 */
    data class Series(
        val name: String,
        /** 纵轴单位，同时用来决定 [StatsChart.totalText] 的句子怎么写 */
        val unit: String,
        val points: List<Point>,
        /** 口径说明。**必须如实写清看不懂什么**，别写成「智能分析」 */
        val note: String
    )

    const val UNIT_MINUTES = "分钟"

    /**
     * **上课时长按小时显示**（2026-11-30 用户要求「上课时长改成小时制」）。
     *
     * 曲线上纵轴的数值与标注都用小时（保留一位小数），明细里仍带分钟
     * （「共 1.6 小时（95 分钟）」）—— 小时是给人看的，分钟是核账用的，两个都要。
     */
    const val UNIT_HOURS = "小时"

    /** 分钟 → 小时（保留一位小数）。`95 分钟 → 1.6 小时`。 */
    fun hoursOf(minutes: Int): Float = (Math.round(minutes / 6.0) / 10.0).toFloat()

    /** 分钟数按小时说：「0 小时」「0.8 小时」「1.6 小时」「2.0 小时」。 */
    fun hoursText(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        if (m == 0) return "0 小时"
        return String.format(Locale.US, "%.1f 小时", m / 60.0)
    }

    const val UNIT_GPA = "绩点"

    /** 体测各项数值（BMI、肺活量、秒数等）：0 是有效测量值，不能当空数据。 */
    const val UNIT_FITNESS = "体测"

    /** 今天的横轴标签。单独写一天才能一眼看出曲线是从哪天往回数的 */
    const val LABEL_TODAY = "今天"

    /** 默认看最近 7 天（含今天） */
    const val DEFAULT_DAYS = 7

    /** 纵轴参考线的段数（画出来是 count + 1 条，含首尾） */
    const val TICK_COUNT = 4

    private const val NOTE_CLASS =
        "按你设置的上课时间算，只统计本机存着的课；调休、临时停课与实训安排看不出来"

    private const val NOTE_GPA =
        "按本机缓存的成绩算，只把能算出绩点的课算进去；缓考、免修与考查课不算"

    // ------------------------------------------------------------ 上课时长

    /**
     * 最近 [days] 天（**含今天**，按日历天倒着排、最后一个是今天）每天的总上课分钟数。
     *
     * @param week 教学周，`<= 0` 表示不按周次过滤（还没设过周次时就是这个）
     *
     * 同一天有多个分段（上午一门、下午一门）**都要算进去**，所以是先按天拼出
     * 当天的课、再逐段取真实起止时间（[WeekLayout.slotsOf] 内部按天跑 [TimeEngine.buildDay]，
     * 保证同一天里的课能连着排，不会各自从 08:30 起算）。
     */
    fun classMinutesByDay(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        days: Int = DEFAULT_DAYS,
        today: Calendar = Calendar.getInstance()
    ): Series {
        val span = days.coerceAtLeast(1)
        val points = ArrayList<Point>(span)
        for (back in span - 1 downTo 0) {
            val day = dayBefore(today, back)
            val weekday = weekdayOf(day)
            val slots = slotsOn(courses, weekday, week, rule)
            var minutes = 0
            for (s in slots) minutes += slotMinutes(s)
            val label = if (back == 0) LABEL_TODAY else weekdayLabel(weekday)
            points.add(
                Point(
                    label = label,
                    // **纵轴数值是小时**（2026-11-30 改）：图上一眼看到的是「上了几小时」，
                    // 而不是「上了几分钟」再自己除一次。
                    value = hoursOf(minutes),
                    valueText = hoursText(minutes),
                    detail = detailOf(day, weekday, slots.size, minutes),
                    minutes = minutes
                )
            )
        }
        return Series(
            name = "近 $span 天上课时长（小时）",
            unit = UNIT_HOURS,
            points = points,
            note = NOTE_CLASS
        )
    }

    /**
     * 那一天的标点（日期 + 星期 + 几节课 + 一共多久）。
     *
     * 上课时长这条**分钟与人话都给**：「共 1 小时 35 分（95 分钟）」——
     * 用户点名要分钟口径，明细里只有小时就不算数。
     */
    private fun detailOf(day: Calendar, weekday: Int, count: Int, minutes: Int): String {
        val head = "${day.get(Calendar.MONTH) + 1} 月 ${day.get(Calendar.DAY_OF_MONTH)} 日 ${weekdayLabel(weekday)}"
        if (count == 0) return "$head：没有课"
        // **小时在前、分钟在括号里**（2026-11-30）：小时用来读，分钟用来核。
        return "$head：$count 节课，共 ${hoursText(minutes)}（${minutesOnlyText(minutes)}）"
    }

    /**
     * 某一天、某一周里所有课的时间段。
     *
     * **一门课先按天裁一遍再交给 [WeekLayout.slotsOf]**：那个函数会按天各跑一次
     * [TimeEngine.buildDay]，把不属于这天的分段一起喂进去并不会算错，但裁干净了
     * 读起来更清楚，也不会让「周三的课」影响「周一的课」的顺序。
     */
    private fun slotsOn(
        courses: List<Course>,
        weekday: Int,
        week: Int,
        rule: TimeEngine.TimeRule
    ): List<TimeEngine.Slot> {
        val out = ArrayList<TimeEngine.Slot>()
        for (c in courses) {
            val onThatDay = ArrayList<CourseSection>(2)
            for (s in c.sections) {
                if (s.day != weekday || !s.valid) continue
                if (!occursAt(s.weeks, week)) continue
                onThatDay.add(s)
            }
            if (onThatDay.isEmpty()) continue
            out.addAll(WeekLayout.slotsOf(c.copy(sections = onThatDay), rule))
        }
        return out
    }

    /**
     * 这一周的这一节上不上。空周次 / 认不出的周次都算上（与课表网格一致，见类注释）。
     */
    private fun occursAt(weeks: String, week: Int): Boolean {
        if (week <= 0) return true
        val set = WeekParser.weeks(weeks)
        return set.isEmpty() || week in set
    }

    /** 一段课的净时长；时间认不出就当 0，**绝不猜** */
    private fun slotMinutes(slot: TimeEngine.Slot): Int {
        val start = TimeEngine.toMinutes(slot.start) ?: return 0
        val end = TimeEngine.toMinutes(slot.end) ?: return 0
        return (end - start).coerceAtLeast(0)
    }

    // ------------------------------------------------------------ 绩点

    /**
     * 按学期分组算绩点，学期按时间先后排。
     *
     * 排序规则：`xnm` 字符串升序（`2023-2024` → `2024-2025` 这样正好对），
     * 同一学年内按教务的 `xqm` 教学顺序：`3` 第一学期 → `12` 第二学期 → `16` 第三学期，
     * **认不出的 `xqm` 排在最后**（宁可排在后面，也不能硬塞进某个学期坑里）。
     *
     * 算不出绩点的学期（[GpaStat.Result.gpa] 是 null，例如整个学期只有缓考）不进 [Series.points]，
     * 但会在 note 里报个数。
     */
    fun gpaByTerm(grades: List<Grade>): Series {
        val groups = LinkedHashMap<Pair<String, String>, MutableList<Grade>>()
        for (g in grades) {
            groups.getOrPut(g.xnm to g.xqm) { ArrayList() }.add(g)
        }
        val keys = groups.keys.sortedWith(
            compareBy({ it.first }, { termOrder(it.second) }, { it.second })
        )
        val points = ArrayList<Point>(keys.size)
        var skipped = 0
        for (key in keys) {
            val list = groups[key].orEmpty()
            val stat = GpaStat.compute(list)
            val gpa = stat.gpa
            if (gpa == null) {
                skipped++
                continue
            }
            val text = String.format(Locale.US, "%.2f", gpa)
            points.add(
                Point(
                    label = Semester(key.first, key.second).shortLabel,
                    value = gpa.toFloat(),
                    valueText = text,
                    detail = "${termName(key.first, key.second)}：绩点 $text，" +
                        "${stat.count} 门课，${numberText(stat.totalCredit)} 学分"
                )
            )
        }
        val note = if (skipped > 0) {
            "$NOTE_GPA。另有 $skipped 个学期算不出绩点，没有画进来"
        } else {
            NOTE_GPA
        }
        return Series(name = "各学期绩点变化", unit = UNIT_GPA, points = points, note = note)
    }

    /** 学年的教学顺序序号，认不出的排最后 */
    private fun termOrder(xqm: String): Int = when (xqm.trim()) {
        "3" -> 1
        "12" -> 2
        "16" -> 3
        else -> 99
    }

    /** 明细里的学期全名：「2024-2025 第一学期」 */
    private fun termName(xnm: String, xqm: String): String {
        val year = xnm.trim().ifEmpty { "未填学年" }
        return "$year ${Semester.termLabel(xqm)}"
    }

    // ------------------------------------------------------------ 人话数字

    /** 分钟数说成人话：「0 分钟」「45 分钟」「1 小时 30 分」「2 小时」 */
    fun minutesText(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        if (m == 0) return "0 分钟"
        val h = m / 60
        val rest = m % 60
        return when {
            h == 0 -> "$rest 分钟"
            rest == 0 -> "$h 小时"
            else -> "$h 小时 $rest 分"
        }
    }

    /**
     * 分钟数**只按分钟说**：「0 分钟」「45 分钟」「90 分钟」。
     *
     * 折线图上每个点的标注一律用这个，不用 [minutesText] 那种「1 小时 30 分」——
     * 用户要的是**分钟口径**，图上混着小时就一眼看不出到底上多少分钟。
     */
    fun minutesOnlyText(minutes: Int): String = "${minutes.coerceAtLeast(0)} 分钟"

    /**
     * 折线图上第 [index] 个点该标什么。
     *
     * 上课时长曲线标小时（「1.6 小时」）；绩点曲线沿用 [Point.valueText]。
     * 越界的下标给空串，不抛异常 —— 图上多画一行文字不该让整页崩掉。
     */
    fun pointLabel(series: Series, index: Int): String {
        val p = series.points.getOrNull(index) ?: return ""
        if (series.unit == UNIT_HOURS) {
            if (p.value == 0f) return "0 小时"
            return String.format(Locale.US, "%.1f 小时", p.value)
        }
        if (series.unit != UNIT_MINUTES) return p.valueText
        return minutesOnlyText(p.value.toInt())
    }

    /**
     * 一句话里补上分钟口径（核账用）。
     *
     * 小时曲线上「1.6 小时」这种说法**后面必须跟上分钟**（「1.6 小时（95 分钟）」）——
     * 老师按分钟算学时，只给小时对不上。
     */
    private fun withMinutes(series: Series, p: Point): String {
        if (series.unit == UNIT_HOURS) {
            // 用点上的**精确分钟**，不从小时乘回来（95 分钟乘回来是 96）
            val minutes = p.minutes.takeIf { it > 0 } ?: Math.round(p.value * 60f)
            if (minutes <= 0) return p.valueText
            return p.valueText + "（" + minutes + " 分钟）"
        }
        if (series.unit != UNIT_MINUTES) return p.valueText
        val minutes = minutesOnlyText(p.value.toInt())
        if (p.valueText == minutes) return minutes
        return p.valueText + "（" + minutes + "）"
    }

    /** 学分这种小数：整数就不写小数点，`28.0` 写成「28」 */
    fun numberText(v: Double): String {
        if (!v.isFinite()) return "—"
        if (v == 0.0) return "0"
        val rounded = Math.round(v * 100.0) / 100.0
        if (rounded == Math.floor(rounded)) return rounded.toLong().toString()
        val s = String.format(Locale.US, "%.2f", rounded)
        return s.trimEnd('0').trimEnd('.')
    }

    // ------------------------------------------------------------ 纵轴

    /**
     * 纵轴上下界。
     *
     * - 空数据回 `0f to 1f`（画不出东西，但不能给出 `0 to 0`，那会让除法炸）
     * - 所有值一样（含全是 0）回 `0f to max(1f, v)`
     * - 否则**下界夹到 0**：上课时长从 0 起更好读；绩点也不会因为某学期 3.4 而把纵轴
     *   裁成 3.3~3.5 那种骗人的抖动区间
     * - **上界一定 >= 最大值**，而且取整齐刻度，见 [niceUpper]
     */
    fun axisBounds(values: List<Float>): Pair<Float, Float> {
        val finite = values.filter { it.isFinite() }
        if (finite.isEmpty()) return 0f to 1f
        // 手写一遍最大最小：不依赖 Iterable.min()/max() 在不同 Kotlin 版本上的返回类型
        var min = finite.first()
        var max = finite.first()
        for (v in finite) {
            if (v < min) min = v
            if (v > max) max = v
        }
        if (min == max) return 0f to maxOf(1f, max)
        val lo = minOf(0f, min)
        val hi = niceUpper(max)
        if (hi <= lo) return lo to (lo + 1f)
        return lo to hi
    }

    /**
     * 上界：先按 [TICK_COUNT] 段等分算出「一步」该有多整齐，再乘回去。
     *
     * 这样刻度标签才是整数（0/100/200/300 而不是 0/125/250/375）。**结果一定 >= v**。
     */
    private fun niceUpper(v: Float): Float {
        if (!v.isFinite()) return 1f
        if (v <= 0f) return 0f
        val raw = v.toDouble() / TICK_COUNT
        var mag = 1.0
        var guard = 0
        while (mag * 10.0 <= raw && guard < 40) {
            mag *= 10.0
            guard++
        }
        guard = 0
        while (mag > raw && guard < 40) {
            mag /= 10.0
            guard++
        }
        val step = when {
            mag >= raw -> mag
            2.0 * mag >= raw -> 2.0 * mag
            5.0 * mag >= raw -> 5.0 * mag
            else -> 10.0 * mag
        }
        return (step * TICK_COUNT).toFloat()
    }

    /** 纵轴刻度，**首尾都含**，从下界到上界等分 [count] 段 */
    fun axisTicks(bounds: Pair<Float, Float>, count: Int = TICK_COUNT): List<Float> {
        val segments = count.coerceAtLeast(1)
        val lo = bounds.first
        val hi = bounds.second
        val span = hi - lo
        if (!span.isFinite() || span == 0f) return listOf(lo)
        val out = ArrayList<Float>(segments + 1)
        for (i in 0..segments) out.add(lo + span * i / segments)
        return out
    }

    // ------------------------------------------------------------ 汇总与空态

    /**
     * 这条曲线算不算「没东西可画」。
     *
     * 全是 0 也算空：贴着底边拉一条直线会让人以为「天天都有课，只是短」。
     *
     * **一个例外**：绩点曲线只要有点就不算空 —— 0.00 是**算得出来**的绩点
     * （整学期全挂），把它说成「还没有数据」是在骗人。
     */
    fun isEmptySeries(series: Series): Boolean {
        if (series.points.isEmpty()) return true
        if (series.unit == UNIT_GPA || series.unit == UNIT_FITNESS) return false
        return series.points.all { it.value == 0f }
    }

    /**
     * 卡片标题右边那句汇总。
     *
     * 上课时长这条**先写分钟**（「7 天一共 95 分钟」），人话（「1 小时 35 分」）放括号里 ——
     * 用户点名要分钟口径，汇总也不能只有小时。
     */
    fun totalText(series: Series): String {
        if (isEmptySeries(series)) return "还没有数据"
        return when (series.unit) {
            UNIT_HOURS -> {
                // 逐个点把小时还原成分钟再加总 —— 直接加小时会把四舍五入的误差累起来
                var minutes = 0
                for (p in series.points) minutes += p.minutes.takeIf { it > 0 } ?: Math.round(p.value * 60f)
                val hours = String.format(Locale.US, "%.1f", minutes / 60.0)
                "共 " + series.points.size + " 天 · " + hours + " 小时（" + minutesOnlyText(minutes) + "）"
            }
            UNIT_MINUTES -> {
                var total = 0
                for (p in series.points) total += p.value.toInt()
                val minutes = minutesOnlyText(total)
                val human = minutesText(total)
                if (human == minutes) "${series.points.size} 天一共 $minutes"
                else "${series.points.size} 天一共 $minutes（$human）"
            }
            UNIT_GPA -> "一共 ${series.points.size} 个学期"
            UNIT_FITNESS -> "一共 ${series.points.size} 条记录"
            else -> "一共 ${series.points.size} 项"
        }
    }

    /**
     * 「最近一次 + 最高一次」这一行。
     *
     * 曲线上的点没法点击（自绘的画布不做命中测试），所以把最该看的两个数拎出来
     * 写在图下面；其余的点靠「看明细」展开 [Point.detail]。
     */
    fun highlightText(series: Series): String {
        if (series.points.isEmpty()) return ""
        val last = series.points.last()
        var top = series.points.first()
        for (p in series.points) if (p.value > top.value) top = p
        val head = "最近（${last.label}）${withMinutes(series, last)}"
        if (top.label == last.label) return head
        return "$head · 最高：${top.label} ${withMinutes(series, top)}"
    }

    // ------------------------------------------------------------ 日期小工具

    /** [back] 天前的那一天（0 = 今天）。用 clone 保住调用方的时区设置 */
    private fun dayBefore(today: Calendar, back: Int): Calendar {
        val c = today.clone() as Calendar
        c.add(Calendar.DAY_OF_MONTH, -back)
        return c
    }

    /**
     * 工程口径的星期：**1 = 周一 … 7 = 周日**。
     *
     * `java.util.Calendar` 是 1 = 周日，两套差一天，直接拿来用会把周日的课算到周一。
     * 星期天（7）减 5 取模得 6，再加 1 正好是 7。
     */
    private fun weekdayOf(day: Calendar): Int = ((day.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1

    /** 认不出就用数字兜底，**绝不默认成周一** */
    private fun weekdayLabel(weekday: Int): String = Weekday.of(weekday)?.label ?: "第 $weekday 天"
}
