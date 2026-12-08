package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预约页多选筛选的算账（离线，纯逻辑）。
 *
 * ## 测试数据从哪来
 * 馆舍、层、区域的名字与 id 照 `_work/lib/seat_sample.json` 抄（真样本）：
 * 馆舍 `1 莲花街图书馆` / `2 东区图书馆`；层 id 3…10 是莲花街三层…十层，
 * 层 id 23 是东区图书馆二层（`isOpen=0`，`东阅览室` / `西阅览室` 就挂在它上面）；
 * 区域名是 `三层东书库北区`、`五层中区`、`十层西书库南区`、`东阅览室` 这一批。
 * **平台上没有「嵩山路」这个馆舍**（那是藏书区），这里也不造。
 *
 * 样本里真出现过的名字就那些，凑不满的地方（比如「只有南」「只有北」的名字）
 * 是**造出来的样本**，只用来把某一支钉住，不用来断言平台里到底有哪些区域。
 */
class SeatFilterTest {

    // ------------------------------------------------------------ 造数据

    /** 一个区域；没写的字段取实测里最常见的那份（07:30–22:00、能约、允许连座） */
    private fun region(id: Int, name: String, layerId: Int = 3, canBook: Boolean = true) =
        SeatJson.Region(
            id = id,
            layerId = layerId,
            name = name,
            openTime = "07:30",
            closeTime = "22:00",
            canBook = canBook,
            available = 66,
            total = 66,
            continuity = true
        )

    private fun layer(id: Int, name: String, buildingId: Int, isOpen: Boolean = true) =
        SeatJson.Layer(id = id, name = name, buildingId = buildingId, isOpen = isOpen)

    private fun seat(name: String, short: String, can: Boolean = true) = SeatJson.Seat(
        id = 1,
        name = name,
        short = short,
        status = "1",
        can = can,
        layerId = 5,
        regionId = 17,
        regionName = "五层中区"
    )

    /** 两个馆舍、五个层（10、11 行照真样本：东区那层 isOpen=0） */
    private val layers = listOf(
        layer(3, "莲花街图书馆三层", 1),
        layer(4, "莲花街图书馆四层", 1),
        layer(5, "莲花街图书馆五层", 1),
        layer(10, "莲花街图书馆十层", 1),
        layer(23, "东区图书馆二层", 2, isOpen = false)
    )

    /**
     * 区域表：三层五个、五层四个（其中 `五层东书库南区` 今天不能约）、十层四个、
     * 东区那两个阅览室挂在 23 层。顺序是**故意打乱的**（不按 id、也不按楼层），
     * 好钉住「pick 保持传入顺序」。
     */
    private fun regions(): List<SeatJson.Region> = listOf(
        region(7, "三层东书库北区", layerId = 3),
        region(8, "三层东书库南区", layerId = 3),
        region(9, "三层西书库北区", layerId = 3),
        region(10, "三层西书库南区", layerId = 3),
        region(46, "三层中区", layerId = 3),
        region(15, "五层东书库北区", layerId = 5),
        region(16, "五层东书库南区", layerId = 5, canBook = false),
        region(17, "五层中区", layerId = 5),
        region(18, "五层西书库北区", layerId = 5),
        region(36, "十层东书库北区", layerId = 10),
        region(37, "十层东书库南区", layerId = 10),
        region(38, "十层西书库北区", layerId = 10),
        region(39, "十层西书库南区", layerId = 10),
        region(102, "东阅览室", layerId = 23),
        region(103, "西阅览室", layerId = 23)
    )

    // ------------------------------------------------------------ 方位

    @Test
    fun `方位字就这五个`() {
        // 界面上的 chips 按这个顺序摆，summary 里也是这个顺序，只此一份
        assertEquals(listOf("东", "西", "南", "北", "中"), SeatFilter.DIRECTIONS)
    }

    @Test
    fun `方位从区域名里认`() {
        assertEquals(setOf("东"), SeatFilter.dirsOf("东阅览室"))
        assertEquals(setOf("西"), SeatFilter.dirsOf("西阅览室"))
        assertEquals(setOf("东", "南"), SeatFilter.dirsOf("三层东书库南区"))
        assertEquals(setOf("西", "北"), SeatFilter.dirsOf("十层西书库北区"))
        assertEquals(setOf("中"), SeatFilter.dirsOf("五层中区"))
    }

    @Test
    fun `一个名字里的两个方位都算`() {
        // `三层东书库北区` 同时是东和北：只勾「北」也该筛得出它
        val d = SeatFilter.dirsOf("三层东书库北区")
        assertEquals(setOf("东", "北"), d)
        assertTrue("东" in d)
        assertTrue("北" in d)
        assertFalse("南" in d)
        assertFalse("西" in d)
        assertFalse("中" in d)
    }

    @Test
    fun `认不出方位回空集`() {
        // 空串、只有楼层、馆名：一个方位字都没有 ⇒ 空集，不许瞎猜一个
        assertEquals(emptySet<String>(), SeatFilter.dirsOf(""))
        assertEquals(emptySet<String>(), SeatFilter.dirsOf("   "))
        assertEquals(emptySet<String>(), SeatFilter.dirsOf("三层"))
        assertEquals(emptySet<String>(), SeatFilter.dirsOf("莲花街图书馆"))
        // 只带「中」的名字也认得出「中」（不是「认不出」）
        assertEquals(setOf("中"), SeatFilter.dirsOf("五层中区"))
        // 只有南 / 只有北（造出来的名字，把这两支各自钉一下）
        assertEquals(setOf("南"), SeatFilter.dirsOf("五层南区"))
        assertEquals(setOf("北"), SeatFilter.dirsOf("九层北区"))
    }

    // ------------------------------------------------------------ 楼层

    @Test
    fun `楼层从名字里认`() {
        assertEquals(5, SeatFilter.floorOf("五层中区"))
        assertEquals(10, SeatFilter.floorOf("十层西书库南区"))
        assertEquals(1, SeatFilter.floorOf("一层东书库北区"))
        assertEquals(3, SeatFilter.floorOf("三层东书库北区"))
        assertEquals(9, SeatFilter.floorOf("九层西书库北区"))
        // 层名也是名字，一样认（summary 的馆名要从层名去掉这一截）
        assertEquals(5, SeatFilter.floorOf("莲花街图书馆五层"))
    }

    @Test
    fun `认不出楼层回 0`() {
        // 阅览室的名字里没有楼层 ⇒ 0（0 是「这个名字没写楼层」，别当成一层）
        assertEquals(0, SeatFilter.floorOf("东阅览室"))
        assertEquals(0, SeatFilter.floorOf("西阅览室"))
        assertEquals(0, SeatFilter.floorOf(""))
        assertEquals(0, SeatFilter.floorOf("莲花街图书馆"))
    }

    // ------------------------------------------------------------ 馆舍

    @Test
    fun `馆舍按 layerId 找 buildingId`() {
        assertEquals(1, SeatFilter.buildingOf(region(7, "三层东书库北区", layerId = 3), layers))
        assertEquals(1, SeatFilter.buildingOf(region(36, "十层东书库北区", layerId = 10), layers))
        // 东区那两个阅览室挂在 23 层，盖到东区头上
        assertEquals(2, SeatFilter.buildingOf(region(102, "东阅览室", layerId = 23), layers))
    }

    @Test
    fun `找不到那一层回 0`() {
        val r = region(7, "三层东书库北区", layerId = 3)
        assertEquals(0, SeatFilter.buildingOf(r, emptyList()))
        // 层表里没有 99 这一层：认不出，不猜成莲花街
        assertEquals(0, SeatFilter.buildingOf(region(9, "三层西书库北区", layerId = 99), layers))
    }

    // ------------------------------------------------------------ 条件

    @Test
    fun `touched 数得清选了几个维度`() {
        assertEquals(0, SeatFilter.Query().touched)
        assertTrue(SeatFilter.Query().isEmpty())
        assertEquals(1, SeatFilter.Query(buildings = setOf(1)).touched)
        assertEquals(2, SeatFilter.Query(buildings = setOf(1), dirs = setOf("东")).touched)
        assertEquals(
            3,
            SeatFilter.Query(buildings = setOf(1), layers = setOf(5), regions = setOf(17)).touched
        )
        assertEquals(4, SeatFilter.Query(setOf(1), setOf(5), setOf("东"), setOf(17)).touched)
        // want 不算一个维度：只拨了连座档位，标题还是「还没挑区域」
        val onlyWant = SeatFilter.Query(want = 3)
        assertEquals(0, onlyWant.touched)
        assertTrue(onlyWant.isEmpty())
    }

    // ------------------------------------------------------------ 筛区域

    @Test
    fun `一个维度都没选就全通过`() {
        val all = regions()
        assertEquals(all, SeatFilter.pick(all, layers, SeatFilter.Query()))
        assertEquals(15, SeatFilter.pick(all, layers, SeatFilter.Query()).size)
    }

    @Test
    fun `按馆舍筛`() {
        val all = regions()
        // 东区就那两个阅览室
        assertEquals(
            listOf("东阅览室", "西阅览室"),
            SeatFilter.pick(all, layers, SeatFilter.Query(buildings = setOf(2))).map { it.name }
        )
        val lianhua = SeatFilter.pick(all, layers, SeatFilter.Query(buildings = setOf(1)))
        assertEquals(13, lianhua.size)
        assertTrue(lianhua.all { it.layerId != 23 })
    }

    @Test
    fun `按楼层筛`() {
        val all = regions()
        val five = SeatFilter.pick(all, layers, SeatFilter.Query(layers = setOf(5)))
        assertEquals(listOf(15, 16, 17, 18), five.map { it.id })
        assertTrue(five.all { it.layerId == 5 })
        // 没有的层号：一个都不回
        assertEquals(0, SeatFilter.pick(all, layers, SeatFilter.Query(layers = setOf(99))).size)
    }

    @Test
    fun `按方位筛是交集不是相等`() {
        val all = regions()
        val north = SeatFilter.pick(all, layers, SeatFilter.Query(dirs = setOf("北")))
        assertEquals(listOf(7, 9, 15, 18, 36, 38), north.map { it.id })
        assertTrue(north.all { SeatFilter.dirsOf(it.name).contains("北") })
        // `三层东书库北区` 带着东也照样进（勾的是「带北」，不是「只有北」）
        assertTrue(north.any { it.name == "三层东书库北区" })
        // 一个方位字都没有的区域永远筛不出来
        assertTrue(north.none { it.name == "三层中区" })
    }

    @Test
    fun `按区域筛`() {
        val all = regions()
        assertEquals(
            listOf("五层中区"),
            SeatFilter.pick(all, layers, SeatFilter.Query(regions = setOf(17))).map { it.name }
        )
        // 挑了个列表里没有的 id：一个都不回（不拿别的顶上）
        assertEquals(0, SeatFilter.pick(all, layers, SeatFilter.Query(regions = setOf(999))).size)
        // 挑好几个：都在，顺序还是 all 的顺序（不是 set 的顺序）
        assertEquals(
            listOf(7, 17),
            SeatFilter.pick(all, layers, SeatFilter.Query(regions = setOf(17, 7))).map { it.id }
        )
    }

    @Test
    fun `多个维度之间是与`() {
        val all = regions()
        val hit = SeatFilter.pick(all, layers, SeatFilter.Query(buildings = setOf(1), layers = setOf(5)))
        assertEquals(listOf(15, 16, 17, 18), hit.map { it.id })
        // 东区没有 5 层：两个条件都要满足，于是空
        assertEquals(
            0,
            SeatFilter.pick(all, layers, SeatFilter.Query(buildings = setOf(2), layers = setOf(5))).size
        )
        // 三个维度一起：莲花街五层里带东的
        assertEquals(
            listOf(15, 16),
            SeatFilter.pick(
                all,
                layers,
                SeatFilter.Query(buildings = setOf(1), layers = setOf(5), dirs = setOf("东"))
            ).map { it.id }
        )
    }

    @Test
    fun `同一个维度多选是并集`() {
        val all = regions()
        // 楼层勾两个 = 两层都要
        val twoFloors = SeatFilter.pick(all, layers, SeatFilter.Query(layers = setOf(5, 10)))
        assertEquals(listOf(15, 16, 17, 18, 36, 37, 38, 39), twoFloors.map { it.id })
        // 方位勾两个 = 带东的或带北的都要（不是取交集）
        val dirs = SeatFilter.pick(all, layers, SeatFilter.Query(dirs = setOf("东", "北")))
        assertTrue(dirs.any { it.id == 7 })    // 东 + 北
        assertTrue(dirs.any { it.id == 16 })   // 只有东
        assertTrue(dirs.any { it.id == 9 })    // 只有北
        assertTrue(dirs.any { it.id == 102 })  // 东阅览室只有东，也进来
        assertFalse(dirs.any { it.id == 10 })  // 西 + 南：两个都没勾
        assertFalse(dirs.any { it.id == 103 }) // 西阅览室
        // 馆舍勾两个 = 两个馆都要
        assertEquals(15, SeatFilter.pick(all, layers, SeatFilter.Query(buildings = setOf(1, 2))).size)
    }

    @Test
    fun `pick 保持传入顺序`() {
        val all = regions().reversed()
        val picked = SeatFilter.pick(all, layers, SeatFilter.Query(layers = setOf(3)))
        // 传进来是倒着的，出去也还是倒着的（重排是 toLoad 与界面的事）
        assertEquals(listOf(46, 10, 9, 8, 7), picked.map { it.id })
    }

    // ------------------------------------------------------------ 摘要

    @Test
    fun `summary 一个维度都没选`() {
        val all = regions()
        assertEquals("还没挑区域", SeatFilter.summary(all, layers, SeatFilter.Query()))
        // want 不算维度：只拨了连座档位，标题还是这一句
        assertEquals("还没挑区域", SeatFilter.summary(all, layers, SeatFilter.Query(want = 3)))
    }

    @Test
    fun `summary 只挑了区域`() {
        val all = regions()
        assertEquals(
            "挑的是「五层中区」",
            SeatFilter.summary(all, layers, SeatFilter.Query(regions = setOf(17)))
        )
        assertEquals(
            "挑的是「三层东书库北区」等 2 个区域",
            SeatFilter.summary(all, layers, SeatFilter.Query(regions = setOf(7, 17)))
        )
    }

    @Test
    fun `summary 多维度`() {
        val all = regions()
        val q = SeatFilter.Query(buildings = setOf(1), layers = setOf(5), dirs = setOf("东"))
        // 馆舍名 + 楼层 + 方位 + 区域个数；这一段就是筛选栏那一行
        assertEquals(
            "莲花街图书馆 · 5 层 · 东 · 2 个区域",
            SeatFilter.summary(all, layers, q)
        )
    }

    @Test
    fun `summary 多选时把名字都写出来`() {
        val all = regions()
        val q = SeatFilter.Query(buildings = setOf(1, 2), layers = setOf(3, 10))
        assertEquals(
            "莲花街图书馆、东区图书馆 · 3、10 层 · 9 个区域",
            SeatFilter.summary(all, layers, q)
        )
    }

    @Test
    fun `summary 末尾补连座`() {
        val all = regions()
        assertEquals(
            "莲花街图书馆 · 5 层 · 东 · 2 个区域 · 3 连座",
            SeatFilter.summary(
                all,
                layers,
                SeatFilter.Query(buildings = setOf(1), layers = setOf(5), dirs = setOf("东"), want = 3)
            )
        )
        // want ≤ 1 不补
        assertEquals(
            "莲花街图书馆 · 5 层 · 东 · 2 个区域",
            SeatFilter.summary(
                all,
                layers,
                SeatFilter.Query(buildings = setOf(1), layers = setOf(5), dirs = setOf("东"), want = 1)
            )
        )
        // 只挑区域时也补
        assertEquals(
            "挑的是「五层中区」 · 2 连座",
            SeatFilter.summary(all, layers, SeatFilter.Query(regions = setOf(17), want = 2))
        )
    }

    @Test
    fun `summary 挑的区域没在列表里就照实说`() {
        val all = regions()
        assertEquals(
            "挑的区域这次没在列表里",
            SeatFilter.summary(all, layers, SeatFilter.Query(regions = setOf(999)))
        )
    }

    // ------------------------------------------------------------ 该拉哪几个区域

    @Test
    fun `toLoad 最多四个区域`() {
        val all = regions()
        // 三层那五个全中：只留最小的四个（46 被截掉）
        val loaded = SeatFilter.toLoad(all, layers, SeatFilter.Query(layers = setOf(3)))
        assertEquals(SeatFilter.MAX_MERGE_REGIONS, loaded.size)
        assertEquals(4, loaded.size)
        assertEquals(listOf(7, 8, 9, 10), loaded.map { it.id })
    }

    @Test
    fun `toLoad 一个维度都没选也最多四个`() {
        val loaded = SeatFilter.toLoad(regions(), layers, SeatFilter.Query())
        assertEquals(4, loaded.size)
        assertEquals(listOf(7, 8, 9, 10), loaded.map { it.id })
    }

    @Test
    fun `toLoad 顺序按 layerId 再按 id`() {
        val all = listOf(
            region(39, "十层西书库南区", layerId = 10),
            region(8, "三层东书库南区", layerId = 3),
            region(38, "十层西书库北区", layerId = 10),
            region(7, "三层东书库北区", layerId = 3)
        )
        val q = SeatFilter.Query(buildings = setOf(1))
        val loaded = SeatFilter.toLoad(all, layers, q)
        assertEquals(listOf(7, 8, 38, 39), loaded.map { it.id })
        // 同一份数据倒着传进去，出来的顺序一样（不随平台给的顺序飘）
        assertEquals(listOf(7, 8, 38, 39), SeatFilter.toLoad(all.reversed(), layers, q).map { it.id })
    }

    @Test
    fun `toLoad 挑了区域就只拉那几个`() {
        val loaded = SeatFilter.toLoad(regions(), layers, SeatFilter.Query(regions = setOf(17, 7)))
        assertEquals(listOf(7, 17), loaded.map { it.id })
    }

    @Test
    fun `toLoad 不按可约性过滤`() {
        // 五层东书库南区 今天不能约（canBook=false），座位图照样要拉：里面还有别的座位可看
        val loaded = SeatFilter.toLoad(regions(), layers, SeatFilter.Query(regions = setOf(16)))
        assertEquals(listOf(16), loaded.map { it.id })
        assertFalse(loaded[0].canBook)
    }

    // ------------------------------------------------------------ 座位格子上的字

    @Test
    fun `座位格子上的字`() {
        // 桌号 + 字母
        assertEquals("01桌 B", SeatFilter.seatLabel(seat("五层中区 01桌 B座", "B")))
        // 桌号认不出（散座）就只回字母
        assertEquals("A", SeatFilter.seatLabel(seat("三层东书库北区 散座 A座", "")))
        // 都认不出就照原样回座位名（一个字都不编）
        assertEquals("三层东书库北区 散座", SeatFilter.seatLabel(seat("三层东书库北区 散座", "")))
        // 平台给的 short 是空白时字母还在名字里，照样拼得出来
        assertEquals("01桌 B", SeatFilter.seatLabel(seat("五层中区 01桌 B座", "  ")))
        // 桌号认得出、字母认不出：只回桌号（有它至少能对上桌）
        assertEquals("01桌", SeatFilter.seatLabel(seat("五层中区 01桌", "")))
    }
}
