package com.haut.assistant.exam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 考试倒计时与考前提醒（2026-11-30）。
 *
 * 重点：**认不出日期就不参与倒计时**（不编）。教务那页给的是压平的一行文本，
 * 日期写法各院不一样，猜错一天比不显示更坑 —— 所以这条钉死。
 */
class ExamCountdownTest {

    private val today = LocalDate.of(2026, 11, 30)

    private fun item(text: String) = ExamPlan.Item(key = text, text = text)

    @Test
    fun `认三种常见日期写法`() {
        assertEquals(LocalDate.of(2026, 12, 15), ExamCountdown.parseDate("高等数学 · 2026-12-15 · 08:00-10:00", today))
        assertEquals(LocalDate.of(2026, 12, 15), ExamCountdown.parseDate("英语 · 2026/12/15", today))
        assertEquals(LocalDate.of(2026, 12, 15), ExamCountdown.parseDate("物理 · 2026年12月15日", today))
    }

    @Test
    fun `没写年份按今年算_跨年的算明年`() {
        assertEquals(LocalDate.of(2026, 12, 1), ExamCountdown.parseDate("12月1日 高数", today))
        // 已经过去一个月以上（1 月对 11 月底来说太久远）→ 认为明年
        assertEquals(LocalDate.of(2027, 1, 5), ExamCountdown.parseDate("1月5日 英语", today))
    }

    @Test
    fun `认不出日期回空`() {
        assertNull(ExamCountdown.parseDate("考试时间待定", today))
        assertNull(ExamCountdown.parseDate("", today))
        assertNull("13 月不是合法日期", ExamCountdown.parseDate("2026-13-40", today))
    }

    @Test
    fun `一行里抠出科目时段与考场`() {
        val e = ExamCountdown.parseItem(item("高等数学 · 2026-12-15 · 08:00-10:00 · 教三楼305"), today)
        assertEquals("高等数学", e.name)
        assertEquals("08:00-10:00", e.timeText)
        assertEquals("教三楼305", e.room)
        assertEquals(LocalDate.of(2026, 12, 15), e.date)
    }

    @Test
    fun `全角冒号也能认`() {
        val e = ExamCountdown.parseItem(item("英语 · 2026-12-16 · 14：00－16：00"), today)
        assertEquals("14:00-16:00", e.timeText)
    }

    @Test
    fun `只朝前看_考过的不算`() {
        val list = listOf(
            ExamCountdown.parseItem(item("昨天考的 · 2026-11-29"), today),
            ExamCountdown.parseItem(item("明天考的 · 2026-12-01"), today),
            ExamCountdown.parseItem(item("下周考的 · 2026-12-07"), today)
        )
        val up = ExamCountdown.upcoming(list, today)
        assertEquals(2, up.size)
        assertEquals("明天考的", up[0].name)
        assertEquals("下周考的", up[1].name)
    }

    @Test
    fun `今天考算零天`() {
        val e = ExamCountdown.parseItem(item("今天 · 2026-11-30"), today)
        assertEquals(0, ExamCountdown.daysLeft(e, today))
        assertTrue(ExamCountdown.lineOf(e, today).contains("今天考"))
    }

    @Test
    fun `明天与今天各提醒一次_别的天数不提醒`() {
        val list = listOf(
            ExamCountdown.parseItem(item("今天考 · 2026-11-30"), today),
            ExamCountdown.parseItem(item("明天考 · 2026-12-01"), today),
            ExamCountdown.parseItem(item("三天后 · 2026-12-03"), today)
        )
        val due = ExamCountdown.remindersDue(list, today)
        assertEquals(2, due.size)
        assertEquals(ExamCountdown.KIND_SAME_DAY, due[0].second)
        assertEquals(ExamCountdown.KIND_DAY_BEFORE, due[1].second)
    }

    @Test
    fun `同一天跑两次只提醒一次`() {
        val list = listOf(ExamCountdown.parseItem(item("明天考 · 2026-12-01"), today))
        val due = ExamCountdown.remindersDue(list, today)
        val done = setOf(due[0].first.key + "|" + ExamCountdown.KIND_DAY_BEFORE)
        assertTrue(ExamCountdown.freshReminders(done, due).isEmpty())
        // 换成当天那一次，仍然该提醒
        val sameDay = listOf(ExamCountdown.parseItem(item("明天考 · 2026-12-01"), today.plusDays(1)))
        val due2 = ExamCountdown.remindersDue(sameDay, today.plusDays(1))
        assertEquals(1, ExamCountdown.freshReminders(done, due2).size)
    }

    @Test
    fun `没有日期的场次不进倒计时`() {
        val list = listOf(ExamCountdown.parseItem(item("时间待定 · 教三楼305"), today))
        assertTrue(ExamCountdown.upcoming(list, today).isEmpty())
        assertNull(list[0].date)
        // 但原文还在，界面上能显示「认不出日期」
        assertTrue(list[0].raw.contains("时间待定"))
    }

    @Test
    fun `倒计时那行把日期时段考场都写出来`() {
        val e = ExamCountdown.parseItem(item("高等数学 · 2026-12-15 · 08:00-10:00 · 教三楼305"), today)
        val line = ExamCountdown.lineOf(e, today)
        assertTrue(line, line.contains("还有 15 天"))
        assertTrue(line, line.contains("12-15"))
        assertTrue(line, line.contains("08:00-10:00"))
        assertTrue(line, line.contains("教三楼305"))
    }
}
