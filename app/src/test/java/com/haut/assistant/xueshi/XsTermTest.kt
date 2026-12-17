package com.haut.assistant.xueshi

import com.haut.assistant.data.model.Semester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学期维度的学时（`xueshi/XsTerm.kt`）：每学期 15 学时、毕业 120 学时，
 * 学期区间从课表里那份 [Semester.startDate]（第一周周一）推，按 20 周算。
 */
class XsTermTest {

    private fun book(vararg entries: XsEntry) = XsBook(profile = XsProfile(name = "钱姚敏"), entries = entries.toList())

    @Test
    fun `每学期要求是 15 学时`() {
        assertEquals(15.0, XsTerm.TERM_HOURS, 1e-9)
        assertEquals(20, XsTerm.WEEKS_PER_TERM)
    }

    @Test
    fun `区间是开学那天起 20 周，含左不含右`() {
        val r = XsTerm.rangeOf("2026-09-07")
        assertTrue("区间为空", r != null)
        assertEquals("2026-09-07", r!!.first.toString())
        assertEquals("2027-01-25", r.second.toString())

        assertTrue(XsTerm.inTerm("2026-09-07", "2026-09-07"))   // 第一天算
        assertTrue(XsTerm.inTerm("2026-12-20", "2026-09-07"))   // 学期中算
        assertTrue(!XsTerm.inTerm("2026-09-06", "2026-09-07"))  // 前一天不算
        assertTrue(!XsTerm.inTerm("2027-01-25", "2026-09-07"))  // 第 20 周周一已出界（不含右）
    }

    @Test
    fun `开学日期不知道就不猜区间`() {
        assertNull(XsTerm.rangeOf(""))
        assertNull(XsTerm.rangeOf("不是日期"))
        assertTrue(!XsTerm.inTerm("2026-10-01", ""))
    }

    @Test
    fun `没写日期的记录算不进本学期`() {
        assertTrue(!XsTerm.inTerm("", "2026-09-07"))
    }

    @Test
    fun `本学期学时只算区间内的`() {
        val b = book(
            XsEntry("a", XsCategory.IDEOLOGY, "团日", 1.0, date = "2026-09-20"),
            XsEntry("b", XsCategory.ART, "运动会", 10.0, date = "2026-10-20"),
            XsEntry("c", XsCategory.TECH, "上学期的", 3.0, date = "2026-06-01"),
            XsEntry("d", XsCategory.PRACTICE, "没写日期", 2.0)
        )
        assertEquals(11.0, XsTerm.hoursInTerm(b, "2026-09-07"), 1e-9)
        assertEquals(16.0, b.totalHours, 1e-9)
    }

    @Test
    fun `15 学时的进度与差额`() {
        assertEquals(1f, XsTerm.progress(15.0), 1e-6f)
        assertEquals(1f, XsTerm.progress(40.0), 1e-6f)   // 超出不溢出
        assertEquals(0.5f, XsTerm.progress(7.5), 1e-6f)
        assertEquals(5.0, XsTerm.remaining(10.0), 1e-9)
        assertEquals(0.0, XsTerm.remaining(15.0), 1e-9)
    }

    @Test
    fun `界面上那行字：知道开学日期就说清区间与差额`() {
        val b = book(XsEntry("a", XsCategory.ART, "运动会", 10.0, date = "2026-10-20"))
        val line = XsTerm.termLine(b, Semester("2026", "3", "2026-09-07"))
        assertTrue("没写区间：" + line, line.contains("2026-09-07"))
        assertTrue("没写差额：" + line, line.contains("还差 5 学时"))
    }

    @Test
    fun `不知道开学日期时如实说不知道`() {
        val line = XsTerm.termLine(book(), Semester("2026", "3", ""))
        assertTrue("应当说不知道：" + line, line.contains("还不知道"))
        assertTrue(!line.contains("还差"))
    }

    @Test
    fun `有没写日期的条目时要说一声`() {
        val b = book(XsEntry("d", XsCategory.PRACTICE, "没写日期", 2.0))
        val line = XsTerm.termLine(b, Semester("2026", "3", "2026-09-07"))
        assertTrue("没提醒没日期的条目：" + line, line.contains("没写日期"))
    }

    // ────────────────────── 教务给的真实学期区间（2026-11-08 用户要求）──────────────────────

    @Test
    fun `教务写的学期起止能直接用`() {
        val r = XsTerm.rangeOf("2026-08-31", "2027-01-17")
        assertTrue("区间为空", r != null)
        assertEquals("2026-08-31", r!!.first.toString())
        // 教务的 end 是「最后一天」，区间转成含左不含右 → +1 天
        assertEquals("2027-01-18", r.second.toString())
        assertTrue(XsTerm.inTerm("2027-01-17", "2026-08-31", "2027-01-17"))
        assertTrue(!XsTerm.inTerm("2027-01-18", "2026-08-31", "2027-01-17"))
    }

    @Test
    fun `真实区间优先，没有就退回 20 周估算`() {
        assertEquals("2027-01-18", XsTerm.effectiveRange("2026-08-31", "2027-01-17")!!.second.toString())
        assertEquals("2027-01-25", XsTerm.effectiveRange("2026-09-07", "")!!.second.toString())
        assertTrue(XsTerm.isExact("2026-08-31", "2027-01-17"))
        assertTrue(!XsTerm.isExact("2026-08-31", ""))
        // 结束日早于开学日 = 教务写错了，当没有
        assertTrue(!XsTerm.isExact("2026-08-31", "2026-01-01"))
    }

    @Test
    fun `界面上那行字会说明这个日期是教务给的`() {
        val b = book(XsEntry("a", XsCategory.ART, "运动会", 10.0, date = "2026-10-20"))
        val exactLine = XsTerm.termLine(b, Semester("2026", "1", "2026-08-31"), "2027-01-17")
        assertTrue("没写「至」：" + exactLine, exactLine.contains("至"))
        val guessLine = XsTerm.termLine(b, Semester("2026", "1", "2026-08-31"), "")
        assertTrue("没说这是估算：" + guessLine, guessLine.contains("估算"))
    }

    @Test
    fun `进度条起点优先用校历原文开学日，再退回第一周周一`() {
        // 校历写周三时，第一周周一（08-31）比开学日（09-02）早两天
        assertEquals("2026-09-02", XsTerm.clockStart("2026-09-02", "2026-08-31", "2026-09-07"))
        assertEquals("2026-08-31", XsTerm.clockStart("", "2026-08-31", "2026-09-07"))
        assertEquals("2026-09-07", XsTerm.clockStart("", "", "2026-09-07"))
        assertEquals("", XsTerm.clockStart("", "", ""))
        // 校历起日就是进度条第 1 天，而不是周一
        val clock = XsTerm.dayClock("2026-09-02", "2027-01-17", java.time.LocalDate.of(2026, 9, 2))
        assertEquals(1, clock!!.dayIndex)
    }

    @Test
    fun `去掉三学时上限之后，10 学时不再被提醒`() {
        assertEquals("", XsRule.warn(10.0, XsCategory.ART))
        assertEquals("", XsRule.warn(12.0, XsCategory.TECH))
        assertTrue(XsRule.warn(0.0, XsCategory.TECH).contains("大于 0"))
    }
}
