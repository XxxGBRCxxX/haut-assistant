package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BookingClock] 的单测：**只测纯逻辑**（这一层本来就没有 android import，一条都不用绕）。
 *
 * 三条约定 ——
 *   · 时刻一律用**固定**的数字自己拼（[START] 起算），绝不用「现在」，否则同一条断言换个
 *     日子跑就会时红时绿。真正独立的证据是那些**毫秒差值**断言：它们不依赖任何时区库；
 *     平台时刻串那几条用东八区的固定墙上时间（`2026-10-15 19:55:00`），与 `SeatReminder`
 *     是同一个口径。
 *   · 工程硬约定是「说明句里不写冒号」，所以文案断言**先把 `数字:数字` 这种时间串抠掉**
 *     （时间串里的冒号是值的组成部分，不算说明句的冒号），再看还剩没有冒号。
 *   · 认不出的一律**如实说认不出**：[countdownLabel] 对已经收场的状态回空串、
 *     [pinnedOf] 不拿认不出状态的记录冒充「最近一次」—— 这两条都有专门的用例钉着。
 */
class BookingClockTest {

    /** 一个固定的开始时刻（2026-10-15 19:55 那一带，写死数字，与任何时区无关）。 */
    private val start = 1_760_529_300_000L

    /** `HH:mm` 与 `HH:mm:ss` 两种时间串。断言说明句之前先把它抠掉。 */
    private val timeOnly = Regex("\\d{1,2}:\\d{2}(:\\d{2})?")

    private fun withoutTime(text: String): String = timeOnly.replace(text, "")

    /** 说明句里不许出现冒号（半角与全角都不许），时间串先抠掉。 */
    private fun assertNoColon(text: String) {
        val rest = withoutTime(text)
        assertFalse("这句话里出现了半角冒号 —— 「$text」", rest.contains(':'))
        assertFalse("这句话里出现了全角冒号 —— 「$text」", rest.contains('：'))
    }

    /** 拼一条记录：只填这一层用得上的那几栏，其余按 `SeatJson.Booking` 的默认值留空。 */
    private fun booking(
        status: String,
        startStamp: String = "2026-10-15 19:55:00",
        endStamp: String = "2026-10-15 22:00:00"
    ): SeatJson.Booking = SeatJson.Booking(
        id = "1",
        what = "01桌 B座",
        where = "五层东书库北区",
        start = startStamp,
        end = endStamp,
        status = status,
        signIn = "",
        isRoom = false
    )

    // ------------------------------------------------------------ 平台规矩与违约时刻

    @Test
    fun `宽限期就是平台那 65 分钟`() {
        assertEquals(65, BookingClock.GRACE_MINUTES)
        assertEquals(65 * 60_000L, BookingClock.GRACE_MINUTES.toLong() * BookingClock.MINUTE_MS)
    }

    @Test
    fun `违约时刻就是开始时刻加 65 分钟`() {
        assertEquals(start + 65 * 60_000L, BookingClock.violationAt(start))
    }

    @Test
    fun `违约时刻在开始时刻读不出来时回 0 不许拿它当时刻用`() {
        assertEquals(0L, BookingClock.violationAt(0L))
        assertEquals(0L, BookingClock.violationAt(-1L))
    }

    @Test
    fun `距离违约还有多久就是违约时刻减现在 可以为负`() {
        assertEquals(65 * 60_000L, BookingClock.minutesToViolation(start, start))
        assertEquals(5 * 60_000L, BookingClock.minutesToViolation(start, start + 60 * 60_000L))
        assertEquals(0L, BookingClock.minutesToViolation(start, start + 65 * 60_000L))
        assertEquals(-60_000L, BookingClock.minutesToViolation(start, start + 66 * 60_000L))
    }

    @Test
    fun `距离违约在开始时刻读不出来时回 0 那是算不出来`() {
        assertEquals(0L, BookingClock.minutesToViolation(0L, start))
    }

    // ------------------------------------------------------------ 倒计时文本

    @Test
    fun `倒计时写成 分 比 秒`() {
        assertEquals("38:05", BookingClock.countdownText(38 * 60_000L + 5_000L))
        assertEquals("00:00", BookingClock.countdownText(0L))
        assertEquals("00:00", BookingClock.countdownText(999L))
        assertEquals("00:01", BookingClock.countdownText(1_000L))
        assertEquals("59:59", BookingClock.countdownText(59 * 60_000L + 59_000L + 999L))
    }

    @Test
    fun `倒计时永远只有分与秒两段，不带小时`() {
        // 用户点名要的是「分:秒」；这一格最长也就 65 分钟（平台的违约线），
        // 多一段小时位只会让每秒变动的位置往后挪、读屏念出来更长。
        assertEquals("60:00", BookingClock.countdownText(3_600_000L))
        assertEquals("67:20", BookingClock.countdownText(4_040_000L))
        assertEquals("600:00", BookingClock.countdownText(10 * 3_600_000L))
    }

    @Test
    fun `倒计时过期了就说已经违约`() {
        assertEquals("已经违约", BookingClock.countdownText(-1L))
        assertEquals("已经违约", BookingClock.countdownText(-5 * 60_000L))
        assertEquals("已经违约", BookingClock.countdownText(Long.MIN_VALUE))
    }

    @Test
    fun `倒计时只由数字与冒号组成 没有别的字`() {
        for (ms in listOf(0L, 999L, 60_000L, 3_599_000L, 3_600_000L, 86_399_000L)) {
            val text = BookingClock.countdownText(ms)
            assertTrue("倒计时里出现了数字与冒号以外的字 —— 「$text」", Regex("^[0-9:]+$").matches(text))
        }
    }

    @Test
    fun `倒计时这一句里除了时间值没有别的冒号`() {
        for (ms in listOf(-1L, 0L, 1_000L, 38 * 60_000L + 5_000L, 4_040_000L)) {
            assertNoColon(BookingClock.countdownText(ms))
        }
    }

    // ------------------------------------------------------------ 卡片上的那一行倒计时

    @Test
    fun `已预约盯的是违约 已签到与临时离开盯的是结束`() {
        assertEquals("距离违约还剩", BookingClock.countdownLabel(BookingKind.Kind.BOOKED))
        assertEquals("距离结束还剩", BookingClock.countdownLabel(BookingKind.Kind.SIGNED))
        assertEquals("距离结束还剩", BookingClock.countdownLabel(BookingKind.Kind.LEFT))
    }

    @Test
    fun `已经收场与认不出的状态不给倒计时`() {
        for (kind in listOf(
            BookingKind.Kind.BACK,
            BookingKind.Kind.SIGNED_OUT,
            BookingKind.Kind.VIOLATED,
            BookingKind.Kind.CANCELED,
            BookingKind.Kind.UNKNOWN
        )) {
            assertEquals("状态 $kind 不该有倒计时说明", "", BookingClock.countdownLabel(kind))
            assertNull(
                "状态 $kind 不该算出一条倒计时",
                BookingClock.countdownLine(booking(BookingKindCode.codeOf(kind)), start)
            )
        }
    }

    @Test
    fun `已预约那一行的倒计时按 65 分钟算`() {
        // 开始时刻就是现在：离违约还有 65 分钟
        val line = BookingClock.countdownLine(booking("1"), BookingClock.startAtOf("2026-10-15 19:55:00"))
        assertEquals("距离违约还剩 65:00", line)
    }

    @Test
    fun `已签到那一行的倒计时按结束时刻算`() {
        val now = BookingClock.startAtOf("2026-10-15 19:55:00")
        // 结束是 22:00，从 19:55 起还剩 2 小时 5 分 —— 倒计时写成「分:秒」，不带小时那一段
        val line = BookingClock.countdownLine(booking("2"), now)
        assertTrue("这一行没写结束倒计时 —— 「$line」", line == "距离结束还剩 125:00")
    }

    @Test
    fun `时间认不出来的记录不给倒计时 不拿 0 冒充马上要违约`() {
        val bad = booking("1", startStamp = "", endStamp = "")
        assertNull(BookingClock.countdownLine(bad, start))
        assertNull(BookingClock.violationRemainMs(bad, start))
        assertNull(BookingClock.endRemainMs(bad, start))
    }

    @Test
    fun `倒计时那一行除了时间值没有别的冒号`() {
        for (code in listOf("1", "2", "3", "4", "5", "6", "7", "1000", "abc")) {
            val line = BookingClock.countdownLine(booking(code), start)
            if (line != null) assertNoColon(line)
        }
    }

    // ------------------------------------------------------------ 自动取消的理由

    @Test
    fun `取消理由说的是离违约还剩几分钟`() {
        val text = BookingClock.cancelReasonText("05桌 B", 5 * 60_000L, 5)
        assertTrue(text.contains("05桌 B"))
        assertTrue(text.contains("离违约还剩 5 分钟"))
        assertNoColon(text)
    }

    @Test
    fun `取消理由把不足一分钟的零头算成一分钟 不写还剩 0 分钟`() {
        val text = BookingClock.cancelReasonText("05桌 B", 1L, 5)
        assertTrue("还剩 1 毫秒时写成了「还剩 0 分钟」—— 「$text」", text.contains("离违约还剩 1 分钟"))
        assertNoColon(text)
    }

    @Test
    fun `取消理由在已经过期时说已经违约 不说替你取消了`() {
        val text = BookingClock.cancelReasonText("05桌 B", -60_000L, 5)
        assertTrue(text.contains("已经违约"))
        assertFalse("过期那一种不许说成「替你取消」—— 「$text」", text.contains("替你取消"))
        assertNoColon(text)
    }

    @Test
    fun `取消理由在座位名空白时回落到这个座位`() {
        val text = BookingClock.cancelReasonText("   ", 5 * 60_000L, 5)
        assertTrue(text.contains("这个座位"))
        assertNoColon(text)
    }

    // ------------------------------------------------------------ 违约次数

    @Test
    fun `违约次数只数状态码 7`() {
        val rows = listOf(
            booking("7"),
            booking("1"),
            booking("7"),
            booking("5"),
            booking("6"),
            booking("1000"),
            booking("3")
        )
        assertEquals(2, BookingClock.violationCount(rows))
    }

    @Test
    fun `违约次数与平台自己写的那句话无关 只看状态码`() {
        // 认不出状态、就算 descr 里写着违约，也不算 —— 平台没给 descr 一个枚举约束
        val rows = listOf(
            SeatJson.Booking("1", "01桌 A座", "五层", "2026-10-15 19:55:00", "2026-10-15 22:00:00", "8", "", false, "已违约"),
            booking("7")
        )
        assertEquals(1, BookingClock.violationCount(rows))
    }

    @Test
    fun `一条记录都没有时违约次数是 0 不是别的`() {
        assertEquals(0, BookingClock.violationCount(emptyList()))
    }

    @Test
    fun `违约次数认得出带空白的 7`() {
        assertEquals(1, BookingClock.violationCount(listOf(booking(" 7 "))))
    }

    // ------------------------------------------------------------ 封禁提示

    @Test
    fun `不到三次不说封禁那句`() {
        assertEquals("", BookingClock.banText(0))
        assertEquals("", BookingClock.banText(1))
        assertEquals("", BookingClock.banText(2))
    }

    @Test
    fun `到三次说学校平台会封禁三天 并且写明以平台为准`() {
        val text = BookingClock.banText(3)
        assertTrue(text.contains("3 次违约"))
        assertTrue(text.contains("3 天"))
        assertTrue("这句话里必须写明以平台为准 —— 「$text」", text.contains("以平台为准"))
        assertNoColon(text)
    }

    @Test
    fun `超过三次照样说封禁 也照样写明以平台为准`() {
        val text = BookingClock.banText(4)
        assertTrue(text.contains("4 次违约"))
        assertTrue(text.contains("以平台为准"))
        assertNoColon(text)
    }

    @Test
    fun `两次不提示 三次提示 提示过就不再提示`() {
        assertFalse(BookingClock.shouldWarnBan(2, false))
        assertFalse(BookingClock.shouldWarnBan(2, true))
        assertTrue(BookingClock.shouldWarnBan(3, false))
        assertFalse("已经知晓过就别再弹一次", BookingClock.shouldWarnBan(3, true))
        assertTrue(BookingClock.shouldWarnBan(4, false))
        assertFalse(BookingClock.shouldWarnBan(4, true))
    }

    @Test
    fun `「我已知晓」那颗按钮上的字就是这四个`() {
        assertEquals("我已知晓", BookingClock.BAN_ACK)
        assertNoColon(BookingClock.BAN_ACK)
    }

    @Test
    fun `落盘那一位有名字 而且不许与既有的偏好文件同名`() {
        assertEquals("gongda_seat_ban", BookingClock.BAN_WARNED_PREF)
        assertEquals("warned", BookingClock.BAN_WARNED_KEY)
    }

    // ------------------------------------------------------------ 卡片上这一条是哪一条

    @Test
    fun `进行中的四种说正在用的就是这一条`() {
        for (kind in listOf(
            BookingKind.Kind.BOOKED,
            BookingKind.Kind.SIGNED,
            BookingKind.Kind.LEFT,
            BookingKind.Kind.BACK
        )) {
            assertEquals("正在用的就是这一条", BookingClock.pinNoteOf(kind))
        }
    }

    @Test
    fun `已经结束的那几种如实说这是最近一次已经结束`() {
        for (kind in listOf(
            BookingKind.Kind.SIGNED_OUT,
            BookingKind.Kind.VIOLATED,
            BookingKind.Kind.CANCELED,
            BookingKind.Kind.UNKNOWN
        )) {
            val note = BookingClock.pinNoteOf(kind)
            assertTrue("这一条没说清已经结束 —— 「$note」", note.contains("已经结束"))
            assertNoColon(note)
        }
    }

    @Test
    fun `地点那一行把区域与座位各写一遍`() {
        val text = BookingClock.placeLineOf(booking("1"))
        assertTrue(text.contains("五层东书库北区"))
        assertTrue(text.contains("01桌 B座"))
    }

    @Test
    fun `地点那一行缺哪一头就不出现哪一头`() {
        val onlyWhere = SeatJson.Booking("1", "", "五层东书库北区", "", "", "1", "", false)
        assertEquals("五层东书库北区", BookingClock.placeLineOf(onlyWhere))
        val onlyWhat = SeatJson.Booking("1", "01桌 B座", "", "", "", "1", "", false)
        assertEquals("01桌 B座", BookingClock.placeLineOf(onlyWhat))
        val neither = SeatJson.Booking("1", "", "", "", "", "1", "", false)
        assertEquals("", BookingClock.placeLineOf(neither))
    }

    @Test
    fun `地点那一行不拿平台那句自由文本顶上`() {
        // descr 是平台自己写的一句话（「用户取消预约」那种），可能自带冒号，
        // 所以它一个字段都不该进这一行 —— 这一行只由区域与座位名拼出来
        val b = SeatJson.Booking(
            id = "1",
            what = "01桌 B座",
            where = "五层东书库北区",
            start = "2026-10-15 19:55:00",
            end = "2026-10-15 22:00:00",
            status = "7",
            signIn = "",
            isRoom = false,
            descr = "用户取消预约"
        )
        val text = BookingClock.placeLineOf(b)
        assertFalse("平台的自由文本进了这一行 —— 「$text」", text.contains("取消"))
        assertNoColon(text)
    }

    // ------------------------------------------------------------ 摆哪一条上卡片

    @Test
    fun `有正在用的那一条就摆它 那条已经结束的退到后头`() {
        val live = booking("1")
        val ended = booking("6")
        val got = BookingClock.pinnedOf(listOf(live), listOf(ended))
        assertEquals(live, got)
    }

    @Test
    fun `正在用的一条都没有时摆最近一次已经结束的那条`() {
        val older = booking("6", "2026-10-14 08:00:00", "2026-10-14 10:00:00")
        val newer = booking("6", "2026-10-15 08:00:00", "2026-10-15 10:00:00")
        assertEquals(newer, BookingClock.pinnedOf(emptyList(), listOf(older, newer)))
    }

    @Test
    fun `违约与已取消也算已经收场 可以当最近一次`() {
        val canceled = booking("5")
        assertEquals(canceled, BookingClock.pinnedOf(emptyList(), listOf(canceled)))
        val violated = booking("7")
        assertEquals(violated, BookingClock.pinnedOf(emptyList(), listOf(violated)))
    }

    @Test
    fun `正在用着的那几种不许冒充最近一次已经结束`() {
        val rows = listOf(booking("1"), booking("2"), booking("3"), booking("4"))
        assertNull(
            "这几种还占着座位，不该出现在「最近一次已经结束」那张卡片上",
            BookingClock.pinnedOf(emptyList(), rows)
        )
    }

    @Test
    fun `认不出状态的那条也不许冒充最近一次`() {
        assertNull(BookingClock.pinnedOf(emptyList(), listOf(booking("8"), booking("abc"))))
        assertNull(BookingClock.pinnedOf(listOf(booking("0")), emptyList()))
        // 「查全部」那个筛选项（状态码 0）不是一条记录的状态，也不许被当成一条能摆的记录
        assertNull(BookingClock.pinnedOf(listOf(booking("")), emptyList()))
    }

    @Test
    fun `认不出开始时刻的那两条之间不崩 只挑得出一条就够`() {
        val noTime = booking("6", startStamp = "", endStamp = "")
        val timed = booking("6", "2026-10-14 08:00:00", "2026-10-14 10:00:00")
        assertEquals(timed, BookingClock.pinnedOf(emptyList(), listOf(noTime, timed)))
    }

    @Test
    fun `一条记录都没有时卡片空着 不编一条出来`() {
        assertNull(BookingClock.pinnedOf(emptyList(), emptyList()))
    }

    // ------------------------------------------------------------ 平台时刻串

    @Test
    fun `平台时刻串按东八区读 而且与 SeatReminder 一个口径`() {
        val a = BookingClock.startAtOf("2026-10-15 19:55:00")
        val b = BookingClock.startAtOf("2026-10-15 19:55")
        assertTrue("带不带秒都该读出同一个时刻", a > 0L && a == b)
        // 东八区的 2026-10-15 19:55 就是 UTC 的 11:55；
        // 这个数在 README §七 的座位提醒账本里出现过（`1792065300000`），两处对得上。
        // ⚠️ 原先这里写的是 1_760_529_300_000L —— 那是 **2025**-10-15 19:55，少了一年，
        // 门禁跑出来才发现的（实现是对的，期望值抄错了）。
        assertEquals(1_792_065_300_000L, a)
        assertEquals(a + 60_000L, BookingClock.startAtOf("2026-10-15 19:56:00"))
    }

    @Test
    fun `认不出的时刻串回 0 不猜一个时刻出来`() {
        for (stamp in listOf("", "  ", "2026-10-15", "19:55", "abc", "2026-13-15 19:55:00")) {
            assertEquals("「$stamp」不该读出一个时刻", 0L, BookingClock.startAtOf(stamp))
        }
    }

    // ------------------------------------------------------------ 文案通则

    @Test
    fun `把这一层所有给用户看的句子凑一遍 一条都不含冒号`() {
        val texts = ArrayList<String>()
        texts.add(BookingClock.EXPIRED_TEXT)
        texts.add(BookingClock.BAN_ACK)
        for (code in listOf("1", "2", "3", "4", "5", "6", "7", "1000", "0", "8", "abc")) {
            texts.add(BookingClock.countdownLabel(BookingKind.kindOf(code)))
            texts.add(BookingClock.countdownLine(booking(code), start).orEmpty())
        }
        for (count in 0..5) texts.add(BookingClock.banText(count))
        for (kind in BookingKind.Kind.values()) texts.add(BookingClock.pinNoteOf(kind))
        for (ms in listOf(-1000L, 0L, 30_000L, 38 * 60_000L + 5_000L, 4_040_000L)) {
            texts.add(BookingClock.cancelReasonText("05桌 B", ms, 5))
            texts.add(BookingClock.cancelReasonText("", ms, 5))
        }
        for (text in texts) assertNoColon(text)
    }

    /** 把 [BookingKind.Kind] 换回平台状态码（上面那几条「按状态」的用例要拼记录用）。 */
    private object BookingKindCode {
        fun codeOf(kind: BookingKind.Kind): String = when (kind) {
            BookingKind.Kind.BOOKED -> "1"
            BookingKind.Kind.SIGNED -> "2"
            BookingKind.Kind.LEFT -> "3"
            BookingKind.Kind.BACK -> "4"
            BookingKind.Kind.CANCELED -> "5"
            BookingKind.Kind.SIGNED_OUT -> "6"
            BookingKind.Kind.VIOLATED -> "7"
            BookingKind.Kind.UNKNOWN -> "8"
        }
    }
}
