package com.haut.assistant.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学期的两种写法：**接口认单年（`2026`），人话是跨年（`2026-2027`）**。
 *
 * 2026-10-13 用真账号实测：`xnm=2026&xqm=3` 回 33316 字节、21 门课；
 * `xnm=2026-2027&xqm=3` 只回 4 字节 `null`。所以 [Semester.guess] 与
 * [Semester.recentYears] 都只能产出单年 —— 界面上显示成跨年是 [Semester.yearLabel] 的事。
 */
class SemesterTest {

    @Test
    fun guessUsesSingleYearForTheApi() {
        val aug = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.AUGUST, 20) }
        val sep = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.SEPTEMBER, 1) }
        val feb = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.FEBRUARY, 10) }

        val autumn = Semester.guess(sep)
        assertEquals("2026", autumn.xnm)
        assertEquals("3", autumn.xqm)

        // 8 月也算秋季（河南的开学常常在 8 月底）
        assertEquals("2026", Semester.guess(aug).xnm)

        // 2 月是春季学期，学年要往前退一年，而且**是单年、不是 2025-2026**
        val spring = Semester.guess(feb)
        assertEquals("2025", spring.xnm)
        assertEquals("12", spring.xqm)
    }

    @Test
    fun recentYearsAreSingleYears() {
        val now = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.OCTOBER, 13) }
        assertEquals(listOf("2026", "2025", "2024", "2023"), Semester.recentYears(now))
        assertTrue(Semester.recentYears(now).none { it.contains("-") })
    }

    /** 两种写法都要能显示成人话（老偏好里可能存着带横杠的值） */
    @Test
    fun yearLabelAcceptsBothForms() {
        assertEquals("2026-2027 学年", Semester.yearLabel("2026"))
        assertEquals("2026-2027 学年", Semester.yearLabel(" 2026 "))
        assertEquals("2025-2026 学年", Semester.yearLabel("2025-2026"))
        assertEquals("学年", Semester.yearLabel(""))
    }

    /**
     * 顶部那颗按钮上写的是短名：全称会被截成「2026-2027 学年 第…」，
     * 短名要能整句放下（那颗按钮封顶 104dp、11sp），全称留给下拉菜单。
     */
    @Test
    fun chipLabelIsShortEnoughForTheToolbar() {
        assertEquals("26-27 第一学期", Semester("2026", "3").chipLabel)
        assertEquals("26-27 第一学期", Semester("2026-2027", "3").chipLabel)
        assertEquals("25-26 第二学期", Semester("2025", "12").chipLabel)
        assertEquals("26-27 第三学期", Semester("2026", "16").chipLabel)
        // 学年认不出来时只显示学期，不拼假年份
        assertEquals("第一学期", Semester("", "3").chipLabel)
        assertEquals("未设置学年学期", Semester("", "").chipLabel)
        assertTrue(Semester("2026", "3").chipLabel.length <= 12)
    }

    @Test
    fun shortYearsRefusesToGuess() {
        assertEquals("26-27", Semester.shortYears("2026"))
        assertEquals("26-27", Semester.shortYears(" 2026-2027 "))
        assertEquals("99-00", Semester.shortYears("1999"))
        assertEquals("", Semester.shortYears(""))
        assertEquals("", Semester.shortYears("今年"))
    }
}
