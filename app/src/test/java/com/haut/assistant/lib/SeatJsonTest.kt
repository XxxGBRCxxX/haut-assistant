package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 智慧空间平台回包的读法（离线，夹具照 `_work/lib/seat_sample.json`、
 * `seat_layout.json`、`seat_hit.json` 的字段名与形状抄，去掉 null 与无关字段）。
 *
 * 这套接口是 RuoYi 生成的，**同一个平台里三种外壳**：
 * `{rows:[…]}`（空间那一半）、`{data:[…]}`（规则、区划树）、
 * `{data:{list:[…]}}`（分页那种再往里一层），座位那一半还用 `builderInfo` /
 * `layerList` / `regionList` / `seatList` / `timeList` 这种名字当壳。
 *
 * 三个必须钉住的实测结论：
 * 1. `regionList` 里 `can` 是**布尔**，`cannum` / `num` 才是数字 ——
 *    早先把它当数字读，结果一个区域都挑不出来；
 * 2. 能约与否只看 `isCan`，**不是** `seatStatus`（`seat_hit.json` 里那 4 个可约座位的
 *    `seatStatus` 全是 `2`）；
 * 3. 认不出时回 **null**（「平台这次没给数据」），**不许拿空表冒充「没有」**；
 *    真回空数组才是空表。
 */
class SeatJsonTest {

    // ------------------------------------------------------------ 真样本形状的夹具

    /** `_work/lib/seat_sample.json:2-46` 的 `building.builderInfo` */
    private val buildingReal =
        """{"msg":"成功","code":200,"builderInfo":[{"id":1,"buildingNo":"001","buildingName":"莲花街图书馆"},{"id":2,"buildingNo":"002","buildingName":"东区图书馆"}]}"""

    /** `_work/lib/seat_sample.json:294-319` 的 `layer.layerList` 第一项 */
    private val layerReal =
        """{"msg":"成功","code":200,"layerList":[{"id":3,"layerNo":"003","layerName":"莲花街图书馆三层","buildingName":"莲花街图书馆","buildingId":1,"isOpen":1}]}"""

    /** `_work/lib/seat_sample.json:476-518` 的 `region.regionList` 第一项 */
    private val regionReal =
        """{"msg":"成功","code":200,"regionList":[{"id":7,"buildingLayerId":3,"isOpen":1,"regionName":"三层东书库北区","openDate":"07:30","closeDate":"22:00","isContinuity":0,"openTimeStr":"[07:30-22:00]","can":true,"cannum":66,"num":66}]}"""

    /** `_work/lib/seat_layout.json:4-42` 的 `layout` + `:45-78`、`:79-…` 的两个座位 */
    private val layoutReal =
        """{"msg":"成功","layout":{"id":7,"buildingLayerId":3,"regionName":"三层东书库北区","can":true,"cannum":null,"num":null},"code":200,"seatList":[{"id":201,"seatName":"三层东书库北区 01桌 A座","seatShortName":"A","regionName":"三层东书库北区","buildingLayerId":3,"buildingLayerRegionId":7,"seatStatus":"1","isCan":0},{"id":212,"seatName":"三层东书库北区 01桌 B座","seatShortName":"B","regionName":"三层东书库北区","buildingLayerId":3,"buildingLayerRegionId":7,"seatStatus":"1","isCan":1}]}"""

    /** `_work/lib/seat_hit.json:94-217` 的 `query.seatList`：4 个 `isCan=1`、`seatStatus` 全是 2 */
    private val hitReal =
        """{"msg":"成功","code":200,"layout":{"id":8,"buildingLayerId":3,"regionName":"三层东书库南区"},"seatList":[{"id":278,"seatName":"三层东书库南区 03桌 B座","seatShortName":"B","regionName":"三层东书库南区","buildingLayerId":3,"buildingLayerRegionId":8,"seatStatus":"2","isCan":1},{"id":292,"seatName":"三层东书库南区 03桌 D座","seatShortName":"D","regionName":"三层东书库南区","buildingLayerId":3,"buildingLayerRegionId":8,"seatStatus":"2","isCan":1},{"id":328,"seatName":"三层东书库南区 06桌 I座","seatShortName":"I","regionName":"三层东书库南区","buildingLayerId":3,"buildingLayerRegionId":8,"seatStatus":"2","isCan":1},{"id":288,"seatName":"三层东书库南区 07桌 D座","seatShortName":"D","regionName":"三层东书库南区","buildingLayerId":3,"buildingLayerRegionId":8,"seatStatus":"2","isCan":1}]}"""

    /** `_work/lib/seat_sample.json:3824-3832` 的 `defaultTime` */
    private val defaultTimeReal =
        """{"msg":"成功","code":200,"isCanSetTime":"0","endDate":"2026-10-15 22:00:00","startTime":"16:17","endTime":"22:00","startDate":"2026-10-15 16:17:00"}"""

    /** `_work/lib/seat_sample.json:3833-…` 的 `time.timeList`（实测 7:00…22:00 共 16 条） */
    private val timeReal =
        """{"msg":"成功","code":200,"timeList":[{"time":"7:00"},{"time":"8:00"},{"time":"22:00"}]}"""

    /** `_work/lib/seat_sample.json:3887-3905` 的 `rule.data` */
    private val ruleReal =
        """{"msg":"成功","code":200,"data":[{"id":1,"content":"每个学生一个时间段只能预约一个座位。"},{"id":2,"content":"预约后请按时签到。"}]}"""

    /** `_work/lib/seat_sample.json:5404-5520` 的 `/api/haizhiscreen/room/list`（`rows` 壳） */
    private val roomReal =
        """{"total":11,"rows":[{"recId":57,"roomStatus":"1","roomName":"7F东研讨间","roomArea":"12平方米","roomSize":"6人","buildingName":"莲花街图书馆","layerName":"七层","courseTimeInfo":[{"recId":1,"summerStart":"08:00","winterStart":"08:10","winterEnd":"08:55","courseSequence":"第一节","isCan":4,"start":"08:10","end":"08:55"}]}],"code":200,"msg":"查询成功"}"""

    /** `_work/lib/seat_sample.json:7799-7804` 的 `roomStat`（顶层没有 data 壳） */
    private val roomStatReal = """{"msg":"成功","all":11,"booking":7,"code":200}"""

    // ------------------------------------------------------------ 列表的三种外壳

    @Test
    fun `具名壳的列表都能取出来`() {
        val bs = SeatJson.buildings(buildingReal)!!
        assertEquals(2, bs.size)
        assertEquals(1, bs[0].id)
        assertEquals("莲花街图书馆", bs[0].name)
        assertEquals("东区图书馆", bs[1].name)

        val ls = SeatJson.layers(layerReal)!!
        assertEquals(1, ls.size)
        assertEquals(3, ls[0].id)
        assertEquals("莲花街图书馆三层", ls[0].name)
        assertEquals(1, ls[0].buildingId)
        assertTrue(ls[0].isOpen)

        // 座位那一半的四个壳
        assertEquals("三层东书库北区", SeatJson.regions(regionReal)!![0].name)
        assertEquals(2, SeatJson.seats(layoutReal)!!.seats.size)
        assertEquals(3, SeatJson.hours(timeReal)!!.size)
        assertEquals(2, SeatJson.rules(ruleReal)!!.size)
        assertEquals(1, SeatJson.rooms(roomReal)!!.size)
    }

    @Test
    fun `data 数组与 rows 数组都能当外壳`() {
        val viaData = """{"code":200,"msg":"成功","data":[{"id":9,"buildingName":"东区图书馆"}]}"""
        assertEquals("东区图书馆", SeatJson.buildings(viaData)!![0].name)
        val viaRows = """{"code":200,"msg":"成功","rows":[{"id":9,"buildingName":"东区图书馆"}]}"""
        assertEquals("东区图书馆", SeatJson.buildings(viaRows)!![0].name)
    }

    @Test
    fun `分页那种再往里一层也认`() {
        // RuoYi 的分页有时是 {data:{list:[…]}}；list / rows / data / records 都要认
        for (k in listOf("list", "rows", "data", "records")) {
            // 键名要用引号包住（原来这里是拼未加引号的 k，拼出来的不是 JSON，
            // 于是第一条就回 null —— 那是测试自己拼坏了，不是实现不认）
            val t = """{"code":200,"msg":"成功","data":{"total":1,"$k":[{"id":9,"buildingName":"东区图书馆"}]}}"""
            val bs = SeatJson.buildings(t)
            assertNotNull("$k 这一层没认出来", bs)
            assertEquals("$k 这一层没认出来", "东区图书馆", bs!![0].name)
        }
        // 真样本那种「有 total 有 rows」的形状
        val paged = """{"code":200,"msg":"查询成功","total":11,"rows":[{"recId":57,"roomName":"7F东研讨间"}]}"""
        assertEquals("7F东研讨间", SeatJson.rooms(paged)!![0].name)
    }

    @Test
    fun `不是 JSON 与错误码都回 null`() {
        assertNull(SeatJson.buildings("不是 JSON"))
        assertNull(SeatJson.buildings(""))
        assertNull(SeatJson.regions("""{"code":200,"msg":"成功"}"""))
        assertNull(SeatJson.rooms("""{"code":200,"msg":"成功"}"""))
        assertNull(SeatJson.seats("""{"code":200,"msg":"成功","layout":{"regionName":"三层东书库北区"}}"""))
        // 登录过期那种：带着 rows 也不许当成数据
        assertNull(
            SeatJson.rooms(
                """{"code":401,"msg":"登录状态已过期","rows":[{"recId":57,"roomName":"7F东研讨间"}]}"""
            )
        )
        assertNull(SeatJson.roomStat("""{"code":200,"msg":"成功"}"""))
        assertNull(SeatJson.roomStat("不是 JSON"))
        // 平台状态码与提示语
        assertEquals(401, SeatJson.code("""{"code":401,"msg":"登录状态已过期"}"""))
        assertEquals(-1, SeatJson.code("不是 JSON"))
        assertEquals("登录状态已过期", SeatJson.message("""{"code":401,"msg":"登录状态已过期"}"""))
        assertEquals("", SeatJson.message("不是 JSON"))
    }

    @Test
    fun `空数组回空表而 null 才表示没认出来`() {
        val emptyRooms = SeatJson.rooms("""{"code":200,"msg":"成功","rows":[]}""")
        assertNotNull(emptyRooms)
        assertEquals(0, emptyRooms!!.size)

        // 座位图有 layout 有 seatList（只是今天没有可选座位），照样是「查到了」
        val noSeat = SeatJson.seats(
            """{"msg":"成功","code":200,"layout":{"regionName":"三层东书库北区"},"seatList":[]}"""
        )
        assertNotNull(noSeat)
        assertEquals(0, noSeat!!.seats.size)
        assertEquals("三层东书库北区", noSeat.regionName)

        assertEquals(0, SeatJson.regions("""{"code":200,"regionList":[]}""")!!.size)
        assertEquals(0, SeatJson.bookings("""{"code":200,"rows":[]}""")!!.size)

        // 数组里混着非对象，直接跳过、不许崩
        val mixed = SeatJson.buildings(
            """{"code":200,"builderInfo":[1,"东区图书馆",{"id":3,"buildingName":"东区图书馆"}]}"""
        )
        assertEquals(1, mixed!!.size)
        assertEquals(3, mixed[0].id)
    }

    // ------------------------------------------------------------ 建筑 / 楼层 / 区域

    @Test
    fun `馆名能落在 remark 与 name 上`() {
        val t = """{"code":200,"builderInfo":[{"id":1,"remark":"莲花街图书馆"},{"id":2,"name":"东区图书馆"},{"id":3,"buildingName":""}]}"""
        val bs = SeatJson.buildings(t)!!
        // 名字是空串的那条丢掉，不许当成一个没名字的馆
        assertEquals(2, bs.size)
        assertEquals(listOf("莲花街图书馆", "东区图书馆"), bs.map { it.name })
        // buildinglayer 那一半的壳叫 build
        assertEquals("莲花街图书馆", SeatJson.buildings("""{"code":200,"build":[{"id":1,"buildingName":"莲花街图书馆"}]}""")!![0].name)
    }

    @Test
    fun `楼层的 isOpen 只认 0 是关门`() {
        val t = """{"code":200,"layerList":[{"id":3,"layerName":"三层","buildingId":1,"isOpen":1},{"id":4,"layerName":"四层","buildingId":1,"isOpen":"0"},{"id":5,"layerName":"五层","buildingId":1}]}"""
        val ls = SeatJson.layers(t)!!
        assertEquals(listOf(true, false, true), ls.map { it.isOpen })
        // 没有 layerName 的层丢掉
        assertEquals(0, SeatJson.layers("""{"code":200,"layerList":[{"id":9,"layerName":" "}]}""")!!.size)
    }

    @Test
    fun `Region 的 can 是布尔而 cannum 与 num 才是数字`() {
        val r = SeatJson.regions(regionReal)!![0]
        // can: true 是 JSON 布尔。早先把 can 当数字读 ⇒ 这里必然是 false ⇒ 一个区都挑不出来
        assertTrue(r.canBook)
        assertEquals(66, r.available)
        assertEquals(66, r.total)
        assertEquals("可约 66 / 66 个座位", r.countText)
        // 两个字段各归各的：cannum 是数字，can 是布尔，谁都不许顶替谁
        assertEquals(3, r.layerId)
        assertEquals(7, r.id)
    }

    @Test
    fun `可约标记与座位数互不顶替`() {
        // 座位图里的 layout 就是「can:true 而 cannum / num 是 null」这种形状
        val onlyCan = """{"code":200,"regionList":[{"id":7,"buildingLayerId":3,"regionName":"三层东书库北区","can":true,"cannum":null,"num":null}]}"""
        val a = SeatJson.regions(onlyCan)!![0]
        assertTrue(a.canBook)
        assertEquals(0, a.available)
        assertEquals(0, a.total)

        // 布尔 true、数字 1、字符串「1」都算能约；false 与 0 都不算
        val mix = """{"code":200,"regionList":[{"id":1,"regionName":"一号","can":1,"cannum":5,"num":9},{"id":2,"regionName":"二号","can":0,"cannum":5,"num":9},{"id":3,"regionName":"三号","can":"1","cannum":1,"num":9},{"id":4,"regionName":"四号","can":false,"cannum":1,"num":9}]}"""
        val ms = SeatJson.regions(mix)!!
        assertEquals(listOf(true, false, true, false), ms.map { it.canBook })
        // 不可约的那个区，座位数照样是 5 / 9
        assertEquals(5, ms[1].available)
        assertEquals(9, ms[1].total)
    }

    @Test
    fun `区域的开关时间与连座标记`() {
        val r = SeatJson.regions(regionReal)!![0]
        assertEquals("07:30", r.openTime)
        assertEquals("22:00", r.closeTime)
        assertFalse(r.continuity)
        val c = SeatJson.regions(
            """{"code":200,"regionList":[{"id":1,"regionName":"连座区","openDate":"08:30","closeDate":"22:00","isContinuity":1,"can":true,"cannum":0,"num":8}]}"""
        )!![0]
        assertTrue(c.continuity)
        assertEquals("08:30", c.openTime)
        assertEquals(0, c.available)
        assertEquals(8, c.total)
        assertEquals("可约 0 / 8 个座位", c.countText)
    }

    @Test
    fun `区域没有名字就丢掉`() {
        assertEquals(
            0,
            SeatJson.regions("""{"code":200,"regionList":[{"id":1,"regionName":"","cannum":1},{"id":2,"cannum":1}]}""")!!.size
        )
        // 名字还能落在 name 上，编号落在 recId 上
        val r = SeatJson.regions("""{"code":200,"regionList":[{"recId":31,"name":"备用区","can":true}]}""")!![0]
        assertEquals(31, r.id)
        assertEquals("备用区", r.name)
        assertEquals("", r.openTime)
        assertEquals("", r.closeTime)
    }

    // ------------------------------------------------------------ 座位

    @Test
    fun `座位图里的字段一个一个钉住`() {
        val l = SeatJson.seats(layoutReal)!!
        assertEquals("三层东书库北区", l.regionName)
        assertEquals(2, l.seats.size)
        val a = l.seats[0]
        assertEquals(201, a.id)
        assertEquals("三层东书库北区 01桌 A座", a.name)
        assertEquals("A", a.short)
        assertEquals("1", a.status)
        assertFalse(a.can)
        assertEquals(3, a.layerId)
        assertEquals(7, a.regionId)
        assertEquals("三层东书库北区", a.regionName)
        assertEquals("01桌", a.table)
        assertEquals(212, l.seats[1].id)
        assertTrue(l.seats[1].can)
    }

    @Test
    fun `能约只看 isCan 不看 seatStatus`() {
        // seat_hit.json 里那四个可约座位的 seatStatus 全是 2，isCan 才是 1
        val l = SeatJson.seats(hitReal)!!
        assertEquals(4, l.seats.size)
        assertTrue(l.seats.all { it.can })
        assertTrue(l.seats.all { it.status == "2" })
        assertEquals("三层东书库南区", l.regionName)
        assertEquals(
            listOf("03桌 B座", "03桌 D座", "06桌 I座", "07桌 D座"),
            l.seats.map { it.name.substringAfter(' ') }
        )
        assertEquals("I", l.seats[2].short)
        assertEquals(8, l.seats[0].regionId)
    }

    @Test
    fun `座位没写区域名才用座位图上的区域`() {
        val t = """{"code":200,"layout":{"regionName":"三层东书库南区"},"seatList":[{"id":1,"seatName":"三层东书库南区 01桌 A座"},{"id":2,"seatName":"三层东书库南区 01桌 B座","regionName":"三层东书库北区"}]}"""
        val l = SeatJson.seats(t)!!
        assertEquals("三层东书库南区", l.seats[0].regionName)
        assertEquals("三层东书库北区", l.seats[1].regionName)
        // 两头都没写就是空串，不许填一个像样的默认值
        val bare = SeatJson.seats("""{"code":200,"seatList":[{"id":3,"seatName":"散座 A座"}]}""")!!.seats[0]
        assertEquals("", bare.regionName)
        assertEquals("", bare.short)
        assertEquals("", bare.status)
        assertEquals("", bare.table)
        assertEquals(0, bare.regionId)
        assertFalse(bare.can)
    }

    @Test
    fun `座位图认不出时回 null`() {
        assertNull(SeatJson.seats("不是 JSON"))
        assertNull(SeatJson.seats(""))
        assertNull(SeatJson.seats("""{"code":500,"msg":"系统异常","seatList":[]}"""))
        assertNull(SeatJson.seats("""{"code":200,"msg":"成功","layout":{"regionName":"三层东书库北区"}}"""))
    }

    // ------------------------------------------------------------ 默认时间 / 整点表 / 规则

    @Test
    fun `默认可选时间的字段`() {
        val d = SeatJson.defaultTime(defaultTimeReal)!!
        assertFalse(d.canSetTime)
        assertEquals("16:17", d.startTime)
        assertEquals("22:00", d.endTime)
        assertEquals("2026-10-15 16:17:00", d.startDate)
        assertEquals("2026-10-15 22:00:00", d.endDate)
    }

    @Test
    fun `能不能自己改时间只认 1 与 true`() {
        // 没写 isCanSetTime：系统定时间，用户不能改
        assertFalse(SeatJson.defaultTime("""{"code":200,"startTime":"16:17","endTime":"22:00"}""")!!.canSetTime)
        // 数字 0 与字符串「0」都不算
        assertFalse(SeatJson.defaultTime("""{"code":200,"startTime":"16:17","endTime":"22:00","isCanSetTime":0}""")!!.canSetTime)
        assertFalse(SeatJson.defaultTime("""{"code":200,"startTime":"16:17","endTime":"22:00","isCanSetTime":"0"}""")!!.canSetTime)
        // 字符串「1」与布尔 true 都算
        assertTrue(SeatJson.defaultTime("""{"code":200,"startTime":"16:17","endTime":"22:00","isCanSetTime":"1"}""")!!.canSetTime)
        assertTrue(SeatJson.defaultTime("""{"code":200,"startTime":"16:17","endTime":"22:00","isCanSetTime":true}""")!!.canSetTime)
    }

    @Test
    fun `没有 startTime 就没有时间窗`() {
        assertNull(SeatJson.defaultTime("""{"code":200,"endTime":"22:00","isCanSetTime":"0"}"""))
        assertNull(SeatJson.defaultTime("""{"code":200,"startTime":"  ","endTime":"22:00"}"""))
        assertNull(SeatJson.defaultTime("""{"code":500,"msg":"系统异常","startTime":"16:17"}"""))
        assertNull(SeatJson.defaultTime("不是 JSON"))
        assertNull(SeatJson.defaultTime(""))
    }

    @Test
    fun `整点表与预约规则`() {
        assertEquals(listOf("7:00", "8:00", "22:00"), SeatJson.hours(timeReal))
        assertEquals(
            listOf("7:00", "8:00"),
            SeatJson.hours("""{"code":200,"timeList":[{"time":"7:00"},{"time":""},{"time":"8:00"}]}""")
        )
        assertEquals(
            listOf("每个学生一个时间段只能预约一个座位。", "预约后请按时签到。"),
            SeatJson.rules(ruleReal)
        )
        // 空 content 丢掉，不留一行空话
        assertEquals(
            listOf("一条"),
            SeatJson.rules("""{"code":200,"data":[{"content":"一条"},{"content":" "}]}""")
        )
    }

    // ------------------------------------------------------------ 研讨间

    @Test
    fun `研讨间的字段与规格句`() {
        val rs = SeatJson.rooms(roomReal)!!
        assertEquals(1, rs.size)
        val a = rs[0]
        assertEquals(57, a.id)
        assertEquals("7F东研讨间", a.name)
        assertEquals("12平方米", a.area)
        assertEquals("6人", a.size)
        assertEquals("莲花街图书馆", a.building)
        assertEquals("七层", a.layer)
        assertEquals("1", a.status)
        assertEquals("12平方米 · 6人", a.specText)
    }

    @Test
    fun `研讨间里的节次时段`() {
        val c = SeatJson.rooms(roomReal)!![0].courseTimes
        assertEquals(1, c.size)
        assertEquals("第一节", c[0].label)
        assertEquals("08:10", c[0].start)
        assertEquals("08:55", c[0].end)
        // isCan 是数字 4，读出来按文本来
        assertEquals("4", c[0].can)
        // 没有节次就是空表，不是 null
        assertEquals(
            0,
            SeatJson.rooms("""{"code":200,"rows":[{"recId":58,"roomName":"7F西研讨间","courseTimeInfo":[]}]}""")!![0].courseTimes.size
        )
        assertEquals(
            0,
            SeatJson.rooms("""{"code":200,"rows":[{"recId":59,"roomName":"8F研讨间"}]}""")!![0].courseTimes.size
        )
    }

    @Test
    fun `研讨间的编号能落在 id 与 roomId 上`() {
        val t = """{"code":200,"data":[{"id":61,"roomName":"甲间"},{"roomId":62,"roomName":"乙间"},{"roomName":""}]}"""
        val rs = SeatJson.rooms(t)!!
        assertEquals(listOf(61, 62), rs.map { it.id })
        assertEquals(listOf("甲间", "乙间"), rs.map { it.name })
        // 只有大小没有面积时规格句不留一个孤零零的分隔符
        assertEquals("6人", SeatJson.rooms("""{"code":200,"rows":[{"recId":63,"roomName":"丙间","roomSize":"6人"}]}""")!![0].specText)
    }

    @Test
    fun `空间统计只看顶层的 all 与 booking`() {
        val s = SeatJson.roomStat(roomStatReal)!!
        assertEquals(11, s.all)
        assertEquals(7, s.booking)
        assertEquals("共 11 间，今天已有 7 间被约", s.freeText)
        val only = SeatJson.roomStat("""{"code":200,"all":5}""")!!
        assertEquals(5, only.all)
        assertEquals(0, only.booking)
    }

    // ------------------------------------------------------------ 预约记录

    @Test
    fun `座位预约记录的字段`() {
        val t = """{"code":200,"msg":"查询成功","rows":[{"bookingId":"BK20261015001","seatName":"三层东书库南区 03桌 B座","regionName":"三层东书库南区","layerName":"莲花街图书馆三层","buildingName":"莲花街图书馆","startTime":"2026-10-15 16:30","endTime":"2026-10-15 18:00","bookingStatus":"1","status":"9","signInTime":"2026-10-15 16:31"}]}"""
        val b = SeatJson.bookings(t)!![0]
        assertEquals("BK20261015001", b.id)
        assertEquals("三层东书库南区 03桌 B座", b.what)
        assertEquals("三层东书库南区 · 莲花街图书馆三层 · 莲花街图书馆", b.where)
        assertEquals("2026-10-15 16:30", b.start)
        assertEquals("2026-10-15 18:00", b.end)
        // bookingStatus 排在 status 前面
        assertEquals("1", b.status)
        assertEquals("已预约", b.statusText)
        assertEquals("2026-10-15 16:31", b.signIn)
        assertFalse(b.isRoom)
        assertEquals("2026-10-15 16:30 → 2026-10-15 18:00", b.timeText)
    }

    @Test
    fun `空间预约记录只认 roomName`() {
        val t = """{"code":200,"msg":"查询成功","data":[{"recId":57,"roomName":"7F东研讨间","buildingName":"莲花街图书馆","starttime":"2026-10-15 09:00","endtime":"2026-10-15 11:00","status":"1000","signinTime":"2026-10-15 09:01"}]}"""
        val b = SeatJson.bookings(t)!![0]
        assertEquals("57", b.id)
        assertEquals("7F东研讨间", b.what)
        assertEquals("莲花街图书馆", b.where)
        assertEquals("2026-10-15 09:00", b.start)
        assertEquals("2026-10-15 11:00", b.end)
        assertEquals("1000", b.status)
        assertEquals("已签到", b.statusText)
        assertTrue(b.isRoom)
    }

    @Test
    fun `预约记录的几种壳`() {
        assertEquals(
            "A1",
            SeatJson.bookings("""{"code":200,"seatList":[{"bookingId":"A1","seatName":"三层东书库南区 03桌 B座","bookingStatus":"1"}]}""")!![0].id
        )
        assertEquals(
            "A2",
            SeatJson.bookings("""{"code":200,"bookingList":[{"bookingId":"A2","seatName":"三层东书库南区 03桌 B座","bookingStatus":"1"}]}""")!![0].id
        )
        assertEquals(
            "A3",
            SeatJson.bookings("""{"code":200,"data":{"list":[{"bookingId":"A3","roomName":"7F东研讨间","bookingStatus":"1"}]}}""")!![0].id
        )
    }

    @Test
    fun `预约状态码没见过就照实说没见过`() {
        fun b(status: String, start: String, end: String) = SeatJson.Booking(
            id = "1", what = "座位", where = "区域", start = start, end = end,
            status = status, signIn = "", isRoom = false
        )
        assertEquals("已预约", b("1", "", "").statusText)
        assertEquals("已签到", b("1000", "", "").statusText)
        assertEquals("已取消", b("5", "", "").statusText)
        // 2 / 3 / 4 是平台自己那套口径（**未逐个实证**）：这里钉的是与实现一致。
        // 真账号上平台还给了 descr 原话，那才是真正会显示给用户看的那句（见下面三条）。
        assertEquals("已签到", b("2", "", "").statusText)
        assertEquals("临时离开", b("3", "", "").statusText)
        assertEquals("用完了（正常签退）", b("6", "", "").statusText)
        assertEquals("状态没写", b("", "", "").statusText)
        assertEquals("状态码 7（还没见过这个状态）", b("7", "", "").statusText)
        // 平台自己写了说明就以它为准（真样本：5 写「用户取消预约」、6 写「正常签退」），
        // 连没见过的状态码也一样 —— 平台说的话比这里的表可靠
        assertEquals("正常签退", b("6", "", "").copy(descr = "正常签退").statusText)
        assertEquals("用户取消预约", b("5", "", "").copy(descr = "用户取消预约").statusText)
        assertEquals("平台自己写的状态", b("7", "", "").copy(descr = "平台自己写的状态").statusText)
        assertEquals("时间没写", b("1", "", "").timeText)
        assertEquals("时间没写", b("1", "  ", "  ").timeText)
        assertEquals("到 2026-10-15 18:00", b("1", "", "2026-10-15 18:00").timeText)
        assertEquals("2026-10-15 16:30", b("1", "2026-10-15 16:30", "").timeText)
    }

    @Test
    fun `预约记录认不出的字段留空`() {
        val b = SeatJson.bookings("""{"code":200,"rows":[{"id":7}]}""")!![0]
        assertEquals("7", b.id)
        assertEquals("", b.what)
        assertEquals("", b.where)
        assertEquals("", b.start)
        assertEquals("", b.end)
        assertEquals("", b.signIn)
        assertFalse(b.isRoom)
        assertEquals("状态没写", b.statusText)
        assertEquals("时间没写", b.timeText)
    }
}
