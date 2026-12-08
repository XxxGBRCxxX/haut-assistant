package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「几个人坐一起」的算账（离线，纯逻辑）。
 *
 * 平台那个 `/api/seatbook/continuitybooking/query` **不会替你分组**（实测它回的
 * `seatList` 与 `layout/query?isCan=1` 逐条相同，见 `_work/lib/seat_hit.json`），
 * 所以连座得按座位名自己推：同一桌里**字母连续**、且**每一个都 `isCan=1`**。
 *
 * 座位名的样子照 `_work/lib/seat_layout.json:54`、`_work/lib/seat_hit.json:95` 抄：
 * `三层东书库南区 03桌 B座`（区域名 + 桌号 + 座号字母），
 * `seat_hit.json` 里那四个可约座位是 `03桌 B座`、`03桌 D座`、`06桌 I座`、`07桌 D座`。
 *
 * 连座档位是 1 / 2 / 3 / 4：`want ≤ 1` 是「一个人」，每个可约座位各成一块（不要求相邻）；
 * 2/3/4 才是上面那套连座算账（同一桌、字母连续、个个都可约）。
 */
class SeatPickTest {

    private fun seat(name: String, short: String, can: Boolean = true) = SeatJson.Seat(
        id = 0,
        name = name,
        short = short,
        status = "1",
        can = can,
        layerId = 3,
        regionId = 8,
        regionName = "三层东书库南区"
    )

    /** 同一桌 A B C D 四个座位（[canB] 用来把 B 弄成不可约） */
    private fun abcd(canB: Boolean = true) = listOf(
        seat("三层东书库南区 03桌 A座", "A"),
        seat("三层东书库南区 03桌 B座", "B", canB),
        seat("三层东书库南区 03桌 C座", "C"),
        seat("三层东书库南区 03桌 D座", "D")
    )

    // ------------------------------------------------------------ 桌号 / 座号

    @Test
    fun `桌号从座位名里取`() {
        assertEquals("04桌", SeatPick.tableOf("三层东书库北区 04桌 C座"))
        assertEquals("03桌", SeatPick.tableOf("三层东书库南区 03桌 B座"))
        assertEquals("06桌", SeatPick.tableOf("三层东书库南区 06桌 I座"))
        // 没补零的桌号也认
        assertEquals("4桌", SeatPick.tableOf("三层东书库北区 4桌 C座"))
        // 名字里有好几个「桌」时以第一个为准
        assertEquals("01桌", SeatPick.tableOf("01桌 02桌 A座"))
        // 没有「桌」的散座认不出相邻关系：回空串，不参与连座
        assertEquals("", SeatPick.tableOf("三层东书库北区 散座 A座"))
        assertEquals("", SeatPick.tableOf(""))
    }

    @Test
    fun `座号字母优先用平台给的 short`() {
        assertEquals("C", SeatPick.letterOf(seat("三层东书库北区 04桌 C座", "C")))
        // short 空（或只有空白）才从名字里抠
        assertEquals("C", SeatPick.letterOf(seat("三层东书库北区 04桌 C座", "")))
        assertEquals("I", SeatPick.letterOf(seat("三层东书库南区 06桌 I座", "  ")))
        // short 两边有空白先去掉
        assertEquals("C", SeatPick.letterOf(seat("三层东书库北区 04桌 C座", " C ")))
        // 平台给的 short 跟名字里的字母打架时以 short 为准
        assertEquals("D", SeatPick.letterOf(seat("三层东书库北区 04桌 C座", "D")))
        // 两头都没有就是空串
        assertEquals("", SeatPick.letterOf(seat("三层东书库北区 散座", "")))
        assertEquals("", SeatPick.letterOf(seat("", "")))
    }

    // ------------------------------------------------------------ 连座

    @Test
    fun `同一桌连着四个座位`() {
        val all = abcd()
        // 一整串一起给（KDoc：want=2 时回的是 A–D，不是三条两连座，让用户自己挑坐哪）
        val want2 = SeatPick.blocks(all, 2)
        assertEquals(1, want2.size)
        assertEquals(listOf("A", "B", "C", "D"), want2[0].seats.map { it.short })
        assertEquals("03桌 A–D 座（4 个）", want2[0].label)

        // 要三个：这一串里有 A B C，所以给得出
        val want3 = SeatPick.blocks(all, 3)
        assertEquals(1, want3.size)
        assertTrue(want3[0].seats.map { it.short }.containsAll(listOf("A", "B", "C")))

        // 要四个：整串给
        val want4 = SeatPick.blocks(all, 4)
        assertEquals(1, want4.size)
        assertEquals(listOf("A", "B", "C", "D"), want4[0].seats.map { it.short })

        // 要五个而只有四个连着：一个都给不出来
        assertEquals(0, SeatPick.blocks(all, 5).size)
    }

    @Test
    fun `want 为 0 或 1 时每个可约座位各成一块`() {
        val all = abcd()
        for (w in listOf(0, 1)) {
            val b = SeatPick.blocks(all, w)
            assertEquals("want=$w 应该一个座位一块", 4, b.size)
            assertTrue("want=$w 每块只装一个座位", b.all { it.seats.size == 1 })
            assertEquals(listOf("A", "B", "C", "D"), b.map { it.seats[0].short })
            assertEquals(listOf("03桌", "03桌", "03桌", "03桌"), b.map { it.table })
            // 单座的标题照样是一句整话（range 这时就是它自己那个字母）
            assertEquals("03桌 A 座（1 个）", b[0].label)
            assertEquals("03桌 D 座（1 个）", b[3].label)
        }
        // 只有一个座位、要一个人：给得出来（老口径下这是空表）
        val one = SeatPick.blocks(listOf(seat("三层东书库南区 03桌 C座", "C")), 1)
        assertEquals(1, one.size)
        assertEquals("03桌 C 座（1 个）", one[0].label)
    }

    @Test
    fun `want 为 1 时不要求相邻`() {
        // `_work/lib/seat_hit.json:94-217`：03桌 B、03桌 D、06桌 I、07桌 D —— 两两都不挨着
        val seats = listOf(
            seat("三层东书库南区 03桌 B座", "B"),
            seat("三层东书库南区 03桌 D座", "D"),
            seat("三层东书库南区 06桌 I座", "I"),
            seat("三层东书库南区 07桌 D座", "D")
        )
        val b = SeatPick.blocks(seats, 1)
        assertEquals(4, b.size)
        assertEquals(
            listOf("03桌 B", "03桌 D", "06桌 I", "07桌 D"),
            b.map { "${it.table} ${it.seats[0].short}" }
        )
        // 同一份数据要两个连座：一个都给不出来（B 与 D 中间缺 C）
        assertEquals(0, SeatPick.blocks(seats, 2).size)
    }

    @Test
    fun `want 为 1 时不可约的不算 散座也算`() {
        val seats = listOf(
            seat("三层东书库南区 03桌 A座", "A"),
            seat("三层东书库南区 03桌 B座", "B", can = false),
            // 桌号认不出的散座：一个人坐没什么可猜的，也各占一块（桌号留空）
            seat("三层东书库南区 散座 C座", "C")
        )
        val b = SeatPick.blocks(seats, 1)
        assertEquals(2, b.size)
        // 空桌号在字典序里最小，排在整列最前面（顺序是定死的，不随平台给的顺序飘）
        assertEquals(listOf("", "03桌"), b.map { it.table })
        assertEquals(listOf("C", "A"), b.map { it.seats[0].short })
        // 不可约的那个哪一块里都没有
        assertTrue(b.all { blk -> blk.seats.none { it.short == "B" } })
    }

    @Test
    fun `want 为 2 到 4 的老口径没变`() {
        val seats = listOf(
            seat("三层东书库南区 06桌 I座", "I"),
            seat("三层东书库南区 06桌 J座", "J"),
            seat("三层东书库南区 06桌 K座", "K")
        )
        for (w in listOf(2, 3)) {
            val b = SeatPick.blocks(seats, w)
            assertEquals("want=$w 应该整串一起给", 1, b.size)
            assertEquals(listOf("I", "J", "K"), b[0].seats.map { it.short })
            assertEquals("06桌 I–K 座（3 个）", b[0].label)
        }
        // 要四个而只有三个连着：一个都给不出来（want=1 时可是有三个）
        assertEquals(0, SeatPick.blocks(seats, 4).size)
        assertEquals(3, SeatPick.blocks(seats, 1).size)
    }

    @Test
    fun `中间断一个字母不能算成连座`() {
        // A C D：A 与 C 之间没有 B，不是挨着的
        val seats = listOf(
            seat("三层东书库南区 03桌 A座", "A"),
            seat("三层东书库南区 03桌 C座", "C"),
            seat("三层东书库南区 03桌 D座", "D")
        )
        val b = SeatPick.blocks(seats, 2)
        assertEquals(1, b.size)
        assertEquals(listOf("C", "D"), b[0].seats.map { it.short })
        // A 一个组都进不去
        assertTrue(b.all { blk -> blk.seats.none { it.short == "A" } })
    }

    @Test
    fun `中间夹着一个不能约的座位也断组`() {
        // A B C D 里 B 不可约：B 被滤掉后 A 与 C 中间就断了
        val seats = abcd(canB = false)
        val two = SeatPick.blocks(seats, 2)
        assertEquals(1, two.size)
        assertEquals(listOf("C", "D"), two[0].seats.map { it.short })
        // B 自己永远不进组
        assertTrue(two.all { blk -> blk.seats.none { it.short == "B" } })
        // 想要三个：滤掉 B 之后只剩 C D 两个连着 ⇒ 一个都给不出来
        assertEquals(0, SeatPick.blocks(seats, 3).size)
    }

    @Test
    fun `不同桌的座位不混在一起`() {
        val seats = listOf(
            seat("三层东书库南区 05桌 A座", "A"),
            seat("三层东书库南区 04桌 B座", "B"),
            seat("三层东书库南区 05桌 B座", "B"),
            seat("三层东书库南区 04桌 A座", "A"),
            // 认不出桌号的散座不参与连座
            seat("三层东书库南区 散座 A座", "A"),
            seat("三层东书库南区 散座 B座", "B")
        )
        val b = SeatPick.blocks(seats, 2)
        assertEquals(2, b.size)
        // 排序：先桌号字典序（01 < 02），同桌按起始字母
        assertEquals(listOf("04桌", "05桌"), b.map { it.table })
        assertEquals(listOf("04桌 A–B 座（2 个）", "05桌 A–B 座（2 个）"), b.map { it.label })
        assertTrue(b.all { it.table.isNotBlank() })
    }

    @Test
    fun `字母相邻就算连座`() {
        val seats = listOf(
            seat("三层东书库南区 06桌 I座", "I"),
            seat("三层东书库南区 06桌 J座", "J"),
            seat("三层东书库南区 06桌 K座", "K")
        )
        val b = SeatPick.blocks(seats, 3)
        assertEquals(1, b.size)
        assertEquals(listOf("I", "J", "K"), b[0].seats.map { it.short })
        assertEquals("06桌 I–K 座（3 个）", b[0].label)
    }

    @Test
    fun `空表与全不可约都回空表`() {
        assertEquals(0, SeatPick.blocks(emptyList(), 2).size)
        assertEquals(0, SeatPick.blocks(emptyList(), 1).size)
        val none = abcd().map { it.copy(can = false) }
        assertEquals(0, SeatPick.blocks(none, 2).size)
        // 一组连座都没有（每张桌只有一个字母）
        val singles = listOf(
            seat("三层东书库南区 04桌 A座", "A"),
            seat("三层东书库南区 05桌 C座", "C")
        )
        assertEquals(0, SeatPick.blocks(singles, 2).size)
    }

    // ------------------------------------------------------------ 真回包形状

    @Test
    fun `平台给的可约座位里没有挨着的就回空表`() {
        // `_work/lib/seat_hit.json:94-217`：03桌 B、03桌 D、06桌 I、07桌 D
        val hit =
            """{"msg":"成功","code":200,"layout":{"regionName":"三层东书库南区"},"seatList":[{"id":278,"seatName":"三层东书库南区 03桌 B座","seatShortName":"B","isCan":1,"seatStatus":"2"},{"id":292,"seatName":"三层东书库南区 03桌 D座","seatShortName":"D","isCan":1,"seatStatus":"2"},{"id":328,"seatName":"三层东书库南区 06桌 I座","seatShortName":"I","isCan":1,"seatStatus":"2"},{"id":288,"seatName":"三层东书库南区 07桌 D座","seatShortName":"D","isCan":1,"seatStatus":"2"}]}"""
        val seats = SeatJson.seats(hit)!!.seats
        assertEquals(4, seats.size)
        assertTrue(seats.all { it.can })
        // B 与 D 中间缺一个 C，不算连座
        assertEquals(0, SeatPick.blocks(seats, 2).size)
    }

    @Test
    fun `从真回包形状的座位图一直连通到连座`() {
        // 照 `_work/lib/seat_layout.json:44-…` 的形状：01桌 A（isCan=0）B C（isCan=1）
        val t =
            """{"msg":"成功","code":200,"layout":{"regionName":"三层东书库北区"},"seatList":[{"id":201,"seatName":"三层东书库北区 01桌 A座","seatShortName":"A","regionName":"三层东书库北区","buildingLayerId":3,"buildingLayerRegionId":7,"seatStatus":"1","isCan":0},{"id":212,"seatName":"三层东书库北区 01桌 B座","seatShortName":"B","regionName":"三层东书库北区","buildingLayerId":3,"buildingLayerRegionId":7,"seatStatus":"1","isCan":1},{"id":213,"seatName":"三层东书库北区 01桌 C座","seatShortName":"C","regionName":"三层东书库北区","buildingLayerId":3,"buildingLayerRegionId":7,"seatStatus":"1","isCan":1}]}"""
        val seats = SeatJson.seats(t)!!.seats
        // A 不可约 ⇒ 与它相邻的 B 不算「A B」连座，能约的是 B C
        val b = SeatPick.blocks(seats, 2)
        assertEquals(1, b.size)
        assertEquals("01桌", b[0].table)
        assertEquals(listOf("B", "C"), b[0].seats.map { it.short })
        assertEquals("01桌 B–C 座（2 个）", b[0].label)
    }

    // ------------------------------------------------------------ 列表顺序

    @Test
    fun `order 把能约的排前面`() {
        val seats = listOf(
            seat("三层东书库南区 05桌 B座", "B", can = false),
            seat("三层东书库南区 04桌 B座", "B", can = false),
            seat("三层东书库南区 05桌 A座", "A"),
            seat("三层东书库南区 04桌 A座", "A"),
            seat("三层东书库南区 04桌 C座", "C")
        )
        val o = SeatPick.order(seats)
        assertEquals(listOf(true, true, true, false, false), o.map { it.can })
        assertEquals(
            listOf("04桌 A", "04桌 C", "05桌 A", "04桌 B", "05桌 B"),
            o.map { "${it.table} ${it.short}" }
        )
        // 第一个一定是真能坐的
        assertTrue(o.first().can)
    }

    @Test
    fun `order 遇到空表与全不可约也不崩`() {
        assertEquals(0, SeatPick.order(emptyList()).size)
        val none = SeatPick.order(listOf(seat("三层东书库南区 04桌 A座", "A", can = false)))
        assertEquals(1, none.size)
        assertFalse(none[0].can)
    }

    // ------------------------------------------------------------ 标题

    @Test
    fun `连座标题的写法`() {
        val a = seat("三层东书库南区 03桌 A座", "A")
        val b = seat("三层东书库南区 03桌 B座", "B")
        val c = seat("三层东书库南区 03桌 C座", "C")
        assertEquals("03桌 A–C 座（3 个）", SeatPick.Block("03桌", listOf(a, b, c)).label)
        // 只有一个座位时只写那一个字母
        assertEquals("03桌 B 座（1 个）", SeatPick.Block("03桌", listOf(b)).label)
        // 用的是长破折号，不是半角连字符（座位名本身就是半角连字符风格，看着容易误解成减号）
        assertTrue(SeatPick.Block("03桌", listOf(a, b, c)).label.contains('–'))
    }
}
