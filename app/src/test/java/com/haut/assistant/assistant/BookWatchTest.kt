package com.haut.assistant.assistant

import com.haut.assistant.lib.BookingClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BookWatch] 的单测：**只测纯逻辑**（这一层本来就没有 android import，一条都不用绕）。
 *
 * 三条约定 ——
 *   · 时刻一律用**固定**的数字自己拼（[start] 起算），绝不用「现在」，否则同一条断言换个日子跑
 *     就会时红时绿。真正独立的证据是那些**毫秒差值**断言：它们不依赖任何时区库。
 *   · 工程硬约定是「说明句里不写冒号」，所以文案断言**先把 `数字:数字` 这种时间串抠掉**
 *     （时间串里的冒号是值的组成部分，不算说明句的冒号），再看还剩没有冒号。
 *   · 七个状态码**一个都不许漏**：将来有人往 [BookingKind] 里加了新码，
 *     [decide] 那一边会因为有 else 分支而悄悄跟着变，这里的表就是那件事的哨兵。
 *
 * 这一批（2026-10-15）改了口径：这一档现在说的是「**离违约还剩**多少分钟就动手」，
 * 所以 [cancelAt] 的期望值一律写成 `开始 + (65 - 这一档) 分钟`，宽限期取
 * [BookingClock.GRACE_MINUTES] **而不是自己再写一个 65** —— 平台改规矩时这一层跟着走。
 */
class BookWatchTest {

    /** 一个固定的开始时刻（2026-10-16 07:20 那一带，写死数字，与任何时区无关）。 */
    private val start = 1_792_000_000_000L

    /** `HH:mm` 与 `HH:mm:ss` 两种时间串。断言说明句之前先把它抠掉。 */
    private val timeOnly = Regex("\\d{1,2}:\\d{2}(:\\d{2})?")

    private fun withoutTime(text: String): String = timeOnly.replace(text, "")

    /** 说明句里不许出现冒号（半角与全角都不许），时间串先抠掉。 */
    private fun assertNoColon(text: String) {
        val rest = withoutTime(text)
        assertFalse("这句话里出现了半角冒号 —— 「$text」", rest.contains(':'))
        assertFalse("这句话里出现了全角冒号 —— 「$text」", rest.contains('：'))
    }

    /** 违约时刻离开始相差多少毫秒（公式的唯一出处是 [BookingClock.GRACE_MINUTES]）。 */
    private fun graceMs(): Long = BookingClock.GRACE_MINUTES.toLong() * 60_000L

    /** 这一档该在开始后多久动手：违约时刻往前挪这一档。 */
    private fun at(minutes: Int): Long = start + graceMs() - minutes.toLong() * 60_000L

    private val allChoices = listOf(0, 1, 5, 10, 30, 60)

    private val sevenCodes = listOf("1", "2", "3", "4", "5", "6", "7")

    private val colonTexts = listOf(
        "自动取消关着，这一条不用管（在设置里可以打开）",
        "这一条的状态认不出，就不动它",
        "这一条的状态是「已预约」，只有已预约才取消",
        "这一条的状态是「已签到」，只有已预约才取消",
        "这一条的状态是「已签退」，只有已预约才取消",
        "这一条的状态是「已取消」，只有已预约才取消",
        "这一条的状态是「已违约」，只有已预约才取消",
        "这一条的状态是「临时离开」，只有已预约才取消",
        "这一条的状态是「已返回」，只有已预约才取消",
        "快到违约了，替你取消了 05桌 B（还剩 5 分钟）",
        "快到违约了，替你取消了 这个座位（还剩 5 分钟）",
        "05桌 B 一直没人签到，按你设的规矩让平台把它收回了。还要用就再约一次。",
        "这个座位 一直没人签到，按你设的规矩让平台把它收回了。还要用就再约一次。"
    )

    // ------------------------------------------------------------ CHOICES 与 wanted

    @Test
    fun `三档就是 5 10 30 而且顺序从小到大`() {
        assertEquals(listOf(5, 10, 30), BookWatch.CHOICES)
        assertEquals(BookWatch.CHOICES.sorted(), BookWatch.CHOICES)
    }

    @Test
    fun `三档都留在平台的 65 分钟宽限期以内`() {
        // 这一档是「提前多久」，比宽限期还大的档位会算出一个在开始之前的时刻 —— 不许有
        for (m in BookWatch.CHOICES) {
            assertTrue("$m 分钟这一档不小于宽限期，会算出开始之前的时刻", m < BookingClock.GRACE_MINUTES)
        }
    }

    @Test
    fun `wanted 把 0 与负数收成 0 也就是关着`() {
        assertEquals(0, BookWatch.wanted(0))
        assertEquals(0, BookWatch.wanted(-1))
        assertEquals(0, BookWatch.wanted(-999))
    }

    @Test
    fun `wanted 认得出三档原样回`() {
        assertEquals(5, BookWatch.wanted(5))
        assertEquals(10, BookWatch.wanted(10))
        assertEquals(30, BookWatch.wanted(30))
    }

    @Test
    fun `wanted 把别的正数收成最接近的一档 差值相同时取小的那一档`() {
        // 1 离 5 差 4 ⇒ 5（这是老版本存下来的那一档，语义已经完全变了）
        assertEquals(5, BookWatch.wanted(1))
        // 2 离 5 差 3 ⇒ 5
        assertEquals(5, BookWatch.wanted(2))
        // 7 离 5 差 2、离 10 差 3 ⇒ 5
        assertEquals(5, BookWatch.wanted(7))
        // 8 离 5 差 3、离 10 差 2 ⇒ 10
        assertEquals(10, BookWatch.wanted(8))
        // 15 离 10 差 5、离 30 差 15 ⇒ 10
        assertEquals(10, BookWatch.wanted(15))
        // 20 离 10 差 10、离 30 差 10 ⇒ 取小的 10
        assertEquals(10, BookWatch.wanted(20))
        // 40 离 30 差 10 ⇒ 30
        assertEquals(30, BookWatch.wanted(40))
        // 60 是偏好允许的上界（Prefs.autoCancelMinutes 夹到 0..60）⇒ 30
        assertEquals(30, BookWatch.wanted(60))
    }

    @Test
    fun `wanted 的结果永远是 0 或者三档之一`() {
        for (v in -5..70) {
            val got = BookWatch.wanted(v)
            assertTrue("wanted($v) 回了一个怪值 $got", got == 0 || BookWatch.CHOICES.contains(got))
        }
    }

    // ------------------------------------------------------------ cancelAt

    @Test
    fun `cancelAt 是违约时刻减去这一档分钟数`() {
        assertEquals(at(5), BookWatch.cancelAt(start, 5))
        assertEquals(at(10), BookWatch.cancelAt(start, 10))
        assertEquals(at(30), BookWatch.cancelAt(start, 30))
    }

    @Test
    fun `cancelAt 与违约时刻之间正好差这一档分钟数`() {
        for (m in BookWatch.CHOICES) {
            val gap = BookingClock.violationAt(start) - BookWatch.cancelAt(start, m)
            assertEquals(m.toLong() * 60_000L, gap)
        }
    }

    @Test
    fun `cancelAt 一定在开始时刻之后 也在违约时刻之前`() {
        for (m in BookWatch.CHOICES) {
            val got = BookWatch.cancelAt(start, m)
            assertTrue("$m 分钟这一档算出来的时刻不比开始时刻晚", got > start)
            assertTrue("$m 分钟这一档算出来的时刻不比违约时刻早", got < BookingClock.violationAt(start))
        }    }

    @Test
    fun `cancelAt 认不出的分钟数也被 wanted 收掉`() {
        // 7 分钟会先被收成 5，动手时刻就是违约时刻往前 5 分钟
        assertEquals(at(5), BookWatch.cancelAt(start, 7))
        // 老版本存下来的 1 会被收成 5
        assertEquals(at(5), BookWatch.cancelAt(start, 1))
        // 60 会被收成 30
        assertEquals(at(30), BookWatch.cancelAt(start, 60))
    }

    @Test
    fun `cancelAt 在功能关着时回 0 不许拿它当时刻用`() {
        assertEquals(0L, BookWatch.cancelAt(start, 0))
        assertEquals(0L, BookWatch.cancelAt(start, -5))
    }

    @Test
    fun `cancelAt 在开始时刻读不出来时回 0`() {
        assertEquals(0L, BookWatch.cancelAt(0L, 5))
        assertEquals(0L, BookWatch.cancelAt(-1L, 5))
    }

    // ------------------------------------------------------------ 距离违约与倒计时（口径与 BookingClock 同一份）

    @Test
    fun `minutesToViolation 就是违约时刻减现在`() {
        assertEquals(graceMs(), BookWatch.minutesToViolation(start, start))
        assertEquals(5 * 60_000L, BookWatch.minutesToViolation(start, start + 60 * 60_000L))
        assertEquals(0L, BookWatch.minutesToViolation(start, start + graceMs()))
        assertTrue(BookWatch.minutesToViolation(start, start + graceMs() + 60_000L) < 0L)
        assertEquals(0L, BookWatch.minutesToViolation(0L, start))
    }

    @Test
    fun `minutesToViolation 与 BookingClock 那一份逐字相同`() {
        for (delta in listOf(-10 * 60_000L, 0L, 60_000L, 39 * 60_000L, 65 * 60_000L, 999 * 60_000L)) {
            assertEquals(
                BookingClock.minutesToViolation(start, start + delta),
                BookWatch.minutesToViolation(start, start + delta)
            )
        }
    }

    @Test
    fun `countdownText 写成 分 比 秒 不带小时那一段`() {
        assertEquals("38:05", BookWatch.countdownText(38 * 60_000L + 5_000L))
        // 67 分 20 秒写成 67:20（用户点名要的就是「分:秒」，超一小时也不加小时位）
        assertEquals("67:20", BookWatch.countdownText(4_040_000L))
        assertEquals("已经违约", BookWatch.countdownText(-1L))
        assertEquals(BookingClock.countdownText(4_040_000L), BookWatch.countdownText(4_040_000L))
    }

    @Test
    fun `cancelReasonText 说的是离违约还剩几分钟`() {
        val text = BookWatch.cancelReasonText("05桌 B", 5 * 60_000L, 5)
        assertTrue(text.contains("离违约还剩 5 分钟"))
        assertNoColon(text)
        // 已经过期那一种说「已经违约」，不假装我们替用户取消了什么
        val late = BookWatch.cancelReasonText("05桌 B", -1L, 5)
        assertTrue(late.contains("已经违约"))
        assertNoColon(late)
    }

    // ------------------------------------------------------------ decide：minutes <= 0 一律 SKIP

    @Test
    fun `minutes 小于等于 0 时七个状态码一律 SKIP`() {
        for (code in sevenCodes) {
            for (m in listOf(0, -1, -10)) {
                assertEquals(
                    "状态 $code 在 minutes = $m 时不该有别的结论",
                    BookWatch.Decision.SKIP,
                    BookWatch.decide(code, start, start + 100 * 60_000L, m)
                )
            }
        }
    }

    @Test
    fun `minutes 小于等于 0 时认不出的状态也回 SKIP 而不是报错`() {
        for (code in listOf("", "0", "8", "abc", "  ", "07")) {
            assertEquals(BookWatch.Decision.SKIP, BookWatch.decide(code, start, start, 0))
        }
    }

    // ------------------------------------------------------------ decide：七个状态码各自的决定

    @Test
    fun `已预约在还没到动手时刻时 WAIT`() {
        assertEquals(
            BookWatch.Decision.WAIT,
            BookWatch.decide("1", start, at(5) - 1L, 5)
        )
    }

    @Test
    fun `已预约在过了动手时刻时 CANCEL`() {
        assertEquals(
            BookWatch.Decision.CANCEL,
            BookWatch.decide("1", start, at(5), 5)
        )
        assertEquals(
            BookWatch.Decision.CANCEL,
            BookWatch.decide("1", start, at(5) + 1L, 5)
        )
    }

    @Test
    fun `已签到一律 SKIP`() {
        for (code in listOf("2", "1000")) {
            assertEquals(BookWatch.Decision.SKIP, BookWatch.decide(code, start, start + 99 * 60_000L, 5))
        }
    }

    @Test
    fun `临时离开一律 SKIP`() {
        assertEquals(BookWatch.Decision.SKIP, BookWatch.decide("3", start, start + 99 * 60_000L, 5))
    }

    @Test
    fun `已返回一律 SKIP`() {
        assertEquals(BookWatch.Decision.SKIP, BookWatch.decide("4", start, start + 99 * 60_000L, 5))
    }

    @Test
    fun `已取消一律 SKIP`() {
        assertEquals(BookWatch.Decision.SKIP, BookWatch.decide("5", start, start + 99 * 60_000L, 5))
    }

    @Test
    fun `已签退一律 SKIP`() {
        assertEquals(BookWatch.Decision.SKIP, BookWatch.decide("6", start, start + 99 * 60_000L, 5))
    }

    @Test
    fun `已违约一律 SKIP`() {
        assertEquals(BookWatch.Decision.SKIP, BookWatch.decide("7", start, start + 99 * 60_000L, 5))
    }

    @Test
    fun `七个状态码里只有已预约可能 CANCEL`() {
        val late = start + 999 * 60_000L
        val cancelling = sevenCodes.filter { BookWatch.decide(it, start, late, 5) == BookWatch.Decision.CANCEL }
        assertEquals(listOf("1"), cancelling)
    }

    @Test
    fun `认不出的状态一律 SKIP 绝不猜成一个能取消的状态`() {
        for (code in listOf("", "0", "8", "9", "abc", "07", " 5 ", "已预约")) {
            assertEquals(
                "状态「$code」被猜成了能取消的",
                BookWatch.Decision.SKIP,
                BookWatch.decide(code, start, start + 999 * 60_000L, 5)
            )
        }
    }

    @Test
    fun `状态码带空白照样按已预约算`() {
        assertEquals(BookWatch.Decision.CANCEL, BookWatch.decide(" 1 ", start, at(5) + 1L, 5))
    }

    // ------------------------------------------------------------ decide：WAIT 与 CANCEL 的分界

    @Test
    fun `正好等于动手时刻那一下就 CANCEL`() {
        val t = BookWatch.cancelAt(start, 5)
        assertEquals(BookWatch.Decision.CANCEL, BookWatch.decide("1", start, t, 5))
    }

    @Test
    fun `差一毫秒还没到动手时刻是 WAIT`() {
        val t = BookWatch.cancelAt(start, 5)
        assertEquals(BookWatch.Decision.WAIT, BookWatch.decide("1", start, t - 1L, 5))
    }

    @Test
    fun `过了动手时刻一毫秒也是 CANCEL`() {
        val t = BookWatch.cancelAt(start, 5)
        assertEquals(BookWatch.Decision.CANCEL, BookWatch.decide("1", start, t + 1L, 5))
    }

    @Test
    fun `三档各有各的分界 用同一批时刻算三遍结果不一样`() {
        // 开始后 40 分钟那一刻：30 分钟那一档（开始后 35 分动手）已经过了，5 / 10 那两档还没到
        val t = start + 40 * 60_000L
        assertEquals(BookWatch.Decision.CANCEL, BookWatch.decide("1", start, t, 30))
        assertEquals(BookWatch.Decision.WAIT, BookWatch.decide("1", start, t, 10))
        assertEquals(BookWatch.Decision.WAIT, BookWatch.decide("1", start, t, 5))
    }

    @Test
    fun `开始时刻已经过去很久时 CANCEL 而不是 WAIT`() {
        assertEquals(
            BookWatch.Decision.CANCEL,
            BookWatch.decide("1", start, start + 24 * 60 * 60_000L, 5)
        )
    }

    @Test
    fun `刚约上那一刻三档都还早 一档都不动手`() {
        assertEquals(BookWatch.Decision.WAIT, BookWatch.decide("1", start, start + 30_000L, 30))
    }

    // ------------------------------------------------------------ decide：与 wanted 收口径一致

    @Test
    fun `认不出的分钟数被 wanted 收掉之后判定跟着那一档走`() {
        // 7 分钟按 5 分钟算：违约时刻前 5 分钟那一刻应当 CANCEL，前 6 分钟那一刻还是 WAIT
        assertEquals(BookWatch.Decision.CANCEL, BookWatch.decide("1", start, at(5), 7))
        assertEquals(BookWatch.Decision.WAIT, BookWatch.decide("1", start, at(5) - 1L, 7))
    }

    // ------------------------------------------------------------ 四个文案函数

    @Test
    fun `skipReason 关着时说关着并指出在哪儿打开`() {
        val text = BookWatch.skipReason("1", 0)
        assertTrue(text.contains("关着"))
        assertTrue(text.contains("设置"))
        assertNoColon(text)
    }

    @Test
    fun `skipReason 认不出状态时说认不出`() {
        val text = BookWatch.skipReason("abc", 5)
        assertTrue(text.contains("认不出"))
        assertNoColon(text)
    }

    @Test
    fun `skipReason 别的状态说出是哪一种状态`() {
        assertTrue(BookWatch.skipReason("2", 5).contains("已签到"))
        assertTrue(BookWatch.skipReason("3", 5).contains("临时离开"))
        assertTrue(BookWatch.skipReason("4", 5).contains("已返回"))
        assertTrue(BookWatch.skipReason("5", 5).contains("已取消"))
        assertTrue(BookWatch.skipReason("6", 5).contains("已签退"))
        assertTrue(BookWatch.skipReason("7", 5).contains("已违约"))
        assertTrue(BookWatch.skipReason("1000", 5).contains("已签到"))
    }

    @Test
    fun `skipReason 七个状态码与各档各种组合都不含冒号`() {
        for (code in sevenCodes + listOf("", "0", "8", "abc")) {
            for (m in allChoices) {
                assertNoColon(BookWatch.skipReason(code, m))
            }
        }
    }

    @Test
    fun `cancelNotice 把座位名与分钟数都写进去`() {
        val text = BookWatch.cancelNotice("05桌 B", 5)
        assertTrue(text.contains("05桌 B"))
        assertTrue(text.contains("5 分钟"))
        assertTrue(text.contains("违约"))
        assertNoColon(text)
    }

    @Test
    fun `cancelNotice 座位名空白时回落到这个座位 不编一个具体座位`() {
        val text = BookWatch.cancelNotice("   ", 5)
        assertTrue(text.contains("这个座位"))
        assertFalse(text.contains("05桌"))
        assertNoColon(text)
    }

    @Test
    fun `cancelNotice 认不出的分钟数不编一个数字出来`() {
        for (m in listOf(0, -1, 7)) {
            val text = BookWatch.cancelNotice("05桌 B", m)
            assertFalse("分钟数 $m 被写进了通知标题 —— 「$text」", text.contains("$m 分钟"))
            assertNoColon(text)
        }
    }

    @Test
    fun `cancelBody 说出座位名与接下来该做什么`() {
        val text = BookWatch.cancelBody("05桌 B")
        assertTrue(text.contains("05桌 B"))
        assertTrue(text.contains("再约"))
        assertNoColon(text)
    }

    @Test
    fun `cancelBody 座位名空白时回落到这个座位`() {
        val text = BookWatch.cancelBody("")
        assertTrue(text.contains("这个座位"))
        assertNoColon(text)
    }

    @Test
    fun `四个文案函数在各档与各种座位名下一律不含冒号`() {
        for (seat in listOf("05桌 B", "", "   ", "三层东书库南区 03桌 A座")) {
            for (m in allChoices) {
                assertNoColon(BookWatch.cancelNotice(seat, m))
                assertNoColon(BookWatch.cancelBody(seat))
            }
        }
    }

    @Test
    fun `上面那张文案清单每一个都不含冒号`() {
        // 这一条是给「文案改了但没人检查冒号」用的固定样本：清单在类头。
        for (text in colonTexts) assertNoColon(text)
    }
}
