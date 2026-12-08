package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TimeForm] 的口径 + 它与 [TimeEngine] 的联动。
 *
 * ## 这一组用例在守什么
 *   1. **认不出的时间原样留着**：哪怕 TimeEngine 用它的时候会跳过，
 *      界面也必须能把用户敲的东西念回去（`sane == false` 是界面提示的依据）。
 *   2. **每一格的问题是分开报的**：坏的是哪一项、现在会按什么算，都要说得出。
 *   3. **留空 = 用全局**：单课那一页空着的输入框不算错，也不许被说成「漏填」。
 *   4. **联动**：表单值进规则之后，[TimeEngine.buildSlots] 算出来的时刻要对得上
 *      （这条最重要 —— 表单和预览不一致时，用户会相信预览）。
 *
 * 期望的时刻都是从 `src/main` 的实现逐行推出来的（默认规则 p1 08:30、p3 10:10、
 * p5 14:30、p9 19:30，跨半天段的连堂用时段间休息），不是随手写的。
 */
class TimeFormTest {

    /** 出厂默认规则，用例里拿来当基准 */
    private val defaultForm = TimeForm.ruleOf("08:30", "14:30", "19:30", "45", "5", "20", "15", emptyMap())

    // ------------------------------------------------------------ ruleOf：时间原样留

    @Test
    fun `ruleOf 认得出的时间原样进规则`() {
        val rule = TimeForm.ruleOf("08:30", "14:30", "19:30", "45", "5", "20", "15", emptyMap())
        assertEquals("08:30", rule.baseMorning)
        assertEquals("14:30", rule.baseAfternoon)
        assertEquals("19:30", rule.baseEvening)
        assertEquals(45, rule.durationMinutes)
        assertEquals(5, rule.breakInCourse)
        assertEquals(20, rule.breakBetweenCourses)
        assertTrue(rule.sane)
    }

    @Test
    fun `ruleOf 把认不出的时间原样留着，不换成默认值`() {
        val rule = TimeForm.ruleOf("八点半", "14:30", "19:30", "45", "5", "20", "15", emptyMap())
        assertEquals("八点半", rule.baseMorning)
        assertFalse(rule.sane)
    }

    @Test
    fun `ruleOf 认不出的时间里的空白也原样留着，不做修剪`() {
        val rule = TimeForm.ruleOf("  八点半  ", "14:30", "19:30", "45", "5", "20", "15", emptyMap())
        assertEquals("  八点半  ", rule.baseMorning)
        assertFalse(rule.sane)
    }

    @Test
    fun `ruleOf 认得出全角冒号的写法`() {
        val rule = TimeForm.ruleOf("08：30", "14:30", "19:30", "45", "5", "20", "15", emptyMap())
        assertTrue(rule.sane)
        assertEquals(510, TimeEngine.toMinutes("08：30") ?: -1)
    }

    // ------------------------------------------------------------ ruleOf：数字回落

    @Test
    fun `ruleOf 的数字认不出才回落到默认值`() {
        val rule = TimeForm.ruleOf("08:30", "14:30", "19:30", "四十五", "", "   ", "15", emptyMap())
        assertEquals(TimeForm.DEFAULT_DURATION, rule.durationMinutes)
        assertEquals(TimeForm.DEFAULT_BREAK_IN, rule.breakInCourse)
        assertEquals(TimeForm.DEFAULT_BREAK_BETWEEN, rule.breakBetweenCourses)
        assertEquals(TimeForm.DEFAULT_TAIL_GAP, rule.eveningTailGap)
    }

    @Test
    fun `ruleOf 认得出的越界数字照留，不悄悄夹回范围`() {
        val rule = TimeForm.ruleOf("08:30", "14:30", "19:30", "200", "5", "20", "15", emptyMap())
        assertEquals(200, rule.durationMinutes)
        assertFalse(rule.sane)
    }

    /** 第 10-11 节之间的间隔也走同一条「认不出才回落」的路，而且它进 sane 的判据 */
    @Test
    fun `ruleOf 的末节间隔认不出才回落，超出范围会让规则不可用`() {
        assertEquals(
            TimeForm.DEFAULT_TAIL_GAP,
            TimeForm.ruleOf("08:30", "14:30", "19:30", "45", "5", "20", "一刻钟", emptyMap()).eveningTailGap
        )
        val wide = TimeForm.ruleOf("08:30", "14:30", "19:30", "45", "5", "20", "200", emptyMap())
        assertEquals(200, wide.eveningTailGap)
        assertFalse(wide.sane)
    }

    @Test
    fun `minutesOr 只在这一层回落，前后的空白不影响`() {
        assertEquals(45, TimeForm.minutesOr(" 45 ", TimeForm.DEFAULT_DURATION))
        assertEquals(TimeForm.DEFAULT_DURATION, TimeForm.minutesOr("", TimeForm.DEFAULT_DURATION))
        assertEquals(TimeForm.DEFAULT_DURATION, TimeForm.minutesOr("45分钟", TimeForm.DEFAULT_DURATION))
    }

    // ------------------------------------------------------------ ruleOf：固定节次表

    @Test
    fun `ruleOf 丢掉留空的分节次，保留填了的那一节`() {
        val rule = TimeForm.ruleOf(
            "08:30", "14:30", "19:30", "45", "5", "20", "15",
            mapOf(1 to "", 2 to "   ", 3 to "09:50", 4 to "10:55")
        )
        assertEquals(2, rule.fixedSlots.size)
        assertEquals("09:50", rule.fixedSlots[3])
        assertEquals("10:55", rule.fixedSlots[4])
        assertFalse(rule.fixedSlots.containsKey(1))
        assertFalse(rule.fixedSlots.containsKey(2))
    }

    @Test
    fun `ruleOf 丢掉节次号认不出的条目，不猜成第一节`() {
        val rule = TimeForm.ruleOf(
            "08:30", "14:30", "19:30", "45", "5", "20", "15",
            mapOf(0 to "07:00", -1 to "06:00", 3 to "09:50")
        )
        assertEquals(1, rule.fixedSlots.size)
        assertEquals("09:50", rule.fixedSlots[3])
    }

    @Test
    fun `分节次里认不出的时间照样留着，由 TimeEngine 使用时跳过`() {
        val rule = TimeForm.ruleOf(
            "08:30", "14:30", "19:30", "45", "5", "20", "15",
            mapOf(3 to "第3节9点50")
        )
        assertEquals("第3节9点50", rule.fixedSlots[3])
        // sane 只管三个基准时间与四个数字，管不到 fixedSlots —— 界面必须逐格标红
        assertTrue(rule.sane)
        // TimeEngine 认不出就跳过这一节，回到节次表推算：第 3 节 10:25
        assertEquals("10:25", TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, rule)[3]?.first)
    }

    // ------------------------------------------------------------ 一句话摘要

    @Test
    fun `summary 默认规则的那句话逐字对得上`() {
        assertEquals(
            "上午 08:30 / 下午 14:30 / 晚上 19:30，单节 45 分钟，连堂课间 5 分钟，" +
                "大课间 20 分钟（第 2-3、6-7 节），晚上第 10-11 节之间 15 分钟",
            TimeForm.summary(defaultForm)
        )
    }

    @Test
    fun `summary 带着认不出的基准时间也照念，不美化`() {
        val rule = TimeForm.ruleOf("八点半", "14:30", "19:30", "45", "5", "20", "15", emptyMap())
        assertTrue(TimeForm.summary(rule).contains("上午 八点半"))
    }

    @Test
    fun `summary 在单独指定了节次时补一句`() {
        val rule = TimeForm.ruleOf(
            "08:30", "14:30", "19:30", "45", "5", "20", "15",
            mapOf(1 to "08:00", 2 to "08:55")
        )
        assertTrue(TimeForm.summary(rule).contains("另有 2 个节次单独指定了开始时间"))
    }

    // ------------------------------------------------------------ 单格判定

    @Test
    fun `badTime 只认填了但认不出的那种`() {
        assertFalse(TimeForm.badTime(""))
        assertFalse(TimeForm.badTime("   "))
        assertFalse(TimeForm.badTime("08:30"))
        assertFalse(TimeForm.badTime("8:30"))
        assertTrue(TimeForm.badTime("25:00"))
        assertTrue(TimeForm.badTime("8点半"))
        assertTrue(TimeForm.badTime("08-30"))
    }

    @Test
    fun `badNumber 空白不算错，认不出与越界算错`() {
        assertFalse(TimeForm.badNumber("", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
        assertFalse(TimeForm.badNumber("45", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
        assertFalse(TimeForm.badNumber("120", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
        assertTrue(TimeForm.badNumber("19", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
        assertTrue(TimeForm.badNumber("121", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
        assertTrue(TimeForm.badNumber("四十五", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
    }

    @Test
    fun `timeProblem 空串不算问题，认不出时说清现在会怎么算`() {
        assertNull(TimeForm.timeProblem("上午基准时间", ""))
        val p = TimeForm.timeProblem("上午基准时间", "8点半")
        assertTrue(p != null && p.contains("认不出"))
        assertTrue(p != null && p.contains("00:00"))
    }

    @Test
    fun `numberProblem 空串按漏填说出来，并写清会用的默认值`() {
        assertEquals(
            "单节时长没填：现在按默认的 45 分钟算",
            TimeForm.numberProblem("单节时长", "", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX, 45)
        )
        assertNull(TimeForm.numberProblem("单节时长", "45", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX, 45))
        val p = TimeForm.numberProblem("单节时长", "200", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX, 45)
        assertTrue(p != null && p.contains("超出常用范围"))
    }

    // ------------------------------------------------------------ 顶部问题清单

    @Test
    fun `issues 对默认表单一条都不报`() {
        assertTrue(TimeForm.issues("08:30", "14:30", "19:30", "45", "5", "20", "15").isEmpty())
    }

    @Test
    fun `issues 对空着的基准时间说还没填`() {
        val list = TimeForm.issues("", "14:30", "19:30", "45", "5", "20", "15")
        assertEquals(1, list.size)
        assertTrue(list[0].contains("上午基准时间还没填"))
    }

    @Test
    fun `issues 对认不出的基准时间说认不出`() {
        val list = TimeForm.issues("08:30", "八点半", "19:30", "45", "5", "20", "15")
        assertEquals(1, list.size)
        assertTrue(list[0].contains("下午基准时间认不出"))
    }

    @Test
    fun `issues 覆盖到 sane 会判 false 的每一种成因`() {
        val list = TimeForm.issues("", "", "", "四十五", "一小时", "二十分钟", "一刻钟")
        assertEquals(7, list.size)
        // 三个基准时间空着、四个数字认不出，一条都不许漏
        assertTrue(list.any { it.contains("上午基准时间") })
        assertTrue(list.any { it.contains("下午基准时间") })
        assertTrue(list.any { it.contains("晚上基准时间") })
        assertTrue(list.any { it.contains("单节时长") })
        assertTrue(list.any { it.contains("连堂课间休息") })
        assertTrue(list.any { it.contains("大课间") })
        assertTrue(list.any { it.contains("第 10-11 节之间的间隔") })
    }

    @Test
    fun `issues 对越界的数字说出范围`() {
        val list = TimeForm.issues("08:30", "14:30", "19:30", "5", "5", "20", "15")
        assertEquals(1, list.size)
        assertTrue(list[0].contains("超出常用范围"))
    }

    // ------------------------------------------------------------ 表单与 TimeEngine 联动

    @Test
    fun `默认表单与 buildSlots 对得上：上午四节连着上`() {
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, defaultForm)
        assertEquals("08:30" to "09:15", slots[1])
        assertEquals("09:20" to "10:05", slots[2])
        // 第 2→3 节之间是 20 分钟大课间，不是连堂的 5 分钟
        assertEquals("10:25" to "11:10", slots[3])
        assertEquals("11:15" to "12:00", slots[4])
    }

    @Test
    fun `默认表单与 buildSlots 对得上：下午与晚上各自从基准时间起`() {
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, defaultForm)
        assertEquals("14:30" to "15:15", slots[5])
        assertEquals("16:25" to "17:10", slots[7])
        assertEquals("17:15" to "18:00", slots[8])
        assertEquals("19:30" to "20:15", slots[9])
        assertEquals("20:20" to "21:05", slots[10])
        // 第 10-11 节之间 15 分钟：21:20 上课、22:05 放学
        assertEquals("21:20" to "22:05", slots[11])
    }

    @Test
    fun `改了单节时长与课间休息，预览跟着变`() {
        val rule = TimeForm.ruleOf("08:30", "14:30", "19:30", "60", "10", "20", "15", emptyMap())
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, rule)
        assertEquals("08:30" to "09:30", slots[1])
        assertEquals("09:40" to "10:40", slots[2])
    }

    @Test
    fun `单独指定第 3 节只改第 3 节`() {
        val rule = TimeForm.ruleOf(
            "08:30", "14:30", "19:30", "45", "5", "20", "15",
            mapOf(3 to "09:50")
        )
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, rule)
        assertEquals("09:50" to "10:35", slots[3])
        assertEquals("08:30" to "09:15", slots[1])
        assertEquals("09:20" to "10:05", slots[2])
        assertEquals("14:30" to "15:15", slots[5])
        assertEquals("19:30" to "20:15", slots[9])
    }

    @Test
    fun `单课那页的预览与全局页对得上（第 3-4 节都从 10 点 25 分起）`() {
        val global = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, defaultForm)[3]
        val one = TimeEngine.slotRange(
            TimeEngine.CourseTime(key = "k", name = "高等数学", startPeriod = 3, endPeriod = 4),
            defaultForm
        )
        assertEquals(global?.first, one.start)
        // 第 3-4 节连堂：45 + 5 + 45 = 95 分钟，10:25 起 12:00 下课（与左侧时间栏同一个答案）
        assertEquals("12:00", one.end)
        assertFalse(one.custom)
    }

    // ------------------------------------------------------------ 单课覆盖项

    @Test
    fun `overrideOf 全空就是没有覆盖`() {
        val ov = TimeForm.overrideOf("", "", "", "", "")
        assertTrue(ov.empty)
        assertNull(ov.startTime)
        assertNull(ov.durationMinutes)
    }

    @Test
    fun `overrideOf 空着的项回 null，填了的项进覆盖`() {
        val ov = TimeForm.overrideOf("09:00", "", "50", "   ", "30")
        assertFalse(ov.empty)
        assertEquals("09:00", ov.startTime)
        assertNull(ov.endTime)
        assertEquals(50, ov.durationMinutes)
        assertNull(ov.breakInCourse)
        assertEquals(30, ov.breakBetweenCourses)
    }

    @Test
    fun `overrideOf 不把认不出的值写进覆盖`() {
        val ov = TimeForm.overrideOf("九点", "十点", "五十分钟", "", "半小时")
        assertTrue(ov.empty)
        // 但界面必须拦下来：这几项一条都不能漏
        val issues = TimeForm.overrideIssues("九点", "十点", "五十分钟", "", "半小时")
        assertEquals(4, issues.size)
        assertTrue(issues.all { it.contains("认不出") })
    }

    @Test
    fun `overrideOf 丢掉越界的数字`() {
        val ov = TimeForm.overrideOf("", "", "200", "99", "5")
        assertNull(ov.durationMinutes)
        assertNull(ov.breakInCourse)
        assertEquals(5, ov.breakBetweenCourses)
        assertFalse(ov.empty)
    }

    @Test
    fun `overrideIssues 对全空表单一条都不报`() {
        assertTrue(TimeForm.overrideIssues("", "", "", "", "").isEmpty())
        assertTrue(TimeForm.overrideIssues("", "", "", "", "").isEmpty())
    }

    @Test
    fun `overrideIssues 报出结束时间不晚于开始时间`() {
        val list = TimeForm.overrideIssues("09:00", "08:00", "", "", "")
        assertEquals(1, list.size)
        assertTrue(list[0].contains("不晚于"))
    }

    @Test
    fun `overrideIssues 对越界数字也有话说`() {
        val list = TimeForm.overrideIssues("", "", "10", "", "")
        assertEquals(1, list.size)
        assertTrue(list[0].contains("超出常用范围"))
    }

    @Test
    fun `overrideNumberIssue 空着不算错，因为是回落到全局`() {
        assertNull(TimeForm.overrideNumberIssue("单节时长", "", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
        assertNull(TimeForm.overrideNumberIssue("单节时长", "45", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX))
        val p = TimeForm.overrideNumberIssue("单节时长", "45分钟", TimeForm.DURATION_MIN, TimeForm.DURATION_MAX)
        assertTrue(p != null && p.contains("清空"))
    }

    @Test
    fun `覆盖里的开始时间会顶掉全局推算`() {
        val ov = TimeForm.overrideOf("09:50", "", "", "", "")
        val slot = TimeEngine.buildDay(
            listOf(
                TimeEngine.CourseTime(
                    key = "k", name = "高等数学",
                    startPeriod = 3, endPeriod = 4, override = ov
                )
            ),
            defaultForm
        )[0]
        assertEquals("09:50", slot.start)
        assertEquals("11:25", slot.end)
        assertTrue(slot.custom)
    }

    @Test
    fun `空覆盖与不传覆盖算出来是同一件事`() {
        val withEmpty = TimeEngine.slotRange(
            TimeEngine.CourseTime("k", "高等数学", 3, 4, TimeForm.overrideOf("", "", "", "", "")),
            defaultForm
        )
        val without = TimeEngine.slotRange(
            TimeEngine.CourseTime("k", "高等数学", 3, 4),
            defaultForm
        )
        assertEquals(without.start, withEmpty.start)
        assertEquals(without.end, withEmpty.end)
        // custom 是「这门课被单独设过」的标记，清空覆盖之后必须回到 false
        assertFalse(without.custom)
        assertFalse(withEmpty.custom)
    }
}
