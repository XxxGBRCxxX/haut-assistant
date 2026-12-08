package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预约时间窗的换算。
 *
 * 这些用例都是**真回包**的样子（服务器 `getDefaultTime` 实测给的就是
 * `startDate: 2026-10-15 16:12:00` 这种带秒的串），错一位就会变成
 * `seat.10057 / seat.10094` 那种看不懂的报错，所以一条一条钉住。
 */
class SeatWindowTest {

    @Test
    fun 带秒的时间戳能取出日期() {
        assertEquals("2026-10-15", SeatWindow.dateOf("2026-10-15 16:12:00"))
        assertEquals("2026-10-15", SeatWindow.dateOf("2026-10-15"))
        assertEquals("", SeatWindow.dateOf(""))
        assertEquals("", SeatWindow.dateOf("2026/10/15 16:12"))
    }

    @Test
    fun 拼窗口用不带秒的格式() {
        assertEquals("2026-10-15 16:12", SeatWindow.stamp("2026-10-15", "16:12"))
        // 带秒的时分也要能收成 HH:mm
        assertEquals("2026-10-15 16:12", SeatWindow.stamp("2026-10-15", "16:12:00"))
        assertEquals("", SeatWindow.stamp("", "16:12"))
        assertEquals("", SeatWindow.stamp("2026-10-15", "16点"))
    }

    @Test
    fun 时分能换算成分钟() {
        assertEquals(0, SeatWindow.minutesOf("00:00"))
        assertEquals(972, SeatWindow.minutesOf("16:12"))
        assertEquals(1320, SeatWindow.minutesOf("22:00:00"))
        assertEquals(-1, SeatWindow.minutesOf("8"))
        assertEquals(-1, SeatWindow.minutesOf(""))
    }

    @Test
    fun 分钟能换回时分并补零() {
        assertEquals("08:05", SeatWindow.hhmm(8 * 60 + 5))
        assertEquals("00:00", SeatWindow.hhmm(0))
        // 超过一天夹到 23:59：宁可给一个约得成的窗口，也不给一个跨天的
        assertEquals("23:59", SeatWindow.hhmm(30 * 60))
    }

    @Test
    fun 约到闭馆为止时不越过闭馆() {
        assertEquals("18:12", SeatWindow.endOf("16:12", 2, "22:00"))
        assertEquals("22:00", SeatWindow.endOf("21:30", 2, "22:00"))
        assertEquals("22:00", SeatWindow.endOf("21:59", 1, "22:00"))
        // 已经过了闭馆时间：不该给出这个档
        assertEquals("", SeatWindow.endOf("22:30", 1, "22:00"))
        assertEquals("", SeatWindow.endOf("", 1, "22:00"))
    }

    @Test
    fun 可选时长按闭馆算且至少给一档() {
        assertEquals(listOf(1, 2, 3, 4, 5), SeatWindow.lengths("16:12", "22:00"))
        // 闭馆前不足一小时：也给一档（endOf 会夹到闭馆）
        assertEquals(listOf(1), SeatWindow.lengths("21:30", "22:00"))
        // 闭馆前正好一小时
        assertEquals(listOf(1), SeatWindow.lengths("21:00", "22:00"))
        // 说不清就不给档，而不是给一个约不成的
        assertEquals(emptyList<Int>(), SeatWindow.lengths("22:00", "22:00"))
        assertEquals(emptyList<Int>(), SeatWindow.lengths("", "22:00"))
        // 最多 8 档（从 07:30 到 22:00 是 14 小时，不让界面被撑爆）
        assertEquals(8, SeatWindow.lengths("07:30", "22:00").size)
    }

    @Test
    fun 窗口说明带上了日期与时长() {
        val text = SeatWindow.label("2026-10-15", "16:12", "18:12")
        assertTrue(text, text.contains("10 月 15 日"))
        assertTrue(text, text.contains("16:12"))
        assertTrue(text, text.contains("18:12"))
        assertTrue(text, text.contains("2 小时"))
    }

    @Test
    fun 说不清的时候不硬编一句话() {
        assertEquals("", SeatWindow.label("2026-10-15", "16:12", ""))
        assertEquals("", SeatWindow.label("2026-10-15", "", "18:12"))
    }
}
