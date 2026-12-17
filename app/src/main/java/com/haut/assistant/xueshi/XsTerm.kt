package com.haut.assistant.xueshi

import com.haut.assistant.data.model.Semester
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 学期维度的学时统计（**纯逻辑**，可单测）。
 *
 * ## 用户 2026-11-08 定的口径
 * - **每学期 15 学时**；
 * - **毕业前累计 120 学时**（= 4 学分 × 30）。
 *
 * ## 学期区间怎么来的（「学期通过校历获取」）
 * 课表页那套学期对象 [Semester] 里已经有 `startDate`（这一学期的**第一周周一**，`yyyy-MM-dd`），
 * 它是用户第一次拉课表时按当天推算、也可以手改的。学期长度按 **20 周** 算 ——
 * 这是教务处校历的常规长度（18 周教学 + 2 周考试），超出这个窗口的记录就不算本学期。
 *
 * **不猜**：`startDate` 是空串（还没设过学期）时 [rangeOf] 回 null，
 * 界面显示「还不知道开学日期」，而不是拿今天减 100 天糊一个区间。
 */
object XsTerm {

    /** 每学期要求（学时）。 */
    const val TERM_HOURS = 15.0

    /** 一学期按 20 周算（18 周教学 + 2 周考试，与教务处校历一致）。 */
    const val WEEKS_PER_TERM = 20

    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /**
     * 学期进度条的起点：**校历原文开学日**优先；没有校历值时才退回第一周周一。
     *
     * 校历起日与第一周周一不是一回事：例如校历写 2026-08-31（周一）两者相同，
     * 但若校历写周三，周一会提前两天，进度条的「第几天」就会多算两天。
     */
    fun clockStart(calendarStart: String, firstMonday: String, semesterStart: String): String =
        calendarStart.trim().ifBlank { firstMonday.trim() }.ifBlank { semesterStart.trim() }

    /** 把 `yyyy-MM-dd`（或带时间的长串）解析成日期；解析不了回 null。 */
    fun dayOf(text: String): LocalDate? {
        val s = text.trim()
        if (s.length < 10) return null
        return runCatching { LocalDate.parse(s.substring(0, 10), FMT) }.getOrNull()
    }

    /**
     * 这一学期的区间 `[起, 止)`；开学日期不知道就回 null。
     *
     * @param semesterStart `Semester.startDate`（第一周周一）
     */
    fun rangeOf(semesterStart: String): Pair<LocalDate, LocalDate>? {
        val start = dayOf(semesterStart) ?: return null
        return start to start.plusWeeks(WEEKS_PER_TERM.toLong())
    }

    /**
     * **教务给的**真实区间（校历那句「(2026-08-31至2027-01-17)」），优先用这个。
     *
     * @param semesterStart 学期第一天
     * @param termEnd 教务写着的学期最后一天；空串或解析不了就回 null（由调用方退回 20 周估算）
     */
    fun rangeOf(start: String, end: String): Pair<LocalDate, LocalDate>? {
        val s = dayOf(start) ?: return null
        val e = dayOf(end) ?: return null
        if (!e.isAfter(s)) return null
        return s to e.plusDays(1)   // 教务的 end 是「最后一天」，区间含右 → +1 天成为开区间
    }

    /** 真实区间优先，没有就按 20 周估算。 */
    fun effectiveRange(semesterStart: String, termEnd: String): Pair<LocalDate, LocalDate>? =
        rangeOf(semesterStart, termEnd) ?: rangeOf(semesterStart)

    /** 这次用的是不是教务给的真实区间。 */
    fun isExact(semesterStart: String, termEnd: String): Boolean = rangeOf(semesterStart, termEnd) != null

    /**
     * 这条记录算不算「本学期」。
     *
     * 三种情况都不算：记录没写日期、开学日期不知道、日期落在区间外。
     * **边界含左不含右**（第 20 周最后一天仍算本学期）。
     */
    fun inTerm(entryDate: String, semesterStart: String, termEnd: String = ""): Boolean {
        val r = effectiveRange(semesterStart, termEnd) ?: return false
        val d = dayOf(entryDate) ?: return false
        return !d.isBefore(r.first) && d.isBefore(r.second)
    }

    /** 本学期的学时合计。 */
    fun hoursInTerm(book: XsBook, semesterStart: String, termEnd: String = ""): Double =
        book.entries.filter { inTerm(it.date, semesterStart, termEnd) }.sumOf { it.hours }

    /** 本学期里那些「没写日期」的条目（算不进学期进度，得让用户知道）。 */
    fun undatedInTerm(book: XsBook, semesterStart: String): Int =
        book.entries.count { it.date.isBlank() && rangeOf(semesterStart) != null }

    /** 学期进度 0..1（超过 1 按 1 画）。 */
    fun progress(hours: Double): Float =
        (hours / TERM_HOURS).coerceIn(0.0, 1.0).toFloat()

    /** 本学期还差多少学时（够了回 0）。 */
    fun remaining(hours: Double): Double = Math.max(0.0, TERM_HOURS - hours)

    /**
     * **今天是本学期的第几天 / 一共多少天**（2026-11-30 用户要求）。
     *
     * @param dayIndex 第几天（**1 起**；开学那天是第 1 天）
     * @param totalDays 本学期一共几天
     * @param passedDays 到今天为止过了几天（含今天），夹在 1..totalDays
     */
    data class DayClock(val dayIndex: Int, val totalDays: Int, val passedDays: Int) {
        val remainingDays: Int get() = (totalDays - passedDays).coerceAtLeast(0)
        val progress: Float
            get() = if (totalDays <= 0) 0f else (passedDays.toFloat() / totalDays).coerceIn(0f, 1f)
        val percent: Int get() = Math.round(progress * 100f)
    }

    /**
     * 算学期天数。**开学日期不知道就回 null**（不拿 20 周硬编一个「第几天」出来）。
     *
     * 区间口径与 [hoursInTerm] 一致：教务给的 `end` 是最后一天，区间含右不开左
     * （开学那天算第 1 天）。
     */
    fun dayClock(
        semesterStart: String,
        termEnd: String = "",
        today: LocalDate = LocalDate.now()
    ): DayClock? {
        val r = effectiveRange(semesterStart, termEnd) ?: return null
        val start = r.first
        val endExclusive = r.second
        val total = java.time.temporal.ChronoUnit.DAYS.between(start, endExclusive).toInt()
        if (total <= 0) return null
        val raw = java.time.temporal.ChronoUnit.DAYS.between(start, today).toInt() + 1
        val idx = raw.coerceIn(1, total)
        return DayClock(dayIndex = idx, totalDays = total, passedDays = idx)
    }

    /** 一行字：`今天是本学期的第 62 天 · 共 140 天（已过 44%，还剩 78 天）`。 */
    fun dayClockLine(clock: DayClock): String =
        "今天是本学期的第 " + clock.dayIndex + " 天 · 共 " + clock.totalDays +
            " 天（已过 " + clock.percent + "%，还剩 " + clock.remainingDays + " 天）"

    /** 界面上那行字（开学日期不知道时说实话，不编区间）。 */
    fun termLine(book: XsBook, semester: Semester, termEnd: String = ""): String {
        val exact = rangeOf(semester.startDate, termEnd)
        val r = exact ?: rangeOf(semester.startDate)
        if (r == null) {
            return "还不知道这一学期哪天开学（去课表页设一下学期起始，或到校历页拉一次校历），所以算不出本学期进度。"
        }
        val hours = hoursInTerm(book, semester.startDate, termEnd)
        val tail = if (remaining(hours) > 0)
            "还差 " + XsRule.hoursText(remaining(hours)) + " 学时"
        else "本学期已达标"
        val undated = book.entries.count { it.date.isBlank() }
        val note = if (undated > 0) "；另有 " + undated + " 条没写日期，算不进本学期" else ""
        // 教务给的区间显示成「起 至 止」，估算的显示成「起 起 20 周」—— 一眼看出这个日期是哪来的
        val span = if (exact != null) r.first.toString() + " 至 " + r.second.minusDays(1).toString()
        else r.first.toString() + " 起 " + WEEKS_PER_TERM + " 周（估算，校历里没读到学期结束日）"
        return semester.label + "（" + span + "）：" + XsRule.hoursText(hours) + " / " +
            XsRule.hoursText(TERM_HOURS) + " 学时，" + tail + note
    }
}
