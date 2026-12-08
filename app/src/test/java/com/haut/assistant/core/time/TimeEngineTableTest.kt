package com.haut.assistant.core.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 节次时间表的钉子：河南工业大学本科作息（共 11 节）算出来的时刻必须逐条对得上。
 *
 * ## 这张表是怎么来的
 * 用户给的作息：上午 08:30 上课、12:00 下课；下午 14:30 上课、18:00 下课；
 * 晚上 19:30 上课、22:05 放学。每节 45 分钟，1-2 节之间歇 5 分钟、2-3 节之间 20 分钟
 * （换课）、3-4 节之间 5 分钟。反推下来就是本文件 `expected` 里那张表。
 *
 * ## 为什么每一条都要钉住
 * 它错一分钟用户不一定看得出来，但**课表左侧时间栏、课块里的时刻、导出图片、
 * 上课提醒**这四处全会跟着一起错，而且四处错得一模一样 —— 看上去像是「教务就是这么排的」。
 * 所以这里既钉时刻本身，也钉几条不许再回来的老做法（见最后一个用例）。
 */
class TimeEngineTableTest {

    private val rule = TimeEngine.TimeRule()

    /** 默认规则下的标准答案：节次 -> 开始 to 结束 */
    private val expected = mapOf(
        1 to ("08:30" to "09:15"),
        2 to ("09:20" to "10:05"),
        3 to ("10:25" to "11:10"),
        4 to ("11:15" to "12:00"),
        5 to ("14:30" to "15:15"),
        6 to ("15:20" to "16:05"),
        7 to ("16:25" to "17:10"),
        8 to ("17:15" to "18:00"),
        9 to ("19:30" to "20:15"),
        10 to ("20:20" to "21:05"),
        11 to ("21:20" to "22:05")
    )

    @Test
    fun `默认规则下 11 节时刻逐条对得上`() {
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, rule)
        assertEquals(11, slots.size)
        for ((period, want) in expected) {
            assertEquals("第 $period 节", want, slots[period])
        }
    }

    @Test
    fun `上午第 4 节 12 点下课，下午第 8 节 18 点下课，第 11 节 22 点 05 放学`() {
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, rule)
        assertEquals("12:00", slots[4]?.second)
        assertEquals("18:00", slots[8]?.second)
        assertEquals("22:05", slots[11]?.second)
        assertEquals("08:30", slots[1]?.first)
        assertEquals("14:30", slots[5]?.first)
        assertEquals("19:30", slots[9]?.first)
    }

    @Test
    fun `第 2 到 3 节、第 6 到 7 节是 20 分钟大课间，其余是 5 或 15 分钟`() {
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, rule)
        fun gap(after: Int): Int {
            val end = TimeEngine.toMinutes(slots[after]?.second.orEmpty()) ?: -1
            val next = TimeEngine.toMinutes(slots[after + 1]?.first.orEmpty()) ?: -1
            return next - end
        }
        assertEquals(5, gap(1))
        assertEquals(20, gap(2))
        assertEquals(5, gap(3))
        assertEquals(5, gap(5))
        assertEquals(20, gap(6))
        assertEquals(5, gap(7))
        assertEquals(5, gap(9))
        // 第 11 节很少排，但它与第 10 节之间是 15 分钟
        assertEquals(15, gap(10))
    }

    /**
     * 这条是整次改造的核心：**同一节次在任何一天都是同一时刻**。
     *
     * 曾经的做法是「下一门课 = 上一门课结束 + 20 分钟」，于是「第 1 节一门课、
     * 第 2 节另一门课」的日子会把第 2 节画成 09:35 开始，而左侧时间栏写着 09:20 ——
     * 同一页两个答案。现在第 2 节永远是 09:20。
     */
    @Test
    fun `第二节课不会被第一节课推到 9 点 35 分`() {
        val day = TimeEngine.buildDay(
            listOf(
                TimeEngine.CourseTime("a", "大学英语（一）", 1, 1),
                TimeEngine.CourseTime("b", "高等数学B（一）", 2, 2)
            ),
            rule
        )
        assertEquals("08:30", day[0].start)
        assertEquals("09:20", day[1].start)
        assertEquals("10:05", day[1].end)
    }

    @Test
    fun `第 3-4 节连堂从 10 点 25 分上到 12 点`() {
        val one = TimeEngine.slotRange(TimeEngine.CourseTime("k", "高等数学B（一）", 3, 4), rule)
        assertEquals("10:25", one.start)
        assertEquals("12:00", one.end)
        assertFalse(one.custom)
    }

    @Test
    fun `单独算一门课与算一整天给出同一个答案`() {
        val one = TimeEngine.CourseTime("k", "人工智能与大数据通识A", 5, 6)
        val byDay = TimeEngine.buildDay(listOf(one), rule)[0]
        val alone = TimeEngine.slotRange(one, rule)
        assertEquals(alone.start, byDay.start)
        assertEquals(alone.end, byDay.end)
    }

    @Test
    fun `连堂中间夹着的课间要算进时长`() {
        // 2-3 节连堂：09:20 起，中间 20 分钟大课间，11:10 下课 ⇒ 110 分钟
        assertEquals(110, TimeEngine.teachingMinutes(2, 3, rule))
        // 3-4 节：45 + 5 + 45 ⇒ 95 分钟
        assertEquals(95, TimeEngine.teachingMinutes(3, 4, rule))
        // 5-8 节（整个下午）：14:30 到 18:00（含一个 20 分钟大课间）⇒ 210 分钟
        assertEquals(210, TimeEngine.teachingMinutes(5, 8, rule))
        // 单节：就是 45 分钟
        assertEquals(45, TimeEngine.teachingMinutes(7, 7, rule))
    }

    @Test
    fun `用户把三个基准时间改掉之后整张表跟着动`() {
        val custom = TimeEngine.TimeRule(
            baseMorning = "08:00",
            baseAfternoon = "14:00",
            baseEvening = "19:00"
        )
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, custom)
        assertEquals("08:00" to "08:45", slots[1])
        assertEquals("09:55" to "10:40", slots[3])
        assertEquals("14:00" to "14:45", slots[5])
        assertEquals("19:00" to "19:45", slots[9])
    }

    @Test
    fun `第 10 到 11 节的间隔可以单独改`() {
        val custom = TimeEngine.TimeRule(eveningTailGap = 5)
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, custom)
        assertEquals("20:20" to "21:05", slots[10])
        assertEquals("21:10" to "21:55", slots[11])
    }

    @Test
    fun `fixedSlots 里单独指定过的那一节听它的，其余照旧`() {
        val custom = TimeEngine.TimeRule(fixedSlots = mapOf(3 to "09:50"))
        val slots = TimeEngine.buildSlots(TimeEngine.PERIOD_COUNT, custom)
        assertEquals("09:50" to "10:35", slots[3])
        assertEquals("08:30" to "09:15", slots[1])
        // 第 4 节自己那一格的时间不受影响：它按自己的位置从 11:15 起
        assertEquals("11:15" to "12:00", slots[4])
    }
}
