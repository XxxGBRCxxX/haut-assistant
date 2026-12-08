package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BookingKind] 的单测（离线，纯 JVM）。
 *
 * 这里钉的是四件事：
 * 1. **状态码的认与不认** —— 文档那七个码逐个映射；空串、`0`、`abc`、`8`、`07`、`1000`
 *    一律回 `UNKNOWN`（认不出就不猜，理由见 [BookingKind] 的类头 KDoc）；
 * 2. **分组与顺序** —— 四条算进行中、已签退/违约/取消各一组、[BookingKind.groupOfBookings]
 *    不产生空组、键的顺序与传入顺序无关；
 * 3. **汇总话术** —— 只列非零组、按 [BookingKind.groupOrder] 排，全零与空表都说「这一页」；
 * 4. **[BookingKind.lineOf]** —— 三段之间只有一个分隔符，字段缺失时不留多余的分隔符，
 *    而且**说明句里一个冒号都没有**（时间串里的 `19:55` 不算）。
 *
 * 两条写法上的约定：
 *   · 全角冒号（U+FF1A）在**字符串与代码里一个字都不出现**：要查它就用码点拼
 *     （`65306.toChar()`），连断言消息里也一律用逗号 —— 工程的硬约定是「给用户看的
 *     说明句里不写冒号」，测试源码里就不把它写进字符串（与 `SeatReminderTest` 同一个
 *     做法，只有注释里照常用），这样谁在源码里搜冒号都不会被这里误导；
 *   · 样本一律按 [SeatJson.Booking] 的**真实字段名**用命名参数构造（`id` / `what` / `where` /
 *     `start` / `end` / `status` / `signIn` / `isRoom`，`descr` 走默认值），
 *     免得以后加字段时这里悄悄错位。
 *
 * 一条**表示不出来的**：需求里提到 `null` 也要回 `UNKNOWN`，但 Kotlin 的 `String` 是非空类型，
 * `kindOf(null)` 在源码里根本写不出来（平台没写状态时回的是空串，那个分支上面查了）。
 * 真从 Java 侧塞 null 进来会在 Kotlin 生成的参数空检查上抛异常 —— 这是对的：
 * 这一层不该把 null 悄悄当成「认不出」，那是两件事（一个是平台没写，一个是调用方写错了）。
 */
class BookingKindTest {

    /** 全角冒号（U+FF1A）。**源码里不写这个字**，见类头 KDoc。 */
    private val fullColon = 65306.toChar()

    /** 时间串（`19:55` 这种）。判「说明句里有没有冒号」之前先把它们抠掉。 */
    private val clock = Regex("\\d{1,2}:\\d{2}")

    /** 连在一起的两个分隔符（正常行里段与段之间总有内容）。 */
    private val glued = Regex("·\\s*·")

    /**
     * 一条预约记录。除 `status` 外都给一份像真回包的默认值：
     * `regionName` 落在 `where`、`seatName` 落在 `what`、`startDate` / `endDate` 落在
     * `start` / `end`（见 [SeatJson.bookings] 的字段对照）。
     */
    private fun booking(
        status: String,
        what: String = "五层东书库北区 01桌 B座",
        where: String = "五层东书库北区",
        start: String = "2026-10-15 19:55:00",
        end: String = "2026-10-15 22:00:00",
        id: String = "9063423"
    ) = SeatJson.Booking(
        id = id,
        what = what,
        where = where,
        start = start,
        end = end,
        status = status,
        signIn = "",
        isRoom = false
    )

    // ------------------------------------------------------------ kindOf

    @Test
    fun `kindOf 文档那七个状态码逐个映射`() {
        assertEquals(BookingKind.Kind.BOOKED, BookingKind.kindOf("1"))
        assertEquals(BookingKind.Kind.SIGNED, BookingKind.kindOf("2"))
        assertEquals(BookingKind.Kind.LEFT, BookingKind.kindOf("3"))
        assertEquals(BookingKind.Kind.BACK, BookingKind.kindOf("4"))
        assertEquals(BookingKind.Kind.CANCELED, BookingKind.kindOf("5"))
        assertEquals(BookingKind.Kind.SIGNED_OUT, BookingKind.kindOf("6"))
        assertEquals(BookingKind.Kind.VIOLATED, BookingKind.kindOf("7"))
    }

    @Test
    fun `kindOf 带空白的状态码先把空白收掉`() {
        // 与 BookingArchive.isActive 一个口径：平台偶尔会多写一个空格
        assertEquals(BookingKind.Kind.CANCELED, BookingKind.kindOf(" 5 "))
        assertEquals(BookingKind.Kind.VIOLATED, BookingKind.kindOf("\t7\n"))
    }

    @Test
    fun `kindOf 认不出的一律回 UNKNOWN 不猜`() {
        val unknown = listOf(
            "0",      // 文档里的「全部」是查询用的筛选项，不是一条记录的状态
            "",       // 平台没写状态
            "   ",    // 只有空白，等于没写
            "abc",    // 乱写
            "8",      // 表上没有
            "9",
            "-1",
            "2.0",
            "07",     // 别自作聪明：文档写的是 7，`07` 不是 7
            "壹",
            "已签到"   // 平台写的是码，不是中文
            // 注：`1000` **不在这张表里** —— 它是「我的预约」查询的过滤值（= 2/3/4 的聚合），
            // 按类头 KDoc 的口径跟着 `SeatJson.Booking.statusText` 与 `BookingArchive.isActive`
            // 收成「已签到」，所以它有一条自己的用例（见下一条）。
        )
        for (s in unknown) {
            assertEquals("这个状态码不许猜成别的，" + s, BookingKind.Kind.UNKNOWN, BookingKind.kindOf(s))
        }
    }

    @Test
    fun `1000 按已签到收，与工程里另外两处一个口径`() {
        // `1000` 是「我的预约」查询里的**过滤值**（`bookingstatus=1000` = 2 已签到 / 3 临时离开 /
        // 4 重新返回 的聚合），不是文档表里的一条记录状态；但真回包里它出现过，而且
        // `SeatJson.Booking.statusText` 与 `BookingArchive.isActive` 都把它当「已签到」。
        // 同一份数据在同一页里出现两种说法比「认不出」更糟 ⇒ 这里跟着收成 SIGNED（进行中组）。
        assertEquals(BookingKind.Kind.SIGNED, BookingKind.kindOf("1000"))
        assertEquals(BookingKind.Group.RUNNING, BookingKind.groupOf(BookingKind.kindOf("1000")))
        assertEquals("已签到", BookingKind.label(BookingKind.kindOf("1000")))
    }

    // ------------------------------------------------------------ label

    @Test
    fun `label 八个状态各有各的说法`() {
        assertEquals("已预约", BookingKind.label(BookingKind.Kind.BOOKED))
        assertEquals("已签到", BookingKind.label(BookingKind.Kind.SIGNED))
        assertEquals("临时离开", BookingKind.label(BookingKind.Kind.LEFT))
        assertEquals("已返回", BookingKind.label(BookingKind.Kind.BACK))
        assertEquals("已签退", BookingKind.label(BookingKind.Kind.SIGNED_OUT))
        assertEquals("已违约", BookingKind.label(BookingKind.Kind.VIOLATED))
        assertEquals("已取消", BookingKind.label(BookingKind.Kind.CANCELED))
        assertEquals("状态认不出", BookingKind.label(BookingKind.Kind.UNKNOWN))
    }

    @Test
    fun `label 里一个冒号都没有`() {
        for (k in BookingKind.Kind.values()) {
            val text = BookingKind.label(k)
            assertFalse("状态话术里不许有半角冒号，" + text, text.contains(':'))
            assertFalse("状态话术里不许有全角冒号，" + text, text.contains(fullColon))
        }
    }

    // ------------------------------------------------------------ 分组

    @Test
    fun `groupOf 四条算进行中其余各归各组`() {
        // 约上了、签到、临时出去、又回来了：这四条都还占着座位，对用户是同一件事
        assertEquals(BookingKind.Group.RUNNING, BookingKind.groupOf(BookingKind.Kind.BOOKED))
        assertEquals(BookingKind.Group.RUNNING, BookingKind.groupOf(BookingKind.Kind.SIGNED))
        assertEquals(BookingKind.Group.RUNNING, BookingKind.groupOf(BookingKind.Kind.LEFT))
        assertEquals(BookingKind.Group.RUNNING, BookingKind.groupOf(BookingKind.Kind.BACK))
        assertEquals(BookingKind.Group.DONE, BookingKind.groupOf(BookingKind.Kind.SIGNED_OUT))
        assertEquals(BookingKind.Group.VIOLATED, BookingKind.groupOf(BookingKind.Kind.VIOLATED))
        assertEquals(BookingKind.Group.CANCELED, BookingKind.groupOf(BookingKind.Kind.CANCELED))
        assertEquals(BookingKind.Group.UNKNOWN, BookingKind.groupOf(BookingKind.Kind.UNKNOWN))
    }

    @Test
    fun `groupOrder 的顺序钉死`() {
        // 界面上的折叠块就按这个顺序画：顺序跟着数据变，标题块会上下跳
        assertEquals(
            listOf(
                BookingKind.Group.RUNNING,
                BookingKind.Group.DONE,
                BookingKind.Group.VIOLATED,
                BookingKind.Group.CANCELED,
                BookingKind.Group.UNKNOWN
            ),
            BookingKind.groupOrder()
        )
        assertEquals(5, BookingKind.groupOrder().size)
    }

    @Test
    fun `groupTitle 五个标题`() {
        assertEquals("进行中", BookingKind.groupTitle(BookingKind.Group.RUNNING))
        assertEquals("已签退", BookingKind.groupTitle(BookingKind.Group.DONE))
        assertEquals("违约", BookingKind.groupTitle(BookingKind.Group.VIOLATED))
        assertEquals("已取消", BookingKind.groupTitle(BookingKind.Group.CANCELED))
        assertEquals("状态认不出", BookingKind.groupTitle(BookingKind.Group.UNKNOWN))
    }

    // ------------------------------------------------------------ groupOfBookings

    @Test
    fun `groupOfBookings 空组不放进来一条也不丢`() {
        val rows = listOf(
            booking("1", id = "a"),
            booking("6", id = "b"),
            booking("7", id = "c")
        )
        val map = BookingKind.groupOfBookings(rows)
        // 没有已取消、没有认不出：这两组连键都不该有
        assertEquals(
            listOf(BookingKind.Group.RUNNING, BookingKind.Group.DONE, BookingKind.Group.VIOLATED),
            map.keys.toList()
        )
        assertEquals(listOf("a"), map[BookingKind.Group.RUNNING]?.map { it.id })
        assertEquals(listOf("b"), map[BookingKind.Group.DONE]?.map { it.id })
        assertEquals(listOf("c"), map[BookingKind.Group.VIOLATED]?.map { it.id })
        assertEquals(rows.size, map.values.sumOf { it.size })
    }

    @Test
    fun `groupOfBookings 键的顺序与传入顺序无关`() {
        // 收场的在前、进行中夹在最后：键照样按 groupOrder 排（这是界面能直接遍历的前提）
        val rows = listOf(
            booking("5", id = "1"),
            booking("7", id = "2"),
            booking("2", id = "3")
        )
        assertEquals(
            listOf(BookingKind.Group.RUNNING, BookingKind.Group.VIOLATED, BookingKind.Group.CANCELED),
            BookingKind.groupOfBookings(rows).keys.toList()
        )
    }

    @Test
    fun `groupOfBookings 组内保持传入顺序`() {
        // 「临时离开」（码 3）与「已预约」同属进行中：它排在谁后面就还在谁后面，不重排
        val rows = listOf(
            booking("6", id = "1"),
            booking("1", id = "2"),
            booking("3", id = "3"),
            booking("6", id = "4")
        )
        val map = BookingKind.groupOfBookings(rows)
        assertEquals(listOf("2", "3"), map[BookingKind.Group.RUNNING]?.map { it.id })
        assertEquals(listOf("1", "4"), map[BookingKind.Group.DONE]?.map { it.id })
    }

    @Test
    fun `groupOfBookings 认不出的状态进最后一组不被丢掉`() {
        val rows = listOf(booking("abc", id = "x"), booking("1", id = "y"))
        val map = BookingKind.groupOfBookings(rows)
        assertEquals(listOf(BookingKind.Group.RUNNING, BookingKind.Group.UNKNOWN), map.keys.toList())
        assertEquals(listOf("x"), map[BookingKind.Group.UNKNOWN]?.map { it.id })
        assertEquals(rows.size, map.values.sumOf { it.size })
    }

    @Test
    fun `groupOfBookings 空表回空表`() {
        assertTrue(BookingKind.groupOfBookings(emptyList()).isEmpty())
    }

    // ------------------------------------------------------------ summary

    @Test
    fun `summary 只列非零的组并按 groupOrder 排`() {
        // 故意把「已签退」写在「进行中」前面：出来的话必须还是进行中在前
        val counts = mapOf(
            BookingKind.Group.DONE to 1,
            BookingKind.Group.RUNNING to 2,
            BookingKind.Group.VIOLATED to 1,
            BookingKind.Group.CANCELED to 0,
            BookingKind.Group.UNKNOWN to 0
        )
        assertEquals("进行中 2 · 已签退 1 · 违约 1", BookingKind.summary(counts))
    }

    @Test
    fun `summary 认不出的那一组也算一组`() {
        assertEquals("状态认不出 2", BookingKind.summary(mapOf(BookingKind.Group.UNKNOWN to 2)))
    }

    @Test
    fun `summary 空表全是零与负数都说这一页没有记录`() {
        assertEquals("这一页没有预约记录", BookingKind.summary(emptyMap()))
        assertEquals(
            "这一页没有预约记录",
            BookingKind.summary(mapOf(BookingKind.Group.RUNNING to 0, BookingKind.Group.UNKNOWN to 0))
        )
        // 数不出来（负数）就不写进去，也不当成「有记录」
        assertEquals("这一页没有预约记录", BookingKind.summary(mapOf(BookingKind.Group.RUNNING to -3)))
    }

    @Test
    fun `summary 里一个冒号都没有`() {
        val text = BookingKind.summary(
            mapOf(
                BookingKind.Group.RUNNING to 2,
                BookingKind.Group.DONE to 1,
                BookingKind.Group.VIOLATED to 1,
                BookingKind.Group.CANCELED to 1,
                BookingKind.Group.UNKNOWN to 1
            )
        )
        assertFalse(text.contains(':'))
        assertFalse(text.contains(fullColon))
    }

    // ------------------------------------------------------------ lineOf

    @Test
    fun `lineOf 一条完整记录就是那三段`() {
        // 真样本：regionName 五层东书库北区、seatName 五层东书库北区 01桌 B座、
        // startDate 19:55:00、endDate 22:00:00、bookingStatus 6
        assertEquals(
            "五层东书库北区 01桌 B座 · 19:55–22:00 · 已签退",
            BookingKind.lineOf(booking("6"))
        )
    }

    @Test
    fun `lineOf 末尾那句状态跟状态码走`() {
        val words = listOf(
            "1" to "已预约",
            "2" to "已签到",
            "3" to "临时离开",
            "4" to "已返回",
            "5" to "已取消",
            "6" to "已签退",
            "7" to "已违约",
            "0" to "状态认不出"
        )
        for ((code, word) in words) {
            val line = BookingKind.lineOf(booking(code))
            assertTrue("这一行末尾该写「" + word + "」，" + line, line.endsWith(" · " + word))
        }
    }

    @Test
    fun `lineOf 位置只在座位名没带时才补在前面`() {
        // 平台的 seatName 一般已经把区域名写在里面了：不许再补一遍
        assertEquals(
            "五层东书库北区 01桌 B座 · 已签退",
            BookingKind.lineOf(booking("6", start = "", end = ""))
        )
        // 房间名（what）不带区域名：这时才把 where 补在前面
        assertEquals(
            "五层东书库北区 研讨间 A · 已签退",
            BookingKind.lineOf(booking("6", what = "研讨间 A", start = "", end = ""))
        )
    }

    @Test
    fun `lineOf 时段只有一头时照实写那一头`() {
        assertEquals(
            "五层东书库北区 01桌 B座 · 19:55 · 已签退",
            BookingKind.lineOf(booking("6", end = ""))
        )
        assertEquals(
            "五层东书库北区 01桌 B座 · 到 22:00 · 已签退",
            BookingKind.lineOf(booking("6", start = ""))
        )
        // 平台偶尔只给时刻（`19:55` 这种），照样认
        assertEquals(
            "五层东书库北区 01桌 B座 · 19:55–22:00 · 已签退",
            BookingKind.lineOf(booking("6", start = "19:55", end = "22:00"))
        )
        // 两头都认不出（日期写法不是平台那一种：它是 `2026-10-15`，斜杠那种不认）：这一段整段不出现
        assertEquals(
            "五层东书库北区 01桌 B座 · 已签退",
            BookingKind.lineOf(booking("6", start = "2026/10/15 18:00", end = "2026/10/15 20:00"))
        )
    }

    @Test
    fun `lineOf 时刻后面多写的字不看这是复用函数的既有口径`() {
        // 时间的认法整个借的是 SeatWindow.minutesOf：它自己是「从开头认 HH:mm」的口径
        // （KDoc 里写着 `16:12:30` 也认），后面多出来的东西不看。平台上真实回包写的是
        // `2026-10-15 22:00:00`，不会有下面这种串；这一条只是把这个口径摆明，
        // 免得以后有人以为「到 18:00」是漏了什么 —— 要改就得连 SeatWindow 一起改。
        assertEquals(
            "五层东书库北区 01桌 B座 · 到 18:00 · 已签退",
            BookingKind.lineOf(booking("6", start = "2026/10/15 18:00", end = "18:00 到 20:00"))
        )
    }

    @Test
    fun `lineOf 跨天的时段退回带日期的写法`() {
        // 只写时刻会看成倒着走（23:00–01:00），这时用 Booking 自己那句
        assertEquals(
            "五层东书库北区 01桌 B座 · 2026-10-15 23:00 → 2026-10-16 01:00 · 已签到",
            BookingKind.lineOf(booking("2", start = "2026-10-15 23:00:00", end = "2026-10-16 01:00:00"))
        )
    }

    @Test
    fun `lineOf 字段缺失时不留多余的分隔符`() {
        val lines = listOf(
            BookingKind.lineOf(booking("abc", what = "", where = "", start = "", end = "")),
            BookingKind.lineOf(booking("6", what = "", where = "")),
            BookingKind.lineOf(booking("6", start = "", end = "")),
            BookingKind.lineOf(booking("6", what = "   ", where = "  ", start = "  ", end = "  ")),
            BookingKind.lineOf(booking("7", start = "2026/10/15 18:00", end = ""))
        )
        // 全空的那一条只剩状态那一句：不留空串、也不留占位
        assertEquals("状态认不出", lines[0])
        assertEquals("19:55–22:00 · 已签退", lines[1])
        assertEquals("五层东书库北区 01桌 B座 · 已签退", lines[2])
        assertEquals("已签退", lines[3])
        assertEquals("五层东书库北区 01桌 B座 · 已违约", lines[4])
        for (line in lines) {
            assertEquals("行首行尾不许有空白，" + line, line.trim(), line)
            assertFalse("行首不该是分隔符，" + line, line.startsWith("·"))
            assertFalse("行尾不该是分隔符，" + line, line.endsWith("·"))
            assertFalse("段与段之间只能有一个分隔符，" + line, glued.containsMatchIn(line))
            assertTrue("一行至少要说清状态，" + line, line.isNotBlank())
        }
    }

    @Test
    fun `lineOf 说明句里一个冒号都没有时间串除外`() {
        val rows = listOf(
            booking("1"),
            booking("5"),
            booking("7", what = "", where = ""),
            booking("abc", what = "", where = "", start = "", end = ""),
            booking("6", what = "研讨间 A", where = "五层", start = "19:55", end = "22:00"),
            booking("2", start = "2026-10-15 23:00:00", end = "2026-10-16 01:00:00"),
            booking("5", start = "2026/10/15 18:00", end = "乱写"),
            booking("6", start = "", end = "2026-10-15 22:00:00")
        )
        for (b in rows) {
            val line = BookingKind.lineOf(b)
            // 时间串里的冒号不算：先把 19:55 这种抠掉再看
            val bare = clock.replace(line, "")
            assertFalse("说明句里不许有半角冒号，" + line, bare.contains(':'))
            assertFalse("说明句里不许有全角冒号，" + line, bare.contains(fullColon))
            if (clock.containsMatchIn(line)) {
                assertTrue("时间串没被抠掉，这条用例就白跑了，" + line, bare != line)
            }
        }
    }

    @Test
    fun `lineOf 不拿平台的 descr 当状态`() {
        // descr 是自由文本（可能自带冒号），这一行只按状态码说话：码认不出就说认不出
        val b = SeatJson.Booking(
            id = "1",
            what = "五层东书库北区 01桌 B座",
            where = "五层东书库北区",
            start = "2026-10-15 19:55:00",
            end = "2026-10-15 22:00:00",
            status = "abc",
            signIn = "",
            isRoom = false,
            descr = "用户取消预约"
        )
        assertEquals("五层东书库北区 01桌 B座 · 19:55–22:00 · 状态认不出", BookingKind.lineOf(b))
    }
}
