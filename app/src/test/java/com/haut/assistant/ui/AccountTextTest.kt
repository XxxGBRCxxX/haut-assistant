package com.haut.assistant.ui

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AccountText] 的纯逻辑单测。
 *
 * 全部时间戳都用**本机时区**从「年月日时分」现场算出来，所以这份测试在任何时区的
 * 机器上跑都得到同样的结果 —— 不能写死一个毫秒数，那样换个时区就红。
 * 时间点一律选在白天/前夜这类不会撞上夏令时空档的时刻。
 */
class AccountTextTest {

    /** 把「2025-03-05 10:00」这种本地时间转成毫秒时间戳。 */
    private fun ts(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    // ------------------------------------------------------------ 1. 从没登录过

    @Test
    fun zeroMeansNeverLoggedIn() {
        assertEquals("还没登录过", AccountText.lastLoginText(0L, ts(2025, 3, 5, 10, 0)))
    }

    @Test
    fun negativeMeansNeverLoggedIn() {
        assertEquals("还没登录过", AccountText.lastLoginText(-1L, ts(2025, 3, 5, 10, 0)))
        assertEquals("还没登录过", AccountText.lastLoginText(-86_400_000L, ts(2025, 3, 5, 10, 0)))
    }

    // ------------------------------------------------------------ 2. 今天 / 昨天

    @Test
    fun todayShowsTodayWithZeroPaddedTime() {
        val now = ts(2025, 3, 5, 14, 30)
        assertEquals("今天 08:05", AccountText.lastLoginText(ts(2025, 3, 5, 8, 5), now))
    }

    @Test
    fun sameCalendarDayIsTodayEvenIfAlmostADayAgo() {
        // 相差 22 小时 30 分，但日历上还是同一天 —— 必须说「今天」。
        val now = ts(2025, 3, 5, 23, 0)
        assertEquals("今天 00:30", AccountText.lastLoginText(ts(2025, 3, 5, 0, 30), now))
    }

    @Test
    fun yesterdayIsCalendarBasedNotTwentyFourHours() {
        // 只差 1 小时 40 分，但已经跨过午夜，日历上是昨天。
        val now = ts(2025, 3, 5, 1, 30)
        assertEquals("昨天 23:50", AccountText.lastLoginText(ts(2025, 3, 4, 23, 50), now))
    }

    // ------------------------------------------------------------ 3. 更早（只给月日）

    @Test
    fun dayBeforeYesterdayShowsMonthAndDayWithoutPadding() {
        val now = ts(2025, 3, 5, 10, 0)
        assertEquals("3月3日", AccountText.lastLoginText(ts(2025, 3, 3, 9, 0), now))
    }

    @Test
    fun doubleDigitMonthAndDayAreNotPadded() {
        val now = ts(2025, 11, 20, 10, 0)
        assertEquals("11月8日", AccountText.lastLoginText(ts(2025, 11, 8, 9, 0), now))
    }

    // ------------------------------------------------------------ 4. 跨月 / 跨年

    @Test
    fun crossingMonthBoundaryStillSaysYesterday() {
        val now = ts(2025, 3, 1, 8, 0)
        assertEquals("昨天 22:00", AccountText.lastLoginText(ts(2025, 2, 28, 22, 0), now))
    }

    @Test
    fun crossingMonthBoundaryOlderShowsMonthAndDay() {
        val now = ts(2025, 5, 1, 10, 0)
        assertEquals("4月28日", AccountText.lastLoginText(ts(2025, 4, 28, 9, 0), now))
    }

    @Test
    fun crossingYearBoundaryStillSaysYesterday() {
        val now = ts(2025, 1, 1, 9, 0)
        assertEquals("昨天 22:00", AccountText.lastLoginText(ts(2024, 12, 31, 22, 0), now))
    }

    @Test
    fun crossingYearBoundaryOlderShowsMonthAndDay() {
        // 更早的一律不带年份 —— 这是账号列表里的一行小字，位置很挤。
        val now = ts(2025, 1, 5, 10, 0)
        assertEquals("12月30日", AccountText.lastLoginText(ts(2024, 12, 30, 9, 0), now))
    }

    // ------------------------------------------------------------ 5. 时钟被改（未来时间戳）

    @Test
    fun futureTimestampSaysJustNowInsteadOfNegativeTime() {
        val now = ts(2025, 3, 5, 10, 0)
        assertEquals("刚刚", AccountText.lastLoginText(ts(2025, 3, 6, 10, 0), now))
    }

    @Test
    fun futureTimestampLaterTheSameDayAlsoSaysJustNow() {
        val now = ts(2025, 3, 5, 10, 0)
        assertEquals("刚刚", AccountText.lastLoginText(ts(2025, 3, 5, 10, 5), now))
        assertEquals("刚刚", AccountText.lastLoginText(ts(2025, 3, 5, 23, 59), now))
    }

    // ------------------------------------------------------------ 6. 默认参数

    @Test
    fun defaultNowIsUsedWhenNotGiven() {
        // 界面调用时不传 now，走 System.currentTimeMillis()：此刻一定是「今天」。
        val text = AccountText.lastLoginText(System.currentTimeMillis())
        assertTrue("此刻登录必然落在「今天」，实际是：" + text, text.startsWith("今天 "))
    }
}
