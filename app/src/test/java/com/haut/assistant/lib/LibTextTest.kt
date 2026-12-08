package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图书馆话术（[LibText]）的逐句钉子。
 *
 * 断言一律以实现的 KDoc 为准：
 *  · 0 结果不许说成「加载失败」；
 *  · 趋势纵轴上限全 0 时回 **1**（回 0 会除零、柱高为零）；
 *  · 全 0 的趋势要单独一句「这几个月一次都没借出去」；
 *  · 座位能不能约**只看接口给的 `can`**，不拿别的字段猜；
 *  · 空间状态码认不出就照实说认不出，并把原值带出来。
 *
 * 用例里的数字与地名都抄自真回包：`_work/lib/search_title.json`（总 1884 /
 * 实际 2560）、`_work/lib/detail2/holdings_stat.json`（索书号 O13/2-83.8;1、
 * 条码 111877940、临时馆藏地「总馆 - 01 嵩山路流通库」）、
 * `_work/lib/detail2/trend.json`（12 个月共 9 次）、`_work/lib/seat_sample.json`。
 *
 * 还有一条工程硬规矩也钉在这里：写给字段行/说明句的话术里不许出现冒号 ——
 * 详情页按「：」把一行切成栏目名与值，说明句带冒号会被渲染成一个假栏目。
 */
class LibTextTest {

    // ------------------------------------------------------------ 造样本

    /** 真回包里的一条书目（只挑用得上的字段，值抄自 `_work/lib/search_title.json`） */
    private fun book() = OpacJson.Book(
        bibId = "ma6594ecd45572a7dcdc7c39873eb4801",
        title = "高等数学.上册",
        author = "同济大学数学科学学院编",
        publisher = "高等教育出版社",
        year = "2023.06",
        isbn = "978-7-04-058981-8",
        classno = "O13",
        callnos = listOf("O13/2-83.8;1"),
        abstractText = "",
        docType = "中文图书",
        itemCount = 3,
        circCount = 3,
        thumb = "",
        holdingTypes = listOf("print"),
        holdings = emptyList()
    )

    private fun page(total: Int, actualTotal: Int, books: Int) =
        OpacJson.Page(total, actualTotal, List(books) { book() }, emptyList())

    private fun holding(
        callNo: String = "O13/2-83.8;1",
        barCode: String = "111877940",
        status: String = "可借",
        itemsAvailable: Int = 1,
        itemsCount: Int = 1,
        tempLocation: String = "总馆 - 01 嵩山路流通库",
        location: String = "总馆 - X62 六楼东书库"
    ) = OpacJson.Holding(
        callNo = callNo,
        barCode = barCode,
        locaCode = "X62",
        library = "总馆",
        location = location,
        tempLocation = tempLocation,
        status = status,
        itemsAvailable = itemsAvailable,
        itemsCount = itemsCount,
        totalCircTimes = 4,
        vol = " "
    )

    private fun seat(can: Boolean = true, name: String = "三层东书库南区 03桌 B座", short: String = "B") =
        SeatJson.Seat(
            id = 1,
            name = name,
            short = short,
            status = if (can) "1" else "0",
            can = can,
            layerId = 3,
            regionId = 8,
            regionName = "三层东书库南区"
        )

    private fun room(status: String = "0", name: String = "7F东研讨间", layer: String = "七层") =
        SeatJson.Room(
            id = 7,
            name = name,
            area = "12平方米",
            size = "6人",
            building = "莲花街图书馆",
            layer = layer,
            status = status,
            usedBy = "",
            courseTimes = emptyList()
        )

    // ------------------------------------------------------------ 检索结果

    @Test
    fun `有结果时总数与这一页条数都说得清楚`() {
        val line = LibText.totalLine(page(1884, 2560, 3))
        assertEquals("共 1884 条（不合并重复记录是 2560 条），这一页 3 条", line)
    }

    @Test
    fun `没有重复记录时不提合并那件事`() {
        assertEquals("共 15215 条，这一页 20 条", LibText.totalLine(page(15215, 15215, 20)))
    }

    @Test
    fun `0 结果说没有查到 不说加载失败`() {
        val line = LibText.totalLine(page(0, 0, 0))
        assertTrue(line, line.contains("没有查到"))
        // 「图书馆说没有」与「我们没看懂」是两件事，后者才该说失败
        assertFalse(line, line.contains("失败"))
        assertFalse(line, line.contains("出错"))
        assertFalse(line, line.contains("加载"))
        // 还得告诉用户下一步怎么办
        assertTrue(line, line.contains("换个词"))
        // 负数也照 0 处理
        assertEquals(line, LibText.totalLine(page(-1, 0, 0)))
    }

    // ------------------------------------------------------------ 借阅趋势

    @Test
    fun `趋势纵轴上限全 0 时回 1`() {
        // 全 0 必须回 1：回 0 会让柱高除以零（这是 trendMax 存在的唯一理由）
        assertEquals(1, LibText.trendMax(listOf("2025-11" to 0, "2025-12" to 0)))
        assertEquals(1, LibText.trendMax(emptyList()))
        assertEquals(1, LibText.trendMax(listOf("2025-11" to -3)))
        // 有数据就回最大值
        assertEquals(2, LibText.trendMax(listOf("2025-11" to 0, "2025-12" to 2, "2026-01" to 1)))
        assertEquals(11, LibText.trendMax(listOf("2025-11" to 11, "2025-12" to 2)))
    }

    @Test
    fun `月份标签换成中文年月 认不出就原样回`() {
        assertEquals("2025年11月", LibText.monthLabel("2025-11"))
        assertEquals("2026年1月", LibText.monthLabel(" 2026-1 "))
        // 认不出的一律原样回，不许猜
        assertEquals("2025-11-01", LibText.monthLabel("2025-11-01"))
        assertEquals("2025", LibText.monthLabel("2025"))
        assertEquals("2025-ab", LibText.monthLabel("2025-ab"))
        assertEquals("", LibText.monthLabel(""))
    }

    @Test
    fun `趋势一句里有总次数与最多的月份`() {
        // `_work/lib/detail2/trend.json` 的真样子：12 个月、合计 9 次、2025-12 最多
        val trend = listOf(
            "2025-11" to 0, "2025-12" to 2, "2026-01" to 1, "2026-02" to 1,
            "2026-03" to 0, "2026-04" to 1, "2026-05" to 0, "2026-06" to 1,
            "2026-07" to 2, "2026-08" to 1, "2026-09" to 0, "2026-10" to 0
        )
        assertEquals(9, trend.sumOf { it.second })
        val line = LibText.trendLine(trend)
        assertTrue(line, line.contains("12 个月"))
        assertTrue(line, line.contains("9 次"))
        assertTrue(line, line.contains("2025年12月"))
        assertTrue(line, line.contains("2 次"))
    }

    @Test
    fun `趋势全是 0 时单独说这几个月没借出去`() {
        val line = LibText.trendLine(listOf("2025-11" to 0, "2025-12" to 0, "2026-01" to 0))
        assertEquals("有近 3 个月的记录，这几个月一次都没借出去", line)
        assertFalse(line, line.contains("最多"))
        // 空趋势是另一种说法，两者不许混
        assertEquals("图书馆没给这本书的借阅趋势", LibText.trendLine(emptyList()))
    }

    // ------------------------------------------------------------ 馆藏

    @Test
    fun `馆藏行含索书号馆藏地与在架册数`() {
        // 真样本第一条：临时馆藏地「总馆 - 01 嵩山路流通库」优先于永久馆藏地
        val line = LibText.holdingLine(holding())
        assertEquals("O13/2-83.8;1 · 总馆 - 01 嵩山路流通库 · 可借，1/1 册在架", line)
        assertTrue(line, line.contains("O13/2-83.8;1"))
        assertFalse(line, line.contains("X62"))
    }

    @Test
    fun `没有索书号与馆藏地时照实说`() {
        val h = holding(callNo = "", tempLocation = "", location = "", status = "", itemsAvailable = 0, itemsCount = 0)
        assertEquals("没有索书号 · 馆藏地没写 · 状态未知", LibText.holdingLine(h))
    }

    @Test
    fun `借出那条照实说借出并带在架册数`() {
        val h = holding(
            callNo = "O13/2-553;1",
            status = "借出",
            itemsAvailable = 0,
            itemsCount = 3,
            tempLocation = "总馆 - X62 六楼东书库"
        )
        assertEquals("O13/2-553;1 · 总馆 - X62 六楼东书库 · 借出，0/3 册在架", LibText.holdingLine(h))
    }

    @Test
    fun `导航按钮只看条码`() {
        assertTrue(LibText.canNavigate(holding(barCode = "111877940")))
        assertFalse(LibText.canNavigate(holding(barCode = "")))
        assertFalse(LibText.canNavigate(holding(barCode = "   ")))
    }

    @Test
    fun `馆藏行按真回包的字段名读`() {
        // holdings 是二次编码的 JSON 字符串（形状抄自 `_work/lib/detail2/holdings_stat.json`）
        val raw = """[{"callNo":"O13/2-83.8;1","barCode":"111877940","locaCode":"X62","library":"总馆","location":"总馆 - X62 六楼东书库","tempLocation":"总馆 - 01 嵩山路流通库","status":"可借","itemsAvailable":1,"itemsCount":1,"totalCircTimes":4,"vol":" "}]"""
        val h = OpacJson.holdings(raw).single()
        assertEquals("O13/2-83.8;1 · 总馆 - 01 嵩山路流通库 · 可借，1/1 册在架", LibText.holdingLine(h))
        assertTrue(LibText.canNavigate(h))
    }

    // ------------------------------------------------------------ 座位

    @Test
    fun `座位可约与否只看接口给的 can`() {
        assertEquals("可约", LibText.seatState(seat(can = true)))
        assertEquals("不可约", LibText.seatState(seat(can = false)))
        // 状态码写着 1 但 can=false：以 can 为准（KDoc：只看接口给的 can）
        assertEquals("不可约", LibText.seatState(seat(can = false).copy(status = "1")))
        // 反过来也一样
        assertEquals("可约", LibText.seatState(seat(can = true).copy(status = "0")))
        // 真回包里 isCan 是数字：1 才算可约
        val json = """{"code":200,"msg":"成功","seatList":[{"id":1,"seatName":"三层东书库南区 03桌 B座","seatShortName":"B","seatStatus":"1","isCan":1,"buildingLayerId":3,"buildingLayerRegionId":8},{"id":2,"seatName":"三层东书库南区 03桌 C座","seatShortName":"C","seatStatus":"0","isCan":0,"buildingLayerId":3,"buildingLayerRegionId":8}]}"""
        val seats = SeatJson.seats(json)!!.seats
        assertEquals(listOf("可约", "不可约"), seats.map { LibText.seatState(it) })
    }

    @Test
    fun `座位行带桌号与状态`() {
        // 桌号是从座位名里抠出来的（SeatJson.Seat.table = SeatPick.tableOf(name)），
        // 所以名字里已经有的那一截**不再补括号** —— 补了就是模拟器上那个
        // 「五层中区 01桌 A座（01桌） · 可约」。
        assertEquals("三层东书库南区 03桌 B座 · 可约", LibText.seatLine(seat(can = true)))
        assertEquals("三层东书库南区 03桌 B座 · 不可约", LibText.seatLine(seat(can = false)))
        // 名字里没有桌号的散座：不硬加一对空括号
        assertEquals("散座 B · 可约", LibText.seatLine(seat(name = "散座 B", short = "B")))
    }

    @Test
    fun `连座一行含桌号与字母区间`() {
        val seats = listOf(
            seat(name = "三层东书库南区 03桌 A座", short = "A"),
            seat(name = "三层东书库南区 03桌 B座", short = "B"),
            seat(name = "三层东书库南区 03桌 C座", short = "C")
        )
        val block = SeatPick.blocks(seats, 3).single()
        val line = LibText.blockLine(block)
        assertTrue(line, line.contains("03桌"))
        assertTrue(line, line.contains("3 个连座"))
        // 字母区间那一段从 SeatPick 的 label 里取（区间用的是「–」不是半角减号，
        // 这里不手打那个字符，免得敲错一个字符就整条红）
        val range = block.label.split(" ")[1]
        assertTrue(line, line.contains(range))
        assertTrue(range, range.startsWith("A") && range.endsWith("C"))
        // 桌号认不出来时也要有一句话，不许留空
        val bare = LibText.blockLine(SeatPick.Block("", seats))
        assertTrue(bare, bare.contains("桌号认不出"))
    }

    // ------------------------------------------------------------ 空间

    @Test
    fun `空间状态四种说法`() {
        assertEquals("空闲", LibText.roomState("0"))
        assertEquals("已被人约了", LibText.roomState("1"))
        assertEquals("状态没写", LibText.roomState(""))
        assertEquals("状态没写", LibText.roomState("   "))
        // 别的值：说认不出，并且把原值带出来
        val odd = LibText.roomState("2")
        assertTrue(odd, odd.contains("认不出"))
        assertTrue(odd, odd.contains("2"))
        assertTrue(LibText.roomState("9"), LibText.roomState("9").contains("9"))
        // 认不出的绝不许说成空闲
        assertFalse(odd, odd.contains("空闲"))
    }

    @Test
    fun `空间一行含名字面积人数与状态`() {
        assertEquals("七层 7F东研讨间 · 12平方米 · 6人 · 空闲", LibText.roomLine(room()))
        // 什么都没给的空间也不许出现空栏目
        val bare = SeatJson.Room(
            id = 3, name = "", area = "", size = "", building = "", layer = "", status = "",
            usedBy = "",
            courseTimes = emptyList()
        )
        assertEquals("空间 3 · 面积与人数没写 · 状态没写", LibText.roomLine(bare))
    }

    @Test
    fun `空间第二行只说单位或时段都没有就别写`() {
        // 有人用：只说单位（平台那份回包里的姓名与手机号一个字都不许出现）
        assertEquals("在用 · 计算机学院", LibText.roomSubLine(room(status = "1").copy(usedBy = "计算机学院")))
        // 没人用但有节次：列时段
        val withTimes = room().copy(
            courseTimes = listOf(
                SeatJson.CourseTime("第一节", "08:10", "08:55", "4"),
                SeatJson.CourseTime("第二节", "09:00", "09:45", "4")
            )
        )
        assertEquals("可约时段 · 第一节 08:10–08:55、第二节 09:00–09:45", LibText.roomSubLine(withTimes))
        // 两样都没有：空串，界面不画这一行（也不把上一行的面积人数重复一遍）
        assertEquals("", LibText.roomSubLine(room()))
        // 节次里全是空值也不硬凑一行
        assertEquals("", LibText.roomSubLine(room().copy(courseTimes = listOf(SeatJson.CourseTime("", "", "", "")))))
    }

    // ------------------------------------------------------------ 时间

    @Test
    fun `时间窗同一天只写一次日期`() {
        assertEquals("2026-10-15 16:30 → 18:00", LibText.windowText("2026-10-15 16:30", "2026-10-15 18:00"))
        // 两头带空格先削掉
        assertEquals("2026-10-15 16:30 → 18:00", LibText.windowText(" 2026-10-15 16:30 ", " 2026-10-15 18:00 "))
        // 跨天：两头都写全
        assertEquals(
            "2026-10-15 16:30 → 2026-10-16 18:00",
            LibText.windowText("2026-10-15 16:30", "2026-10-16 18:00")
        )
        // 服务器真给的 startDate 是带秒的（`_work/lib/seat_sample.json` 那一套）
        assertEquals(
            "2026-10-15 16:12:00 → 18:12:00",
            LibText.windowText("2026-10-15 16:12:00", "2026-10-15 18:12:00")
        )
        // 少一头时间：退回两头都写全，不许自己编一个时间
        assertEquals("2026-10-15 → 2026-10-15 18:00", LibText.windowText("2026-10-15", "2026-10-15 18:00"))
        // 说不清就说说不清
        assertEquals("时间还没定", LibText.windowText("", "2026-10-15 18:00"))
        assertEquals("时间还没定", LibText.windowText("2026-10-15 16:30", "   "))
        // 时间里的冒号是值的组成部分，但这里只许有半角冒号，不许有全角「：」
        assertFalse(LibText.windowText("2026-10-15 16:30", "2026-10-15 18:00").contains("："))
    }

    @Test
    fun `时长说法按分钟算`() {
        assertEquals("1 小时 42 分钟", LibText.lengthText("2026-10-15 16:30", "2026-10-15 18:12"))
        assertEquals("1 小时 30 分钟", LibText.lengthText("2026-10-15 16:30", "2026-10-15 18:00"))
        // 带秒也认
        assertEquals("1 小时 42 分钟", LibText.lengthText("2026-10-15 16:30:00", "2026-10-15 18:12:00"))
        // 整点时长照实现口径写 0 分钟
        assertEquals("2 小时 0 分钟", LibText.lengthText("2026-10-15 16:00", "2026-10-15 18:00"))
        // 说不清、算不出正数的，一律回空串，不编
        assertEquals("", LibText.lengthText("2026-10-15", "2026-10-15 18:00"))
        assertEquals("", LibText.lengthText("16:30", "18:00"))
        assertEquals("", LibText.lengthText("2026-10-15 16:30", "2026-10-15 16:30"))
        assertEquals("", LibText.lengthText("2026-10-15 18:00", "2026-10-15 16:30"))
        assertEquals("", LibText.lengthText("2026-10-15 16:30", "2026-10-15 16点"))
        assertEquals("", LibText.lengthText("", ""))
    }

    // ------------------------------------------------------------ 统一话术

    @Test
    fun `要登录那句把事说清楚`() {
        for (what in listOf("委托预约", "约座位", "约研讨间", "看自己的预约、取消预约", "预约")) {
            val line = LibText.needLogin(what)
            assertTrue(line, line.contains(what))
            assertTrue(line, line.contains("登录"))
            assertTrue(line, line.contains("智慧空间"))
            // 拿什么登录也得说清（学号 + 统一认证密码 + 验证码）
            assertTrue(line, line.contains("学号"))
            assertTrue(line, line.contains("密码"))
            assertTrue(line, line.contains("验证码"))
        }
    }

    @Test
    fun `要登录书目系统那句与智慧空间分开`() {
        val line = LibText.needLibLogin("委托预约")
        assertTrue(line, line.contains("委托预约"))
        assertTrue(line, line.contains("书目系统"))
        assertTrue(line, line.contains("学号"))
        assertTrue(line, line.contains("密码"))
        // 委托预约是书目系统的事，说成智慧空间会把用户指到错的地方去找按钮
        assertFalse(line, line.contains("智慧空间"))
        assertFalse(line, line.contains("验证码"))
    }

    @Test
    fun `图书馆说不能委托就照实说原因`() {
        val withWhy = LibText.requestBlocked("总馆 - X62 六楼东书库", "META-403254: 系统未开通预约服务")
        assertTrue(withWhy, withWhy.contains("总馆 - X62 六楼东书库"))
        assertTrue(withWhy, withWhy.contains("不能委托"))
        // 原因照抄图书馆原话（它自己的说法），不许我们替它总结
        assertTrue(withWhy, withWhy.contains("META-403254: 系统未开通预约服务"))
        // 它没写原因时也不许编
        val noWhy = LibText.requestBlocked("总馆", "")
        assertTrue(noWhy, noWhy.contains("没写原因"))
        assertFalse(noWhy, noWhy.contains("未开通"))
        // 连位置都没有时也不能出现空引号
        val nowhere = LibText.requestBlocked("", "")
        assertTrue(nowhere, nowhere.contains("这一册"))
        assertFalse(nowhere, nowhere.contains("「」"))
    }

    @Test
    fun `确认预约把书名与位置都摊开`() {
        val line = LibText.confirmBook("高等数学.上册", "总馆 - X62 六楼东书库")
        assertTrue(line, line.contains("高等数学.上册"))
        assertTrue(line, line.contains("总馆 - X62 六楼东书库"))
        assertTrue(line, line.contains("确定预约"))
        // 位置没拉到就说没拉到，不许留一片空白让用户猜
        val blank = LibText.confirmBook("高等数学.上册", "")
        assertTrue(blank, blank.contains("馆藏位置还没拉到"))
        assertFalse(blank, blank.contains("《》"))
    }

    @Test
    fun `委托成功告诉去哪儿取书`() {
        val line = LibText.afterBook("总馆 - X62 六楼东书库")
        assertTrue(line, line.contains("总馆 - X62 六楼东书库"))
        assertTrue(line, line.contains("服务台"))
        assertTrue(line, line.contains("校园卡"))
        // 没有位置也不许留空
        assertTrue(LibText.afterBook(""), LibText.afterBook("").contains("馆藏地"))
    }

    @Test
    fun `约上了要去云上工大签到`() {
        val seat = LibText.afterSeat("座位", "三层东书库南区 03桌 B座")
        assertTrue(seat, seat.contains("三层东书库南区 03桌 B座"))
        assertTrue(seat, seat.contains("座位"))
        assertTrue(seat, seat.contains("云上工大"))
        assertTrue(seat, seat.contains("签到"))
        assertTrue(seat, seat.contains("10 分钟"))
        assertTrue(seat, seat.contains("65 分钟"))
        assertTrue(seat, seat.contains("释放"))
        val room = LibText.afterSeat("研讨间", "7F东研讨间")
        assertTrue(room, room.contains("研讨间"))
        assertTrue(room, room.contains("7F东研讨间"))
        assertTrue(room, room.contains("云上工大"))
    }

    @Test
    fun `约座确认弹窗把开始前与结束前两条提醒都说出来`() {
        val both = LibText.remindBoth(15, 10)
        assertTrue(both, both.contains("开始前 15 分钟"))
        assertTrue(both, both.contains("结束前 10 分钟"))
        // 关掉的那条也要说（用户看不到一条关着的提醒，会以为压根没提醒）
        val off = LibText.remindBoth(30, 0)
        assertTrue(off, off.contains("开始前 30 分钟"))
        assertTrue(off, off.contains("结束提醒关着"))
        assertFalse("关着就不许提结束前几分钟：$off", off.contains("结束前"))

        val line = LibText.confirmSeat(
            "五层中区 01桌 B座", "2026-10-15 19:30", "2026-10-15 21:30", both
        )
        assertTrue(line, line.contains("五层中区 01桌 B座"))
        assertTrue(line, line.contains("2026-10-15 19:30"))
        // 按钮上那颗字是「约这个座位」，正文里指路也得写这一颗（写「确定预约」用户找不到）
        assertTrue(line, line.contains("约这个座位"))
        assertTrue(line, line.contains("结束前 10 分钟"))
        // 不传提醒（研讨间那条路）就不许冒出一句空的「提醒：」
        val plain = LibText.confirmSeat("五层中区 01桌 B座", "2026-10-15 19:30", "")
        assertFalse("没有提醒设置就不提提醒：$plain", plain.contains("提醒："))
    }

    // ------------------------------------------------------------ 从一本书去约座位

    /**
     * 挑「这一处馆藏」：能借的优先，一条能借的都没有才用第一处，一处都没有回 `null`。
     *
     * 这一处馆藏决定了弹窗里那句「这本书在哪儿」，所以**不许挑错**（挑错了用户就跑去
     * 另一个书库找书）。
     */
    @Test
    fun `挑这一处馆藏时能借的优先`() {
        val out = holding(callNo = "O13/2-83.8;2", status = "借出", itemsAvailable = 0)
        val inLib = holding(callNo = "O13/2-83.8;1")
        assertEquals(inLib, LibText.bookHolding(listOf(out, inLib)))
        // 一条能借的都没有：用第一处（不是空手）
        assertEquals(out, LibText.bookHolding(listOf(out)))
        // 一处都没有：回 null，界面照实说没读到
        assertEquals(null, LibText.bookHolding(emptyList<OpacJson.Holding>()))
        // 检索结果那一支走同一条口径
        val book = book().copy(holdings = listOf(out, inLib))
        assertEquals(inLib, LibText.bookHolding(book))
        assertEquals(null, LibText.bookHolding(book()))
    }

    @Test
    fun `弹窗第一段照图书馆的原样写馆藏地与索书号`() {
        val line = LibText.bookSeatWhere("高等数学.上册", holding(tempLocation = ""))
        assertTrue(line, line.contains("高等数学.上册"))
        assertTrue(line, line.contains("总馆 - X62 六楼东书库"))
        assertTrue(line, line.contains("O13/2-83.8;1"))
        assertTrue(line, line.contains("可借"))
        // 一处馆藏都没读到：如实说没读到，不编一个位置出来
        val none = LibText.bookSeatWhere("高等数学.上册", null)
        assertTrue(none, none.contains("没读到"))
        assertFalse(none, none.contains("索书号是"))
        // 馆藏地与索书号都是空的、状态也不是可借：三样各说一句实话（没有一个字是编的）
        val blank = LibText.bookSeatWhere(
            "",
            holding(callNo = "", tempLocation = "", location = "", status = "", itemsAvailable = 0)
        )
        assertTrue(blank, blank.contains("没写馆藏地"))
        assertTrue(blank, blank.contains("没给这本的索书号"))
        assertTrue(blank, blank.contains("图书馆没写"))
    }

    @Test
    fun `诚实口径写清约的是座位不是这本书`() {
        // 用户点的是书名旁边那颗「预约」，这句话是防止他以为约上了这本书（硬要求）
        assertTrue(LibText.BOOK_SEAT_HONEST, LibText.BOOK_SEAT_HONEST.contains("不是约这本书"))
        assertTrue(LibText.BOOK_SEAT_HONEST, LibText.BOOK_SEAT_HONEST.contains("座位"))
        assertTrue(LibText.BOOK_SEAT_HONEST, LibText.BOOK_SEAT_HONEST.contains("自己去架上取"))
        // 两条路的名字就是用户点名的那两句
        assertEquals("随机选一个空位", LibText.BOOK_SEAT_RANDOM)
        assertEquals("展开显示可用座位", LibText.BOOK_SEAT_MANUAL)
        // 用户 2026-10-17 补的那一颗：去图书馆页底部那一格「预约」（现在那个全部座位预约的界面）
        assertEquals("更多", LibText.BOOK_SEAT_MORE)
        assertTrue(LibText.BOOK_SEAT_MORE_NOTE, LibText.BOOK_SEAT_MORE_NOTE.contains("预约"))
        assertTrue(LibText.BOOK_SEAT_MORE_NOTE, LibText.BOOK_SEAT_MORE_NOTE.contains("图书馆页"))
    }

    // ------------------------------------------------------------ 按书所在的书库约（这一批）

    /**
     * 三句「先在哪儿找」的说法：**认得出／认不出／认出了但对不上**要各说各的，
     * 而且都要把真正的行为说出来（用户 2026-10-17 的原话是「先在六楼东书库那一片找，
     * 找不到再往别的区域找」）。
     */
    @Test
    fun `按书库优先那三句说明各说各的`() {
        val prefer = LibText.bookSeatPreferNote("6楼东书库那一片")
        assertTrue(prefer, prefer.contains("先在"))
        assertTrue(prefer, prefer.contains("6楼东书库那一片"))
        // 「找不到再去别处」这半句必须在（不然用户以为只在那一处找）
        assertTrue(prefer, prefer.contains("再往别的区域找"))
        // **不许把「那一片」说两遍**：短称呼自己已经带了这三个字，模板里再来一遍就成了
        // 「先在 6楼东书库那一片 那一片找」（自查时真拼出来过）
        assertFalse("「那一片」说两遍：$prefer", prefer.contains("那一片 那一片"))
        assertEquals(1, prefer.split("那一片").size - 1)
        // 短称呼：前一段是层号，后一段才是书库（`六楼东书库` 不能写成「6楼、东、东书库」那一串）
        assertEquals("6楼东书库那一片", LibText.bookSeatShortPlace(SeatDraw.place("总馆 - X62 六楼东书库")))
        assertEquals("6楼那一片", LibText.bookSeatShortPlace(SeatDraw.place("六楼")))
        assertEquals("东书库那一片", LibText.bookSeatShortPlace(SeatDraw.place("东书库")))
        // 认不出：如实说认不出，**不许**说成「按你书所在的书库找」
        val noPlace = LibText.bookSeatNoPlaceNote()
        assertTrue(noPlace, noPlace.contains("看不出"))
        assertTrue(noPlace, noPlace.contains("不挑区域"))
        assertEquals("书所在的那一片", LibText.bookSeatShortPlace(SeatDraw.NO_PLACE))
        // 认出了却一处都对不上：把真会去问的那几处点出来
        val noMatch = LibText.bookSeatNoMatchNote("6楼东书库那一片", listOf("五层中区", "三层东书库北区"))
        assertTrue(noMatch, noMatch.contains("6楼东书库那一片"))
        assertTrue(noMatch, noMatch.contains("五层中区"))
        assertTrue(noMatch, noMatch.contains("三层东书库北区"))
        assertFalse("三句不许串味：$noMatch", noMatch.contains("不挑区域"))
        // 一处都写不出来时只回前半句，不许留一个空着的半截
        val bare = LibText.bookSeatNoMatchNote("6楼东书库那一片", emptyList())
        assertTrue(bare, bare.contains("6楼东书库那一片"))
        assertFalse("不许出现「会先问这几处。」这种空半截：$bare", bare.contains("会先问这几处"))
    }

    /**
     * 嵩山路那一段（用户 2026-10-17 的原话是「嵩山路的书全部增加暂不支持预约功能」）。
     *
     * 四件事都要说出来：在哪个校区、那一片平台没开放、所以这里不支持、**还有「更多」可走**
     * 与「不会提交任何请求」。这一段是如实说（那一片 `isOpen=0`、座位图回 `code 1111`），
     * 不是免责话。
     */
    @Test
    fun `嵩山路那一段如实说不支持并留一颗更多`() {
        assertTrue(LibText.BOOK_SEAT_SONGSHAN, LibText.BOOK_SEAT_SONGSHAN.contains("嵩山路校区"))
        assertTrue(LibText.BOOK_SEAT_SONGSHAN, LibText.BOOK_SEAT_SONGSHAN.contains("没开放"))
        assertTrue(LibText.BOOK_SEAT_SONGSHAN, LibText.BOOK_SEAT_SONGSHAN.contains("不支持"))
        // 「更多」那颗按钮留着：用户还能自己去「预约」那一格（这一段里必须点出它的名字）
        assertTrue(LibText.BOOK_SEAT_SONGSHAN, LibText.BOOK_SEAT_SONGSHAN.contains(LibText.BOOK_SEAT_MORE))
        assertTrue(LibText.BOOK_SEAT_SONGSHAN, LibText.BOOK_SEAT_SONGSHAN.contains("预约"))
        // 一次请求都不发这件事也要说（用户会关心「那它到底发了没有」）
        assertTrue(LibText.BOOK_SEAT_SONGSHAN, LibText.BOOK_SEAT_SONGSHAN.contains("任何请求"))
    }

    @Test
    fun `约上之后指路我的那一格`() {
        val withReminder = LibText.bookSeatDone("五层中区 01桌 B座", 1)
        assertTrue(withReminder, withReminder.contains("五层中区 01桌 B座"))
        assertTrue(withReminder, withReminder.contains("我的"))
        assertTrue(withReminder, withReminder.contains("提前叫你一声"))
        // 签到那半句与座位那一格是同一句（复用 afterSeat，不另写一套说法）
        assertTrue(withReminder, withReminder.contains("云上工大"))
        // **一条提醒都没排上时不许说「会提前叫你一声」**（那是一条假承诺）
        val none = LibText.bookSeatDone("五层中区 01桌 B座", 0)
        assertFalse(none, none.contains("提前叫你一声"))
        assertTrue(none, none.contains("我的"))
        // 座位名读不出来时照实说「这个座位」，不编一个名字
        val blank = LibText.bookSeatDone("", 0)
        assertTrue(blank, blank.contains("这个座位"))
    }

    @Test
    fun `选中提交那一句把座位与时段都说出来`() {
        val line = LibText.bookSeatPicked("五层中区 01桌 B座", "五层中区", "2026-10-16 16:17", "2026-10-16 18:17")
        assertTrue(line, line.contains("五层中区 01桌 B座"))
        assertTrue(line, line.contains("五层中区"))
        assertTrue(line, line.contains("16:17"))
        assertTrue(line, line.contains("18:17"))
        // 区域名认不出时只省掉那个括号，句子照样成立
        val noRegion = LibText.bookSeatPicked("五层中区 01桌 B座", "", "2026-10-16 16:17", "2026-10-16 18:17")
        assertFalse(noRegion, noRegion.contains("（）"))
    }

    @Test
    fun `约多久与画几个区域都说出具体数`() {
        // 时长取预约页的默认档（2 小时 = 120 分钟），说的就是真会用的那个数
        assertTrue(LibText.bookSeatHours(2), LibText.bookSeatHours(2).contains("2 小时"))
        assertTrue(LibText.bookSeatHours(0), LibText.bookSeatHours(0).contains("1 小时"))
        assertTrue(LibText.bookSeatGridNote(4), LibText.bookSeatGridNote(4).contains("4 个区域"))
        // 三种「什么都没提交」各有各的说法，不许混成一句
        val lines = listOf(
            LibText.BOOK_SEAT_NO_SEAT,
            LibText.BOOK_SEAT_NO_WINDOW,
            LibText.BOOK_SEAT_NO_REGION
        )
        for (line in lines) assertTrue(line, line.contains("什么都没提交"))
        assertEquals(lines.size, lines.toSet().size)
    }

    // ------------------------------------------------------------ 预约页那颗「随机」

    /**
     * 「随机」那一组的逐句钉子（用户 2026-10-16 点名要的那颗圆按钮）。
     *
     * 三件事必须钉住：**「从下到上」要写出来**（不说清用户会以为是从全馆所有座位里抽签）、
     * **「没有座位」与「座位图没取到」是两句话**（后者我们并不知道有没有空位）、
     * 以及时长那一句说的是上界（档位取这一页现成的那一份）。
     */
    @Test
    fun `随机那几句把从下到上与没有空位都说清楚`() {
        // 「从下到上」是用户点名的口径：低楼层先找
        assertTrue(LibText.RANDOM_ORDER_NOTE, LibText.RANDOM_ORDER_NOTE.contains("从下到上"))
        assertTrue(LibText.RANDOM_ORDER_NOTE, LibText.RANDOM_ORDER_NOTE.contains("低楼层"))
        // 连座档位拨到 2/3/4 时随机也只约一个 —— 这件事不许闷着不说
        assertTrue(LibText.RANDOM_ORDER_NOTE, LibText.RANDOM_ORDER_NOTE.contains("只约一个座位"))
        // 时长说明说的是上界（不超过闭馆时间），档位本身取「约多久」那一块现成的
        assertTrue(LibText.RANDOM_HOURS_NOTE, LibText.RANDOM_HOURS_NOTE.contains("闭馆"))
        assertTrue(LibText.RANDOM_HOURS_NOTE, LibText.RANDOM_HOURS_NOTE.contains("约多久"))
        // 「一个都没有」不是失败：不许带失败的字眼
        assertEquals("现在没有可约的座位", LibText.RANDOM_NO_SEAT)
        assertFalse(LibText.RANDOM_NO_SEAT, LibText.RANDOM_NO_SEAT.contains("失败"))
        // 座位图没取到是另一句话（那时有没有空位我们并不知道），两句不许混成一句
        assertFalse(
            "两句不许混：${LibText.RANDOM_SEAT_UNREAD}",
            LibText.RANDOM_SEAT_UNREAD == LibText.RANDOM_NO_SEAT
        )
        assertTrue(LibText.RANDOM_SEAT_UNREAD, LibText.RANDOM_SEAT_UNREAD.contains("不知道"))
    }

    @Test
    fun `随机约上之后说清座位时段与去哪儿签到`() {
        val line = LibText.randomDone(
            "五层中区 01桌 B座", "五层中区", "2026-10-16 16:17", "2026-10-16 18:17", "成功", 1
        )
        assertTrue(line, line.contains("五层中区 01桌 B座"))
        assertTrue(line, line.contains("五层中区"))
        assertTrue(line, line.contains("16:17"))
        assertTrue(line, line.contains("18:17"))
        // 平台那句照抄（它是平台自己的说法）
        assertTrue(line, line.contains("成功"))
        // 去哪儿签到看这条预约 —— 与手动约座位同一句（复用 bookSeatDone，不另写一套）
        assertTrue(line, line.contains("我的"))
        assertTrue(line, line.contains("云上工大"))
        assertTrue(line, line.contains("提前叫你一声"))
        // **一条提醒都没排上时不许说「会提前叫你一声」**（那是一条假承诺）
        val none = LibText.randomDone(
            "五层中区 01桌 B座", "五层中区", "2026-10-16 16:17", "2026-10-16 18:17", "", 0
        )
        assertFalse(none, none.contains("提前叫你一声"))
        assertTrue(none, none.contains("我的"))
        // 平台什么都没说时不出现一对空引号
        assertFalse(none, none.contains("「」"))
        // 座位名与区域名都读不出来时照实说「这个座位」，也不留一对空括号
        val blank = LibText.randomDone("", "", "2026-10-16 16:17", "2026-10-16 18:17", "", 0)
        assertTrue(blank, blank.contains("这个座位"))
        assertFalse(blank, blank.contains("（）"))
    }

    // ------------------------------------------------------------ 全局规矩

    /**
     * 全局钉子：写给字段行/说明句的话术里不许出现冒号。
     *
     * 详情页按「：」把一行切成栏目名与值，说明句带冒号会被渲染成一个假栏目
     * （工程里早先真出过这一幕），所以这里把 [LibText] 里所有**说明句**的输出
     * 逐条摆出来，既查全角「：」也查半角「:」。
     *
     * 有意不进这一组的三类（都不是字段行，已单独看过）：
     *  · [LibText.windowText] / [LibText.lengthText] —— 返回值本身就是
     *    「16:30」这种时间，半角冒号是时间的一部分，去不掉（只保证没有全角「：」）；
     *  · [LibText.confirmSeat] / [LibText.remindBoth] —— 弹窗文案，里面有「时间：」
     *    「提醒：」这种带标签的行（`LibText.kt`），它只进 AlertDialog 的正文，不当字段行渲染；
     *  · [LibText.bookSeatPicked] —— 它把 [LibText.windowText] 的时段整段嵌进句子里
     *    （「时间 2026-10-16 16:17 → 18:17」），所以与时段行一样只查全角「：」。
     */
    @Test
    fun `服务器没配中文说明时把它的错误码照实说出来`() {
        // 实测原话（addbooking 被拒时服务器真回了这一串）
        val raw = "No message found under code 'seat.10042' for locale ''"
        val said = LibText.serverSaid(raw)
        assertTrue("要带上它的错误码：$said", said.contains("seat.10042"))
        assertFalse("不许把英文 i18n 兜底串原样端给用户：$said", said.contains("No message found"))
        // 服务器自己说了人话，就一个字不改地用它的话
        assertEquals("该座位已被预约", LibText.serverSaid("该座位已被预约"))
        // 服务器什么都没说：也不许编一个「操作完成」出来
        val blank = LibText.serverSaid("   ")
        assertTrue("要如实说它没写原因：$blank", blank.contains("没写原因"))
        assertFalse("不许说成做完了：$blank", blank.contains("操作完成") || blank.contains("成功"))
    }

    @Test
    fun `说明句里不许出现冒号`() {
        val lines = mutableListOf<String>()
        // 检索结果
        lines += LibText.totalLine(page(1884, 2560, 3))
        lines += LibText.totalLine(page(15215, 15215, 20))
        lines += LibText.totalLine(page(0, 0, 0))
        // 趋势
        lines += LibText.trendLine(listOf("2025-11" to 0, "2025-12" to 2, "2026-01" to 1))
        lines += LibText.trendLine(listOf("2025-11" to 0, "2025-12" to 0))
        lines += LibText.trendLine(emptyList())
        // 馆藏
        lines += LibText.holdingLine(holding())
        lines += LibText.holdingLine(
            holding(callNo = "", tempLocation = "", location = "", status = "", itemsAvailable = 0, itemsCount = 0)
        )
        lines += LibText.holdingLine(holding(status = "借出", itemsAvailable = 0, itemsCount = 3))
        // 座位
        lines += LibText.seatLine(seat(can = true))
        lines += LibText.seatLine(seat(can = false))
        lines += LibText.seatLine(seat(name = "散座 B", short = "B"))
        lines += LibText.seatState(seat(can = true))
        lines += LibText.seatState(seat(can = false))
        lines += LibText.blockLine(SeatPick.Block("03桌", listOf(seat(name = "03桌 A座", short = "A"))))
        lines += LibText.blockLine(SeatPick.Block("", listOf(seat(name = "03桌 A座", short = "A"))))
        // 空间
        lines += LibText.roomLine(room())
        lines += LibText.roomLine(
            SeatJson.Room(id = 3, name = "", area = "", size = "", building = "", layer = "", status = "", usedBy = "", courseTimes = emptyList())
        )
        lines += LibText.roomState("0")
        lines += LibText.roomState("1")
        lines += LibText.roomState("")
        lines += LibText.roomState("2")
        lines += LibText.roomSubLine(room(status = "1").copy(usedBy = "计算机学院"))
        // 下面这些**值里天然带半角冒号**，与 windowText / lengthText 同类，只查全角：
        // 时段行（「08:10–08:55」是时间的一部分）、以及照抄图书馆原话的 requestBlocked
        // （`META-403254: 系统未开通预约服务` 那个冒号是它自己的原文）
        val timeLines = mutableListOf<String>()
        timeLines += LibText.roomSubLine(
            room().copy(courseTimes = listOf(SeatJson.CourseTime("第一节", "08:10", "08:55", "4")))
        )
        timeLines += LibText.requestBlocked("总馆 - X62 六楼东书库", "META-403254: 系统未开通预约服务")
        // 统一话术
        lines += LibText.needLogin("委托预约")
        lines += LibText.needLogin("约座位")
        lines += LibText.confirmBook("高等数学.上册", "总馆 - X62 六楼东书库")
        lines += LibText.confirmBook("高等数学.上册", "")
        lines += LibText.afterBook("总馆 - X62 六楼东书库")
        lines += LibText.afterBook("")
        lines += LibText.afterSeat("座位", "三层东书库南区 03桌 B座")
        lines += LibText.afterSeat("研讨间", "7F东研讨间")
        lines += LibText.confirmRoom("7F东研讨间")
        lines += LibText.serverSaid("No message found under code 'seat.10042' for locale ''")
        lines += LibText.serverSaid("")
        lines += LibText.needLibLogin("委托预约")
        lines += LibText.requestBlocked("总馆", "")
        // 从一本书去约座位那一个弹窗（用户 2026-10-16）：说明句与结果句都不许带冒号
        lines += LibText.bookSeatWhere("高等数学.上册", holding(tempLocation = ""))
        lines += LibText.bookSeatWhere("高等数学.上册", null)
        lines += LibText.bookSeatWhere("", holding(callNo = "", tempLocation = "", location = "", status = ""))
        lines += LibText.bookSeatDone("五层中区 01桌 B座", 1)
        lines += LibText.bookSeatDone("五层中区 01桌 B座", 0)
        lines += LibText.bookSeatDone("", 0)
        lines += LibText.bookSeatHours(2)
        lines += LibText.bookSeatGridNote(SeatFilter.MAX_MERGE_REGIONS)
        lines += LibText.BOOK_SEAT_HONEST
        lines += LibText.BOOK_SEAT_PATHS
        lines += LibText.BOOK_SEAT_RANDOM_NOTE
        lines += LibText.BOOK_SEAT_MANUAL_NOTE
        lines += LibText.BOOK_SEAT_NO_SEAT
        lines += LibText.BOOK_SEAT_NO_WINDOW
        lines += LibText.BOOK_SEAT_NO_REGION
        lines += LibText.BOOK_SEAT_REJECTED
        // 按书所在的书库约（用户 2026-10-17）：三句「先在哪儿找」、短称呼、「更多」那两句、
        // 嵩山路那一段，全都不许带冒号（它们都会进弹窗正文）
        lines += LibText.bookSeatPreferNote("6楼东书库那一片")
        lines += LibText.bookSeatNoPlaceNote()
        lines += LibText.bookSeatNoMatchNote("6楼东书库那一片", listOf("六层东书库北区", "五层中区"))
        lines += LibText.bookSeatNoMatchNote("6楼东书库那一片", emptyList())
        lines += LibText.bookSeatShortPlace(SeatDraw.place("总馆 - X62 六楼东书库"))
        lines += LibText.bookSeatShortPlace(SeatDraw.NO_PLACE)
        lines += LibText.BOOK_SEAT_MORE
        lines += LibText.BOOK_SEAT_MORE_NOTE
        lines += LibText.BOOK_SEAT_SONGSHAN
        // 预约页那颗「随机」圆按钮（用户 2026-10-16）：时长说明、从下到上、两句结果都不许带冒号
        lines += LibText.RANDOM_HOURS_NOTE
        lines += LibText.RANDOM_ORDER_NOTE
        lines += LibText.RANDOM_NO_SEAT
        lines += LibText.RANDOM_SEAT_UNREAD
        // 「正在提交…」那一句里带着时段（半角冒号是时间的一部分），与 windowText 同类
        timeLines += LibText.bookSeatPicked("五层中区 01桌 B座", "五层中区", "2026-10-16 16:17", "2026-10-16 18:17")
        // 「随机」约上那句同样嵌着时段（半角冒号是时间的一部分），与 windowText 同类；
        // 它的其余几句（时长说明、从下到上、两句结果）都在上面那组 lines 里逐条查冒号
        timeLines += LibText.randomDone(
            "五层中区 01桌 B座", "五层中区", "2026-10-16 16:17", "2026-10-16 18:17", "成功", 1
        )

        for (line in lines) {
            assertFalse("说明句里不许有全角冒号：$line", line.contains("："))
            assertFalse("说明句里不许有半角冒号：$line", line.contains(":"))
        }
        // 值里天然带半角冒号（时间）的那些行：只查全角
        for (line in timeLines) {
            assertTrue("时段行必须写出来：$line", line.isNotBlank())
            assertFalse("说明句里不许有全角冒号：$line", line.contains("："))
        }
    }
}
