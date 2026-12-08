package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.net.api.CalendarText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校历事件摊进课表的判据测试（第 13 项）。
 *
 * 最要紧的一条是**不许硬造**：教务这一版的校历字段里只有日期、没有当天的起止时刻，
 * 所以下面把「字段里真写了 HH:mm 才画进格子，其余一律按整天事件标在列头上」钉死。
 * 后面的边界（跨天、作息之外、结束早于开始、只有一头有时刻）都是为了让
 * 「宁可什么都不画，也不画一个位置不对的活动」这句话有断言撑着。
 *
 * 纯 JVM：不碰 android.*，也不构造 Compose 的东西。
 */
class EventLayerTest {

    private val rule = TimeEngine.TimeRule()

    private fun ev(id: String, name: String, start: String, end: String, place: String = "") =
        CalendarText.Event(id = id, name = name, start = start, end = end, place = place)

    private fun slotStart(period: Int): String =
        TimeEngine.buildSlots(WeekLayout.MAX_PERIOD, rule).getValue(period).first

    private fun slotEnd(period: Int): String =
        TimeEngine.buildSlots(WeekLayout.MAX_PERIOD, rule).getValue(period).second

    // ------------------------------------------------------------ 整天事件：标在列头上

    @Test
    fun `整天事件按天标在列头上`() {
        val events = listOf(ev("a", "考试通道周", "2027-01-11", "2027-01-17"))
        val marks = EventLayer.marks(events, "2027-01-11")

        // 周一到周日七天都落在这个区间里
        assertEquals(7, marks.size)
        assertEquals(listOf("考试通道周"), marks.getValue(1).names)
        assertEquals("2027-01-11", marks.getValue(1).date)
        assertEquals("2027-01-17", marks.getValue(7).date)
        assertEquals("考试通道周", marks.getValue(7).badge())
        assertTrue(marks.getValue(3).has)
    }

    @Test
    fun `不在这一周的整天事件一个都不标`() {
        val events = listOf(
            ev("a", "上周的会", "2027-01-04", "2027-01-05"),
            ev("b", "下周的会", "2027-01-18", "2027-01-19")
        )
        assertTrue(EventLayer.marks(events, "2027-01-11").isEmpty())
    }

    @Test
    fun `跨天事件每天都标并且记得自己是跨天的`() {
        val events = listOf(ev("a", "军训", "2027-01-12", "2027-01-13"))
        val marks = EventLayer.marks(events, "2027-01-11")

        // 列号 1 就是 mondayIso 那天本身（2027-01-11＝周一），所以 01-12 / 01-13
        // 落在第 2、3 列上。顺手把日期也钉住，免得以后又把列号数错一天。
        assertEquals(2, marks.size)
        assertEquals("2027-01-12", marks.getValue(2).date)
        assertEquals("2027-01-13", marks.getValue(3).date)
        assertEquals(1, marks.getValue(2).multiDay)
        assertEquals(1, marks.getValue(3).multiDay)
        // 只有一天的事不记成跨天
        val one = EventLayer.marks(listOf(ev("b", "体检", "2027-01-12", "2027-01-12")), "2027-01-11")
        assertEquals(0, one.getValue(2).multiDay)
    }

    @Test
    fun `同一天多条事件写成等N项`() {
        val events = listOf(
            ev("a", "运动会", "2027-01-11", "2027-01-11"),
            ev("b", "讲座", "2027-01-11", "2027-01-11"),
            ev("c", "体检", "2027-01-11", "2027-01-11"),
            ev("d", "补课", "2027-01-11", "2027-01-11"),
            // 重名只算一条，否则「等 N 项」会把同一件事数两遍
            ev("e", "补课", "2027-01-11", "2027-01-11")
        )
        val mark = EventLayer.marks(events, "2027-01-11").getValue(1)

        assertEquals(4, mark.count)
        assertEquals("运动会、讲座等4项", mark.badge(2))
        // 窄列（一屏七列）只放得下一个名字，总数照样照实写
        assertEquals("运动会等4项", mark.badge(1))
        // 名字够放时按原样列出来，不写「等」
        assertEquals("运动会、讲座、体检、补课", mark.badge(9))
        assertEquals("", EventLayer.DayMark(1, "2027-01-11", emptyList()).badge())
    }

    @Test
    fun `认不出这一周是哪几天时一个字都不标`() {
        val events = listOf(ev("a", "考试", "2027-01-11", "2027-01-12"))
        assertTrue(EventLayer.marks(events, "").isEmpty())
        assertTrue(EventLayer.marks(events, "这不是日期").isEmpty())
        assertTrue(EventLayer.timedBlocks(events, "", rule).isEmpty())
    }

    @Test
    fun `没有事件时给空表`() {
        assertTrue(EventLayer.marks(emptyList(), "2027-01-11").isEmpty())
        assertTrue(EventLayer.timedBlocks(emptyList(), "2027-01-11", rule).isEmpty())
    }

    // ------------------------------------------------------------ 有没有当天的时刻

    @Test
    fun `字段里只有日期时一律按整天事件处理`() {
        // 这一版教务的校历数据就长这样：只有开始日期与结束日期
        val e = ev("5A26", "考试通道周", "2027-01-11", "2027-01-17")

        assertNull(EventLayer.timeOfDay(e))
        assertFalse(EventLayer.isTimed(e))
        assertTrue(EventLayer.timedBlocks(listOf(e), "2027-01-11", rule).isEmpty())
        // 但按天标是有的 —— 不能因为「画不进格子」就什么都不显示
        assertEquals(7, EventLayer.marks(listOf(e), "2027-01-11").size)
    }

    @Test
    fun `字段里真写了时刻才认得出时段`() {
        val e = ev("x", "招聘宣讲", "2027-01-12T" + slotStart(3), "2027-01-12T" + slotEnd(4))

        assertTrue(EventLayer.isTimed(e))
        val blocks = EventLayer.timedBlocks(listOf(e), "2027-01-11", rule)
        assertEquals(1, blocks.size)
        val b = blocks.single()
        // 2027-01-12 是 2027-01-11 那一周的第二天（周二）
        assertEquals(2, b.day)
        assertEquals(3, b.startPeriod)
        assertEquals(4, b.endPeriod)
        assertEquals(slotStart(3) + "-" + slotEnd(4), b.timeText)
        assertEquals("第 3-4 节", b.periodLabel)
    }

    @Test
    fun `一节之内结束就只占这一节`() {
        val e = ev("x", "点名", "2027-01-12 " + slotStart(3), "2027-01-12 " + slotEnd(3))
        val b = EventLayer.timedBlocks(listOf(e), "2027-01-11", rule).single()
        assertEquals(3, b.startPeriod)
        assertEquals(3, b.endPeriod)
        assertEquals("第 3 节", b.periodLabel)
    }

    @Test
    fun `时段事件带上地点`() {
        val e = ev("x", "招聘会", "2027-01-12T" + slotStart(5), "2027-01-12T" + slotEnd(5), place = "体育馆")
        assertEquals("体育馆", EventLayer.timedBlocks(listOf(e), "2027-01-11", rule).single().place)
    }

    @Test
    fun `有时段的事件不再另外标在列头上`() {
        // 同一个事件只许出现一处：既标列头又画格子，用户会以为是两件事
        val e = ev("x", "宣讲", "2027-01-12T" + slotStart(3), "2027-01-12T" + slotEnd(4))
        assertTrue(EventLayer.marks(listOf(e), "2027-01-11").isEmpty())
        assertEquals(1, EventLayer.timedBlocks(listOf(e), "2027-01-11", rule).size)
    }

    @Test
    fun `作息之外的时段整条丢掉不硬塞到第一节`() {
        // 早上第一节课之前
        assertTrue(
            EventLayer.timedBlocks(
                listOf(ev("x", "晨跑", "2027-01-12T06:00", "2027-01-12T07:00")),
                "2027-01-11",
                rule
            ).isEmpty()
        )
        // 最后一节课之后
        assertTrue(
            EventLayer.timedBlocks(
                listOf(ev("y", "夜谈", "2027-01-12T23:00", "2027-01-12T23:30")),
                "2027-01-11",
                rule
            ).isEmpty()
        )
    }

    @Test
    fun `结束早于开始的时刻不认`() {
        val e = ev("x", "反的", "2027-01-12T11:00", "2027-01-12T10:00")
        assertNull(EventLayer.timeOfDay(e))
        assertTrue(EventLayer.timedBlocks(listOf(e), "2027-01-11", rule).isEmpty())
        // 起止一样也不算（那是一整天的写法，不是零分钟的会议）
        assertNull(EventLayer.timeOfDay(ev("y", "零分", "2027-01-12T10:00", "2027-01-12T10:00")))
    }

    @Test
    fun `不合法或者只有一头有时刻的串都不认`() {
        assertNull(EventLayer.timeOfDay(ev("a", "时", "2027-01-12T25:00", "2027-01-12T26:00")))
        assertNull(EventLayer.timeOfDay(ev("b", "分", "2027-01-12T10:70", "2027-01-12T11:00")))
        // 只有开始有时刻、结束只有日期：判不出来就整条按整天事件处理，**不猜**
        assertNull(EventLayer.timeOfDay(ev("c", "半条", "2027-01-12T10:00", "2027-01-12")))
        assertNull(EventLayer.timeOfDay(ev("d", "半条", "2027-01-12", "2027-01-12T10:00")))
    }

    @Test
    fun `字段里带时刻时取日期部分照样标得住`() {
        // 起止相同的时刻不算时段，于是按整天事件标在列头上；这一条同时钉住
        // 「带时刻的串也取得出日期」—— CalendarText.onDate 拿字符串区间比是判不中的
        val e = ev("a", "全天活动", "2027-01-12T08:00", "2027-01-12T08:00")
        assertFalse(EventLayer.isTimed(e))
        assertEquals(2, EventLayer.marks(listOf(e), "2027-01-11").getValue(2).day)
    }

    @Test
    fun `时段事件按天与节次排好序`() {
        val events = listOf(
            ev("b", "下午的会", "2027-01-12T" + slotStart(7), "2027-01-12T" + slotEnd(7)),
            ev("a", "早上的会", "2027-01-11T" + slotStart(1), "2027-01-11T" + slotEnd(1))
        )
        val blocks = EventLayer.timedBlocks(events, "2027-01-11", rule)
        assertEquals(2, blocks.size)
        assertEquals(1, blocks[0].day)
        assertEquals(1, blocks[0].startPeriod)
        assertEquals(2, blocks[1].day)
        assertEquals(7, blocks[1].startPeriod)
    }
}
