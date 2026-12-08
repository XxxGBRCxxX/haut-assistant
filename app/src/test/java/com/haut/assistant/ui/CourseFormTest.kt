package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CourseForm] 的单测。
 *
 * 这一层是「表单文本 ↔ 领域模型」的全部翻译，出错的表现都不是崩溃而是**安静地存错**：
 * 节次打歪存成 0、周次认不出存成空（空串在课表上的含义是「每周都上」）、
 * 学分被吞成空串。所以这里每条断言盯的都是「错的东西有没有被拒绝、对不对得上」。
 *
 * 断言用 `contains` 而不是整串相等：错误文案是给人看的，措辞会改；
 * 但「错在哪一项」不能改 —— 下面钉的就是这个。
 */
class CourseFormTest {

    // ---------------------------------------------------------------- 校验：基本信息

    @Test
    fun emptyNameIsRejected() {
        val errors = errors(name = "   ")
        assertTrue(hasError(errors, "课程名不能为空"))
    }

    @Test
    fun noSectionIsRejected() {
        val errors = errors(sections = emptyList())
        assertTrue(hasError(errors, "至少要有一段上课时间"))
    }

    @Test
    fun periodOutOfRangeIsRejected() {
        // 一学期 11 节（河南工业大学本科作息），上限跟着 TimeEngine 走，不许写死
        assertEquals(TimeEngine.PERIOD_COUNT, CourseForm.MAX_PERIODS)
        assertEquals(11, CourseForm.MAX_PERIODS)
        assertTrue(hasError(errors(sections = listOf(section(1, 0, 2))), "起始节次要在 1 到 11 之间"))
        assertTrue(hasError(errors(sections = listOf(section(1, 1, 12))), "结束节次要在 1 到 11 之间"))
        assertTrue(hasError(errors(sections = listOf(section(1, 1, 99))), "结束节次要在 1 到 11 之间"))
    }

    @Test
    fun periodThatIsNotANumberIsRejected() {
        val bad = CourseForm.SectionInput(day = 1, startPeriodText = "三", endPeriodText = "4")
        val errors = errors(sections = listOf(bad))
        assertTrue(hasError(errors, "起始节次"))
        assertTrue(hasError(errors, "不是数字"))
    }

    @Test
    fun startLaterThanEndIsRejected() {
        val errors = errors(sections = listOf(section(1, 5, 3)))
        assertTrue(hasError(errors, "起始节次比结束节次晚"))
    }

    // ---------------------------------------------------------------- 校验：周次

    @Test
    fun weekTextThatCannotBeParsedIsRejectedWithTheReason() {
        val errors = errors(weeksRaw = "未安排")
        assertTrue(hasError(errors, "周次认不出来"))
        // 原因原文照抄 WeekParser 的说法，不换成「格式不对」这种没法照做的提示
        assertTrue(hasError(errors, WeekParser.parse("未安排").reason))
    }

    @Test
    fun emptyWeekTextIsRejected() {
        assertTrue(hasError(errors(weeksRaw = ""), "周次不能为空"))
        assertTrue(hasError(errors(weeksRaw = "   "), "周次不能为空"))
    }

    @Test
    fun weeksAreParsedToTheExpectedSets() {
        assertEquals((1..16).toSet(), CourseForm.parseWeeks("1-16周"))
        assertEquals((1..8).toSet() + (10..16).toSet(), CourseForm.parseWeeks("1-8,10-16"))
        assertEquals((1..19 step 2).toSet(), CourseForm.parseWeeks("1-20周(单)"))
        assertEquals(setOf(3), CourseForm.parseWeeks("3"))
        assertTrue(CourseForm.parseWeeks("未安排").isEmpty())
        assertTrue(CourseForm.parseWeeks("").isEmpty())
    }

    @Test
    fun weeksSummarySpeaksPlainChinese() {
        assertEquals("第 1 到 16 周，共 16 周", CourseForm.weeksSummary("1-16周"))
        assertEquals("第 1 到 19 周的单周，共 10 周", CourseForm.weeksSummary("1-20周(单)"))
        assertEquals("第 3 周，共 1 周", CourseForm.weeksSummary("3"))
        // 认不出时给原因原文，界面拿它当错误提示显示
        assertEquals(WeekParser.parse("未安排").reason, CourseForm.weeksSummary("未安排"))
    }

    // ---------------------------------------------------------------- 校验：同一门课自己的分段

    @Test
    fun overlappingSectionsOfTheSameCourseAreRejected() {
        val errors = errors(sections = listOf(section(1, 1, 2), section(1, 2, 4)))
        assertTrue(hasError(errors, "同一天同一时段重叠"))
    }

    @Test
    fun separatedSectionsOfTheSameCoursePass() {
        val errors = errors(sections = listOf(section(1, 1, 2), section(1, 3, 4), section(3, 1, 2)))
        assertTrue(errors.isEmpty())
    }

    // ---------------------------------------------------------------- 学分

    @Test
    fun knownCreditTextIsNormalized() {
        assertEquals("2", CourseForm.parseCredit("2"))
        assertEquals("2.5", CourseForm.parseCredit("2.5"))
        assertEquals("2", CourseForm.parseCredit("2.0"))
        assertEquals("2.5", CourseForm.parseCredit("2.50"))
        assertEquals("3", CourseForm.parseCredit(" 3 "))
    }

    @Test
    fun unknownCreditTextIsReturnedVerbatim() {
        // 认不出就原样返回，绝不回空串把用户写的字吞掉
        assertEquals("两分", CourseForm.parseCredit("两分"))
        assertEquals("2分", CourseForm.parseCredit("2分"))
        assertEquals("abc", CourseForm.parseCredit("abc"))
        assertEquals("1/2", CourseForm.parseCredit("1/2"))
        assertEquals("", CourseForm.parseCredit("   "))
    }

    @Test
    fun creditThatIsNotANumberIsReportedByValidate() {
        assertTrue(hasError(errors(credit = "两分"), "学分"))
        assertTrue(hasError(errors(credit = "2分"), "不是数字"))
        // 合法的与留空的都不报错
        assertTrue(errors(credit = "2").isEmpty())
        assertTrue(errors(credit = "2.0").isEmpty())
        assertTrue(errors(credit = "").isEmpty())
    }

    // ---------------------------------------------------------------- 转换

    @Test
    fun toCourseTrimsAndNormalizesEveryField() {
        val course = CourseForm.toCourse(
            id = 0L,
            accountId = 9L,
            name = "  高等数学  ",
            teacher = " 张老师 ",
            credit = "2.50",
            weeksRaw = "1-16周",
            sections = listOf(section(1, 1, 2, room = " A101 "), section(3, 3, 3))
        )
        assertEquals(0L, course.id)
        assertEquals(9L, course.accountId)
        assertEquals("高等数学", course.name)
        assertEquals("张老师", course.teacher)
        assertEquals("2.5", course.credit)
        assertEquals(2, course.sections.size)
        assertEquals("1-16", course.sections[0].weeks)
        assertEquals("1-2", course.sections[0].periodsRaw)
        assertEquals("A101", course.sections[0].room)
        // 分段自己没写老师时回落成课程那一栏的老师
        assertEquals("张老师", course.sections[0].teacher)
        assertEquals("3", course.sections[1].periodsRaw)
        assertTrue(course.isLocal)
    }

    @Test
    fun toFormRoundTripsWithoutLosingFields() {
        val base = Course(
            id = 7L,
            accountId = 3L,
            name = "高等数学",
            code = "MATH101",
            teacher = "张老师",
            credit = "3",
            sections = listOf(
                CourseSection(
                    day = 1, startPeriod = 1, endPeriod = 2,
                    weeks = "1-16", periodsRaw = "1-2", room = "A101", teacher = "张老师"
                ),
                CourseSection(
                    day = 3, startPeriod = 3, endPeriod = 4,
                    weeks = "1-16", periodsRaw = "3-4", room = "B202", teacher = "李老师"
                )
            ),
            isLocal = false,
            override = TimeEngine.CourseOverride(startTime = "08:00", durationMinutes = 50),
            remindEnabled = true,
            remindMinutes = 30,
            colorOverride = 0xFF0000,
            semester = Semester("2024-2025", "1"),
            note = "带计算器"
        )

        val form = CourseForm.toForm(base)
        // 摊回表单之后必须还是能通过校验的（不然用户一进编辑页就存不回去）
        assertTrue(CourseForm.validate(form.name, form.teacher, form.credit, form.weeksRaw, form.sections).isEmpty())

        val again = CourseForm.applyTo(base, form)
        assertEquals(7L, again.id)
        assertEquals(3L, again.accountId)
        assertEquals("高等数学", again.name)
        assertEquals("张老师", again.teacher)
        assertEquals("3", again.credit)
        assertEquals("带计算器", again.note)
        assertEquals("MATH101", again.code)
        assertFalse(again.isLocal)
        assertEquals("2024-2025", again.semester.xnm)
        assertEquals("1", again.semester.xqm)
        assertEquals("08:00", again.override.startTime)
        assertEquals(50, again.override.durationMinutes ?: 0)
        // 表单上没编辑的提醒与颜色不许被保存顺手清掉
        assertTrue(again.remindEnabled)
        assertEquals(30, again.remindMinutes)
        assertEquals(0xFF0000, again.colorOverride)
        assertEquals(2, again.sections.size)
        assertEquals(1, again.sections[0].day)
        assertEquals(1, again.sections[0].startPeriod)
        assertEquals(2, again.sections[0].endPeriod)
        assertEquals("1-16", again.sections[0].weeks)
        assertEquals("A101", again.sections[0].room)
        // 教务给的分段老师（同一门课两个老师）原样保留
        assertEquals("李老师", again.sections[1].teacher)
        assertEquals(3, again.sections[1].day)
    }

    @Test
    fun nextSectionContinuesAfterTheLastOne() {
        val first = CourseForm.nextSection(emptyList())
        assertEquals(1, first.day)
        assertEquals("1", first.startPeriodText)
        assertEquals("2", first.endPeriodText)

        val after = CourseForm.nextSection(listOf(section(3, 5, 6)))
        assertEquals(3, after.day)
        assertEquals("7", after.startPeriodText)
        assertEquals("8", after.endPeriodText)

        // 已经排到第 12 节就没法往后接了，回周一第 1-2 节
        val wrapped = CourseForm.nextSection(listOf(section(3, 11, 12)))
        assertEquals(1, wrapped.day)
        assertEquals("1", wrapped.startPeriodText)
        assertEquals("2", wrapped.endPeriodText)
    }

    // ---------------------------------------------------------------- 与账号里其它课的冲突

    @Test
    fun clashesFindAnotherCourseInTheSameSlot() {
        val existing = Course(
            id = 1L, accountId = 3L, name = "高等数学",
            sections = listOf(CourseSection(day = 1, startPeriod = 1, endPeriod = 4, weeks = "1-16"))
        )
        val candidate = candidateOf("大学物理", "1-16周", section(1, 3, 4))

        val found = CourseForm.clashes(listOf(existing), candidate)
        assertEquals(1, found.size)
        assertEquals("高等数学", found[0].otherName)
        assertEquals(1, found[0].day)
        assertEquals(3, found[0].startPeriod)
        assertEquals(4, found[0].endPeriod)
        assertEquals(1, found[0].otherStartPeriod)
        assertEquals(4, found[0].otherEndPeriod)
        assertTrue(found[0].weeks.isNotEmpty())
    }

    @Test
    fun clashesIgnoreOtherDaysDisjointWeeksAndAdjacentPeriods() {
        val monday = Course(
            id = 1L, accountId = 3L, name = "高等数学",
            sections = listOf(CourseSection(day = 1, startPeriod = 1, endPeriod = 2, weeks = "1-8"))
        )
        val tuesday = Course(
            id = 2L, accountId = 3L, name = "大学英语",
            sections = listOf(CourseSection(day = 2, startPeriod = 1, endPeriod = 2, weeks = "1-16"))
        )
        val secondHalf = Course(
            id = 3L, accountId = 3L, name = "大学物理",
            sections = listOf(CourseSection(day = 1, startPeriod = 1, endPeriod = 2, weeks = "9-16"))
        )
        val later = Course(
            id = 4L, accountId = 3L, name = "体育",
            sections = listOf(CourseSection(day = 1, startPeriod = 3, endPeriod = 4, weeks = "1-16"))
        )
        val candidate = candidateOf("线性代数", "1-8周", section(1, 1, 2))

        // 同一天、周次有交集的那一门才算撞上；别的日子、周次错开（单双周那种）都不算
        val found = CourseForm.clashes(listOf(monday, tuesday, secondHalf), candidate)
        assertEquals(1, found.size)
        assertEquals("高等数学", found[0].otherName)

        // 节次紧挨着但不重叠（1-2 节 与 3-4 节）不是冲突
        assertTrue(CourseForm.clashes(listOf(later), candidate).isEmpty())
    }

    @Test
    fun clashesIgnoreTheCourseBeingEdited() {
        val old = Course(
            id = 5L, accountId = 3L, name = "高等数学",
            sections = listOf(CourseSection(day = 1, startPeriod = 1, endPeriod = 4, weeks = "1-16"))
        )
        // 编辑自己时 id 相同，不能跟自己报冲突
        val edited = CourseForm.toCourse(
            id = 5L, accountId = 3L, name = "高等数学",
            teacher = "", credit = "", weeksRaw = "1-16周",
            sections = listOf(section(1, 2, 3))
        )
        assertTrue(CourseForm.clashes(listOf(old), edited).isEmpty())
    }

    @Test
    fun clashLabelNamesTheCourseDayAndPeriods() {
        val existing = Course(
            id = 1L, accountId = 3L, name = "高等数学",
            sections = listOf(CourseSection(day = 1, startPeriod = 1, endPeriod = 4, weeks = "1-16"))
        )
        val candidate = candidateOf("大学物理", "1-16周", section(1, 2, 3))
        val clash = CourseForm.clashes(listOf(existing), candidate).first()
        val label = CourseForm.clashLabel(clash)

        assertTrue(label.contains("周一"))
        assertTrue(label.contains("第 2-3 节"))
        assertTrue(label.contains("高等数学"))
        assertTrue(label.contains("第 1-4 节"))
        assertTrue(label.contains("第 1-16 周"))
    }

    // ---------------------------------------------------------------- 小工具

    private fun section(day: Int, start: Int, end: Int, room: String = ""): CourseForm.SectionInput =
        CourseForm.SectionInput(
            day = day,
            startPeriodText = start.toString(),
            endPeriodText = end.toString(),
            room = room
        )

    private fun errors(
        name: String = "高等数学",
        credit: String = "",
        weeksRaw: String = "1-16周",
        sections: List<CourseForm.SectionInput> = listOf(section(1, 1, 2))
    ): List<String> = CourseForm.validate(name, "张老师", credit, weeksRaw, sections)

    private fun hasError(errors: List<String>, part: String): Boolean = errors.any { it.contains(part) }

    private fun candidateOf(
        name: String,
        weeksRaw: String,
        vararg sections: CourseForm.SectionInput
    ): Course = CourseForm.toCourse(
        id = 0L,
        accountId = 3L,
        name = name,
        teacher = "王老师",
        credit = "",
        weeksRaw = weeksRaw,
        sections = sections.toList()
    )
}
