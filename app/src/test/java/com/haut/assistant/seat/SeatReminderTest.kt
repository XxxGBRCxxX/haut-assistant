package com.haut.assistant.seat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SeatReminder] 的单测：**只测纯逻辑那一半**。
 *
 * 三条约定 ——
 *   - 带 Context 的那几个（read / find / put / remove / schedule / syncNow）一个都不在这里调 ——
 *     JVM 上没有真的 SharedPreferences 与 AlarmManager，调了只会得到一个与被测逻辑无关的异常。
 *   - 时间一律用固定 epoch 毫秒，**不用「现在」**，否则同一条断言换个日子跑就会时红时绿。
 *   - 本项目的硬约定是「说明句里不写冒号」，所以测试源码里连全角冒号都不写出来：
 *     通知标题里那个冒号用码点拼（它是「字段 + 值」的排版，不是说明句）。
 *     半角双引号（码点 34）与星号（码点 42）同样用码点表示，免得自检脚本把断言里的
 *     字面量当成文案问题。
 */
class SeatReminderTest {

    /** 固定的基准时刻（epoch 毫秒）。具体是哪个日子无所谓，只要固定。 */
    private val startAt = 1_700_000_000_000L

    private fun item(
        bookingId: String = "BK-001",
        seatName: String = "五层中区 01桌 A座",
        ahead: Int = 15,
        start: Long = startAt,
        end: Long = 0L,
        endAhead: Int = 0
    ) = SeatReminder.Item(bookingId, seatName, start, ahead, end, endAhead)

    // ------------------------------------------------------------ 常量

    @Test
    fun `提前分钟数的区间与默认值按契约钉死`() {
        assertEquals(1, SeatReminder.MIN_AHEAD_MINUTES)
        assertEquals(120, SeatReminder.MAX_AHEAD_MINUTES)
        assertEquals(15, SeatReminder.DEFAULT_AHEAD_MINUTES)
    }

    @Test
    fun `可选档位与账本文件名按契约钉死`() {
        assertEquals(listOf(5, 10, 15, 30, 60), SeatReminder.AHEAD_CHOICES)
        // 账本必须与课前提醒的 gongda_reminders 分开，改名等于把用户已经设好的提醒丢掉。
        assertEquals("gongda_seat_reminders", SeatReminder.PREF)
    }

    // ------------------------------------------------------------ saneAhead

    @Test
    fun `saneAhead 放行 1 到 120 之间的每一个值`() {
        for (m in 1..120) {
            assertEquals("区间内的值不该被改（$m）", m, SeatReminder.saneAhead(m))
        }
    }

    @Test
    fun `saneAhead 把 0 与负数抬到 1 把超上限压到 120`() {
        assertEquals(1, SeatReminder.saneAhead(0))
        assertEquals(1, SeatReminder.saneAhead(-1))
        assertEquals(1, SeatReminder.saneAhead(-120))
        assertEquals(120, SeatReminder.saneAhead(121))
        assertEquals(120, SeatReminder.saneAhead(999))
        assertEquals(1, SeatReminder.saneAhead(Int.MIN_VALUE))
        assertEquals(120, SeatReminder.saneAhead(Int.MAX_VALUE))
    }

    // ------------------------------------------------------------ encode / parse

    @Test
    fun `账本编码一条预约占一行 空账本编出空串`() {
        assertEquals("", SeatReminder.encode(emptyList()))
        val raw = SeatReminder.encode(
            listOf(item("BK-1", "座位甲"), item("BK-2", "座位乙"))
        )
        assertEquals("两条预约就写两行", 2, raw.split('\n').size)
        assertTrue(raw.contains("BK-1"))
        assertTrue(raw.contains("座位乙"))
    }

    @Test
    fun `encode 与 parse 原样往返`() {
        val list = listOf(
            item("BK-001", "五层中区 01桌 A座", 15, startAt),
            item("BK-002", "三层东书库 12桌 B座", 5, startAt + 3_600_000L),
            item("BK-003", "六层西区 07桌 D座", 60, startAt + 7_200_000L)
        )
        assertEquals(list, SeatReminder.parse(SeatReminder.encode(list)))
    }

    @Test
    fun `parse 遇到空白输入回空表`() {
        assertTrue(SeatReminder.parse("").isEmpty())
        assertTrue(SeatReminder.parse("   \n  \n").isEmpty())
    }

    @Test
    fun `parse 认不出的整条丢掉 只留下那一条好的`() {
        val good = SeatReminder.encode(listOf(item("BK-001", "五层中区 01桌 A座", 15, startAt)))
        val raw = listOf(
            good,
            "字段不够\t甲\t123",                 // 只有三段
            "字段太多\t甲\t123\t15\t多余",        // 五段
            "\t没有编号\t123\t15",                // 预约编号是空的
            "BK-002\t\t123\t15",                  // 座位名是空的
            "BK-003\t座位丙\t不知道\t15",          // 开始时刻不是数字
            "BK-004\t座位丁\t0\t15",               // 开始时刻不是正数
            "BK-005\t座位戊\t-1\t15",              // 开始时刻是负数
            "BK-006\t座位己\t123\t不是数字",        // 提前分钟数根本认不出
            ""
        ).joinToString("\n")
        assertEquals(
            listOf(item("BK-001", "五层中区 01桌 A座", 15, startAt)),
            SeatReminder.parse(raw)
        )
    }

    @Test
    fun `parse 遇到越界的提前分钟数收下这一条并夹进区间`() {
        // 与 ReminderPlan 同一个取舍：数字写坏了不能连整条提醒一起丢，
        // 不然用户会以为提醒开着、却永远收不到。
        val raw = listOf(
            "BK-010\t座位庚\t$startAt\t0",
            "BK-011\t座位辛\t$startAt\t999"
        ).joinToString("\n")
        val parsed = SeatReminder.parse(raw)
        assertEquals(2, parsed.size)
        assertEquals(1, parsed[0].aheadMinutes)
        assertEquals(120, parsed[1].aheadMinutes)
        assertEquals(startAt, parsed[0].startAt)
        assertEquals("BK-011", parsed[1].bookingId)
    }

    // ------------------------------------------------------------ upcoming

    @Test
    fun `upcoming 丢掉已经开始的与正好到点的`() {
        val now = startAt
        val list = listOf(
            item("BK-001", "早就过了", start = now - 1),
            item("BK-002", "正好到点", start = now),
            item("BK-003", "还差一毫秒", start = now + 1)
        )
        val live = SeatReminder.upcoming(list, now)
        // 边界钉死成 startAt 必须严格大于 now：正好到点的那一条不算未来。
        assertEquals("正好等于 now 的那一条要被丢掉", 1, live.size)
        assertEquals("BK-003", live[0].bookingId)
    }

    @Test
    fun `upcoming 按开始时刻升序 同一时刻按预约编号排`() {
        val now = startAt - 10_000_000L
        val list = listOf(
            item("BK-030", "丙", start = now + 3_000_000L),
            item("BK-010", "乙", start = now + 1_000_000L),
            item("BK-020", "甲", start = now + 1_000_000L),
            item("BK-040", "丁", start = now + 2_000_000L)
        )
        val live = SeatReminder.upcoming(list, now)
        assertEquals(listOf("BK-010", "BK-020", "BK-040", "BK-030"), live.map { it.bookingId })
    }

    @Test
    fun `upcoming 只读不改 不会动传进来的那张表`() {
        val list = listOf(item("BK-001"), item("BK-002", start = startAt + 60_000L))
        val before = list.toList()
        SeatReminder.upcoming(list, startAt)
        assertEquals(before, list)
    }

    // ------------------------------------------------------------ triggerAt

    @Test
    fun `triggerAt 就是开始时刻减去提前分钟`() {
        assertEquals(startAt - 5 * 60_000L, SeatReminder.triggerAt(item(ahead = 5)))
        assertEquals(startAt - 15 * 60_000L, SeatReminder.triggerAt(item(ahead = 15)))
        assertEquals(startAt - 120 * 60_000L, SeatReminder.triggerAt(item(ahead = 120)))
    }

    @Test
    fun `triggerAt 把不合法的提前分钟夹进区间 绝不等于开始时刻`() {
        // 契约里那句「ahead=0 被 saneAhead 抬到 1」在这里钉住：0 与负数都抬到 1 分钟，
        // 超过 120 的压到 120 分钟，所以提醒时刻永远不会落到开始时刻本身。
        assertEquals(startAt - 60_000L, SeatReminder.triggerAt(item(ahead = 0)))
        assertEquals(startAt - 60_000L, SeatReminder.triggerAt(item(ahead = -30)))
        assertEquals(startAt - 120 * 60_000L, SeatReminder.triggerAt(item(ahead = 999)))
        assertNotEquals(startAt, SeatReminder.triggerAt(item(ahead = 0)))
    }

    @Test
    fun `triggerAt 用的是开始时刻 与座位名无关`() {
        val a = SeatReminder.triggerAt(item(seatName = "甲", ahead = 5))
        val b = SeatReminder.triggerAt(item(seatName = "乙", ahead = 5))
        assertEquals(a, b)
    }

    // ------------------------------------------------------------ requestCodeOf

    /**
     * 照着 [SeatReminder.requestCodeOf] 的 KDoc 独立写一遍 FNV-1a。
     * 不是为了复读实现，而是这个号必须被钉住：换了算法，已经排进系统里的闹钟
     * 就撤不掉了（撤的时候要按同一个号去 FLAG_NO_CREATE 找那个 PendingIntent）。
     */
    private fun fnv1a(bookingId: String): Int {
        var hash = 0x811C9DC5.toInt()
        for (b in bookingId.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    @Test
    fun `requestCodeOf 同一个预约编号每次都得到同一个号`() {
        val first = SeatReminder.requestCodeOf("BK-2026-0001")
        assertEquals(first, SeatReminder.requestCodeOf("BK-2026-0001"))
        // 内容一样、对象是两个，号也必须一样（不能拿 String 的身份哈希凑数）。
        val rebuilt = buildString {
            append("BK-")
            append("2026")
            append("-0001")
        }
        assertEquals(first, SeatReminder.requestCodeOf(rebuilt))
    }

    @Test
    fun `requestCodeOf 恒为非负`() {
        for (i in 1..200) {
            val code = SeatReminder.requestCodeOf("BK-$i")
            assertTrue("requestCode 不许是负数（$code）", code >= 0)
        }
        assertTrue(SeatReminder.requestCodeOf("") >= 0)
    }

    @Test
    fun `requestCodeOf 用的就是 FNV-1a 这套算法`() {
        for (id in listOf("BK-2026-0001", "9001", "lib-seat-42", "座位-甲")) {
            assertEquals(
                "换哈希算法会让已经排进系统里的闹钟撤不掉，这个号必须钉住",
                fnv1a(id),
                SeatReminder.requestCodeOf(id)
            )
        }
    }

    @Test
    fun `requestCodeOf 一批不同的预约编号之间不撞码`() {
        val codes = HashSet<Int>()
        for (i in 1..200) {
            codes.add(SeatReminder.requestCodeOf("BK-$i"))
        }
        assertEquals("这两百个编号之间不该撞码", 200, codes.size)
    }

    // ------------------------------------------------------------ 文案

    @Test
    fun `titleOf 说的是快到点了加座位名`() {
        // 全角冒号（U+FF1A = 65306）用码点拼：本项目的约定是说明句里不写冒号，测试源码里就不写出来。
        // ⚠️ 这里原来的 65530（U+FFFA，半角白色圆圈那个区）是个错码点 —— 断言红了是**测试写错了**，
        // 实现给的才是全角冒号。
        val colon = 65306.toChar()
        assertEquals("快到点了" + colon + "五层中区 01桌 A座", SeatReminder.titleOf(item()))
    }

    @Test
    fun `titleOf 座位名是空白时回落到座位两个字`() {
        val colon = 65306.toChar()
        assertEquals("快到点了" + colon + "座位", SeatReminder.titleOf(item(seatName = "   ")))
        assertEquals("快到点了" + colon + "座位", SeatReminder.titleOf(item(seatName = "")))
    }

    @Test
    fun `titleOf 与 textOf 里没有半角双引号也没有加粗记号`() {
        val it0 = item()
        val quote = 34.toChar()   // 半角双引号
        val star = 42.toChar()    // 星号
        for (text in listOf(SeatReminder.titleOf(it0), SeatReminder.textOf(it0, startAt - 900_000L))) {
            assertFalse("文案里不该出现半角双引号（$text）", text.contains(quote))
            assertFalse("文案里不该出现加粗记号（$text）", text.contains(star))
        }
    }

    @Test
    fun `textOf 说清还有多久并把签到那句话原样写上`() {
        val text = SeatReminder.textOf(item(), startAt - 14 * 60_000L)
        assertEquals(
            "还有 14 分钟就到你约的座位了。到了记得去「云上工大」签到，不签到平台会把座位收回去。",
            text
        )
    }

    @Test
    fun `textOf 正好到点说马上 已经过了就说过了多久`() {
        val it0 = item()
        assertTrue(SeatReminder.textOf(it0, startAt).startsWith("马上就到"))
        assertTrue(SeatReminder.textOf(it0, startAt + 90_000L).startsWith("已经过了 1 分钟就到"))
    }

    @Test
    fun `textOf 说的是此刻还剩多久 不是把提前量抄一遍`() {
        val it0 = item(ahead = 15)
        val onTime = SeatReminder.textOf(it0, startAt - 15 * 60_000L)
        val late = SeatReminder.textOf(it0, startAt - 3 * 60_000L)
        assertTrue(onTime.startsWith("还有 15 分钟"))
        assertTrue(late.startsWith("还有 3 分钟"))
        assertNotEquals("闹钟晚响了十几分钟也不能照着提前量念", onTime, late)
    }

    @Test
    fun `textOf 只说去云上工大签到 不承诺在这里能签到`() {
        val text = SeatReminder.textOf(item(), startAt - 900_000L)
        assertTrue(text.contains("云上工大"))
        for (word in listOf("点通知签到", "在这里签到", "一键签到")) {
            assertFalse("图书馆接口没有签到这条路，不能这么承诺（$text）", text.contains(word))
        }
    }

    @Test
    fun `remainingText 三种状态分别是还有多少 马上 已经过了多久`() {
        assertEquals("还有 15 分钟", SeatReminder.remainingText(15L))
        assertEquals("还有 1 分钟", SeatReminder.remainingText(1L))
        assertEquals("马上", SeatReminder.remainingText(0L))
        assertEquals("已经过了 5 分钟", SeatReminder.remainingText(-5L))
        assertEquals("已经过了 120 分钟", SeatReminder.remainingText(-120L))
    }

    // ------------------------------------------------------------ 平台时刻换算

    @Test
    fun `startAtOf 认得出平台那种写法 带秒也认`() {
        val base = SeatReminder.startAtOf("2026-10-15 13:13")
        assertTrue("一个像样的时刻必须换得出正数", base > 0L)
        assertEquals(
            "带秒与不带秒必须是同一时刻（秒不参与）",
            base,
            SeatReminder.startAtOf("2026-10-15 13:13:00")
        )
        // 同一天晚一小时：晚 3600000 毫秒（不做夏令时/时区运算，所以差值必须精确）
        assertEquals(3_600_000L, SeatReminder.startAtOf("2026-10-15 14:13") - base)
        // 跨年跨月也要对：2027-01-01 00:00 比 2026-12-31 23:59 晚一分钟
        assertEquals(
            60_000L,
            SeatReminder.startAtOf("2027-01-01 00:00") - SeatReminder.startAtOf("2026-12-31 23:59")
        )
    }

    @Test
    fun `startAtOf 按东八区换算 不受本机时区影响`() {
        // 平台写的「19:07」永远是中国的 19:07（座位也在中国）：东八区的 19:07 = UTC 11:07。
        // 按本机时区换算在手机时区不是东八区时（模拟器用 UTC、或者用户出国）会整体偏一截，
        // 2026-10-15 在模拟器上实测偏了整整 8 小时（账本里存的是 1792091280000，
        // 那是把 19:08 当 UTC 认的；东八区应该是 1792062480000）。
        assertEquals(1_792_062_480_000L, SeatReminder.startAtOf("2026-10-15 19:08"))
        assertEquals(1_792_041_180_000L, SeatReminder.startAtOf("2026-10-15 13:13"))
        assertEquals(28_800_000L, SeatReminder.startAtOf("2026-10-15 19:08") - SeatReminder.startAtOf("2026-10-15 11:08"))
    }

    @Test
    fun `startAtOf 认不出的回零 不拿现在顶替`() {
        for (bad in listOf("", "   ", "2026-10-15", "2026-10-15 13", "10-15 13:13", "2026/10/15 13:13")) {
            assertEquals("认不出的写法必须回 0（$bad）", 0L, SeatReminder.startAtOf(bad))
        }
        // 越界的月/日/时/分也回 0：与其排一条在错误时间响的闹钟，不如不排
        for (bad in listOf("2026-13-15 13:13", "2026-10-32 13:13", "2026-10-15 24:13", "2026-10-15 13:60")) {
            assertEquals("越界的时刻必须回 0（$bad）", 0L, SeatReminder.startAtOf(bad))
        }
    }

    // ------------------------------------------------------------ 对齐到服务器

    @Test
    fun `wanted 只留开始时刻与提醒时刻都还在未来的那些`() {
        val now = startAt
        val ok = item(bookingId = "BK-OK", start = startAt + 60 * 60_000L)
        val past = item(bookingId = "BK-PAST", start = startAt - 10 * 60_000L)   // 已经开始了
        val tight = item(bookingId = "BK-TIGHT", start = startAt + 10 * 60_000L) // 提醒时刻已过（15 分钟提前量）
        val got = SeatReminder.wanted(listOf(ok, past, tight), 15, now).map { it.bookingId }
        assertEquals(listOf("BK-OK"), got)
    }

    @Test
    fun `wanted 提醒时刻已经过去的不再排一次 除非账本里本来就有它`() {
        val now = startAt - 15 * 60_000L   // 提前 15 分钟的提醒时刻正好是现在
        assertEquals(
            "刚响过的（或早该响的）不重排，免得每进一次「我的」就再收一条",
            0,
            SeatReminder.wanted(listOf(item()), 15, now).size
        )
        assertEquals(
            "刚约上、提前量比剩下的时间还长的那一条要留着（让它立刻响一次）",
            1,
            SeatReminder.wanted(listOf(item()), 15, now, setOf("BK-001")).size
        )
    }

    @Test
    fun `wanted 提前量一律换成当前设置 越界的夹进区间不丢`() {
        val now = startAt - 3 * 60 * 60_000L
        val a = SeatReminder.wanted(
            listOf(item(ahead = 5), item(bookingId = "BK-002", ahead = 7)),
            60,
            now
        )
        assertEquals(listOf(60, 60), a.map { it.aheadMinutes })

        val b = SeatReminder.wanted(listOf(item(bookingId = "BK-003", ahead = 5)), 999, now)
        assertEquals("提前量坏掉时夹进区间，不能因此把这条提醒丢掉", 1, b.size)
        assertEquals(listOf(SeatReminder.MAX_AHEAD_MINUTES), b.map { it.aheadMinutes })
    }

    @Test
    fun `wanted 同一个预约编号只留一条 并按开始时刻升序`() {
        val now = startAt - 24 * 60 * 60_000L
        val live = listOf(
            item(bookingId = "BK-B", start = startAt + 60_000L),
            item(bookingId = "BK-A", start = startAt + 120_000L),
            item(bookingId = "BK-B", start = startAt + 60_000L, seatName = "重复的那条")
        )
        val got = SeatReminder.wanted(live, 15, now)
        assertEquals(listOf("BK-B", "BK-A"), got.map { it.bookingId })
        assertEquals("重复的取先出现的那条", "五层中区 01桌 A座", got.first().seatName)
    }

    @Test
    fun `wanted 编号空白的丢掉`() {
        val now = startAt - 24 * 60 * 60_000L
        val got = SeatReminder.wanted(listOf(item(bookingId = "  "), item(bookingId = "BK-OK")), 15, now)
        assertEquals(listOf("BK-OK"), got.map { it.bookingId })
    }

    // ------------------------------------------------------------ 结束提醒
    // 这一版新加的那一半：账本多两栏（结束时刻、结束提前量）、每条最多两个闹钟、
    // 两套 requestCode。上面那 35 条一个字都没改，只是 item() 末尾多了两个参数。

    @Test
    fun `结束提醒的常量与偏好键按契约钉死`() {
        assertEquals(listOf(5, 10, 15, 30), SeatReminder.END_AHEAD_CHOICES)
        assertEquals(10, SeatReminder.DEFAULT_END_AHEAD_MINUTES)
        assertEquals(1, SeatReminder.MIN_END_AHEAD_MINUTES)
        assertEquals(120, SeatReminder.MAX_END_AHEAD_MINUTES)
        assertEquals(0, SeatReminder.END_AHEAD_OFF)
        assertEquals("ahead_end", SeatReminder.KEY_END_AHEAD)
        assertEquals("start", SeatReminder.KIND_START)
        assertEquals("end", SeatReminder.KIND_END)
    }

    @Test
    fun `saneEndAhead 的 1 到 120 原样 0 与负数一律当关 超上限压到 120`() {
        assertEquals("0 是「这条别排结束提醒」，不许像 saneAhead 那样抬到 1", 0, SeatReminder.saneEndAhead(0))
        assertEquals("负数也当关", 0, SeatReminder.saneEndAhead(-7))
        assertEquals("超上限压到 120", 120, SeatReminder.saneEndAhead(999))
        for (m in 1..120) {
            assertEquals("$m 分钟是合法值，必须原样放行", m, SeatReminder.saneEndAhead(m))
        }
        for (m in SeatReminder.END_AHEAD_CHOICES) {
            assertEquals(m, SeatReminder.saneEndAhead(m))
        }
    }

    @Test
    fun `saneEndAhead 与 saneAhead 在零上故意不一样`() {
        // 开始提醒没有「关」这一档（提前 0 分钟等于不提醒，那一条压根不该落账），
        // 所以它把 0 抬到 1；结束提醒的 0 是有意义的选择，抬上去就等于用户关掉之后还会收到。
        assertEquals(1, SeatReminder.saneAhead(0))
        assertEquals(0, SeatReminder.saneEndAhead(0))
    }

    @Test
    fun `encode 写六个制表符字段 末尾两栏是结束时刻与结束提前量`() {
        val end = startAt + 3_600_000L
        val raw = SeatReminder.encode(listOf(item("BK-1", "座位甲", 15, startAt, end, 10)))
        assertEquals(
            listOf("BK-1", "座位甲", "$startAt", "15", "$end", "10"),
            raw.split('\t')
        )
    }

    @Test
    fun `encode 与 parse 带结束时刻的六字段原样往返`() {
        val list = listOf(
            item("BK-001", "五层中区 01桌 A座", 15, startAt, startAt + 3_600_000L, 10),
            item("BK-002", "三层东书库 12桌 B座", 5, startAt + 60_000L, startAt + 7_200_000L, 30),
            item("BK-003", "六层西区 07桌 D座", 60, startAt + 120_000L)
        )
        assertEquals(list, SeatReminder.parse(SeatReminder.encode(list)))
    }

    @Test
    fun `parse 老账本的四字段行照样读回来 不把整条丢掉`() {
        // 升级之前写下的账本只有四个字段。整条丢掉的话，用户会以为那条提醒还开着、
        // 却再也收不到 —— 所以按「结束时刻不知道、不排结束提醒」收下。
        val raw = "BK-OLD\t五层中区 01桌 A座\t$startAt\t15"
        val got = SeatReminder.parse(raw)
        assertEquals(1, got.size)
        val one = got.first()
        assertEquals("BK-OLD", one.bookingId)
        assertEquals("五层中区 01桌 A座", one.seatName)
        assertEquals(startAt, one.startAt)
        assertEquals(15, one.aheadMinutes)
        assertEquals("老账本没有结束时刻", 0L, one.endAt)
        assertEquals("老账本也不排结束提醒", 0, one.endAheadMinutes)
        assertEquals("所以算不出结束提醒的时刻", 0L, SeatReminder.endTriggerAt(one))
        assertEquals("开始那一次照旧算得出来", startAt - 15 * 60_000L, SeatReminder.triggerAt(one))
    }

    @Test
    fun `parse 六字段里结束那两栏认不出时整条丢掉`() {
        val good = SeatReminder.encode(
            listOf(item("BK-001", "五层中区 01桌 A座", 15, startAt, startAt + 3_600_000L, 10))
        )
        val raw = listOf(
            good,
            "BK-021\t座位甲\t$startAt\t15\t不知道\t10",
            "BK-022\t座位乙\t$startAt\t15\t${startAt + 600_000L}\t不知道"
        ).joinToString("\n")
        assertEquals(listOf("BK-001"), SeatReminder.parse(raw).map { it.bookingId })
    }

    @Test
    fun `parse 越界的结束提前量夹进区间 0 与负数一律当关`() {
        val end = startAt + 3_600_000L
        val raw = listOf(
            "BK-031\t座位甲\t$startAt\t15\t$end\t999",
            "BK-032\t座位乙\t$startAt\t15\t$end\t-5",
            "BK-033\t座位丙\t$startAt\t15\t$end\t0"
        ).joinToString("\n")
        val got = SeatReminder.parse(raw)
        assertEquals(3, got.size)
        assertEquals(SeatReminder.MAX_END_AHEAD_MINUTES, got[0].endAheadMinutes)
        assertEquals(0, got[1].endAheadMinutes)
        assertEquals(0, got[2].endAheadMinutes)
        assertEquals("结束时刻本身照旧收下", end, got[0].endAt)
    }

    @Test
    fun `endTriggerAt 就是结束时刻减去结束提前量`() {
        val end = startAt + 3_600_000L
        assertEquals(end - 10 * 60_000L, SeatReminder.endTriggerAt(item(end = end, endAhead = 10)))
        assertEquals(end - 5 * 60_000L, SeatReminder.endTriggerAt(item(end = end, endAhead = 5)))
        assertEquals(
            "越界的提前量在这里再夹一次",
            end - 120 * 60_000L,
            SeatReminder.endTriggerAt(item(end = end, endAhead = 999))
        )
    }

    @Test
    fun `endTriggerAt 回零的几种情形 不知道结束时刻与关掉结束提醒`() {
        assertEquals("结束时刻不知道就不排", 0L, SeatReminder.endTriggerAt(item()))
        assertEquals(0L, SeatReminder.endTriggerAt(item(end = 0L, endAhead = 10)))
        assertEquals(0L, SeatReminder.endTriggerAt(item(end = -1L, endAhead = 10)))
        assertEquals("提前量 0 就是关掉", 0L, SeatReminder.endTriggerAt(item(start = startAt, end = startAt, endAhead = 0)))
        assertEquals(0L, SeatReminder.endTriggerAt(item(end = startAt, endAhead = -3)))
    }

    /**
     * 照着 [SeatReminder.endRequestCodeOf] 的 KDoc 再独立写一遍：**先走前缀 `end:` 的字节，
     * 再走编号本身**，其余与 [fnv1a] 一字不差。手抄这一遍是为了把算法钉住 ——
     * 撤结束闹钟时要按同一个号去 FLAG_NO_CREATE 找那个 PendingIntent，换了算法就永远撤不掉。
     */
    private fun fnv1aEnding(bookingId: String): Int {
        var hash = 0x811C9DC5.toInt()
        val bytes = "end:".toByteArray(Charsets.UTF_8) + bookingId.toByteArray(Charsets.UTF_8)
        for (b in bytes) {
            hash = hash xor (b.toInt() and 0xFF)
            hash *= 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    @Test
    fun `endRequestCodeOf 用的就是同一个 FNV-1a 加 end 前缀`() {
        for (id in listOf("BK-2026-0001", "9001", "lib-seat-42", "座位-甲")) {
            assertEquals(
                "结束提醒的号换了算法，已经排进系统里的那一条就撤不掉了（$id）",
                fnv1aEnding(id),
                SeatReminder.endRequestCodeOf(id)
            )
        }
        assertEquals(
            "同一个编号每次都得到同一个号",
            SeatReminder.endRequestCodeOf("BK-2026-0001"),
            SeatReminder.endRequestCodeOf(
                buildString {
                    append("BK-")
                    append("2026")
                    append("-0001")
                }
            )
        )
    }

    @Test
    fun `endRequestCodeOf 恒为非负`() {
        for (i in 1..200) {
            val code = SeatReminder.endRequestCodeOf("BK-$i")
            assertTrue("结束提醒的号不许是负数（$code）", code >= 0)
        }
        assertTrue(SeatReminder.endRequestCodeOf("") >= 0)
    }

    @Test
    fun `endRequestCodeOf 与 requestCodeOf 这两套号在两百个编号上互不相交`() {
        val starts = HashSet<Int>()
        val ends = HashSet<Int>()
        for (i in 1..200) {
            val id = "BK-$i"
            val start = SeatReminder.requestCodeOf(id)
            val end = SeatReminder.endRequestCodeOf(id)
            assertNotEquals(
                "同一条预约的两个号必须不同，否则后一个闹钟会把前一个顶掉（$id）",
                start,
                end
            )
            assertTrue(start >= 0)
            assertTrue(end >= 0)
            starts.add(start)
            ends.add(end)
        }
        assertEquals("开始码自己之间不该撞", 200, starts.size)
        assertEquals("结束码自己之间不该撞", 200, ends.size)
        assertTrue("两套号一个都不许重合", starts.intersect(ends).isEmpty())
    }

    @Test
    fun `wanted 开始已过但结束提醒还在将来的那一条要留下`() {
        // 这条是这一版新判据的核心：开始提醒已经响过（或不值得排），但结束那一次还在将来，
        // 账本里必须留着它，不然用户永远等不到「快结束了」。
        val now = startAt
        val one = item(
            bookingId = "BK-END",
            start = startAt - 10 * 60_000L,
            end = startAt + 60 * 60_000L,
            endAhead = 10
        )
        assertEquals(listOf("BK-END"), SeatReminder.wanted(listOf(one), 15, now).map { it.bookingId })
    }

    @Test
    fun `wanted 两次提醒都已经过去且不在 known 里的要丢掉`() {
        val now = startAt
        val one = item(
            bookingId = "BK-GONE",
            start = startAt - 10 * 60_000L,
            end = startAt - 60_000L,
            endAhead = 10
        )
        assertTrue(
            "两次都过去了、账本里本来也没有它，就别再排了",
            SeatReminder.wanted(listOf(one), 15, now).isEmpty()
        )
        assertEquals(
            "账本里本来就有它的仍要留下（让它立刻响一次）",
            listOf("BK-GONE"),
            SeatReminder.wanted(listOf(one), 15, now, setOf("BK-GONE")).map { it.bookingId }
        )
    }

    @Test
    fun `wanted 结束提前量也一律夹进区间 关掉的那条仍留在账本里`() {
        val now = startAt - 24 * 60 * 60_000L
        val end = startAt + 3_600_000L
        val big = SeatReminder.wanted(
            listOf(item(bookingId = "BK-A", end = end, endAhead = 999)),
            15,
            now
        )
        assertEquals(listOf(SeatReminder.MAX_END_AHEAD_MINUTES), big.map { it.endAheadMinutes })

        val off = SeatReminder.wanted(
            listOf(item(bookingId = "BK-B", end = end, endAhead = 0)),
            15,
            now
        )
        assertEquals("关掉结束提醒只是不排那个闹钟，这条预约还得留在账本里", 1, off.size)
        assertEquals(listOf(0), off.map { it.endAheadMinutes })
    }

    @Test
    fun `endTitleOf 说的是快结束了加座位名`() {
        val colon = 65306.toChar()   // 全角冒号，本项目的约定是源码里不写出来
        assertEquals("快结束了" + colon + "五层中区 01桌 A座", SeatReminder.endTitleOf(item()))
    }

    @Test
    fun `endTitleOf 座位名是空白时回落到座位两个字`() {
        val colon = 65306.toChar()
        assertEquals("快结束了" + colon + "座位", SeatReminder.endTitleOf(item(seatName = "   ")))
        assertEquals("快结束了" + colon + "座位", SeatReminder.endTitleOf(item(seatName = "")))
    }

    @Test
    fun `endTextOf 说清还剩多久并把那三句实在话原样写上`() {
        val end = startAt + 3_600_000L
        val one = item(end = end, endAhead = 10)
        assertEquals(
            "还有 12 分钟就到点了。走之前把东西带走；" +
                "这个座位到点后平台会自己释放，需要签退的话现在去「云上工大」签。",
            SeatReminder.endTextOf(one, end - 12 * 60_000L)
        )
    }

    @Test
    fun `endTextOf 说的是此刻还剩多久 不是把结束提前量抄一遍`() {
        val end = startAt + 3_600_000L
        val one = item(end = end, endAhead = 10)
        val onTime = SeatReminder.endTextOf(one, end - 10 * 60_000L)
        val late = SeatReminder.endTextOf(one, end - 3 * 60_000L)
        assertTrue(onTime.startsWith("还有 10 分钟"))
        assertTrue(late.startsWith("还有 3 分钟"))
        assertNotEquals("闹钟晚响了十几分钟也不能照着提前量念", onTime, late)
    }

    @Test
    fun `endTextOf 正好到点说马上 已经过了就说过了多久`() {
        val end = startAt + 3_600_000L
        val one = item(end = end, endAhead = 10)
        assertTrue(SeatReminder.endTextOf(one, end).startsWith("马上就到点了"))
        assertTrue(SeatReminder.endTextOf(one, end + 90_000L).startsWith("已经过了 1 分钟就到点了"))
    }

    @Test
    fun `endTextOf 只说需要签退时自己去云上工大签 不承诺已经帮用户签退`() {
        val end = startAt + 3_600_000L
        val text = SeatReminder.endTextOf(item(end = end, endAhead = 10), end - 600_000L)
        assertTrue("签退只能在云上工大做，这句得写上", text.contains("云上工大"))
        for (word in listOf("已签退", "已帮你签", "已经帮你签", "帮你签退成功", "一键签退")) {
            assertFalse("本应用不做签到签退，不能这么承诺（$text）", text.contains(word))
        }
    }

    @Test
    fun `endTitleOf 与 endTextOf 里没有半角双引号也没有加粗记号`() {
        val end = startAt + 3_600_000L
        val quote = 34.toChar()   // 半角双引号
        val star = 42.toChar()    // 星号
        val one = item(end = end, endAhead = 10)
        for (text in listOf(
            SeatReminder.endTitleOf(one),
            SeatReminder.endTextOf(one, end - 600_000L),
            SeatReminder.endTextOf(item(), 0L)
        )) {
            assertFalse("文案里不该出现半角双引号（$text）", text.contains(quote))
            assertFalse("文案里不该出现加粗记号（$text）", text.contains(star))
        }
    }
}
