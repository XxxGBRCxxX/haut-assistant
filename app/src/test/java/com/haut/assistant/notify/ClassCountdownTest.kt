package com.haut.assistant.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上课倒计时的纯逻辑（`notify/ClassCountdown.kt`）。
 * 每一种状态都用**固定时刻**钉住：不依赖真机时间，也不依赖课表数据。
 */
class ClassCountdownTest {

    private fun item(
        sp: Int, ep: Int, name: String, room: String = "31416", start: String, end: String
    ) = ClassCountdown.Item(sp, ep, name, room, start, end)

    /** 例：第 1-2 节 08:00-09:40、第 3-4 节 10:00-11:40、第 5-6 节 14:30-16:05 */
    private val day = listOf(
        item(1, 2, "高等数学", start = "08:00", end = "09:40"),
        item(3, 4, "大学英语", start = "10:00", end = "11:40"),
        item(5, 6, "材料导论", start = "14:30", end = "16:05")
    )

    private fun at(hh: Int, mm: Int) = hh * 60 + mm

    // ────────────────────────── 四种状态 ──────────────────────────

    @Test
    fun `正在上课时报这节课还剩多久`() {
        val r = ClassCountdown.of(day, at(8, 20))
        assertEquals(ClassCountdown.State.IN_CLASS, r.state)
        assertEquals("高等数学", r.name)
        assertEquals("08:00" == r.atText, false)   // atText 报的是下课时刻
        assertEquals("09:40", r.atText)
        assertEquals(80, r.minutes)                // 08:20 → 09:40 还有 80 分钟
        assertTrue(r.title.contains("正在上"))
        assertTrue(r.text.contains("31416"))
    }

    @Test
    fun `课间时报下一节还有多久`() {
        val r = ClassCountdown.of(day, at(9, 50))   // 09:40 下课，10:00 下一节
        assertEquals(ClassCountdown.State.BEFORE_CLASS, r.state)
        assertEquals("大学英语", r.name)
        assertEquals("10:00", r.atText)
        assertEquals(10, r.minutes)
        assertTrue(r.title.contains("还有 10 分钟"))
    }

    @Test
    fun `今天的课上完了就说上完了`() {
        val r = ClassCountdown.of(day, at(17, 0))
        assertEquals(ClassCountdown.State.FINISHED_TODAY, r.state)
        assertEquals(0, r.minutes)
        assertTrue(r.title.contains("上完了"))
    }

    @Test
    fun `今天没课就说没课，不说成零分钟`() {
        val r = ClassCountdown.of(emptyList(), at(9, 0))
        assertEquals(ClassCountdown.State.EMPTY, r.state)
        assertTrue(r.title.contains("没课"))
        assertTrue(!r.title.contains("0 分钟"))
    }

    @Test
    fun `时刻算不出来就说不知道`() {
        val broken = listOf(item(1, 2, "坏数据", start = "", end = ""))
        val r = ClassCountdown.of(broken, at(9, 0))
        assertEquals(ClassCountdown.State.UNKNOWN, r.state)
        assertTrue(r.text.contains("时间规则"))
    }

    // ────────────────────────── 边界 ──────────────────────────

    @Test
    fun `正好八点整算正在上课`() {
        assertEquals(ClassCountdown.State.IN_CLASS, ClassCountdown.of(day, at(8, 0)).state)
    }

    @Test
    fun `正好下课时刻算课间，不算还在上`() {
        // 09:40 是第 1-2 节的结束时刻 → 该算「下一节还没开始」
        val r = ClassCountdown.of(day, at(9, 40))
        assertEquals(ClassCountdown.State.BEFORE_CLASS, r.state)
        assertEquals("大学英语", r.name)
    }

    @Test
    fun `课表乱序也能按开始时刻排好`() {
        val shuffled = listOf(day[2], day[0], day[1])
        val r = ClassCountdown.of(shuffled, at(7, 0))
        assertEquals("高等数学", r.name)   // 最早那节
    }

    @Test
    fun `第一节之前报九点五十九还差很久`() {
        val r = ClassCountdown.of(day, at(7, 0))
        assertEquals(ClassCountdown.State.BEFORE_CLASS, r.state)
        assertEquals(60, r.minutes)        // 07:00 → 08:00
    }

    // ────────────────────────── 时刻解析 ──────────────────────────

    @Test
    fun `HH mm 解析与非法值`() {
        assertEquals(570, ClassCountdown.toMinutes("9:30"))
        assertEquals(570, ClassCountdown.toMinutes("09:30"))
        assertEquals(0, ClassCountdown.toMinutes("00:00"))
        assertEquals(null, ClassCountdown.toMinutes(""))
        assertEquals(null, ClassCountdown.toMinutes("25:00"))
        assertEquals(null, ClassCountdown.toMinutes("9:70"))
        assertEquals(null, ClassCountdown.toMinutes("abc"))
    }

    @Test
    fun `节次文案`() {
        assertEquals("第 3 节", ClassCountdown.periodText(item(3, 3, "x", start = "a", end = "b")))
        assertEquals("第 3-4 节", ClassCountdown.periodText(item(3, 4, "x", start = "a", end = "b")))
    }

    @Test
    fun `提醒阈值是十五分钟`() {
        assertEquals(15, ClassCountdown.ALERT_MINUTES)
        val r = ClassCountdown.of(day, at(9, 45))   // 距 10:00 还有 15 分钟
        assertEquals(15, r.minutes)
    }
}
