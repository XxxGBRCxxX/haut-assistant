package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 「今日进度」的阶段判定与进度条口径测试。
 *
 * 时间口径全部沿用 [TimeEngine.TimeRule] 的默认值（08:30 上课、单节 45 分钟、
 * 节内休息 5 分钟、课程之间 20 分钟），所以这些数是**算出来的**、不是写死的：
 *
 * - 第 1-2 节 = 08:30–10:05（95 分钟）
 * - 第 3 节自然起点 = 10:10；但同一门课接在第 1-2 节后面时，按「下课 + 20 分钟」= 10:25
 * - 第 5-6 节 = 14:30–16:35
 * - 第 9 节 = 19:30（本文件里用覆盖时间把它挪到 23:30 造跨零点）
 *
 * 盯的是真会出错的六类事：
 *   1. **边界**：上课那一刻算不算在上课（含）；下课那一刻算不算（不含）。
 *   2. **课间**：10:05–10:25 这一段是「等待上课」，不是「无课」。
 *   3. **跨零点**：23:30 的课到 00:15，第二天凌晨还算「上课」，而且进度条得画那一段。
 *   4. **数据不全不许冒充无课**：没课表 / 不知道今天 / 时间规则读不通，三种都要说清是哪一种。
 *   5. **今天没课与这一周都没课是两句话**，不能混成一句。
 *   6. **进度条**：百分比、第几节、首尾钟点都对得上，且永远不会画出一根没标注的条。
 */
class StatsPhaseTextTest {

    private val rule = TimeEngine.TimeRule()

    /** 2024-01-01 是星期一（与 StatsChartTest 同一个锚点） */
    private fun cal(year: Int, month: Int, day: Int, hour: Int, minute: Int): Calendar {
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, day, hour, minute, 0)
        return c
    }

    private fun at(hour: Int, minute: Int): Int = hour * 60 + minute

    private fun sec(day: Int, from: Int, to: Int, weeks: String = "1-16") = CourseSection(
        day = day,
        startPeriod = from,
        endPeriod = to,
        weeks = weeks,
        periodsRaw = weeks,
        room = "A101",
        teacher = "张老师"
    )

    private fun course(
        id: Long,
        sections: List<CourseSection>,
        name: String = "高等数学",
        override: TimeEngine.CourseOverride = TimeEngine.CourseOverride()
    ) = Course(
        id = id,
        accountId = 1L,
        name = name,
        sections = sections,
        override = override,
        semester = Semester("2024-2025", "3")
    )

    private fun decide(
        courses: List<Course>,
        day: Int,
        now: Int,
        week: Int = 5,
        timeRule: TimeEngine.TimeRule = rule
    ) = StatsPhaseText.decide(courses = courses, rule = timeRule, week = week, dayOfWeek = day, nowMinutes = now)

    // ---------------------------------------------------------------- 时间换算

    @Test
    fun dayOfWeekMatchesProjectConvention() {
        // Calendar 里 1 = 周日，工程口径是 1 = 周一
        assertEquals(1, StatsPhaseText.dayOfWeekOf(cal(2024, 1, 1, 12, 0)))
        assertEquals(2, StatsPhaseText.dayOfWeekOf(cal(2024, 1, 2, 12, 0)))
        assertEquals(7, StatsPhaseText.dayOfWeekOf(cal(2024, 1, 7, 12, 0)))
    }

    @Test
    fun minutesOfDayCountsFromMidnight() {
        assertEquals(0, StatsPhaseText.minutesOfDay(cal(2024, 1, 1, 0, 0)))
        assertEquals(510, StatsPhaseText.minutesOfDay(cal(2024, 1, 1, 8, 30)))
        assertEquals(785, StatsPhaseText.minutesOfDay(cal(2024, 1, 1, 13, 5)))
    }

    // ---------------------------------------------------------------- 三种阶段

    @Test
    fun inClassReportsCoursePeriodEndAndRemainder() {
        val c = course(1L, listOf(sec(1, 1, 2)))
        val p = decide(listOf(c), day = 1, now = at(9, 0))
        assertEquals(StatsPhaseText.STAGE_IN_CLASS, p.stage)
        assertEquals("正在上：高等数学", p.headline)
        assertTrue(p.detail, p.detail.contains("第 1-2 节"))
        assertTrue(p.detail, p.detail.contains("08:30–10:05"))
        assertTrue(p.detail, p.detail.contains("10:05 下课"))
        assertTrue(p.detail, p.detail.contains("还剩 65 分钟"))
        assertEquals(65, p.remainMinutes)
        assertEquals(0, p.donePeriods)
        assertEquals(2, p.totalPeriods)
        assertFalse(p.missing)
        assertFalse(p.allDone)
        val running = p.inClass
        assertTrue(running != null)
        assertEquals(2, running!!.periods)
        assertEquals("周一", p.dayLabel)
        assertEquals("上课", StatsPhaseText.stageLabel(p))
    }

    /** 打铃那一刻就在上课（区间左闭）；下课那一刻就已经下课了（右开） */
    @Test
    fun firstBellCountsAsInClassAndLastMinuteDoesNot() {
        val c = course(1L, listOf(sec(1, 1, 2)))
        val onBell = decide(listOf(c), day = 1, now = at(8, 30))
        assertEquals(StatsPhaseText.STAGE_IN_CLASS, onBell.stage)
        assertEquals(95, onBell.remainMinutes)

        val offBell = decide(listOf(c), day = 1, now = at(10, 5))
        assertEquals(StatsPhaseText.STAGE_FREE, offBell.stage)
        assertEquals(StatsPhaseText.FREE_DONE, offBell.freeReason)
    }

    @Test
    fun waitingBeforeFirstClassSaysWhichClassAndHowLong() {
        val c = course(1L, listOf(sec(1, 1, 2)))
        val p = decide(listOf(c), day = 1, now = at(8, 0))
        assertEquals(StatsPhaseText.STAGE_WAITING, p.stage)
        assertEquals("下一节：高等数学", p.headline)
        assertTrue(p.detail, p.detail.contains("08:30 开始"))
        assertTrue(p.detail, p.detail.contains("还有 30 分钟"))
        val next = p.next
        assertTrue(next != null)
        assertEquals(1, next!!.startPeriod)
        assertEquals("等待上课", StatsPhaseText.stageLabel(p))
        assertEquals(0, p.donePeriods)
    }

    /**
     * 课间（同一门课连堂之间）：第 1-2 节 10:05 下课，第 3-4 节按「下课 + 20 分钟」10:25 开始，
     * 10:15 是「等待上课」，不是「无课」。
     */
    @Test
    fun breakBetweenClassesIsWaitingForTheNextOne() {
        val c = course(1L, listOf(sec(1, 1, 2), sec(1, 3, 4)))
        val p = decide(listOf(c), day = 1, now = at(10, 15))
        assertEquals(StatsPhaseText.STAGE_WAITING, p.stage)
        val next = p.next
        assertTrue(next != null)
        assertEquals(3, next!!.startPeriod)
        assertEquals("10:25", next.startText)
        assertTrue(p.detail, p.detail.contains("还有 10 分钟"))
        assertEquals(2, p.donePeriods)
        assertEquals(4, p.totalPeriods)
        assertFalse(p.allDone)
    }

    /** 最后一节下课之后：无课，说法是「今天的课上完了」，不是「今天没课」 */
    @Test
    fun afterLastClassOfTheDaySaysTheDayIsOver() {
        val c = course(1L, listOf(sec(1, 1, 2), sec(1, 5, 6)))
        val p = decide(listOf(c), day = 1, now = at(18, 0))
        assertEquals(StatsPhaseText.STAGE_FREE, p.stage)
        assertEquals(StatsPhaseText.FREE_DONE, p.freeReason)
        assertEquals("今天的课上完了", p.headline)
        assertEquals(4, p.donePeriods)
        assertEquals(4, p.totalPeriods)
        assertTrue(p.allDone)
        assertTrue(p.detail, p.detail.contains("没有课了"))
    }

    // ---------------------------------------------------------------- 无课的两种说法

    @Test
    fun noClassTodayButThisWeekHasOtherDays() {
        val c = course(1L, listOf(sec(2, 1, 2)))
        val p = decide(listOf(c), day = 1, now = at(9, 0))
        assertEquals(StatsPhaseText.STAGE_FREE, p.stage)
        assertEquals(StatsPhaseText.FREE_TODAY, p.freeReason)
        assertEquals("今天没课", p.headline)
        assertTrue(p.detail, p.detail.contains("周一"))
        assertEquals(0, p.totalPeriods)
        assertEquals("无课", StatsPhaseText.stageLabel(p))
        val progress = StatsPhaseText.progressOf(p)
        assertFalse(progress.hasAxis)
        assertEquals("今天没有课，进度条不画", progress.caption)
    }

    @Test
    fun weekWithoutAnyClassSaysSoInsteadOfTodayOnly() {
        // 课排在第 3 周，现在看的是第 5 周：这一周哪天都没课
        val c = course(1L, listOf(sec(1, 1, 2, weeks = "3")))
        val p = decide(listOf(c), day = 1, now = at(9, 0), week = 5)
        assertEquals(StatsPhaseText.STAGE_FREE, p.stage)
        assertEquals(StatsPhaseText.FREE_WEEK, p.freeReason)
        assertEquals("这一周都没课", p.headline)
        assertTrue(p.detail, p.detail.contains("哪一天都没有课"))
        assertNotEquals(StatsPhaseText.FREE_TODAY, p.headline)
    }

    /** week <= 0 表示还没设过周次，一律不过滤（与课表网格、统计图同口径） */
    @Test
    fun weekZeroDoesNotFilterAnything() {
        val c = course(1L, listOf(sec(1, 1, 2), sec(5, 3, 4)))
        val p = decide(listOf(c), day = 5, now = at(9, 0), week = 0)
        assertEquals(StatsPhaseText.STAGE_WAITING, p.stage)
        assertTrue(p.next != null)
        assertEquals(3, p.next!!.startPeriod)
    }

    // ---------------------------------------------------------------- 数据不全

    @Test
    fun noTimetableSaysSoInsteadOfClaimingNoClass() {
        val p = decide(emptyList(), day = 1, now = at(9, 0))
        assertEquals(StatsPhaseText.STAGE_FREE, p.stage)
        assertTrue(p.missing)
        assertEquals(StatsPhaseText.REASON_NO_TIMETABLE, p.reason)
        assertNotEquals(StatsPhaseText.FREE_TODAY, p.headline)
        assertNotEquals(StatsPhaseText.FREE_WEEK, p.headline)
        assertNotEquals(StatsPhaseText.FREE_DONE, p.headline)
        assertEquals("", p.freeReason)
        assertEquals("算不出来：没有课表", StatsPhaseText.stageLabel(p))
        assertTrue(p.detail, p.detail.contains("课表"))
        val progress = StatsPhaseText.progressOf(p)
        assertFalse(progress.hasAxis)
        assertTrue(progress.note, progress.note.contains(StatsPhaseText.REASON_NO_TIMETABLE))
    }

    @Test
    fun unknownTodaySaysSoInsteadOfClaimingNoClass() {
        val c = course(1L, listOf(sec(1, 1, 2)))
        val p = decide(listOf(c), day = 0, now = at(9, 0))
        assertEquals(StatsPhaseText.STAGE_FREE, p.stage)
        assertEquals(StatsPhaseText.REASON_NO_DAY, p.reason)
        assertEquals("算不出来：不知道今天", StatsPhaseText.stageLabel(p))
        assertNotEquals(StatsPhaseText.FREE_TODAY, p.headline)
        assertTrue(p.detail, p.detail.contains("星期"))
    }

    @Test
    fun brokenTimeRuleSaysSoInsteadOfClaimingNoClass() {
        val c = course(1L, listOf(sec(1, 1, 2)))
        val bad = TimeEngine.TimeRule(durationMinutes = 1)
        assertFalse(bad.sane)
        val p = decide(listOf(c), day = 1, now = at(9, 0), timeRule = bad)
        assertEquals(StatsPhaseText.STAGE_FREE, p.stage)
        assertEquals(StatsPhaseText.REASON_RULE_BAD, p.reason)
        assertEquals("算不出来：时间规则读不通", StatsPhaseText.stageLabel(p))
        assertNotEquals(StatsPhaseText.FREE_TODAY, p.headline)
        // 规则读不通时排出来的时间是垃圾，一段都不许给界面
        assertTrue(p.spans.isEmpty())
        assertFalse(StatsPhaseText.progressOf(p).hasAxis)
    }

    @Test
    fun classOnDayButNoTimeComputedIsNotClaimedAsFree() {
        // 课表里这一天有课，但那一段是脏数据（第 0 节）：
        // 课表网格同样跳过非法分段，所以这里也不拿它当课 —— 说法落回「这一周都没课」，
        // 关键是**不许**因此说成「算不出来」或反过来把脏数据当成一节课。
        val broken = CourseSection(
            day = 1,
            startPeriod = 0,
            endPeriod = 0,
            weeks = "",
            periodsRaw = "",
            room = "A101",
            teacher = "张老师"
        )
        val c = course(1L, listOf(broken))
        assertFalse(broken.valid)
        val p = decide(listOf(c), day = 1, now = at(9, 0))
        assertFalse(p.missing)
        assertEquals(StatsPhaseText.FREE_WEEK, p.freeReason)
        assertTrue(p.spans.isEmpty())
    }

    // ---------------------------------------------------------------- 跨零点

    @Test
    fun classAcrossMidnightIsStillInClassAfterZero() {
        // 周一晚上 23:30 的课，按 45 分钟一节课算到 00:15 下课
        val c = course(1L, listOf(sec(1, 9, 9)), override = TimeEngine.CourseOverride(startTime = "23:30"))
        val p = decide(listOf(c), day = 2, now = at(0, 10))
        assertEquals(StatsPhaseText.STAGE_IN_CLASS, p.stage)
        assertTrue(p.nightCarry)
        val running = p.inClass
        assertTrue(running != null)
        assertEquals("23:30", running!!.startText)
        assertEquals("00:15", running.endText)
        assertTrue(running.wrapsMidnight)
        assertEquals(5, p.remainMinutes)
        assertTrue(p.detail, p.detail.contains("还剩 5 分钟"))
        // 今天（周二）自己一节都没有
        assertEquals(0, p.totalPeriods)
        assertEquals(0, p.donePeriods)
        assertFalse(p.allDone)
    }

    /** 跨零点的夜课，进度条画的就是那一段：89% = 从 23:30 走到 00:10（45 分钟里的 40 分钟） */
    @Test
    fun progressOfCarriedNightClassUsesTheNightSpanAsAxis() {
        val c = course(1L, listOf(sec(1, 9, 9)), override = TimeEngine.CourseOverride(startTime = "23:30"))
        val phase = decide(listOf(c), day = 2, now = at(0, 10))
        val progress = StatsPhaseText.progressOf(phase)
        assertTrue(progress.hasAxis)
        assertEquals(89, progress.percent)
        assertEquals("昨晚 23:30 开始", progress.axisStartText)
        assertEquals("今天 00:15 下课", progress.axisEndText)
        assertTrue(progress.caption, progress.caption.contains("夜课进行中"))
        assertTrue(progress.caption, progress.caption.contains("89%"))
        assertTrue(progress.note, progress.note.contains("夜课"))
        assertTrue(progress.fraction > 0.88f)
        assertTrue(progress.fraction < 0.90f)
    }

    /** 今天自己就有这节夜课（还剩 25 分钟）时，不是「昨天带上来的」，轴照全天的课算 */
    @Test
    fun tonightOwnLateClassIsNotCarryOver() {
        val c = course(1L, listOf(sec(1, 9, 9)), override = TimeEngine.CourseOverride(startTime = "23:30"))
        val p = decide(listOf(c), day = 1, now = at(23, 50))
        assertEquals(StatsPhaseText.STAGE_IN_CLASS, p.stage)
        assertFalse(p.nightCarry)
        assertEquals(1, p.totalPeriods)
        val progress = StatsPhaseText.progressOf(p)
        assertTrue(progress.hasAxis)
        assertEquals(44, progress.percent)
        assertEquals("第一节 23:30", progress.axisStartText)
        assertEquals("最后一节 00:15", progress.axisEndText)
        assertTrue(progress.note, progress.note.contains("跨了零点"))
        assertEquals("今天第 1 节 / 共 1 节 · 44%", progress.caption)
    }

    /**
     * 课已经下课了（单节覆盖成 30 分钟 → 23:30 上到 00:00 整），就不能再说「正在上课」。
     *
     * 这里特意用 `durationMinutes` 而不是 `endTime`：`TimeEngine.buildDay` 只认
     * 「结束时间比开始时间晚」的覆盖（`explicitEnd > start`），而 00:05 这种钟点数
     * 比 23:30 小，写了也会被忽略，段还是到 00:15 —— 会把这个测试骗绿。
     */
    @Test
    fun carriedNightClassIsOverAfterItEnds() {
        val c = course(
            1L,
            listOf(sec(1, 9, 9)),
            override = TimeEngine.CourseOverride(startTime = "23:30", durationMinutes = 30)
        )
        val p = decide(listOf(c), day = 2, now = at(0, 10))
        assertNotEquals(StatsPhaseText.STAGE_IN_CLASS, p.stage)
        assertFalse(p.nightCarry)
        assertEquals(StatsPhaseText.FREE_TODAY, p.freeReason)
    }

    // ---------------------------------------------------------------- 进度条

    @Test
    fun progressCountsFromFirstStartToLastEnd() {
        // 第 1-2 节 08:30–10:05（95 分钟）与第 5-6 节 14:30–16:05（95 分钟）：轴 = 08:30 → 16:05（455 分钟）
        val c = course(1L, listOf(sec(1, 1, 2), sec(1, 5, 6)))
        val phase = decide(listOf(c), day = 1, now = at(9, 0))
        val progress = StatsPhaseText.progressOf(phase)
        assertTrue(progress.hasAxis)
        // 09:00 − 08:30 = 30 分钟；30 / 455 = 6.59% → 7
        assertEquals(7, progress.percent)
        assertEquals("第一节 08:30", progress.axisStartText)
        assertEquals("最后一节 16:05", progress.axisEndText)
        assertEquals("今天第 1 节 / 共 4 节 · 7%", progress.caption)
        assertTrue(progress.note, progress.note.contains("455 分钟"))
        assertTrue(progress.note, progress.note.contains("09:00"))
        assertTrue(progress.fraction > 0.06f)
        assertTrue(progress.fraction < 0.07f)
    }

    @Test
    fun progressOrdinalCountsFinishedPeriods() {
        val c = course(1L, listOf(sec(1, 1, 2), sec(1, 5, 6)))
        // 15:00 在第 5-6 节里，前两节（第 1-2 节）已经上完 → 今天第 3 节
        val phase = decide(listOf(c), day = 1, now = at(15, 0))
        assertEquals(StatsPhaseText.STAGE_IN_CLASS, phase.stage)
        assertEquals(2, phase.donePeriods)
        assertEquals(3, phase.periodOrdinal)
        val progress = StatsPhaseText.progressOf(phase)
        assertEquals("今天第 3 节 / 共 4 节 · 86%", progress.caption)
        assertEquals(86, progress.percent)
    }

    @Test
    fun progressIsFullAfterTheLastClass() {
        val c = course(1L, listOf(sec(1, 1, 2)))
        val phase = decide(listOf(c), day = 1, now = at(18, 0))
        val progress = StatsPhaseText.progressOf(phase)
        assertTrue(progress.hasAxis)
        assertEquals(100, progress.percent)
        assertEquals(1f, progress.fraction, 0.0001f)
        assertEquals("今天 2 节都上完了 · 100%", progress.caption)
    }

    @Test
    fun progressIsZeroBeforeTheFirstClass() {
        val c = course(1L, listOf(sec(1, 1, 2)))
        val phase = decide(listOf(c), day = 1, now = at(6, 0))
        val progress = StatsPhaseText.progressOf(phase)
        assertTrue(progress.hasAxis)
        assertEquals(0, progress.percent)
        assertEquals("还没到第一节课（08:30 开始）· 今天第 1 节 / 共 2 节 · 0%", progress.caption)
    }

    /** 同一天两门课各自按节次自然时间排（不互相串），与课表网格一致 */
    @Test
    fun twoCoursesOnTheSameDayDoNotChainIntoEachOther() {
        val a = course(1L, listOf(sec(1, 1, 2)), name = "高等数学")
        val b = course(2L, listOf(sec(1, 3, 4)), name = "大学英语")
        val p = decide(listOf(a, b), day = 1, now = at(10, 30))
        assertEquals(StatsPhaseText.STAGE_IN_CLASS, p.stage)
        assertTrue(p.inClass != null)
        assertEquals("大学英语", p.inClass!!.name)
        // 第 3 节的自然起点是 10:25（第 2→3 节之间 20 分钟大课间），不是「上一门下课 + 20 分钟」推出来的
        assertEquals("10:25", p.inClass!!.startText)
        // 10:07 还没到第 3 节（高等数学 10:05 就下课了）→ 等待上课
        val gap = decide(listOf(a, b), day = 1, now = at(10, 7))
        assertEquals(StatsPhaseText.STAGE_WAITING, gap.stage)
        assertTrue(gap.next != null)
        assertEquals("大学英语", gap.next!!.name)
    }

    @Test
    fun spansAreSortedByStartTime() {
        val c = course(1L, listOf(sec(1, 5, 6), sec(1, 1, 2)))
        val p = decide(listOf(c), day = 1, now = at(6, 0))
        assertEquals(2, p.spans.size)
        assertEquals(1, p.spans[0].startPeriod)
        assertEquals(5, p.spans[1].startPeriod)
        assertEquals(4, p.totalPeriods)
    }

    // ---------------------------------------------------------------- 小文案

    @Test
    fun remainTextNeverSaysZeroMinutes() {
        assertEquals("不到 1 分钟", StatsPhaseText.remainText(0))
        assertEquals("不到 1 分钟", StatsPhaseText.remainText(-5))
        assertEquals("1 分钟", StatsPhaseText.remainText(1))
        assertEquals("65 分钟", StatsPhaseText.remainText(65))
    }

    @Test
    fun spanPeriodLabelHasBothForms() {
        val c = course(1L, listOf(sec(1, 1, 2), sec(1, 5, 5)))
        val p = decide(listOf(c), day = 1, now = at(6, 0))
        assertEquals("第 1-2 节", p.spans[0].periodLabel)
        assertEquals("第 5 节", p.spans[1].periodLabel)
        assertEquals("08:30–10:05", p.spans[0].timeLabel)
        assertEquals(2, p.spans[0].periods)
        assertEquals(1, p.spans[1].periods)
    }

    @Test
    fun occursAtTreatsBlankOrUnknownWeeksAsEveryWeek() {
        assertTrue(StatsPhaseText.occursAt("", 9))
        assertTrue(StatsPhaseText.occursAt("不是周次", 9))
        assertTrue(StatsPhaseText.occursAt("1-16", 9))
        assertFalse(StatsPhaseText.occursAt("1-8", 9))
        // 还没设过周次（<= 0）一律不过滤
        assertTrue(StatsPhaseText.occursAt("1-8", 0))
    }

    @Test
    fun hasClassHelpersLookAtTheRightScope() {
        val c = course(1L, listOf(sec(1, 1, 2), sec(3, 1, 2, weeks = "6")))
        assertTrue(StatsPhaseText.hasClassOn(listOf(c), day = 1, week = 5))
        assertFalse(StatsPhaseText.hasClassOn(listOf(c), day = 3, week = 5))
        assertTrue(StatsPhaseText.hasClassOn(listOf(c), day = 3, week = 6))
        assertTrue(StatsPhaseText.hasClassInWeek(listOf(c), week = 5))
        assertFalse(StatsPhaseText.hasClassInWeek(listOf(c), week = 20))
        assertFalse(StatsPhaseText.hasClassOn(listOf(c), day = 0, week = 5))
        assertFalse(StatsPhaseText.hasClassInWeek(emptyList(), week = 5))
    }
}
