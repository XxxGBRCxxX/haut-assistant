package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.Semester
import com.haut.assistant.ui.timetable.WeekLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 「学习统计」两组曲线的算术测试。
 *
 * 盯的是真会出错的四类事：
 *   1. **星期换算**：`java.util.Calendar` 是 1 = 周日，工程口径是 1 = 周一，
 *      差一天就会把周日的课算到周一（这里的锚点是 2024-01-01 星期一）。
 *   2. **一天多段要相加**：上午一门、下午一门，不能只算第一段。
 *   3. **周次过滤**：空周次算每周（与课表网格一致），出了范围就不算。
 *   4. **绩点空值**：算不出绩点的学期不进曲线，但必须出现在口径说明里 ——
 *      少一个学期不吭声，用户会以为成绩丢了。
 */
class StatsChartTest {

    private val defaultRule = TimeEngine.TimeRule()

    /** 2024-01-01 是星期一（已核对），拿它当「今天」 */
    private fun cal(year: Int, month: Int, day: Int): Calendar {
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, day, 12, 0, 0)
        return c
    }

    private val monday: Calendar get() = cal(2024, 1, 1)

    private fun sec(
        day: Int,
        from: Int,
        to: Int,
        weeks: String = "1-16"
    ) = CourseSection(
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
        name: String = "高等数学",
        sections: List<CourseSection>,
        override: TimeEngine.CourseOverride = TimeEngine.CourseOverride()
    ) = Course(
        id = id,
        accountId = 1L,
        name = name,
        sections = sections,
        override = override,
        semester = Semester("2024-2025", "3")
    )

    private fun grade(
        xnm: String,
        xqm: String,
        cj: String = "90",
        xf: String = "3",
        jd: String = "",
        kslx: String = ""
    ) = Grade(
        kch = "K-$xnm-$xqm-$cj",
        kcmc = "某门课",
        xf = xf,
        cj = cj,
        jd = jd,
        kslx = kslx,
        xnm = xnm,
        xqm = xqm
    )

    /**
     * 以 2024-01-01（周一）为今天，取「今天」那个点的**小时数**。
     *
     * 2026-11-30 纵轴改成小时以后，值只有一位小数（95 分钟 = 1.6 小时），
     * 再乘回分钟会差 1 —— 所以断言按小时比、给 0.05 的容差；
     * 想核精确分钟用 `Point.minutes`（那一列没被四舍五入）。
     */
    private fun todayHours(
        courses: List<Course>,
        week: Int = 0,
        rule: TimeEngine.TimeRule = defaultRule
    ): Float = StatsChart.classMinutesByDay(courses, rule, week, days = 7, today = monday)
        .points.last().value

    // ---------------------------------------------------------------- 7 天窗口

    @Test
    fun sevenDayWindowHasSevenPointsEndingToday() {
        val s = StatsChart.classMinutesByDay(emptyList(), defaultRule, week = 0, days = 7, today = monday)
        assertEquals(7, s.points.size)
        assertEquals("今天", s.points.last().label)
    }

    /** 锚点校验：2024-01-01 是周一，那 7 天窗口的第一天就是 6 天前的周二 */
    @Test
    fun sevenDayWindowStartsAtTuesdayWhenTodayIsMonday() {
        val s = StatsChart.classMinutesByDay(emptyList(), defaultRule, week = 0, days = 7, today = monday)
        assertEquals(
            listOf("周二", "周三", "周四", "周五", "周六", "周日", "今天"),
            s.points.map { it.label }
        )
    }

    @Test
    fun daysParameterChangesWindowSize() {
        val s = StatsChart.classMinutesByDay(emptyList(), defaultRule, week = 0, days = 3, today = monday)
        assertEquals(3, s.points.size)
        assertEquals("周六", s.points.first().label)
        assertEquals("今天", s.points.last().label)
    }

    /** 同一天里两段课（同一门课的两个分段）都要算进去 */
    @Test
    fun twoSectionsOnSameDayAreBothCounted() {
        val c = course(1L, sections = listOf(sec(1, 1, 2), sec(1, 5, 6)))
        // 上午 1-2 节 95 分钟 + 下午 5-6 节 95 分钟
        assertEquals(3.2f, todayHours(listOf(c)), 0.05f)
    }

    @Test
    fun twoCoursesOnDifferentDaysLandOnTheirOwnPoints() {
        val mon = course(1L, name = "周一课", sections = listOf(sec(1, 1, 2)))
        val tue = course(2L, name = "周二课", sections = listOf(sec(2, 1, 2)))
        val s = StatsChart.classMinutesByDay(listOf(mon, tue), defaultRule, week = 0, days = 7, today = monday)
        // 周二是窗口里最早的那天
        assertEquals(1.6f, s.points.first().value, 0.05f)
        // 今天是周一
        assertEquals(1.6f, s.points.last().value, 0.05f)
        // 中间几天没有课
        assertEquals(0f, s.points[2].value, 0.01f)
    }

    // ---------------------------------------------------------------- 周次过滤

    @Test
    fun weekZeroDoesNotFilterByWeek() {
        val c = course(1L, sections = listOf(sec(1, 1, 2, weeks = "5")))
        assertEquals(1.6f, todayHours(listOf(c), week = 0), 0.05f)
    }

    @Test
    fun weekInsideRangeIsCounted() {
        val c = course(1L, sections = listOf(sec(1, 1, 2, weeks = "5")))
        assertEquals(1.6f, todayHours(listOf(c), week = 5), 0.05f)
    }

    @Test
    fun weekOutsideRangeIsNotCounted() {
        val c = course(1L, sections = listOf(sec(1, 1, 2, weeks = "1-16")))
        assertEquals(0f, todayHours(listOf(c), week = 17), 0.01f)
    }

    /** 空周次按「每周」算 —— 跟课表网格一致，否则会出现课表上有课、统计里 0 分钟 */
    @Test
    fun blankWeeksCountAsEveryWeek() {
        val c = course(1L, sections = listOf(sec(1, 1, 2, weeks = "")))
        assertEquals(1.6f, todayHours(listOf(c), week = 9), 0.05f)
    }

    // ---------------------------------------------------------------- 单课覆盖时间

    @Test
    fun courseOverrideChangesMinutes() {
        val plain = course(1L, sections = listOf(sec(1, 1, 2)))
        val custom = course(
            2L,
            sections = listOf(sec(1, 1, 2)),
            override = TimeEngine.CourseOverride(
                startTime = "10:00",
                durationMinutes = 60,
                breakInCourse = 0
            )
        )
        val plainHours = todayHours(listOf(plain))
        val customHours = todayHours(listOf(custom))
        assertEquals(1.6f, plainHours, 0.05f)

        // 期望值不再手算一遍，而是直接问布局层要（统计就是按它算的）
        val dayOnly = custom.copy(sections = custom.sections.filter { it.day == 1 })
        var expected = 0
        for (slot in WeekLayout.slotsOf(dayOnly, defaultRule)) {
            expected += (TimeEngine.toMinutes(slot.end) ?: 0) - (TimeEngine.toMinutes(slot.start) ?: 0)
        }
        assertEquals(StatsChart.hoursOf(expected), customHours, 0.05f)
        assertTrue("覆盖了时长之后应该比全局规则更长", customHours > plainHours)
    }

    // ---------------------------------------------------------------- 人话

    @Test
    fun minutesTextZero() {
        assertEquals("0 分钟", StatsChart.minutesText(0))
    }

    @Test
    fun minutesTextUnderOneHour() {
        assertEquals("59 分钟", StatsChart.minutesText(59))
    }

    @Test
    fun minutesTextExactlyOneHour() {
        assertEquals("1 小时", StatsChart.minutesText(60))
    }

    @Test
    fun minutesTextOneAndHalfHour() {
        assertEquals("1 小时 30 分", StatsChart.minutesText(90))
    }

    @Test
    fun minutesTextOverTwoHours() {
        assertEquals("2 小时 5 分", StatsChart.minutesText(125))
    }

    @Test
    fun minutesTextNeverGoesNegative() {
        assertEquals("0 分钟", StatsChart.minutesText(-30))
    }

    @Test
    fun numberTextDropsTrailingZero() {
        assertEquals("28", StatsChart.numberText(28.0))
        assertEquals("27.5", StatsChart.numberText(27.5))
    }

    // ---------------------------------------------------------------- 明细与汇总

    @Test
    fun detailMentionsDateWeekdayCountAndTotal() {
        val c = course(1L, sections = listOf(sec(1, 1, 2), sec(1, 5, 6)))
        val s = StatsChart.classMinutesByDay(listOf(c), defaultRule, week = 0, days = 7, today = monday)
        val detail = s.points.last().detail
        assertTrue(detail, detail.contains("1 月 1 日"))
        assertTrue(detail, detail.contains("周一"))
        assertTrue(detail, detail.contains("2 节课"))
        assertTrue(detail, detail.contains("3.2 小时"))
        // 明细里也必须有分钟数（核账用），不能只有小时
        assertTrue(detail, detail.contains("190 分钟"))
    }

    @Test
    fun detailSaysNoClassOnEmptyDay() {
        val s = StatsChart.classMinutesByDay(emptyList(), defaultRule, week = 0, days = 7, today = monday)
        assertTrue(s.points.last().detail.contains("没有课"))
    }

    @Test
    fun emptyMinutesSeriesIsEmpty() {
        val s = StatsChart.classMinutesByDay(emptyList(), defaultRule, week = 0, days = 7, today = monday)
        assertTrue(StatsChart.isEmptySeries(s))
        assertEquals("还没有数据", StatsChart.totalText(s))
    }

    @Test
    fun allZeroMinutesSeriesIsEmpty() {
        // 一门**一段都没有**的课（教务常见：课还没排完就建了课程记录）
        // 注意不能用「排在某一天、但你挑的 7 天窗口里没那天」来造 0：
        // 7 个连续日历天必然把星期一…星期日各覆盖一次，任何一个 day 都会落在窗口里。
        val c = course(1L, sections = emptyList())
        val s = StatsChart.classMinutesByDay(listOf(c), defaultRule, week = 0, days = 7, today = monday)
        assertTrue(StatsChart.isEmptySeries(s))
        assertEquals("还没有数据", StatsChart.totalText(s))
    }

    @Test
    fun totalTextSumsHours() {
        val c = course(1L, sections = listOf(sec(1, 1, 2)))
        val s = StatsChart.classMinutesByDay(listOf(c), defaultRule, week = 0, days = 7, today = monday)
        // 2026-11-30 起改成小时制：小时在前，分钟留在括号里核账
        assertEquals("共 7 天 · 1.6 小时（95 分钟）", StatsChart.totalText(s))
    }

    /** 分钟只按分钟说：图上每个点的标注、明细里的括号都必须真的是分钟数 */
    @Test
    fun minutesOnlyTextNeverUsesHours() {
        assertEquals("0 分钟", StatsChart.minutesOnlyText(0))
        assertEquals("45 分钟", StatsChart.minutesOnlyText(45))
        assertEquals("95 分钟", StatsChart.minutesOnlyText(95))
        assertEquals("270 分钟", StatsChart.minutesOnlyText(270))
        assertEquals("0 分钟", StatsChart.minutesOnlyText(-30))
    }

    @Test
    fun pointLabelIsMinutesForClassSeries() {
        val s = StatsChart.Series(
            name = "x",
            unit = StatsChart.UNIT_MINUTES,
            points = listOf(
                StatsChart.Point("周一", 45f, "45 分钟", "d1"),
                StatsChart.Point("今天", 95f, "1 小时 35 分", "d2")
            ),
            note = "n"
        )
        assertEquals("45 分钟", StatsChart.pointLabel(s, 0))
        // 点上的标注不能是「1 小时 35 分」那种说法 —— 必须真的是分钟
        assertEquals("95 分钟", StatsChart.pointLabel(s, 1))
        // 越界不抛异常，只回空串（图上多画一行文字不该让整页崩掉）
        assertEquals("", StatsChart.pointLabel(s, 2))
    }

    @Test
    fun pointLabelKeepsGpaText() {
        val s = StatsChart.Series(
            name = "g",
            unit = StatsChart.UNIT_GPA,
            points = listOf(StatsChart.Point("第一学期", 3.42f, "3.42", "d1")),
            note = "n"
        )
        assertEquals("3.42", StatsChart.pointLabel(s, 0))
    }

    @Test
    fun classSeriesNameSaysHours() {
        val c = course(1L, sections = listOf(sec(1, 1, 2)))
        val s = StatsChart.classMinutesByDay(listOf(c), defaultRule, week = 0, days = 7, today = monday)
        assertEquals("近 7 天上课时长（小时）", s.name)
        assertEquals(StatsChart.UNIT_HOURS, s.unit)
    }

    @Test
    fun highlightMentionsRecentAndTop() {
        val s = StatsChart.Series(
            name = "x",
            unit = StatsChart.UNIT_MINUTES,
            points = listOf(
                StatsChart.Point("周一", 120f, "2 小时", "d1"),
                StatsChart.Point("今天", 60f, "1 小时", "d2")
            ),
            note = "n"
        )
        val text = StatsChart.highlightText(s)
        assertTrue(text, text.contains("最近（今天）1 小时（60 分钟）"))
        assertTrue(text, text.contains("最高：周一 2 小时（120 分钟）"))
    }

    /** 最高点就是今天时不再重复写一遍「最高」——否则一句话里两个数字看着像打架 */
    @Test
    fun highlightSkipsTopWhenTopIsToday() {
        val s = StatsChart.Series(
            name = "x",
            unit = StatsChart.UNIT_MINUTES,
            points = listOf(
                StatsChart.Point("周一", 60f, "1 小时", "d1"),
                StatsChart.Point("今天", 120f, "2 小时", "d2")
            ),
            note = "n"
        )
        val text = StatsChart.highlightText(s)
        assertTrue(text, text.contains("最近（今天）2 小时（120 分钟）"))
        assertTrue(text, !text.contains("最高"))
    }

    // ---------------------------------------------------------------- 绩点

    @Test
    fun gpaTermsFollowTeachingOrder() {
        val grades = listOf(
            grade("2024-2025", "12"),
            grade("2024-2025", "16"),
            grade("2024-2025", "3")
        )
        val s = StatsChart.gpaByTerm(grades)
        assertEquals(listOf("第一学期", "第二学期", "第三学期"), s.points.map { it.label })
        assertEquals(StatsChart.UNIT_GPA, s.unit)
    }

    @Test
    fun gpaTermsSortBySchoolYearFirst() {
        val grades = listOf(
            grade("2025-2026", "3"),
            grade("2023-2024", "12"),
            grade("2024-2025", "3")
        )
        val s = StatsChart.gpaByTerm(grades)
        // 学年升序：2023-2024 第二学期 → 2024-2025 第一学期 → 2025-2026 第一学期
        assertEquals(
            listOf("第二学期", "第一学期", "第一学期"),
            s.points.map { it.label }
        )
        // 学年升序：2023-2024 在前，2025-2026 在最后
        assertTrue(s.points.first().detail.contains("2023-2024"))
        assertTrue(s.points.last().detail.contains("2025-2026"))
    }

    @Test
    fun unknownTermCodeGoesLast() {
        val grades = listOf(grade("2024-2025", "9"), grade("2024-2025", "3"))
        val s = StatsChart.gpaByTerm(grades)
        assertEquals(listOf("第一学期", "学期(9)"), s.points.map { it.label })
    }

    @Test
    fun termWithoutGpaIsSkippedButMentioned() {
        val grades = listOf(
            grade("2024-2025", "3"),
            grade("2024-2025", "12", kslx = "缓考")
        )
        val s = StatsChart.gpaByTerm(grades)
        assertEquals(1, s.points.size)
        assertEquals("第一学期", s.points.first().label)
        assertTrue(s.note, s.note.contains("1 个学期"))
        assertTrue(s.note, s.note.contains("没有画进来"))
    }

    @Test
    fun noteDoesNotMentionSkippedTermsWhenThereAreNone() {
        val s = StatsChart.gpaByTerm(listOf(grade("2024-2025", "3")))
        assertFalse(s.note.contains("没有画进来"))
    }

    @Test
    fun gpaValueTextKeepsTwoDecimals() {
        val s = StatsChart.gpaByTerm(listOf(grade("2024-2025", "3", cj = "84", xf = "3")))
        assertEquals("3.40", s.points.first().valueText)
        assertEquals(3.4f, s.points.first().value, 0.001f)
    }

    @Test
    fun gpaDetailMentionsCourseCountAndCredit() {
        val s = StatsChart.gpaByTerm(
            listOf(
                grade("2024-2025", "3", cj = "90", xf = "3"),
                grade("2024-2025", "3", cj = "80", xf = "2")
            )
        )
        val detail = s.points.first().detail
        assertTrue(detail, detail.contains("2024-2025 第一学期"))
        assertTrue(detail, detail.contains("2 门课"))
        assertTrue(detail, detail.contains("5 学分"))
    }

    @Test
    fun emptyGpaSeriesSaysNoData() {
        val s = StatsChart.gpaByTerm(emptyList())
        assertTrue(StatsChart.isEmptySeries(s))
        assertEquals("还没有数据", StatsChart.totalText(s))
    }

    @Test
    fun gpaTotalCountsTerms() {
        val s = StatsChart.gpaByTerm(
            listOf(grade("2024-2025", "3"), grade("2024-2025", "12"))
        )
        assertEquals("一共 2 个学期", StatsChart.totalText(s))
    }

    /**
     * 0.00 是**算得出来**的绩点（整学期都刚好及格，教务给的绩点就是 0），
     * 不能说成「还没有数据」—— 这一条钉住 [StatsChart.isEmptySeries] 对绩点的例外。
     */
    @Test
    fun zeroGpaTermIsNotTreatedAsEmpty() {
        val s = StatsChart.gpaByTerm(listOf(grade("2024-2025", "3", cj = "60", jd = "0", xf = "3")))
        assertEquals(1, s.points.size)
        assertEquals("0.00", s.points.first().valueText)
        assertFalse(StatsChart.isEmptySeries(s))
    }

    // ---------------------------------------------------------------- 纵轴

    @Test
    fun axisBoundsOfEmptyValues() {
        assertEquals(0f, StatsChart.axisBounds(emptyList()).first, 0.001f)
        assertEquals(1f, StatsChart.axisBounds(emptyList()).second, 0.001f)
    }

    @Test
    fun axisBoundsOfAllEqualValues() {
        val b = StatsChart.axisBounds(listOf(4f, 4f, 4f))
        assertEquals(0f, b.first, 0.001f)
        assertEquals(4f, b.second, 0.001f)
    }

    @Test
    fun axisBoundsOfAllZeroValues() {
        val b = StatsChart.axisBounds(listOf(0f, 0f))
        assertEquals(0f, b.first, 0.001f)
        assertEquals(1f, b.second, 0.001f)
    }

    /** 上课时长与绩点都是非负数，这时下界就该是 0，曲线才从底边起 */
    @Test
    fun axisBoundsLowerIsZeroWhenValuesAreNotNegative() {
        val b = StatsChart.axisBounds(listOf(0f, 8f, 3f))
        assertEquals(0f, b.first, 0.001f)
        assertEquals(8f, b.second, 0.001f)
    }

    /** 真出现负数（例如以后要画「比上周少多少」）时得给负数留出空间，不能被 0 截掉 */
    @Test
    fun axisBoundsKeepsRoomForNegativeValues() {
        val b = StatsChart.axisBounds(listOf(-3f, 8f))
        assertTrue("下界要包住 -3", b.first <= -3f)
        assertTrue(b.second >= 8f)
    }

    @Test
    fun axisUpperBoundIsNeverBelowMax() {
        for (v in listOf(1f, 3.42f, 95f, 125f, 640f, 0.5f)) {
            val b = StatsChart.axisBounds(listOf(v, v / 2f))
            assertTrue("$v 的上界是 ${b.second}", b.second >= v)
            assertTrue("下界不能大于上界", b.first <= b.second)
        }
    }

    @Test
    fun axisTicksIncludeBothEnds() {
        val ticks = StatsChart.axisTicks(0f to 100f, count = 4)
        assertEquals(5, ticks.size)
        assertEquals(0f, ticks.first(), 0.001f)
        assertEquals(100f, ticks.last(), 0.001f)
    }

    @Test
    fun axisTicksAreEvenlySpaced() {
        val ticks = StatsChart.axisTicks(0f to 100f, count = 4)
        val step = ticks[1] - ticks[0]
        for (i in 1 until ticks.size) {
            assertEquals(step, ticks[i] - ticks[i - 1], 0.001f)
        }
    }

    @Test
    fun axisTicksOfDegenerateRangeDoNotCrash() {
        val ticks = StatsChart.axisTicks(5f to 5f, count = 4)
        assertEquals(1, ticks.size)
        assertEquals(5f, ticks.first(), 0.001f)
    }
}
