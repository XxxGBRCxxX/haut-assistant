package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课间行的判据测试。
 *
 * 这一批用例盯的是两类真会闹笑话的事：
 *   1. **不许写死时间表**：课间时刻只能来自 [TimeEngine.TimeRule]（用户能改规则、
 *      也能给某一节写死时刻），改了规则之后课间类型必须跟着变；
 *   2. **别让 5 分钟的小课间冒充大课间**：类型按「几分钟」与规则里那两个休息时长
 *      比大小来定，比不出来的一律不算课间（回 null，界面就不插这一行）。
 */
class BreakPlanTest {

    private val rule = TimeEngine.TimeRule()

    private fun gapAfter(gaps: List<BreakPlan.Gap>, period: Int): BreakPlan.Gap =
        gaps.firstOrNull { it.afterPeriod == period } ?: throw AssertionError("第 $period 节之后没有课间")

    @Test
    fun `默认规则下十一节之间共十段课间`() {
        val gaps = BreakPlan.gaps(rule)
        assertEquals(10, gaps.size)
        assertEquals((1..10).toList(), gaps.map { it.afterPeriod })
    }

    @Test
    fun `节内五分钟是小课间`() {
        val g = gapAfter(BreakPlan.gaps(rule), 1)
        assertEquals(5, g.minutes)
        assertEquals(BreakPlan.Kind.SHORT, g.kind)
        assertEquals("小课间 5 分", g.label)
    }

    @Test
    fun `中午那一段是午休而不是小课间`() {
        // 默认规则：第 4 节 11:15-12:00，第 5 节 14:30 开始 ⇒ 150 分钟
        val g = gapAfter(BreakPlan.gaps(rule), 4)
        assertEquals(150, g.minutes)
        assertEquals(BreakPlan.Kind.REST, g.kind)
        assertEquals("午休 150 分", g.label)
    }

    @Test
    fun `晚饭那一段说晚饭`() {
        // 默认规则：第 8 节 17:15-18:00，第 9 节 19:30 开始 ⇒ 90 分钟
        val g = gapAfter(BreakPlan.gaps(rule), 8)
        assertEquals(90, g.minutes)
        assertEquals(BreakPlan.Kind.REST, g.kind)
        assertEquals("晚饭 90 分", g.label)
    }

    @Test
    fun `第 2 到 3 节之间是大课间 20 分`() {
        val g = gapAfter(BreakPlan.gaps(rule), 2)
        assertEquals(20, g.minutes)
        assertEquals(BreakPlan.Kind.LONG, g.kind)
        assertEquals("大课间 20 分", g.label)
    }

    @Test
    fun `第 10 到 11 节之间是 15 分钟`() {
        val g = gapAfter(BreakPlan.gaps(rule), 10)
        assertEquals(15, g.minutes)
        assertEquals(BreakPlan.Kind.SHORT, g.kind)
        assertEquals("小课间 15 分", g.label)
    }

    @Test
    fun `只看前八节时不出现晚饭`() {
        val gaps = BreakPlan.gaps(rule, maxPeriod = 8)
        assertEquals((1..7).toList(), gaps.map { it.afterPeriod })
        assertTrue(gaps.none { it.afterPeriod == 8 })
    }

    @Test
    fun `只有一节时没有任何课间`() {
        assertTrue(BreakPlan.gaps(rule, maxPeriod = 1).isEmpty())
        assertTrue(BreakPlan.gaps(rule, maxPeriod = 0).isEmpty())
    }

    @Test
    fun `分钟数不超过零时不算课间`() {
        assertNull(BreakPlan.kindOf(0, rule))
        assertNull(BreakPlan.kindOf(-5, rule))
    }

    @Test
    fun `类型按分钟数与规则里两个休息时长比大小`() {
        val five = TimeEngine.TimeRule(breakInCourse = 5, breakBetweenCourses = 20)
        assertEquals(BreakPlan.Kind.SHORT, BreakPlan.kindOf(5, five))
        assertEquals(BreakPlan.Kind.SHORT, BreakPlan.kindOf(19, five))
        assertEquals(BreakPlan.Kind.LONG, BreakPlan.kindOf(20, five))
        assertEquals(BreakPlan.Kind.LONG, BreakPlan.kindOf(59, five))
        assertEquals(BreakPlan.Kind.REST, BreakPlan.kindOf(60, five))

        // 有人把小课间规则改成 30 分钟：那 10 分钟相对而言就是小课间，不是大课间
        val odd = TimeEngine.TimeRule(breakInCourse = 30, breakBetweenCourses = 10)
        assertEquals(BreakPlan.Kind.SHORT, BreakPlan.kindOf(10, odd))
        assertEquals(BreakPlan.Kind.LONG, BreakPlan.kindOf(30, odd))
    }

    @Test
    fun `同一个半天段里的长休息不冒充午饭晚饭`() {
        assertEquals("长休息 90 分", BreakPlan.label(11, 90, BreakPlan.Kind.REST, rule))
        assertEquals("长休息 60 分", BreakPlan.label(2, 60, BreakPlan.Kind.REST, rule))
    }

    @Test
    fun `大课间与分钟文案`() {
        assertEquals("大课间 25 分", BreakPlan.label(2, 25, BreakPlan.Kind.LONG, rule))
        assertEquals("60 分", BreakPlan.minutesText(60))
        assertEquals("5 分", BreakPlan.minutesText(5))
    }

    @Test
    fun `改了规则课间时刻跟着变`() {
        // 上午基准推后半小时、段内休息拉到 10 分钟：两节之间就该是 10 分钟的小课间
        val custom = TimeEngine.TimeRule(baseMorning = "09:00", breakInCourse = 10)
        val g = gapAfter(BreakPlan.gaps(custom, maxPeriod = 2), 1)
        assertEquals(10, g.minutes)
        assertEquals(BreakPlan.Kind.SHORT, g.kind)
        assertEquals("小课间 10 分", g.label)
    }

    @Test
    fun `某一节写死时刻时按写死的算`() {
        // 第 4 节 11:15-12:00，第 5 节写死 13:00 ⇒ 60 分钟，而且跨过了上午到下午 ⇒ 午休
        val fixed = TimeEngine.TimeRule(fixedSlots = mapOf(5 to "13:00"))
        val g = gapAfter(BreakPlan.gaps(fixed, maxPeriod = 5), 4)
        assertEquals(60, g.minutes)
        assertEquals(BreakPlan.Kind.REST, g.kind)
        assertEquals("午休 60 分", g.label)
    }
}
