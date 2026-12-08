package com.haut.assistant.assistant

import com.haut.assistant.lib.SeatJson
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BookPlan] 的单测：**只测纯逻辑**（这一层本来就没有 android import，所以一条都不用绕）。
 *
 * 四条约定 ——
 *   - 时间一律用**固定**的日期与时刻自己拼出来，绝不用「现在」，否则同一条断言换个日子跑
 *     就会时红时绿。绝对时刻用 `Calendar` 拼（与被测代码同一个时区，也就是本机时区），
 *     所以真正独立的证据是那些**毫秒差值**断言：它们不依赖任何时区库。
 *   - 跨周 / 跨月 / 跨年各有一条，而且特意挑在**没有夏令时切换**的日子上
 *     （下面这些用例全是 2026 年 1、3、5、11、12 月与 2027 年 1 月），免得在有夏令时的机器上差一小时。
 *   - 「哪天约」四档（[BookPlan.Repeat]）各自都有下一次时刻与说法两条断言；
 *     星期一…星期日的换算单独有一条钉着（1 = 周一 … 7 = 周日，与 `Calendar.DAY_OF_WEEK` 不同）。
 *   - 工程硬约定是「说明句里不写冒号」，所以描述文案的断言**先把 `数字:数字` 这种时间串
 *     抠掉**（时间串里的半角冒号是值的组成部分，不算说明句的冒号），再看还剩没有冒号。
 *   - **馆区**（[BookPlan.Campus]）那一组用的名字与 id 照 2026-10-16 的真回包抄：
 *     馆舍 `1 莲花街图书馆` / `2 东区图书馆`；层 `3…10` 是莲花街三层…十层（`isOpen=1`）、
 *     `23` 是东区图书馆二层（**`isOpen=0`**）；区域是 `三层东书库北区`（id 7）那一批与
 *     东区的 `东阅览室`（id 102）/ `西阅览室`（id 103）。平台里没有「校区」字段，
 *     所以那三档的对应用的是**实测的 buildingId 表**，不是猜的。
 */
class BookPlanTest {

    /** 造一条任务，参数名与 [BookPlan.Task] 一致，默认值挑成「上一次的座位 07:20 每天」这一档。 */
    private fun task(
        id: String = "T1",
        mode: BookPlan.Mode = BookPlan.Mode.LAST_SEAT,
        atHour: Int = 7,
        atMinute: Int = 20,
        fallbackRandom: Boolean = true,
        autoRenew: Boolean = false,
        autoSignIn: Boolean = false,
        enabled: Boolean = true,
        lastSeatId: Int = 11,
        lastSeatName: String = "05桌 B",
        lastRegionId: Int = 22,
        durationMinutes: Int = 120,
        repeat: BookPlan.Repeat = BookPlan.Repeat.DAILY,
        weekdays: Set<Int> = emptySet(),
        monthDays: Set<Int> = emptySet(),
        onceDate: String = "",
        lastRunAt: Long = 0L,
        campus: BookPlan.Campus = BookPlan.Campus.ANY
    ) = BookPlan.Task(
        id, mode, atHour, atMinute, fallbackRandom, autoRenew, autoSignIn, enabled,
        lastSeatId, lastSeatName, lastRegionId, durationMinutes,
        repeat, weekdays, monthDays, onceDate, lastRunAt, campus
    )

    /** 本机时区下的一个时刻（月份写 1..12，与人话一致）。 */
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, sec: Int = 0): Long {
        val cal = Calendar.getInstance()
        cal.clear()
        cal.set(y, mo - 1, d, h, mi, sec)
        return cal.timeInMillis
    }

    /** 从绝对时刻里读一个日历字段（用来钉住「日期真的翻过去了」）。 */
    private fun fieldOf(ms: Long, field: Int): Int {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ms
        return cal.get(field)
    }

    /** `07:20` 这种时间串。断言说明句之前先把它抠掉。 */
    private val timeOnly = Regex("\\d{1,2}:\\d{2}")

    private fun withoutTime(text: String): String = timeOnly.replace(text, "")

    /** 说明句里不许有冒号（半角与全角都不许），时间串先抠掉。 */
    private fun assertNoColon(text: String) {
        val left = withoutTime(text)
        assertFalse(left, left.contains(":"))
        assertFalse(left, left.contains("："))
    }

    // ------------------------------------------------------------ 三个 sane

    @Test
    fun `saneHour 夹进 0 到 23`() {
        assertEquals(0, BookPlan.saneHour(0))
        assertEquals(0, BookPlan.saneHour(-1))
        assertEquals(0, BookPlan.saneHour(Int.MIN_VALUE))
        assertEquals(23, BookPlan.saneHour(23))
        assertEquals(23, BookPlan.saneHour(24))
        assertEquals(23, BookPlan.saneHour(999))
        assertEquals(23, BookPlan.saneHour(Int.MAX_VALUE))
        // 区间里的每一个值都不许被改（越界只挪数字，不改区间内的）
        for (h in 0..23) assertEquals(h, BookPlan.saneHour(h))
    }

    @Test
    fun `saneMinute 夹进 0 到 59`() {
        assertEquals(0, BookPlan.saneMinute(0))
        assertEquals(0, BookPlan.saneMinute(-1))
        assertEquals(0, BookPlan.saneMinute(-60))
        assertEquals(59, BookPlan.saneMinute(59))
        assertEquals(59, BookPlan.saneMinute(60))
        assertEquals(59, BookPlan.saneMinute(61))
        assertEquals(59, BookPlan.saneMinute(Int.MAX_VALUE))
        for (m in 0..59) assertEquals(m, BookPlan.saneMinute(m))
    }

    @Test
    fun `saneDuration 夹进 30 到 240 默认 120`() {
        // 30 以下抬到 30（0 也是 30：这里是「存坏了的数字」，不是「没设过」）
        assertEquals(30, BookPlan.saneDuration(0))
        assertEquals(30, BookPlan.saneDuration(29))
        assertEquals(30, BookPlan.saneDuration(30))
        assertEquals(240, BookPlan.saneDuration(240))
        assertEquals(240, BookPlan.saneDuration(241))
        assertEquals(240, BookPlan.saneDuration(9999))
        // 区间里的都放行
        for (d in 30..240) assertEquals(d, BookPlan.saneDuration(d))
        // 「没设过」由默认值那一边负责，两边说的是同一个数
        assertEquals(120, BookPlan.DEFAULT_DURATION_MINUTES)
        assertEquals(120, BookPlan.Task().durationMinutes)
        assertEquals(30, BookPlan.MIN_DURATION_MINUTES)
        assertEquals(240, BookPlan.MAX_DURATION_MINUTES)
    }

    // ------------------------------------------------------------ 哪天约：星期几的换算与两个 sane

    @Test
    fun `星期几换算 人话口径 1 是周一 7 是周日`() {
        // Calendar 那边 1 = 周日 … 7 = 周六，与这一层的人话口径**不是**一套，换算只写在一处
        assertEquals(7, BookPlan.dayOfWeekOf(Calendar.SUNDAY))
        assertEquals(1, BookPlan.dayOfWeekOf(Calendar.MONDAY))
        assertEquals(2, BookPlan.dayOfWeekOf(Calendar.TUESDAY))
        assertEquals(3, BookPlan.dayOfWeekOf(Calendar.WEDNESDAY))
        assertEquals(4, BookPlan.dayOfWeekOf(Calendar.THURSDAY))
        assertEquals(5, BookPlan.dayOfWeekOf(Calendar.FRIDAY))
        assertEquals(6, BookPlan.dayOfWeekOf(Calendar.SATURDAY))
        // 逆函数：1 是周一、7 是周日
        assertEquals(Calendar.MONDAY, BookPlan.weekdayOf(1))
        assertEquals(Calendar.TUESDAY, BookPlan.weekdayOf(2))
        assertEquals(Calendar.WEDNESDAY, BookPlan.weekdayOf(3))
        assertEquals(Calendar.THURSDAY, BookPlan.weekdayOf(4))
        assertEquals(Calendar.FRIDAY, BookPlan.weekdayOf(5))
        assertEquals(Calendar.SATURDAY, BookPlan.weekdayOf(6))
        assertEquals(Calendar.SUNDAY, BookPlan.weekdayOf(7))
        // 两个方向互为逆（认不出的值两边都按周一收下，绝不丢整条任务）
        for (d in 1..7) assertEquals(d, BookPlan.dayOfWeekOf(BookPlan.weekdayOf(d)))
        assertEquals(1, BookPlan.dayOfWeekOf(0))
        assertEquals(1, BookPlan.dayOfWeekOf(99))
        assertEquals(Calendar.MONDAY, BookPlan.weekdayOf(0))
        assertEquals(Calendar.MONDAY, BookPlan.weekdayOf(99))
        // 说法
        assertEquals("周一", BookPlan.weekdayLabel(1))
        assertEquals("周日", BookPlan.weekdayLabel(7))
        assertTrue(BookPlan.weekdayLabel(99), BookPlan.weekdayLabel(99).contains("99"))
    }

    @Test
    fun `weekdaysOf 与 monthDaysOf 夹进区间并按升序去重`() {
        assertEquals(setOf(1, 3, 5), BookPlan.weekdaysOf(listOf(5, 3, 1, 3, 1)))
        assertEquals(setOf(1), BookPlan.weekdaysOf(listOf(0)))
        assertEquals(setOf(7), BookPlan.weekdaysOf(listOf(8)))
        assertEquals(setOf(7), BookPlan.weekdaysOf(listOf(999)))
        assertEquals(setOf(1, 7), BookPlan.weekdaysOf(listOf(-5, 100)))
        assertTrue(BookPlan.weekdaysOf(emptyList()).isEmpty())

        assertEquals(setOf(1, 15, 31), BookPlan.monthDaysOf(listOf(31, 15, 1, 15)))
        assertEquals(setOf(1), BookPlan.monthDaysOf(listOf(0)))
        assertEquals(setOf(31), BookPlan.monthDaysOf(listOf(32)))
        assertEquals(setOf(1, 31), BookPlan.monthDaysOf(listOf(-3, 40)))
        assertTrue(BookPlan.monthDaysOf(emptyList()).isEmpty())
        // 升序是账本格式的一部分（同样的集合编两遍必须逐字一样）
        assertEquals(listOf(1, 15, 31), BookPlan.monthDaysOf(listOf(31, 1, 15)).toList())
        assertEquals(listOf(1, 3, 7), BookPlan.weekdaysOf(listOf(7, 3, 1)).toList())
    }

    // ------------------------------------------------------------ 账本

    @Test
    fun `encode 一条任务占一行 空账本编出空串`() {
        assertEquals("", BookPlan.encode(emptyList()))
        val raw = BookPlan.encode(listOf(task("T1"), task("T2", lastSeatName = "三层东书库南区 03桌 B座")))
        assertEquals(2, raw.split('\n').size)
        assertTrue(raw.contains("T1"))
        assertTrue(raw.contains("三层东书库南区 03桌 B座"))
        // 「都行」那几条只写 17 列（第 18 列「馆区」只有真选了馆区才写，见 encode 的 KDoc：
        // 不写它，账本与上一版逐字一样，装回上一版也读得出来）
        assertEquals(BookPlan.COLUMNS_17, raw.split('\n')[0].split('\t').size)
        assertEquals(BookPlan.COLUMNS_17, raw.split('\n')[1].split('\t').size)
        // 三种列数都留着（parse 三种都认，见下面那几条用例）
        assertEquals(12, BookPlan.OLD_COLUMNS_12)
        assertEquals(17, BookPlan.COLUMNS_17)
        assertEquals(18, BookPlan.COLUMNS)
        // 第一行逐列对一遍：编号、模式名、两点几分、开关写 1 和 0、后面是「哪天约」
        val cols = raw.split('\n')[0].split('\t')
        assertEquals("T1", cols[0])
        assertEquals("LAST_SEAT", cols[1])
        assertEquals("7", cols[2])
        assertEquals("20", cols[3])
        assertEquals("1", cols[4])
        assertEquals("0", cols[5])
        assertEquals("0", cols[6])
        assertEquals("1", cols[7])
        assertEquals("11", cols[8])
        assertEquals("05桌 B", cols[9])
        assertEquals("22", cols[10])
        assertEquals("120", cols[11])
        assertEquals("DAILY", cols[12])
        assertEquals("", cols[13])
        assertEquals("", cols[14])
        assertEquals("", cols[15])
        assertEquals("0", cols[16])
        // 选了馆区的那一条才是 18 列，最后一列就是馆区名（写枚举名，认得出才收）
        val withCampus = BookPlan.encode(listOf(task("T1", campus = BookPlan.Campus.SONGSHAN))).split('\t')
        assertEquals(BookPlan.COLUMNS, withCampus.size)
        assertEquals("SONGSHAN", withCampus[17])
        // 前 17 列一个字都没因为加列而挪位（同一条任务，只差馆区这一档）
        for (i in 0..16) assertEquals("第 $i 列", cols[i], withCampus[i])
    }

    @Test
    fun `encode 与 parse 原样往返 中文字段与空格都在`() {
        val list = listOf(
            task(
                "T1", BookPlan.Mode.LAST_SEAT, 7, 20, true, true, true, true,
                11, "五层中区 01桌 A座", 22, 120, campus = BookPlan.Campus.LIANHUA
            ),
            task(
                "T2", BookPlan.Mode.RANDOM_SEAT, 19, 30, false, false, false, true,
                0, "", 0, 30
            ),
            task(
                "T3", BookPlan.Mode.LAST_SEAT, 0, 0, true, false, true, false,
                7, "三层东书库南区 03桌 C座", 9, 240, campus = BookPlan.Campus.SONGSHAN
            )
        )
        assertEquals(list, BookPlan.parse(BookPlan.encode(list)))
        // 座位名里的空格与汉字一个都没被吃掉
        assertEquals("三层东书库南区 03桌 C座", BookPlan.parse(BookPlan.encode(list))[2].lastSeatName)
        // 馆区也原样回来（选了馆区的那两条是 18 列，中间那条「都行」是 17 列）
        val back = BookPlan.parse(BookPlan.encode(list))
        assertEquals(BookPlan.Campus.LIANHUA, back[0].campus)
        assertEquals(BookPlan.Campus.ANY, back[1].campus)
        assertEquals(BookPlan.Campus.SONGSHAN, back[2].campus)
    }

    @Test
    fun `新账本往返 四档重复规则与集合与上次跑的时刻都原样回来`() {
        val list = listOf(
            task("T1"),
            task(
                "T2", BookPlan.Mode.RANDOM_SEAT, 8, 0, false, true, true, true,
                0, "", 0, 60, BookPlan.Repeat.WEEKLY, setOf(1, 3, 7),
                campus = BookPlan.Campus.LIANHUA
            ),
            task(
                "T3", BookPlan.Mode.LAST_SEAT, 9, 5, true, false, false, false,
                756, "四层西区 02桌 D座", 15, 180, BookPlan.Repeat.MONTHLY, monthDays = setOf(1, 15),
                campus = BookPlan.Campus.SONGSHAN
            ),
            task(
                "T4", BookPlan.Mode.RANDOM_SEAT, 12, 0, true, false, false, true,
                0, "", 0, 90, BookPlan.Repeat.ONCE, onceDate = "2026-11-01"
            ),
            task("T5", repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(31), lastRunAt = 1_800_000_000_000L)
        )
        val back = BookPlan.parse(BookPlan.encode(list))
        assertEquals(list, back)
        // 逐条钉住关键的几个字段（怕哪天有人「顺手」按别的顺序写那几列）
        assertEquals(setOf(1, 3, 7), back[1].weekdays)
        assertEquals(setOf(1, 15), back[2].monthDays)
        assertEquals("2026-11-01", back[3].onceDate)
        assertEquals(1_800_000_000_000L, back[4].lastRunAt)
        assertEquals(BookPlan.Repeat.WEEKLY, back[1].repeat)
        assertEquals(BookPlan.Repeat.ONCE, back[3].repeat)
        // 馆区那一列在最后，而且只给选了馆区的那几条写
        assertEquals(BookPlan.Campus.LIANHUA, back[1].campus)
        assertEquals(BookPlan.Campus.SONGSHAN, back[2].campus)
        assertEquals(BookPlan.Campus.ANY, back[3].campus)
        // 集合里的天数按升序写进账本（同样任务编两遍逐字一样）
        val line = BookPlan.encode(listOf(task(weekdays = setOf(7, 1, 3)))).split('\t')
        assertEquals("1,3,7", line[13])
    }

    @Test
    fun `parse 老账本十二列能读出来 落成每天`() {
        // 升级前这一版存的就是这十二列，里面没有「哪天约」这一组。
        // 用户手里那几条任务升级前**行为就是每天跑**，所以要落成 DAILY，而不是丢掉那一行。
        val legacy = "T9\tLAST_SEAT\t7\t20\t1\t1\t0\t1\t11\t05桌 B\t22\t120"
        val one = BookPlan.parse(legacy)
        assertEquals(1, one.size)
        val t = one[0]
        assertEquals("T9", t.id)
        assertEquals(BookPlan.Mode.LAST_SEAT, t.mode)
        assertEquals(7, t.atHour)
        assertEquals(20, t.atMinute)
        assertTrue(t.fallbackRandom)
        assertTrue(t.autoRenew)
        assertFalse(t.autoSignIn)
        assertTrue(t.enabled)
        assertEquals(11, t.lastSeatId)
        assertEquals("05桌 B", t.lastSeatName)
        assertEquals(22, t.lastRegionId)
        assertEquals(120, t.durationMinutes)
        // 关键的那一条：落成「每天」，而且不背着一个日期、也没有「上次跑过」的时刻
        assertEquals(BookPlan.Repeat.DAILY, t.repeat)
        assertTrue(t.weekdays.isEmpty())
        assertTrue(t.monthDays.isEmpty())
        assertEquals("", t.onceDate)
        assertEquals(0L, t.lastRunAt)
        // 老账本没有馆区那一列：落成「都行」（升级前它就是「哪个馆区都行」）
        assertEquals(BookPlan.Campus.ANY, t.campus)
        // 读出来的这一条就是默认那一档：与新造一条「每天」的任务逐字相同
        assertEquals(task("T9", fallbackRandom = true, autoRenew = true, lastSeatName = "05桌 B"), t)
    }

    @Test
    fun `parse 上一版的新账本十七列能读出来 馆区落成都行`() {
        // 加了馆区那一列**之前**的那一版：这十七列一字不差（列序见 encode 的 KDoc）。
        // 用户升级上来的那一刻，这些任务的行为就是「哪个馆区都行」，所以落成 ANY，
        // 而不是当「认不出」丢掉 —— 丢掉等于替用户删了他的任务。
        val v17 = "T9\tLAST_SEAT\t7\t20\t1\t1\t0\t1\t11\t05桌 B\t22\t120\tWEEKLY\t1,3\t\t\t1792042902152"
        val one = BookPlan.parse(v17)
        assertEquals(1, one.size)
        val t = one[0]
        assertEquals("T9", t.id)
        assertEquals(BookPlan.Repeat.WEEKLY, t.repeat)
        assertEquals(setOf(1, 3), t.weekdays)
        assertEquals(1792042902152L, t.lastRunAt)
        assertEquals(BookPlan.Campus.ANY, t.campus)
        assertEquals(
            task(
                "T9", atHour = 7, atMinute = 20, autoRenew = true,
                lastSeatName = "05桌 B", lastRegionId = 22,
                repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(1, 3),
                lastRunAt = 1792042902152L
            ),
            t
        )
        // 编回去还是十七列（没选馆区就不写第 18 列），再读一遍一模一样 —— 升级不会让任务变形
        val reencoded = BookPlan.encode(one)
        assertEquals(BookPlan.COLUMNS_17, reencoded.split('\t').size)
        assertEquals(one, BookPlan.parse(reencoded))
    }

    @Test
    fun `parse 十八列那一版 馆区认得出才收下`() {
        val ok = "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t120\tDAILY\t\t\t\t0"
        // 三个档都认（ANY 正常情况下不会写出来，但手写的账本写了也得认）
        assertEquals(BookPlan.Campus.LIANHUA, BookPlan.parse("$ok\tLIANHUA")[0].campus)
        assertEquals(BookPlan.Campus.SONGSHAN, BookPlan.parse("$ok\tSONGSHAN")[0].campus)
        assertEquals(BookPlan.Campus.ANY, BookPlan.parse("$ok\tANY")[0].campus)
        // 认不出就丢掉整行：写小写、写中文、写一个没见过的馆区 —— 一律不猜
        // （猜错馆区的后果是在一个用户没设过的校区提交预约）
        for (bad in listOf("$ok\tlianhua", "$ok\t莲花街", "$ok\t嵩山路", "$ok\tSOMEWHERE")) {
            assertTrue(bad, BookPlan.parse(bad).isEmpty())
        }
        // 第 18 列是**空串**的那种（手写账本手滑打了一个制表符）不在这里断言：
        // `split` 收不收尾随空串是标准库的细节，两种结果都无害（要么多一列被丢掉、
        // 要么当成 17 列读成「都行」）—— [BookPlan.encode] 自己**永远不写空的第 18 列**。
        // 列数不是 12 / 17 / 18 的一律丢掉（少一列、多一列都不认）
        assertTrue(BookPlan.parse("$ok\tLIANHUA\t多余").isEmpty())
        assertTrue(BookPlan.parse("T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0").isEmpty())
    }

    @Test
    fun `parse 老账本编排回新账本 读回来还是同一条`() {
        val legacy = "T9\tLAST_SEAT\t7\t20\t1\t1\t0\t1\t11\t05桌 B\t22\t120\n" +
            "T10\tRANDOM_SEAT\t19\t30\t0\t0\t0\t0\t0\t\t0\t30"
        val back = BookPlan.parse(legacy)
        assertEquals(2, back.size)
        // 编回去是新格式（这两条都是「都行」，所以是 17 列），再读一遍必须一模一样 ——
        // 升级不会让任务变形
        val reencoded = BookPlan.encode(back)
        assertEquals(BookPlan.COLUMNS_17, reencoded.split('\n')[0].split('\t').size)
        assertEquals(BookPlan.COLUMNS_17, reencoded.split('\n')[1].split('\t').size)
        assertEquals(back, BookPlan.parse(reencoded))
        assertEquals(BookPlan.Repeat.DAILY, BookPlan.parse(reencoded)[0].repeat)
        assertFalse(BookPlan.parse(reencoded)[1].enabled)
        // 老账本升上来落成「都行」，编回去也不写第 18 列
        assertEquals(BookPlan.Campus.ANY, BookPlan.parse(reencoded)[0].campus)
    }

    @Test
    fun `parse 遇到空白输入回空表`() {
        assertTrue(BookPlan.parse("").isEmpty())
        assertTrue(BookPlan.parse("   \n  \n").isEmpty())
        assertTrue(BookPlan.parse("\n\n").isEmpty())
    }

    @Test
    fun `parse 认不出的整行丢掉 只留下那一条好的`() {
        val good = BookPlan.encode(listOf(task("T1")))
        val bad = listOf(
            "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0",              // 少一列（11 列）
            "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t120\t多余",    // 多一列（13 列）
            "T9\tLAST_SEAT\t七\t20\t1\t0\t0\t1\t0\t座位甲\t0\t120",         // 时刻写了汉字
            "T9\tLAST_SEAT\t7\t二十\t1\t0\t0\t1\t0\t座位甲\t0\t120",        // 分钟写了汉字
            "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t两小时",       // 时长写了汉字
            "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t零\t座位甲\t0\t120",         // 座位号写了汉字
            "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t零\t120",         // 区号写了汉字
            "T9\tLAST_SEAT\t7\t20\t是\t0\t0\t1\t0\t座位甲\t0\t120",         // 开关不是 1 也不是 0
            "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t",             // 时长列是空的
            "T9\tSOMEWHERE\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t120",          // 模式认不出
            "T9\tlast_seat\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t120",          // 模式写小写也不认
            "\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t120",            // 编号是空的
            ""
        ).joinToString("\n")
        val got = BookPlan.parse(good + "\n" + bad)
        assertEquals(listOf(task("T1")), got)
        // 反过来：一行都不好的时候回空表，绝不编一条出来
        assertTrue(BookPlan.parse(bad).isEmpty())
    }

    @Test
    fun `parse 新格式里那五列认不出就丢掉整行`() {
        // 前十二列都用最规矩的写法，只把后五列写坏一格一格试
        val ok = "T9\tLAST_SEAT\t7\t20\t1\t0\t0\t1\t0\t座位甲\t0\t120"
        assertTrue(BookPlan.parse("$ok\tDAILY\t\t\t\t0").size == 1)
        val bad = listOf(
            "$ok\tSOMEDAY\t\t\t\t0",        // 重复档位认不出
            "$ok\tdaily\t\t\t\t0",          // 写小写也不认
            "$ok\t每天\t\t\t\t0",           // 写中文也不认
            "$ok\tDAILY\t\t\t\t",           // 上一次跑的时刻列是空的
            "$ok\tDAILY\t\t\t\t昨天",       // 上一次跑的时刻不是数字
            "$ok\tDAILY\t一\t\t\t0",        // 星期几写了汉字
            "$ok\tDAILY\t1,,3\t\t\t0",      // 星期几里有个空项
            "$ok\tMONTHLY\t\t1,十五\t\t0",  // 号数写了汉字
            "$ok\tMONTHLY\t\t1,,3\t\t0",    // 号数里有个空项
            "$ok\tONCE\t\t\t\t0",           // ONCE 却没有日期
            "$ok\tONCE\t\t\t2026-11-1\t0",  // 日期没补零
            "$ok\tONCE\t\t\t2026/11/01\t0", // 分隔符不对
            "$ok\tONCE\t\t\t2026-02-30\t0"  // 日历上没有这一天
        )
        for (line in bad) {
            assertTrue(line, BookPlan.parse(line).isEmpty())
        }
        // ONCE 的好写法留着（日期与档位一起收下）
        val one = BookPlan.parse("$ok\tONCE\t\t\t2026-11-01\t0")
        assertEquals(1, one.size)
        assertEquals(BookPlan.Repeat.ONCE, one[0].repeat)
        assertEquals("2026-11-01", one[0].onceDate)
        // 不是 ONCE 的那几档不背着日期：后一列有日期也当没写（档位改回来时不会捡到旧日子）
        assertEquals("", BookPlan.parse("$ok\tDAILY\t\t\t2026-11-01\t0")[0].onceDate)
        assertEquals("", BookPlan.parse("$ok\tWEEKLY\t1\t\t2026-11-01\t0")[0].onceDate)
    }

    @Test
    fun `parse 收下认得出但越界的数字并夹进区间`() {
        // 25 点、70 分、999 分钟都是**我们写坏的数字**：整行丢掉会让用户以为这条任务没了
        val one = BookPlan.parse("T7\tRANDOM_SEAT\t25\t70\t1\t0\t0\t1\t0\t\t0\t999")
        assertEquals(1, one.size)
        assertEquals("T7", one[0].id)
        assertEquals(BookPlan.Mode.RANDOM_SEAT, one[0].mode)
        assertEquals(23, one[0].atHour)
        assertEquals(59, one[0].atMinute)
        assertEquals(240, one[0].durationMinutes)
        // 座位名可以是空的（还没约过），不因为少一个展示用的字段就丢掉整条任务
        assertEquals("", one[0].lastSeatName)
        assertEquals(0, one[0].lastSeatId)
        // 负数一样夹
        val neg = BookPlan.parse("T8\tLAST_SEAT\t-3\t-9\t0\t0\t0\t0\t-1\t座位乙\t-2\t-40")
        assertEquals(1, neg.size)
        assertEquals(0, neg[0].atHour)
        assertEquals(0, neg[0].atMinute)
        assertEquals(30, neg[0].durationMinutes)
        assertFalse(neg[0].enabled)
        assertFalse(neg[0].fallbackRandom)
        // 星期几与号数越界也是「夹」而不是丢（丢掉的后果是用户看到的日子少了一天却没提示）
        val wide = BookPlan.parse(
            "T9\tRANDOM_SEAT\t8\t0\t1\t0\t0\t1\t0\t\t0\t60\tWEEKLY\t0,9\t\t\t0"
        )
        assertEquals(1, wide.size)
        assertEquals(setOf(1, 7), wide[0].weekdays)
    }

    // ------------------------------------------------------------ nextTriggerAt：每天

    @Test
    fun `nextTriggerAt 今天还没到就用今天`() {
        val now = at(2026, 5, 12, 6, 50)
        // 07:20 现在落到闸门外了（07:30 才开馆），所以这一条钉的是「当天顺延到开馆那一刻」
        val next = BookPlan.nextTriggerAt(task(atHour = 7, atMinute = 20), now)
        assertEquals(at(2026, 5, 12, 7, 30), next)
        assertEquals(40 * 60_000L, next - now)
        assertTrue(next > now)
    }

    @Test
    fun `nextTriggerAt 今天过了就顺延到明天`() {
        val now = at(2026, 5, 12, 8, 0)
        val next = BookPlan.nextTriggerAt(task(atHour = 7, atMinute = 20), now)
        // 今天那一次是 07:30（开馆那一刻），可现在已经 08:00 了，所以是明天 07:30
        assertEquals(at(2026, 5, 13, 7, 30), next)
        assertEquals(23 * 60 * 60_000L + 30 * 60_000L, next - now)
        assertEquals(13, fieldOf(next, Calendar.DAY_OF_MONTH))
        assertEquals(7, fieldOf(next, Calendar.HOUR_OF_DAY))
        assertEquals(30, fieldOf(next, Calendar.MINUTE))
    }

    @Test
    fun `nextTriggerAt 正好等于现在也算过去`() {
        // 「下一次」必须是严格在将来的时刻：正好到点的那一瞬要往明天走，
        // 否则到点那一刻重排会把刚跑过的那一班再排一次
        val now = at(2026, 5, 12, 7, 30)
        val next = BookPlan.nextTriggerAt(task(atHour = 7, atMinute = 30), now)
        assertEquals(at(2026, 5, 13, 7, 30), next)
        assertEquals(24 * 60 * 60_000L, next - now)
    }

    @Test
    fun `nextTriggerAt 顺延跨月`() {
        // 2026-01-31 23:00 → 2026-02-01 07:30（1 月 31 天，2 月 28 天，跨月由 Calendar 自己处理）
        val now = at(2026, 1, 31, 23, 0)
        val next = BookPlan.nextTriggerAt(task(atHour = 7, atMinute = 20), now)
        assertEquals(at(2026, 2, 1, 7, 30), next)
        assertEquals(8 * 60 * 60_000L + 30 * 60_000L, next - now)
        assertEquals(2026, fieldOf(next, Calendar.YEAR))
        assertEquals(2, fieldOf(next, Calendar.MONTH) + 1)
        assertEquals(1, fieldOf(next, Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `nextTriggerAt 顺延跨年`() {
        // 2026-12-31 23:30 → 2027-01-01 07:30
        val now = at(2026, 12, 31, 23, 30)
        val next = BookPlan.nextTriggerAt(task(atHour = 0, atMinute = 10), now)
        assertEquals(at(2027, 1, 1, 7, 30), next)
        assertEquals(8 * 60 * 60_000L, next - now)
        assertEquals(2027, fieldOf(next, Calendar.YEAR))
        assertEquals(0, fieldOf(next, Calendar.MONTH))
        assertEquals(1, fieldOf(next, Calendar.DAY_OF_MONTH))
        assertEquals(30, fieldOf(next, Calendar.MINUTE))
    }

    @Test
    fun `nextTriggerAt 按本机时区算 换个默认时区就跟着走`() {
        // 这一条**故意**与 SeatReminder 的东八区口径不同（那边解析的是平台给的墙上时间），
        // 理由写在 nextTriggerAt 的 KDoc 里。本机时区就是东八区，所以不换时区的那些用例
        // 根本区分不出这两种口径 —— 这里显式换两次才钉得住（把实现改成写死东八区，这条会红）。
        val saved = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+08:00"))
            // 东八区的 2026-05-12 06:50，一个确定的绝对时刻
            val now = at(2026, 5, 12, 6, 50)
            val inEast8 = BookPlan.nextTriggerAt(task(atHour = 7, atMinute = 20), now)
            // 东八区下离 07:30 还有 40 分钟
            assertEquals(at(2026, 5, 12, 7, 30), inEast8)
            assertEquals(40 * 60_000L, inEast8 - now)

            TimeZone.setDefault(TimeZone.getTimeZone("GMT+00:00"))
            val inUtc = BookPlan.nextTriggerAt(task(atHour = 7, atMinute = 20), now)
            // 同一个绝对时刻、同一条任务，只因为手机时区变了：这时 UTC 那边是 05-11 22:50，
            // 「今天 07:30」早过了，于是顺延到 05-12 07:30（UTC）
            assertEquals(at(2026, 5, 12, 7, 30), inUtc)
            // 两份结果差整整 8 小时 —— 差多少由时区决定，这就是「跟着本机时区走」的证据
            assertEquals(8 * 60 * 60_000L, inUtc - inEast8)
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    // ------------------------------------------------------------ nextTriggerAt：四档重复规则

    @Test
    fun `nextTriggerAt 每周 只在选中的那几天跑 跨周也算得对`() {
        // 2026-05-13 是星期三
        assertEquals(Calendar.WEDNESDAY, fieldOf(at(2026, 5, 13, 12, 0), Calendar.DAY_OF_WEEK))
        val weekly = task(
            atHour = 8, atMinute = 0,
            repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(1, 3)
        )
        // 星期三 12:00 已经过了当天 08:00 ⇒ 下一个是下周一（跨过周日）
        val fromWed = BookPlan.nextTriggerAt(weekly, at(2026, 5, 13, 12, 0))
        assertEquals(at(2026, 5, 18, 8, 0), fromWed)
        assertEquals(Calendar.MONDAY, fieldOf(fromWed, Calendar.DAY_OF_WEEK))
        // 星期三 06:00 还没到当天 08:00 ⇒ 就是今天（同一个星期三）
        val fromWedEarly = BookPlan.nextTriggerAt(weekly, at(2026, 5, 13, 6, 0))
        assertEquals(at(2026, 5, 13, 8, 0), fromWedEarly)
        assertEquals(Calendar.WEDNESDAY, fieldOf(fromWedEarly, Calendar.DAY_OF_WEEK))
        // 只选周日这一档：星期四问，下一个是本周日
        val sunday = task(repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(7), atHour = 8, atMinute = 0)
        val toSunday = BookPlan.nextTriggerAt(sunday, at(2026, 5, 14, 12, 0))
        assertEquals(at(2026, 5, 17, 8, 0), toSunday)
        assertEquals(Calendar.SUNDAY, fieldOf(toSunday, Calendar.DAY_OF_WEEK))
        // 跨年：2026-12-31 星期四 23:30 只选周一 ⇒ 2027-01-04（跨过元旦）
        assertEquals(Calendar.THURSDAY, fieldOf(at(2026, 12, 31, 23, 30), Calendar.DAY_OF_WEEK))
        val toNextYear = BookPlan.nextTriggerAt(
            task(repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(1), atHour = 8, atMinute = 0),
            at(2026, 12, 31, 23, 30)
        )
        assertEquals(at(2027, 1, 4, 8, 0), toNextYear)
        assertEquals(2027, fieldOf(toNextYear, Calendar.YEAR))
        assertEquals(Calendar.MONDAY, fieldOf(toNextYear, Calendar.DAY_OF_WEEK))
        // 一天都没选：这条任务现在一个日子都跑不了，如实回 0（绝不硬凑一个时刻）
        assertEquals(0L, BookPlan.nextTriggerAt(task(repeat = BookPlan.Repeat.WEEKLY), now = at(2026, 5, 13, 12, 0)))
    }

    @Test
    fun `nextTriggerAt 每月 小月里没有那一天就跳过那个月`() {
        // 2026 年 2 月只有 28 天，没有 31 号
        val end = task(repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(31), atHour = 8, atMinute = 0)
        // 1 月 1 日问 ⇒ 就是 1 月 31 日
        assertEquals(at(2026, 1, 31, 8, 0), BookPlan.nextTriggerAt(end, at(2026, 1, 1, 9, 0)))
        // 1 月 31 日 09:00 刚跑过 ⇒ 2 月没有 31 号 ⇒ 3 月 31 日（跳过整个 2 月，绝不挪到 3 月 1 日）
        assertEquals(at(2026, 3, 31, 8, 0), BookPlan.nextTriggerAt(end, at(2026, 1, 31, 9, 0)))
        // 3 月 1 日问 ⇒ 3 月 31 日（同一个月的 31 号）
        assertEquals(at(2026, 3, 31, 8, 0), BookPlan.nextTriggerAt(end, at(2026, 3, 1, 9, 0)))
        // 4 月没有 31 号 ⇒ 5 月 31 日
        assertEquals(at(2026, 5, 31, 8, 0), BookPlan.nextTriggerAt(end, at(2026, 4, 1, 9, 0)))
        // 跨年：12 月 1 日问、只约 15 号 ⇒ 12 月 15 日（当年最后一个月里的那一天）
        val mid = task(repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(15), atHour = 8, atMinute = 0)
        assertEquals(at(2026, 12, 15, 8, 0), BookPlan.nextTriggerAt(mid, at(2026, 12, 1, 9, 0)))
        // 12 月 15 日跑过之后 ⇒ 跨年，下一个是 2027 年 1 月 15 日
        val crossYear = BookPlan.nextTriggerAt(mid, at(2026, 12, 15, 9, 0))
        assertEquals(at(2027, 1, 15, 8, 0), crossYear)
        assertEquals(2027, fieldOf(crossYear, Calendar.YEAR))
        assertEquals(1, fieldOf(crossYear, Calendar.MONTH) + 1)
        // 可选多号：按最近的先来
        val multi = task(
            repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(1, 15, 28),
            atHour = 8, atMinute = 0
        )
        assertEquals(at(2026, 5, 15, 8, 0), BookPlan.nextTriggerAt(multi, at(2026, 5, 2, 0, 0)))
        assertEquals(at(2026, 5, 28, 8, 0), BookPlan.nextTriggerAt(multi, at(2026, 5, 20, 0, 0)))
        assertEquals(at(2026, 6, 1, 8, 0), BookPlan.nextTriggerAt(multi, at(2026, 5, 28, 9, 0)))
        // 一号都没选：回 0
        assertEquals(0L, BookPlan.nextTriggerAt(task(repeat = BookPlan.Repeat.MONTHLY), at(2026, 5, 13, 12, 0)))
    }

    @Test
    fun `nextTriggerAt 仅一次 那天已过就不再有下一次`() {
        val once = task(repeat = BookPlan.Repeat.ONCE, onceDate = "2026-11-01", atHour = 12, atMinute = 0)
        // 还没到那天：就是那一天 12:00
        assertEquals(at(2026, 11, 1, 12, 0), BookPlan.nextTriggerAt(once, at(2026, 10, 30, 9, 0)))
        assertEquals(at(2026, 11, 1, 12, 0), BookPlan.nextTriggerAt(once, at(2026, 11, 1, 9, 0)))
        // 过了那一刻（甚至正好等于那一刻）：回 0 =「不再跑」，绝不顺延到明天
        assertEquals(0L, BookPlan.nextTriggerAt(once, at(2026, 11, 1, 12, 0)))
        assertEquals(0L, BookPlan.nextTriggerAt(once, at(2026, 11, 1, 13, 0)))
        assertEquals(0L, BookPlan.nextTriggerAt(once, at(2027, 1, 1, 0, 0)))
        // 日期还没定（认不出 / 空串）：同样回 0，**绝不拿今天顶上**
        assertEquals(0L, BookPlan.nextTriggerAt(once.copy(onceDate = ""), at(2026, 10, 30, 9, 0)))
        assertEquals(0L, BookPlan.nextTriggerAt(once.copy(onceDate = "2026-13-40"), at(2026, 10, 30, 9, 0)))
        // 闰年那天也算得对（2028 年是闰年，2 月有 29 天）
        val leap = once.copy(onceDate = "2028-02-29", atHour = 8, atMinute = 0)
        assertEquals(at(2028, 2, 29, 8, 0), BookPlan.nextTriggerAt(leap, at(2028, 2, 1, 0, 0)))
    }

    // ------------------------------------------------------------ 开馆时段闸门

    @Test
    fun `nextTriggerAt 开馆时段闸门 窗口外的时刻顺延进窗口`() {
        val open = BookPlan.WINDOW_OPEN_MINUTES
        val close = BookPlan.WINDOW_CLOSE_MINUTES
        assertEquals(7 * 60 + 30, open)
        assertEquals(22 * 60, close)

        // intoWindow 本身就是那条唯一实现，先把几个边界直接钉住
        assertEquals(at(2026, 5, 12, 7, 30), BookPlan.intoWindow(at(2026, 5, 12, 7, 0)))
        assertEquals(at(2026, 5, 12, 7, 30), BookPlan.intoWindow(at(2026, 5, 12, 0, 0)))
        assertEquals(at(2026, 5, 12, 7, 30), BookPlan.intoWindow(at(2026, 5, 12, 7, 29, 59)))
        assertEquals(at(2026, 5, 12, 7, 30), BookPlan.intoWindow(at(2026, 5, 12, 7, 30)))
        assertEquals(at(2026, 5, 12, 21, 59), BookPlan.intoWindow(at(2026, 5, 12, 21, 59)))
        // 22:00 整已经闭馆了（上界不含）⇒ 次日 07:30
        assertEquals(at(2026, 5, 13, 7, 30), BookPlan.intoWindow(at(2026, 5, 12, 22, 0)))
        assertEquals(at(2026, 5, 13, 7, 30), BookPlan.intoWindow(at(2026, 5, 12, 22, 30)))
        assertEquals(at(2026, 5, 13, 7, 30), BookPlan.intoWindow(at(2026, 5, 12, 23, 59)))
        // 跨年那一刻也照样抬到次年 07:30
        assertEquals(at(2027, 1, 1, 7, 30), BookPlan.intoWindow(at(2026, 12, 31, 23, 30)))

        // 两个边界例子（任务层面）：23 点 10 → 次日 07:30；6 点整 → 当日 07:30
        val late = task(atHour = 23, atMinute = 10)
        assertEquals(at(2026, 5, 12, 7, 30), BookPlan.nextTriggerAt(late, at(2026, 5, 11, 12, 0)))
        assertEquals(at(2026, 5, 13, 7, 30), BookPlan.nextTriggerAt(late, at(2026, 5, 12, 12, 0)))
        assertEquals(19 * 60 * 60_000L + 30 * 60_000L, BookPlan.nextTriggerAt(late, at(2026, 5, 12, 12, 0)) - at(2026, 5, 12, 12, 0))
        val early = task(atHour = 6, atMinute = 0)
        assertEquals(at(2026, 5, 12, 7, 30), BookPlan.nextTriggerAt(early, at(2026, 5, 12, 6, 0)))
        assertEquals(90 * 60_000L, BookPlan.nextTriggerAt(early, at(2026, 5, 12, 6, 0)) - at(2026, 5, 12, 6, 0))
        assertEquals(at(2026, 5, 12, 7, 30), BookPlan.nextTriggerAt(early, at(2026, 5, 12, 7, 0)))
        // 窗口内的那一刻原样跑（不挪）
        assertEquals(at(2026, 5, 12, 18, 0), BookPlan.nextTriggerAt(task(atHour = 18, atMinute = 0), at(2026, 5, 12, 9, 0)))
        // 22:00 整已经闭馆了（上界不含）⇒ 也是次日 07:30
        assertEquals(at(2026, 5, 13, 7, 30), BookPlan.nextTriggerAt(task(atHour = 22, atMinute = 0), at(2026, 5, 12, 12, 0)))
    }

    @Test
    fun `nextTriggerAt 下一次永远落在 07 30 到 22 00 之间`() {
        // 24 小时里每隔 10 分钟问一次：四档重复规则算出来的那一刻都必须落在窗口里
        val rules = listOf(
            task(),
            task(
                repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(1, 2, 3, 4, 5, 6, 7),
                atHour = 23, atMinute = 40
            ),
            task(repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(1, 15), atHour = 6, atMinute = 5)
        )
        for (h in 0..23) {
            for (m in intArrayOf(0, 10, 20, 30, 40, 50)) {
                for (t in rules) {
                    val next = BookPlan.nextTriggerAt(t, at(2026, 5, 12, h, m))
                    assertTrue("$h:$m $next", next > at(2026, 5, 12, h, m))
                    val minutes = fieldOf(next, Calendar.HOUR_OF_DAY) * 60 + fieldOf(next, Calendar.MINUTE)
                    assertTrue(
                        "$h:$m → $minutes",
                        minutes >= BookPlan.WINDOW_OPEN_MINUTES && minutes < BookPlan.WINDOW_CLOSE_MINUTES
                    )
                    assertEquals(0, fieldOf(next, Calendar.SECOND))
                }
            }
        }
        // ONCE 那天在窗口里就照它跑；窗口外（23:10）按同一道闸门顺延到次日 07:30
        val once = task(
            repeat = BookPlan.Repeat.ONCE, onceDate = "2026-11-01", atHour = 12, atMinute = 0
        )
        val atOnce = BookPlan.nextTriggerAt(once, at(2026, 11, 1, 0, 0))
        assertEquals(12 * 60, fieldOf(atOnce, Calendar.HOUR_OF_DAY) * 60 + fieldOf(atOnce, Calendar.MINUTE))
        val onceLate = once.copy(atHour = 23, atMinute = 10)
        val shifted = BookPlan.nextTriggerAt(onceLate, at(2026, 11, 1, 0, 0))
        assertEquals(at(2026, 11, 2, 7, 30), shifted)
        assertEquals(BookPlan.WINDOW_OPEN_MINUTES, fieldOf(shifted, Calendar.HOUR_OF_DAY) * 60 + fieldOf(shifted, Calendar.MINUTE))
    }

    // ------------------------------------------------------------ describe

    @Test
    fun `describe 四档重复规则的说法与下一次 都不含冒号`() {
        // 每天（07:20 落到闸门外，所以说法说的是账本里那个时间，跑起来才是 07:30）
        val daily = BookPlan.describe(task())
        assertEquals(
            "每天 07:20 自动预约上一次的座位（05桌 B），被占了就随机找一个空位；" +
                "两个馆区哪个有座就约哪个；约 120 分钟",
            daily
        )
        // 每周（多选，按升序说）
        val weekly = BookPlan.describe(
            task(repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(3, 1), atHour = 7, atMinute = 20)
        )
        assertTrue(weekly, weekly.startsWith("每周一、周三 07:20 自动预约"))
        assertFalse(weekly, weekly.contains("周四"))
        // 每月（多选，按升序说）
        val monthly = BookPlan.describe(
            task(repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(15, 1), atHour = 8, atMinute = 0)
        )
        assertTrue(monthly, monthly.startsWith("每月 1、15 号 08:00 自动预约"))
        // 仅一次（具体日期也说出来）
        val once = BookPlan.describe(
            task(repeat = BookPlan.Repeat.ONCE, onceDate = "2026-11-01", atHour = 12, atMinute = 0)
        )
        assertTrue(once, once.startsWith("仅 2026-11-01 12:00 自动预约"))
        // 四档都不含冒号（时间串先抠掉）
        for (line in listOf(daily, weekly, monthly, once)) assertNoColon(line)
        // 档位说法本身
        assertEquals("每天", BookPlan.repeatLabel(BookPlan.Repeat.DAILY))
        assertEquals("每周", BookPlan.repeatLabel(BookPlan.Repeat.WEEKLY))
        assertEquals("每月", BookPlan.repeatLabel(BookPlan.Repeat.MONTHLY))
        assertEquals("仅一次", BookPlan.repeatLabel(BookPlan.Repeat.ONCE))
        // 哪一天还没选 / 哪一天还没定：如实说，绝不编一个日子出来
        val noDays = BookPlan.describe(task(repeat = BookPlan.Repeat.WEEKLY))
        assertTrue(noDays, noDays.startsWith("每周（哪几天还没选） 07:20"))
        assertNoColon(noDays)
        val noNumber = BookPlan.describe(task(repeat = BookPlan.Repeat.MONTHLY))
        assertTrue(noNumber, noNumber.startsWith("每月（哪几号还没选） 07:20"))
        assertNoColon(noNumber)
        val noDate = BookPlan.describe(task(repeat = BookPlan.Repeat.ONCE))
        assertTrue(noDate, noDate.startsWith("仅一次（哪一天还没定） 07:20"))
        assertNoColon(noDate)
    }

    @Test
    fun `describe 说得出约哪个馆区 三档各有各的说法`() {
        // 三档的说法全都在卡上那一句话里（[BookPlan.campusWhere]）：
        // 没选馆区的那一档也要说清是「哪个有座就约哪个」，不能看着像「没设过」
        val any = BookPlan.describe(task(campus = BookPlan.Campus.ANY))
        assertTrue(any, any.contains("；两个馆区哪个有座就约哪个；"))
        val lianhua = BookPlan.describe(task(campus = BookPlan.Campus.LIANHUA))
        assertTrue(lianhua, lianhua.contains("；在莲花街图书馆；"))
        val songshan = BookPlan.describe(task(campus = BookPlan.Campus.SONGSHAN))
        assertTrue(songshan, songshan.contains("；在嵩山路图书馆；"))
        // 一整句的形态（位置就在「被占了…」与「约 N 分钟」中间那一段）
        assertEquals(
            "每天 07:20 自动预约上一次的座位（05桌 B），被占了就随机找一个空位；在嵩山路图书馆；约 120 分钟",
            songshan
        )
        // 三档那一段的说法本身
        assertEquals("都行", BookPlan.campusLabel(BookPlan.Campus.ANY))
        assertEquals("莲花街", BookPlan.campusLabel(BookPlan.Campus.LIANHUA))
        assertEquals("嵩山路", BookPlan.campusLabel(BookPlan.Campus.SONGSHAN))
        assertEquals("", BookPlan.campusName(BookPlan.Campus.ANY))
        assertEquals("莲花街图书馆", BookPlan.campusName(BookPlan.Campus.LIANHUA))
        assertEquals("嵩山路图书馆", BookPlan.campusName(BookPlan.Campus.SONGSHAN))
        assertEquals("两个馆区哪个有座就约哪个", BookPlan.campusWhere(BookPlan.Campus.ANY))
        assertEquals("在莲花街图书馆", BookPlan.campusWhere(BookPlan.Campus.LIANHUA))
        assertEquals("在嵩山路图书馆", BookPlan.campusWhere(BookPlan.Campus.SONGSHAN))
        // 三档都不含冒号（馆区这一句也是说明句的一部分）
        for (line in listOf(any, lianhua, songshan)) assertNoColon(line)
    }

    @Test
    fun `describe 四个开关组合都不含冒号`() {
        val cases = listOf(
            task(),
            task(fallbackRandom = false, autoRenew = false, autoSignIn = false),
            task(mode = BookPlan.Mode.RANDOM_SEAT, autoSignIn = true),
            task(lastSeatName = "", autoRenew = true, autoSignIn = true, durationMinutes = 240),
            task(repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(2, 4, 6)),
            task(repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(1), autoRenew = true),
            task(repeat = BookPlan.Repeat.ONCE, onceDate = "2026-11-01", autoSignIn = true)
        )
        for (t in cases) {
            val line = BookPlan.describe(t)
            assertTrue(line, line.isNotBlank())
            assertNoColon(line)
        }
    }

    @Test
    fun `describe 按开关拼句子 开着的都在关着的都不在`() {
        // 四个开关全开：与需求里那一句逐字一致（馆区那一句永远在，见 campusWhere）
        assertEquals(
            "每天 07:20 自动预约上一次的座位（05桌 B），被占了就随机找一个空位；" +
                "两个馆区哪个有座就约哪个；自动续约；自动签到；约 120 分钟",
            BookPlan.describe(task(autoRenew = true, autoSignIn = true))
        )
        // 四个开关全关：关掉的那几段整句都不出现
        val off = BookPlan.describe(
            task(fallbackRandom = false, autoRenew = false, autoSignIn = false)
        )
        assertEquals(
            "每天 07:20 自动预约上一次的座位（05桌 B）；两个馆区哪个有座就约哪个；约 120 分钟",
            off
        )
        assertFalse(off, off.contains("被占了"))
        assertFalse(off, off.contains("续约"))
        assertFalse(off, off.contains("签到"))
        // 随机空位那一档：模式本身就是随机，不再提「上一次的座位」，也不提「被占了怎么办」
        val rnd = BookPlan.describe(task(mode = BookPlan.Mode.RANDOM_SEAT, autoRenew = true))
        assertEquals(
            "每天 07:20 自动预约随机空位；两个馆区哪个有座就约哪个；自动续约；约 120 分钟",
            rnd
        )
        assertFalse(rnd, rnd.contains("上一次的座位"))
        assertFalse(rnd, rnd.contains("被占了"))
        // 时间跟着两点几分走，个位数的分钟要补零
        val late = BookPlan.describe(task(atHour = 19, atMinute = 5))
        assertTrue(late, late.contains("每天 19:05"))
        // 时长说的是**真会用的那个数**（夹过的），不是账本里存坏的那个
        assertTrue(BookPlan.describe(task(durationMinutes = 999)).contains("约 240 分钟"))
        assertTrue(BookPlan.describe(task(durationMinutes = 0)).contains("约 30 分钟"))
    }

    @Test
    fun `describe 没记下座位名时如实说还没记下`() {
        val line = BookPlan.describe(task(lastSeatName = "", fallbackRandom = false))
        assertEquals(
            "每天 07:20 自动预约上一次的座位（还没记下是哪个座位）；两个馆区哪个有座就约哪个；约 120 分钟",
            line
        )
        // 绝不编一个具体座位出来
        assertFalse(line, line.contains("桌"))
    }

    @Test
    fun `modeLabel 两种模式的说法`() {
        assertEquals("上一次的座位", BookPlan.modeLabel(BookPlan.Mode.LAST_SEAT))
        assertEquals("随机空位", BookPlan.modeLabel(BookPlan.Mode.RANDOM_SEAT))
    }

    // ------------------------------------------------------------ 馆区：哪几个区域算这个馆区的

    /**
     * 一个区域。默认值取实测里最常见的那一份（莲花街、07:30–22:00、能约）。
     *
     * 名字与 id 照 2026-10-16 的真回包抄：莲花街那边是 `三层东书库北区`（id 7）这一批，
     * 东区那边只有两个 —— `东阅览室`（id 102）与 `西阅览室`（id 103）。
     */
    private fun region(
        id: Int,
        name: String,
        layerId: Int,
        canBook: Boolean = true,
        available: Int = 66
    ) = SeatJson.Region(
        id = id,
        layerId = layerId,
        name = name,
        openTime = "07:30",
        closeTime = "22:00",
        canBook = canBook,
        available = available,
        total = available,
        continuity = false
    )

    /** 一层楼；`isOpen` 就是真回包里那个 `isOpen`（东区那层实测是 0）。 */
    private fun layer(id: Int, name: String, buildingId: Int, isOpen: Boolean = true) =
        SeatJson.Layer(id = id, name = name, buildingId = buildingId, isOpen = isOpen)

    /** 莲花街的层（实测 3…10，全开着） */
    private val lianhuaLayers = listOf(
        layer(3, "莲花街图书馆三层", 1),
        layer(4, "莲花街图书馆四层", 1),
        layer(10, "莲花街图书馆十层", 1)
    )

    /** 东区的层（实测只有一层 `id=23`，`isOpen=0`） */
    private val songshanLayers = listOf(layer(23, "东区图书馆二层", 2, isOpen = false))

    @Test
    fun `馆区对应表 只认实测的 buildingId`() {
        // 这张表是**实测出来的**：builderInfo 里 id=1 叫「莲花街图书馆」、id=2 叫「东区图书馆」。
        // 平台里没有校区字段，所以这两个数就是这一层认馆区的全部依据。
        assertEquals(1, BookPlan.BUILDING_LIANHUA)
        assertEquals(2, BookPlan.BUILDING_SONGSHAN)
        assertEquals(setOf(1), BookPlan.campusBuildingIds(BookPlan.Campus.LIANHUA))
        assertEquals(setOf(2), BookPlan.campusBuildingIds(BookPlan.Campus.SONGSHAN))
        // 「都行」回空集 = 哪一栋都算（由调用方按服务器给的馆舍列表决定要哪几栋），
        // **故意不是 {1, 2}**：平台哪天加了第三栋，它也该被算进去
        assertTrue(BookPlan.campusBuildingIds(BookPlan.Campus.ANY).isEmpty())
        // 枚举三档一个都不少（少一档就等于用户选不了）
        assertEquals(3, BookPlan.Campus.values().size)
        // 一轮最多试几个区域：与 SeatFilter.MAX_MERGE_REGIONS 同一个数
        assertEquals(4, BookPlan.MAX_REGION_TRIES)
    }

    @Test
    fun `认馆区 层名对不上就不认`() {
        // 认得出：层名带着馆名前缀（实测就是「莲花街图书馆三层」「东区图书馆二层」这种写法）
        assertTrue(BookPlan.campusMatchesLayers(BookPlan.Campus.LIANHUA, lianhuaLayers))
        assertTrue(BookPlan.campusMatchesLayers(BookPlan.Campus.SONGSHAN, songshanLayers))
        // 东区那一档认「东区」（平台的叫法）与「嵩山」（学校/用户的叫法）两个字
        assertTrue(BookPlan.campusMatchesLayers(BookPlan.Campus.SONGSHAN, listOf(layer(23, "嵩山路图书馆二层", 2))))
        assertTrue(BookPlan.campusMatchesLayers(BookPlan.Campus.SONGSHAN, listOf(layer(23, "东区图书馆二层", 2, false))))
        // 认不出：拿莲花街的层去认嵩山路（平台馆舍编号换了、或者拉回来的层是别栋的），一个字都不许猜
        assertFalse(BookPlan.campusMatchesLayers(BookPlan.Campus.SONGSHAN, lianhuaLayers))
        assertFalse(BookPlan.campusMatchesLayers(BookPlan.Campus.LIANHUA, songshanLayers))
        assertFalse(BookPlan.campusMatchesLayers(BookPlan.Campus.SONGSHAN, emptyList()))
        assertFalse(BookPlan.campusMatchesLayers(BookPlan.Campus.LIANHUA, emptyList()))
        assertFalse(BookPlan.campusMatchesLayers(BookPlan.Campus.LIANHUA, listOf(layer(3, "   ", 1))))
        // 「都行」不点名，恒真（它没有「认错馆」这回事）
        assertTrue(BookPlan.campusMatchesLayers(BookPlan.Campus.ANY, emptyList()))
        assertTrue(BookPlan.campusMatchesLayers(BookPlan.Campus.ANY, songshanLayers))
    }

    @Test
    fun `能约的区域 只看自己 can 与层开没开`() {
        // 实测那 40 个区域的口径：莲花街三层 5 个（拿 3 个来钉），东区 2 个（`can` 都是 true，
        // 但层 `isOpen=0`）—— 光看 `can` 会以为东区能约，真去打座位图接口它回 code 1111
        val all = listOf(
            region(7, "三层东书库北区", 3, available = 66),
            region(8, "三层东书库南区", 3, canBook = false, available = 0),
            region(46, "三层中区", 3, available = 60),
            region(102, "东阅览室", 23, available = 168),
            region(103, "西阅览室", 23, available = 84)
        )
        // 传莲花街的层：东区那两个一个都不算（层不在这一批里）
        assertEquals(
            listOf(7, 46),
            BookPlan.bookableRegions(all, lianhuaLayers).map { it.id }
        )
        // 传东区的层：那层 `isOpen=0`，所以**一个都不留**（这就是「东区现在没给座位」的判据）
        assertTrue(BookPlan.bookableRegions(all, songshanLayers).isEmpty())
        // 传两栋的层：东区那层关着，照样一个都不留
        assertEquals(
            listOf(7, 46),
            BookPlan.bookableRegions(all, lianhuaLayers + songshanLayers).map { it.id }
        )
        // 区域自己 can=false 的（8）一律不算，哪怕层开着
        assertFalse(BookPlan.bookableRegions(all, lianhuaLayers).any { it.id == 8 })
        // 层表是空的时候：一个都不留（不是「全都留」）
        assertTrue(BookPlan.bookableRegions(all, emptyList()).isEmpty())
        // 保持传进来的顺序（该按什么顺序去试是 regionOrder 的事）
        assertEquals(listOf(46, 7), BookPlan.bookableRegions(all.reversed(), lianhuaLayers).map { it.id })
    }

    @Test
    fun `区域顺序 上一次那个优先 再按可约座位从多到少`() {
        val all = listOf(
            region(7, "三层东书库北区", 3, available = 66),
            region(46, "三层中区", 3, available = 60),
            region(8, "三层东书库南区", 3, available = 70),
            region(9, "三层西书库北区", 3, available = 66)
        )
        // 没有偏好（0）：按可约座位从多到少，同数按区域号升序
        assertEquals(listOf(8, 7, 9, 46), BookPlan.regionOrder(all, 0).map { it.id })
        // 上一次那个区域提到最前（哪怕它的可约座位最少）
        assertEquals(listOf(46, 8, 7, 9), BookPlan.regionOrder(all, 46).map { it.id })
        // 传进来的那一份不动（与这一层其余纯函数同一个风格）
        assertEquals(listOf(7, 46, 8, 9), all.map { it.id })
        // 同样一份表算两遍必给同一个顺序（不抽签、不看传入顺序）
        assertEquals(
            BookPlan.regionOrder(all, 46).map { it.id },
            BookPlan.regionOrder(all.reversed(), 46).map { it.id }
        )
        // 偏好那个区域根本不在这份表里：顺序与「没有偏好」一样，绝不凭空添一个
        assertEquals(listOf(8, 7, 9, 46), BookPlan.regionOrder(all, 999).map { it.id })
        // 空表回空表
        assertTrue(BookPlan.regionOrder(emptyList(), 7).isEmpty())
    }

    // ------------------------------------------------------------ canRun

    @Test
    fun `canRun 关着不跑 太近也不跑`() {
        val t = task(atHour = 7, atMinute = 30)
        // 离动手还有 30 分钟
        assertTrue(BookPlan.canRun(t, at(2026, 5, 12, 7, 0)))
        // 差整整 1 分钟：站在宽限的边界上，算能跑
        assertTrue(BookPlan.canRun(t, at(2026, 5, 12, 7, 29)))
        // 只差 30 秒：不跑（这一分钟是留给「取候选 + 提交 + 记回来」的）
        assertFalse(BookPlan.canRun(t, at(2026, 5, 12, 7, 29, 30)))
        // 总开关关着：再近也不跑
        assertFalse(BookPlan.canRun(t.copy(enabled = false), at(2026, 5, 12, 6, 0)))
        // 差值一定是正数：nextTriggerAt 只给将来的时刻
        val boundary = at(2026, 5, 12, 7, 29, 30)
        assertTrue(BookPlan.nextTriggerAt(t, boundary) > boundary)
    }

    @Test
    fun `canRun 不再跑的任务一律 false`() {
        // ONCE 的日子已经过去：nextTriggerAt 回 0，而 0 - now 是一个大负数 ——
        // 不显式挡住的话它反而像「特别该跑」
        val expired = task(repeat = BookPlan.Repeat.ONCE, onceDate = "2026-11-01", atHour = 12, atMinute = 0)
        assertEquals(0L, BookPlan.nextTriggerAt(expired, at(2027, 1, 1, 0, 0)))
        assertFalse(BookPlan.canRun(expired, at(2027, 1, 1, 0, 0)))
        assertFalse(BookPlan.canRun(expired, at(2026, 11, 2, 0, 0)))
        // 一天都没选的每周 / 每月任务：同样不跑
        assertFalse(BookPlan.canRun(task(repeat = BookPlan.Repeat.WEEKLY), at(2026, 5, 13, 12, 0)))
        assertFalse(BookPlan.canRun(task(repeat = BookPlan.Repeat.MONTHLY), at(2026, 5, 13, 12, 0)))
        // 还没到那一天的 ONCE：照常能跑
        assertTrue(BookPlan.canRun(expired, at(2026, 11, 1, 9, 0)))
    }

    // ------------------------------------------------------------ afterSuccess

    @Test
    fun `afterSuccess 约成功后删掉仅一次那条 别的原样留着`() {
        val once = task("T1", repeat = BookPlan.Repeat.ONCE, onceDate = "2026-11-01", atHour = 12, atMinute = 0)
        val daily = task("T2", atHour = 8, atMinute = 0)
        val weekly = task("T3", repeat = BookPlan.Repeat.WEEKLY, weekdays = setOf(1, 3))
        val now = at(2026, 11, 1, 12, 3)
        val list = listOf(once, daily, weekly)

        val next = BookPlan.afterSuccess(list, "T1", now)
        // 仅一次的那条从列表里没了
        assertEquals(2, next.size)
        assertTrue(next.none { it.id == "T1" })
        assertEquals(listOf("T2", "T3"), next.map { it.id })
        // 别的那几条一个字都没改（座位记录、开关、时间全留着）
        assertEquals(daily, next[0])
        assertEquals(weekly, next[1])
        // 传进来的那一份不动
        assertEquals(3, list.size)
    }

    @Test
    fun `afterSuccess 别的规则记下这一次跑成的时刻`() {
        val daily = task("T1", atHour = 8, atMinute = 0)
        val monthly = task("T2", repeat = BookPlan.Repeat.MONTHLY, monthDays = setOf(1, 15))
        val now = at(2026, 11, 1, 8, 1)
        val next = BookPlan.afterSuccess(listOf(daily, monthly), "T2", now)
        assertEquals(2, next.size)
        assertEquals(now, next[1].lastRunAt)
        // 只动那一条的时间戳，别的字段都没变
        assertEquals(daily, next[0])
        assertEquals(monthly.copy(lastRunAt = now), next[1])
        assertEquals(0L, next[0].lastRunAt)
        // 再跑一次就把时间戳换成新的那一次
        val later = at(2026, 11, 15, 8, 1)
        assertEquals(later, BookPlan.afterSuccess(next, "T2", later)[1].lastRunAt)
    }

    @Test
    fun `afterSuccess 账本里没有这个编号时原样返回`() {
        val list = listOf(task("T1"), task("T2"))
        // 用户在我们干活这会儿把它删了：不能添回去（「删掉的任务自己长回来」）
        assertEquals(list, BookPlan.afterSuccess(list, "T9", at(2026, 5, 12, 8, 0)))
        // 空编号与空表都安全
        assertEquals(list, BookPlan.afterSuccess(list, "", at(2026, 5, 12, 8, 0)))
        assertEquals(list, BookPlan.afterSuccess(list, "   ", at(2026, 5, 12, 8, 0)))
        assertTrue(BookPlan.afterSuccess(emptyList(), "T1", at(2026, 5, 12, 8, 0)).isEmpty())
        // 编号两端的空白不算差别
        val one = BookPlan.afterSuccess(listOf(task("T1", repeat = BookPlan.Repeat.ONCE, onceDate = "2026-11-01")), " T1 ", 1L)
        assertTrue(one.isEmpty())
    }

    // ------------------------------------------------------------ renewPlan

    @Test
    fun `renewPlan 结束前拿提前量算 已经过了回 null`() {
        val end = at(2026, 5, 12, 20, 0)
        // 现在取 18:00：比任何一个合法的动手时刻都早，所以下面几条都该有结果
        val now = at(2026, 5, 12, 18, 0)
        val at1955 = at(2026, 5, 12, 19, 55)
        // 默认提前 5 分钟
        assertEquals(at1955, BookPlan.renewPlan(end, now))
        assertEquals(5 * 60_000L, end - at1955)
        assertEquals(BookPlan.DEFAULT_LEAD_MINUTES, 5)
        // 自己给提前量
        assertEquals(at(2026, 5, 12, 19, 30), BookPlan.renewPlan(end, now, 30))
        assertEquals(at(2026, 5, 12, 19, 0), BookPlan.renewPlan(end, now, 60))
        // 已经过了动手时刻：回 null（**不是 0** —— 0 会被当成一个真的时刻排到 1970 年去）
        assertNull(BookPlan.renewPlan(end, at(2026, 5, 12, 19, 56)))
        assertNull(BookPlan.renewPlan(end, at(2026, 5, 12, 20, 30)))
        // 正好等于动手时刻也算过了
        assertNull(BookPlan.renewPlan(end, at1955))
        // 任何非空返回值都不会是 0
        assertNotNull(BookPlan.renewPlan(end, now))
        assertTrue((BookPlan.renewPlan(end, now) ?: 0L) > 0L)
    }

    @Test
    fun `renewPlan 越界的提前量按 1 分钟算 结束时刻不知道也回 null`() {
        val end = at(2026, 5, 12, 20, 0)
        val now = at(2026, 5, 12, 19, 0)
        // 0 与负数都不是合法的提前量：抬到 1 分钟（与 SeatReminder.saneAhead 同一个取舍：
        // 提前量落在结束之后没有意义，而 0 会让「续约」和「到点释放」撞在同一毫秒上）
        assertEquals(at(2026, 5, 12, 19, 59), BookPlan.renewPlan(end, now, 0))
        assertEquals(at(2026, 5, 12, 19, 59), BookPlan.renewPlan(end, now, -30))
        assertEquals(at(2026, 5, 12, 19, 59), BookPlan.renewPlan(end, now, Int.MIN_VALUE))
        // 结束时刻不知道（0 或负数）：绝不瞎猜一个时间点去续
        assertNull(BookPlan.renewPlan(0L, now))
        assertNull(BookPlan.renewPlan(-1L, now))
    }

    // ------------------------------------------------------------ pickCandidate

    @Test
    fun `pickCandidate 同样输入同样输出 与候选顺序无关`() {
        val ids = listOf(31, 7, 12, 99, 4, 58)
        val seed = 1_700_000_000_000L
        val first = BookPlan.pickCandidate(ids, seed)
        assertNotNull(first)
        // 同一份候选算两遍必须一模一样
        assertEquals(first, BookPlan.pickCandidate(ids, seed))
        // 候选顺序换了也一样（规则是「按分数挑最大的」，不是「按顺序挑第一个」）
        assertEquals(first, BookPlan.pickCandidate(ids.reversed(), seed))
        assertEquals(first, BookPlan.pickCandidate(ids.sorted(), seed))
        assertEquals(first, BookPlan.pickCandidate(ids.shuffled(), seed))
        // 挑出来的必须在候选里
        assertTrue(first!! in ids)
        // 一个候选就回它；重复的候选也是它
        assertEquals(42, BookPlan.pickCandidate(listOf(42), seed))
        assertEquals(42, BookPlan.pickCandidate(listOf(42, 42, 42), seed))
        // 换一份候选（多一个座位）也照样有结果、且结果仍在候选里
        val more = ids + 1000
        val second = BookPlan.pickCandidate(more, seed)
        assertNotNull(second)
        assertTrue(second!! in more)
    }

    @Test
    fun `pickCandidate 空候选回 null`() {
        // 空候选回 null，**不是 0**（0 可能是一个真的座位号）
        assertNull(BookPlan.pickCandidate(emptyList(), 0L))
        assertNull(BookPlan.pickCandidate(emptyList(), 1_700_000_000_000L))
        assertNull(BookPlan.pickCandidate(emptyList(), -1L))
    }

    // ------------------------------------------------------------ nextId

    @Test
    fun `nextId 一路加一 不拿时间戳当编号`() {
        // 空账本从 1 开始
        assertEquals("T1", BookPlan.nextId(emptyList()))
        assertEquals("T2", BookPlan.nextId(listOf(task("T1"))))
        // 乱序也认最大的那个
        assertEquals("T3", BookPlan.nextId(listOf(task("T2"), task("T1"))))
        // 认不出的编号不参与计数、也不影响结果
        assertEquals("T3", BookPlan.nextId(listOf(task("T1"), task("手写的"), task("T2"), task(""))))
        // 同样的账本算两遍一样（不是时间戳、不是随机数）
        val two = listOf(task("T2"), task("T1"))
        assertEquals(BookPlan.nextId(two), BookPlan.nextId(two))
        // 与 id 前缀绑死：改前缀等于把已有编号对不上
        assertEquals("T", BookPlan.ID_PREFIX)
    }
}
