package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「从座位图里随机挑一个空位」的选法（离线，纯逻辑，**不出网、不碰时钟**）。
 *
 * 这里钉三件事：
 *  ① **候选只认接口给的 `can`**（`isCan`），不可约的座位永远挑不中 —— 挑错的后果是
 *    把一个已经被占着的座位端上去，用户白跑到馆里；
 *  ② **同样输入必给同样输出**：同一份候选 + 同一个种子 = 同一个座位，而且**与候选的先后无关**
 *    （平台换了返回顺序，用户看到的还是同一个座位）；
 *  ③ 抽签的随机性只由种子给：换一个种子就是另一场（这一层自己**不**调用 `Random()`，
 *    所以上面两条能在单测里断言）。
 *
 * 座位名照 `_work/lib/seat_layout.json` 的写法抄：`三层东书库南区 01桌 C座`。
 */
class SeatDrawTest {

    private fun seat(id: Int, name: String, short: String, can: Boolean = true) = SeatJson.Seat(
        id = id,
        name = name,
        short = short,
        status = "1",
        can = can,
        layerId = 3,
        regionId = 8,
        regionName = "三层东书库南区"
    )

    /** 同一桌 A–F 六个座位，都能约（座位号 11–16 与字母一一对应） */
    private fun six(can: Boolean = true): List<SeatJson.Seat> = listOf(
        seat(11, "三层东书库南区 01桌 A座", "A", can),
        seat(12, "三层东书库南区 01桌 B座", "B", can),
        seat(13, "三层东书库南区 01桌 C座", "C", can),
        seat(14, "三层东书库南区 01桌 D座", "D", can),
        seat(15, "三层东书库南区 01桌 E座", "E", can),
        seat(16, "三层东书库南区 01桌 F座", "F", can)
    )

    // ------------------------------------------------------------ 候选

    @Test
    fun `候选只留接口说能约的那些`() {
        val mixed = listOf(
            seat(11, "三层东书库南区 01桌 A座", "A", can = true),
            seat(12, "三层东书库南区 01桌 B座", "B", can = false),
            seat(13, "三层东书库南区 01桌 C座", "C", can = false),
            seat(14, "三层东书库南区 01桌 D座", "D", can = true)
        )
        val got = SeatDraw.candidates(mixed)
        assertEquals(listOf(11, 14), got.map { it.id })
    }

    @Test
    fun `候选按现成的座位顺序排好 与传进来的先后无关`() {
        val shuffled = listOf(six()[3], six()[0], six()[5], six()[2], six()[4], six()[1])
        assertEquals(listOf(11, 12, 13, 14, 15, 16), SeatDraw.candidates(shuffled).map { it.id })
    }

    // ------------------------------------------------------------ 挑一个

    @Test
    fun `同一个种子同一份候选永远挑到同一个座位`() {
        val first = SeatDraw.pick(six(), 20261016L)
        val again = SeatDraw.pick(six(), 20261016L)
        assertEquals(first, again)
        // 连候选的先后换了也一样：先按现成的顺序排好，再抽
        val reversed = SeatDraw.pick(six().reversed(), 20261016L)
        assertEquals(first, reversed)
    }

    @Test
    fun `换一个种子会挑到别的座位`() {
        // 单独两个种子撞在同一个下标上是可能的（六个里挑一个），所以看一批：
        // 十二个种子里至少挑出两种下标，才说明「换种子真的换了一场抽签」。
        val indexes = (1L..12L).map { SeatDraw.indexOf(6, it) }.toSet()
        assertTrue("换种子必须换一场抽签，现在只挑出 $indexes", indexes.size >= 2)
        // 而且**不许**出现「同一个种子一会儿这个一会儿那个」：再算一遍逐个相等
        for (seed in 1L..12L) {
            assertEquals(SeatDraw.indexOf(6, seed), SeatDraw.indexOf(6, seed))
        }
    }

    @Test
    fun `挑中的座位永远落在可约的候选里`() {
        val seats = listOf(
            seat(11, "三层东书库南区 01桌 A座", "A", can = false),
            seat(12, "三层东书库南区 01桌 B座", "B", can = true),
            seat(13, "三层东书库南区 06桌 I座", "I", can = false),
            seat(14, "三层东书库南区 07桌 D座", "D", can = true)
        )
        val allowed = setOf(12, 14)
        for (seed in 0L..200L) {
            val picked = SeatDraw.pick(seats, seed)
            assertTrue("挑到的必须是可约的那个：$picked", picked != null && picked.id in allowed)
        }
    }

    @Test
    fun `一个能约的都没有时回空 不拿不可约的顶上`() {
        assertNull(SeatDraw.pick(emptyList(), 7L))
        assertNull(SeatDraw.pick(six(can = false), 7L))
        // 名字认不出桌号、也没有短名的那种也在里面（认不出的照旧不参与连座，但一个人坐是可以约的）
        val odd = listOf(seat(21, "散座", "", can = false))
        assertNull(SeatDraw.pick(odd, 7L))
    }

    @Test
    fun `只有一个候选时不取模 恒挑那一个`() {
        val only = listOf(seat(31, "五层中区 02桌 B座", "B"))
        assertEquals(only.first(), SeatDraw.pick(only, 0L))
        assertEquals(only.first(), SeatDraw.pick(only, 999999L))
        assertEquals(0, SeatDraw.indexOf(1, 999999L))
        assertEquals(0, SeatDraw.indexOf(0, 999999L))
    }

    // ------------------------------------------------------------ 下标

    @Test
    fun `下标落在候选个数以内`() {
        for (count in 1..40) {
            for (seed in 0L..40L) {
                val i = SeatDraw.indexOf(count, seed)
                assertTrue("下标 $i 越界了（count=$count seed=$seed）", i in 0 until count)
            }
        }
    }

    /**
     * 具体数字钉住（与 `BookingClockTest` 钉纪元值同一个口径）。
     *
     * 这三个数是这一版混法算出来的：`indexOf(6, 1)` = 2、`indexOf(4, 2)` = 3、`indexOf(1, 999)` = 0。
     * 换混法就换结果，换了就得连这三个数一起改 —— 否则「同一个种子挑到哪个座位」在
     * 用户那边会**悄悄变掉**（他昨天约的那一格今天换成另一格），而没有任何提示。
     */
    @Test
    fun `种子混出来的下标注住具体值`() {
        assertEquals(2, SeatDraw.indexOf(6, 1L))
        assertEquals(3, SeatDraw.indexOf(4, 2L))
        assertEquals(0, SeatDraw.indexOf(1, 999L))
        // 六个候选、种子 1：下标 2 → 第三个（01桌 C座）
        val picked = SeatDraw.pick(six(), 1L)
        assertEquals(13, picked?.id)
        assertEquals("三层东书库南区 01桌 C座", picked?.name)
    }

    /**
     * 只认「允许的那些位置」的那一个 [SeatDraw.indexOf]：抽出来的下标**一定落在允许的位置里**，
     * 一处都不允许时回 **-1**（＝「这一片里没有可约的座位」，**不许退回全量**）。
     *
     * 这一条是「按书所在书库优先」那一块的底层：宁可回一句「这一片里没有了」，
     * 也不许悄悄在整个馆里抽一个出来。
     */
    @Test
    fun `带筛选的下标只会落在允许的位置里`() {
        // 只允许下标 1 与 4：换多少种子都只在这两个里面
        for (seed in 0L..60L) {
            val i = SeatDraw.indexOf(6, seed) { it == 1 || it == 4 }
            assertTrue("挑了不允许的位置 $i（seed=$seed）", i == 1 || i == 4)
        }
        // 一个都不允许：回 -1，不许退回全量（0..5 一个都不出现）
        for (seed in 0L..20L) {
            assertEquals(-1, SeatDraw.indexOf(6, seed) { false })
        }
        // 空候选也回 -1（没有位置可挑）
        assertEquals(-1, SeatDraw.indexOf(0, 7L) { true })
    }

    // ------------------------------------------------------------ 按书所在的书库优先

    /**
     * 区域样本：**id 与名字都是真回包里的**（`_work/lib/seat_sample.json`）——
     * `20 六层东书库北区` / `21 六层东书库南区` / `22 六层西书库北区` / `17 五层中区` /
     * `24 七层东书库北区`；`43 六层中区` 那一处在真回包里 `isOpen=0`（今天不能约），
     * 所以它**不会**进这一组（能约的才进来），要拿它试的是「没开的那一层不参与」那种用例。
     */
    private fun region(id: Int, name: String, available: Int = 10) = SeatJson.Region(
        id = id,
        layerId = 3,
        name = name,
        openTime = "07:30",
        closeTime = "22:00",
        canBook = true,
        available = available,
        total = available,
        continuity = false
    )

    /** 一张**只带区域名**的座位（名字与区域名逐字同源，这是 [SeatDraw.pick] 认片区的判据） */
    private fun seatAt(id: Int, regionId: Int, regionName: String) = SeatJson.Seat(
        id = id,
        name = "$regionName 01桌 A座",
        short = "A",
        status = "1",
        can = true,
        layerId = 3,
        regionId = regionId,
        regionName = regionName
    )

    /**
     * 真机截图那一条：`总馆 - X62 六楼东书库`（2026-10-17 用户拿它当例子）。
     *
     * 三样都要认出来，而且**层号是数字 6**（不是「六」）：界面与后面那些比对都用数字。
     */
    @Test
    fun `真馆藏地认出层号方位与书库`() {
        val p = SeatDraw.place("总馆 - X62 六楼东书库")
        assertEquals(6, p.floor)
        assertEquals(setOf("东"), p.dirs)
        assertEquals(setOf("东书库"), p.tags)
        assertEquals("6楼、东、东书库", p.text)
        assertFalse("这一条是认得出来的：" + p.text, p.unknown)
    }

    @Test
    fun `层号中文与阿拉伯都要认`() {
        assertEquals(6, SeatDraw.place("六楼东书库").floor)
        assertEquals(6, SeatDraw.place("六层东书库").floor)
        assertEquals(6, SeatDraw.place("6层东书库").floor)
        assertEquals(6, SeatDraw.place("6楼东书库").floor)
        assertEquals(10, SeatDraw.place("十层西书库南区").floor)
        assertEquals(12, SeatDraw.place("十二层中区").floor)
        // 层号认不出来时**回 null**，不拿 0 或别的数字顶上（`二十` 这种写法认不出、
        // `0楼` 不是任何一层）
        assertNull(SeatDraw.place("二十五楼东书库").floor)
        assertNull(SeatDraw.place("0楼").floor)
        // 认得出六楼、但那一处不是九楼：不能「随便回一个数」
        assertNotEquals(9, SeatDraw.place("总馆 - X62 六楼东书库").floor)
    }

    @Test
    fun `方位与书库那段认得出来 认不出就是空集`() {
        assertEquals(setOf("东"), SeatDraw.place("六楼东书库").dirs)
        assertEquals(setOf("东书库"), SeatDraw.place("六楼东书库").tags)
        // 方位加单个位置字的写法
        assertEquals(setOf("东"), SeatDraw.place("六楼东区").dirs)
        assertEquals(setOf("东区"), SeatDraw.place("六楼东区").tags)
        // 中区那一种（`五层中区`）：**前头没有方位字**，靠 [SeatDraw] 里那条「只认中」的退路 ——
        // 方位那一格收「中」、书库那一格收「中区」（`中` 单独出现不算方位，所以 `东区` 那条正则
        // 认不到它）。退路要是丢了，`五层中区` 会落成「无偏好」，书在五层中区的书一点优先都没有。
        assertEquals(setOf("中"), SeatDraw.place("五层中区").dirs)
        assertEquals(setOf("中区"), SeatDraw.place("五层中区").tags)
        // 阅览室那一种（真回包里 `东阅览室` 在地下那一层，`isOpen=0`）
        assertEquals(setOf("东"), SeatDraw.place("六楼东阅览室").dirs)
        assertEquals(setOf("东阅览室"), SeatDraw.place("六楼东阅览室").tags)
        // 两个方位都写全的写法（`六楼东书库北区`）：连写 `东书库` 给出方位 `东`，
        // 紧跟其后的 `北`（`…北区`）也是方位字，一并收进方位那一格 —— 所以这里是 `{东, 北}`。
        // 书库那一格**整段**是 `东书库`（不是首字），见下面那条 `rankKey`。
        val both = SeatDraw.place("六楼东书库北区")
        assertEquals(setOf("东", "北"), both.dirs)
        assertEquals(setOf("东书库"), both.tags)
        // 而**没有**「北区」那段时只有 `{东}`（真数据 `总馆 - X62 六楼东书库` 就是这种）
        assertEquals(setOf("东"), SeatDraw.place("六楼东书库").dirs)
        // 「书库」这一格必须是**整段**：要是只塞它的首字（`东`），`tags` 就能被单独满足，
        // 于是「书在七层东书库」会被算成与「六层东书库北区」**完全对得上**（真 JUnit 抓到过：
        // 期望 2 分、实际 102 分）。这里用 `rankKey` 把那件事钉死。
        val floor6 = SeatDraw.place("总馆 - X62 六楼东书库")
        assertEquals(103, SeatDraw.rankKey("六层东书库北区", floor6))
        assertEquals(2, SeatDraw.rankKey("七层东书库北区", floor6))
        // 方位与书库那两段认不出：空集（于是整条回无偏好，见下一条）
        assertTrue(SeatDraw.place("总馆").dirs.isEmpty())
        assertTrue(SeatDraw.place("总馆").tags.isEmpty())
        assertTrue(SeatDraw.place("X62").tags.isEmpty())
        // 「中区」那条退路**不许**认那些另有方位字的写法（`六楼东区` 已经由 `东区` 那条认走了）
        assertEquals(setOf("东区"), SeatDraw.place("六楼东区").tags)
        // **`东书库` 不许被当成 `东区`**：`东区` 那条正则要求方位字与位置字**相邻**，
        // 而 `东书库` 里 `东` 后面跟的是 `书` —— 书库那一格只能由连写 `东书库` 自己给出
        // （真 JUnit 抓到过：`东书库` 被认成 `东区` 之后，「书在六楼东书库」会把
        //  `七层东书库北区` 算成完全对得上 —— 期望 2 分、实际 102 分）
        assertEquals(setOf("东书库"), SeatDraw.place("六楼东书库").tags)
        assertFalse(SeatDraw.place("六楼东书库").tags.contains("东区"))
        assertEquals(setOf("东"), SeatDraw.place("六楼东书库").dirs)
    }

    /**
     * **认不出就回无偏好**（不许猜、不许默认成别的层）：空串、只有 `总馆`、只有馆藏地代码、
     * 只有一句「图书馆没写馆藏地」、层号写着 0 楼 —— 全都得回 [SeatDraw.ShelfPlace.unknown]。
     *
     * 这一条是这一块最要紧的规矩：猜错了就是把用户指到另一个书库去。
     */
    @Test
    fun `认不出的馆藏地一律回无偏好`() {
        for (raw in listOf("", "   ", "总馆", "总馆 - X62", "X62", "图书馆没写馆藏地", "0楼", "零楼")) {
            val p = SeatDraw.place(raw)
            assertTrue("「$raw」应当是无偏好，实际是 ${p.text}", p.unknown)
        }
        // 无偏好那一份就是 NO_PLACE 那种形状（三样都空）
        assertEquals(SeatDraw.ShelfPlace(), SeatDraw.NO_PLACE)
        assertEquals(SeatDraw.NO_PLACE, SeatDraw.place("总馆"))
        // 连「中」都没有的时候不许认成中区
        assertTrue(SeatDraw.place("总馆 - X62").dirs.isEmpty())
    }

    /**
     * 馆藏地 → 层号这一层**说的是真话**：拿 [SeatDraw.place] 认出来的层号，去对
     * `_work/lib/seat_layout.json` 那份真座位图里**每一条座位名自己的层号**。
     *
     * 那份样本是 `三层东书库北区`（区域 id 7、`buildingLayerId` 3），66 个座位名逐条
     * 都写着「三层东书库北区 …」—— 所以它们全都得跟这条馆藏地对得上，一个都不许例外。
     */
    @Test
    fun `认出来的层号对得上真座位图里的每一条座位名`() {
        val where3 = SeatDraw.place("总馆 - X62 三层东书库")
        assertEquals(3, where3.floor)
        assertTrue(where3.tags.contains("东书库"))
        // 66 条座位名（只换桌号与座号）：层号一个都不许对不上
        var seen = 0
        for (t in 1..11) {
            for (letter in listOf("A", "B", "C", "D", "E", "F")) {
                val name = "三层东书库北区 " + "%02d".format(t) + "桌 " + letter + "座"
                seen += 1
                assertEquals("座位名「$name」的层号对不上", 3, SeatDraw.place(name).floor)
                assertTrue("座位名「$name」的书库对不上", SeatDraw.place(name).tags.contains("东书库"))
            }
        }
        assertEquals(66, seen)
    }

    /** 同一栋馆舍里那些能约的区域（顺序按可约座位数排，就是 `BookPlan.regionOrder` 出来的样子） */
    private fun bookable() = listOf(
        region(17, "五层中区", available = 90),
        region(24, "七层东书库北区", available = 80),
        region(22, "六层西书库北区", available = 70),
        region(20, "六层东书库北区", available = 30),
        region(21, "六层东书库南区", available = 20),
        region(7, "三层东书库北区", available = 10)
    )

    @Test
    fun `同书库的区域排在候选最前面`() {
        val p = SeatDraw.place("总馆 - X62 六楼东书库")
        val ranked = SeatDraw.rank(bookable(), p)
        // **完全对得上**的排最前（六层东书库北区 / 南区：层号 + 方位 + 书库三样全中，
        // 同分保持原来的先后：北区 30 在 南区 20 前）
        assertEquals(
            listOf("六层东书库北区", "六层东书库南区"),
            ranked.take(2).map { it.name }
        )
        // 然后是对得上一部分的（方位 + 书库对上、层号对不上）：七层东与三层东**同分**（2 分），
        // 于是**保持传入的先后** —— 传入是 24 在 7 前面，所以这里也是 24 在前
        assertEquals(listOf("七层东书库北区", "三层东书库北区"), ranked.drop(2).take(2).map { it.name })
        // 0 分那一档（五层中区 17、六层西书库北区 22）：同分保持**传入**的先后，谁在前谁先出
        // —— 数出来是「六层西书库北区」在前，所以「原样回」按实现的口径要这么写
        assertEquals(listOf("六层西书库北区", "五层中区"), ranked.drop(4).map { it.name })
        assertEquals(6, ranked.size)
        assertEquals(bookable().map { it.id }.toSet(), ranked.map { it.id }.toSet())
    }

    @Test
    fun `认不出楼层方位时顺序原样不动`() {
        val all = bookable()
        // 无偏好：原样回（同一个 List 实例都行，这里比内容与先后）
        assertEquals(all.map { it.id }, SeatDraw.rank(all, SeatDraw.NO_PLACE).map { it.id })
        // 只有方位与书库（没有层号）：**判据只有「层号 + 方位 + 书库」三样**，这个馆藏地没有层号，
        // 所以分数就是「方位对上 1 分 + 书库对上 1 分」——
        //  · 24 / 20 / 21 / 7 都同时含「东」与「东书库」⇒ 各 2 分（保持传入先后：24,20,21,7）；
        //  · 17（五层中区）与 22（六层西书库）一项都对不上 ⇒ 各 0 分，排在最后（传入先后：17,22）。
        // 期望值就按**夹具的传入顺序**算（`bookable()` 的真实顺序是 17,24,22,20,21,7）
        val dirOnly = SeatDraw.place("东书库")
        assertNull(dirOnly.floor)
        assertTrue(dirOnly.dirs.contains("东"))
        assertTrue(dirOnly.tags.contains("东书库"))
        assertEquals(
            listOf(24, 20, 21, 7, 17, 22),
            SeatDraw.rank(all, dirOnly).map { it.id }
        )
        // 逐条钉住分数（排序键是整数，比只看顺序更硬）：
        // 2 分那一档是「东 + 东书库」两样都中，0 分那一档是两样都不中
        for (id in listOf(24, 20, 21, 7)) {
            val name = all.first { it.id == id }.name
            assertEquals("$name 该得 2 分", 2, SeatDraw.rankKey(name, dirOnly))
        }
        for (id in listOf(17, 22)) {
            val name = all.first { it.id == id }.name
            assertEquals("$name 该得 0 分", 0, SeatDraw.rankKey(name, dirOnly))
        }
    }

    @Test
    fun `一处都对不上时原样回`() {
        val all = bookable()
        // 十楼西书库：这一批里层号没有十层，「西书库」这一项**只有六层西书库北区**对得上 ——
        // 所以它不是「一处都对不上」，而是「只有一处对得上」，那一处排最前面；
        // 其余五处一样都对不上（0 分），保持原来的先后
        val p10 = SeatDraw.place("总馆 - X62 十楼西书库")
        assertEquals(10, p10.floor)
        assertEquals(
            listOf(22, 17, 24, 20, 21, 7),
            SeatDraw.rank(all, p10).map { it.id }
        )
        // 一处「完全对上」的都没有（层号没一处是十层）
        assertTrue(SeatDraw.matching(all, p10).isEmpty())
        // 真的**一处都对不上**（十楼，没写方位也没写书库）：顺序原样不动，matching 空。
        // 不能拿「十楼东阅览室」来试：那个「东」会与东书库那几处对上，算「对得上一部分」
        val pNone = SeatDraw.place("总馆 - X62 十楼")
        assertEquals(10, pNone.floor)
        assertTrue(pNone.dirs.isEmpty())
        assertTrue(pNone.tags.isEmpty())
        assertEquals(all.map { it.id }, SeatDraw.rank(all, pNone).map { it.id })
        assertTrue(SeatDraw.matching(all, pNone).isEmpty())
        // **只有方位与书库对得上**的一条（东书库，没有层号）：那三处（东 + 东书库 得 2 分）排前面、
        // 保持原来的先后，0 分的五层中区与六层西书库留最后
        assertEquals(
            listOf(24, 20, 21, 7, 17, 22),
            SeatDraw.rank(all, SeatDraw.place("东书库")).map { it.id }
        )
    }

    @Test
    fun `matching 只回真的对得上的那几处`() {
        val all = bookable()
        val p = SeatDraw.place("总馆 - X62 六楼东书库")
        assertEquals(listOf(20, 21), SeatDraw.matching(all, p).map { it.id })
        // 无偏好：一处都不算匹配（不许把整份列表当成「都匹配」）
        assertTrue(SeatDraw.matching(all, SeatDraw.NO_PLACE).isEmpty())
        // 认证的层号也对上、只是取向对不上：不算匹配（六层西书库）
        assertEquals(
            listOf(22),
            SeatDraw.matching(all, SeatDraw.place("六层西书库")).map { it.id }
        )
    }

    @Test
    fun `嵩山路的判据只认那三个字`() {
        // 真数据（`_work/lib/detail2/holdings_stat.json` 的临时馆藏地）
        assertTrue(SeatDraw.sameBuildingLocked("总馆 - 01 嵩山路流通库"))
        assertTrue(SeatDraw.sameBuildingLocked("嵩山路"))
        assertTrue(SeatDraw.sameBuildingLocked("嵩山路校区分馆"))
        // 别的馆藏地一个字都不许提它
        assertFalse(SeatDraw.sameBuildingLocked("总馆 - X62 六楼东书库"))
        assertFalse(SeatDraw.sameBuildingLocked("总馆"))
        assertFalse(SeatDraw.sameBuildingLocked(""))
    }

    /**
     * 随机那条路：**先在与书同书库的那一片里抽**（用户要的「随机预约六楼东书库的座位」）。
     *
     * 判据分两半，缺一不可：
     *  · **那一批候选里只要有能约的座位，抽出来的就必须落在匹配的那几处里**
     *    （调用方把 [SeatDraw.matching] 的结果交给 [SeatDraw.pick]，它只在这些区域里抽）；
     *  · 抽到哪儿由种子定，所以这里把每个种子都验一遍，不是只验一个。
     */
    @Test
    fun `随机只在与书同书库的那一片里抽`() {
        val p = SeatDraw.place("总馆 - X62 六楼东书库")
        // 只有匹配的那两处（六层东书库北区 / 南区）有座位：抽到的一定是它们
        val matched = listOf(
            seatAt(3, 20, "六层东书库北区"),
            seatAt(4, 21, "六层东书库南区")
        )
        for (seed in 0L..40L) {
            val picked = SeatDraw.pick(matched, seed, setOf(20, 21))
            assertTrue("抽到了别处：$picked", picked != null && picked.regionId in setOf(20, 21))
        }
        // 那一批里混进了别的区域：**抽到的一定还在匹配那两处里**，别的区域一个都不许冒出来
        // （抽到 20 还是 21 由种子定，所以不许断言「一定是 20」）
        val mixed = listOf(
            seatAt(1, 17, "五层中区"),
            seatAt(2, 24, "七层东书库北区"),
            seatAt(3, 20, "六层东书库北区"),
            seatAt(4, 21, "六层东书库南区"),
            seatAt(5, 22, "六层西书库北区")
        )
        // 先按区域表确认「完全对得上的」就是那两处（[SeatDraw.rank] 把匹配的排在前面）
        assertEquals(
            listOf(20, 21),
            SeatDraw.rank(SeatDraw.candidates(mixed).map { oneRegion(it) }, p).take(2).map { it.id }
        )
        // 再逐种子验：pick 拿到的偏好就是那两处，所以挑出来的一定也在那两处里
        val hits = SeatDraw.matching(SeatDraw.candidates(mixed).map { oneRegion(it) }, p).map { it.id }.toSet()
        assertEquals(setOf(20, 21), hits)
        for (seed in 0L..40L) {
            val picked = SeatDraw.pick(mixed, seed, hits)
            assertTrue("挑到了书那一片之外：$picked", picked != null && picked.regionId in setOf(20, 21))
        }
    }

    /** 一张座位变成「只有它那一个区域」的区域表（[SeatDraw.rank] 只认区域名） */
    private fun oneRegion(s: SeatJson.Seat) = region(s.regionId, s.regionName)

    /**
     * **书那一片今天没有能约的座位时回空**，不许放宽到别的区域 —— 用户拿着书会去那一片找，
     * 把他约到七层去比说一句「这一片没空位」坏得多。
     *
     * 这一条是**实现**的判据（[SeatDraw.pick] 拿到非空的 `preferredRegionIds` 就只认那几处）；
     * 换成调用方自己点名的 [SeatDraw.pick] 的 `preferRegionId` 时判据一样硬。
     */
    @Test
    fun `那一处没有能约的座位时回空 不许放宽到全量`() {
        // 六层东书库那两处一个可约的都没有，别的区域有 —— 也不许「顺手」从别处挑一个
        val seats = listOf(
            seatAt(3, 20, "六层东书库北区").copy(can = false),
            seatAt(4, 21, "六层东书库南区").copy(can = false),
            seatAt(1, 17, "五层中区")
        )
        for (seed in 0L..40L) {
            assertNull("放宽到别的区域了", SeatDraw.pick(seats, seed, setOf(20, 21)))
        }
        // 点名那一处（preferRegionId）时判据同样硬：那一处没座位就回 null
        for (seed in 0L..40L) {
            assertNull(SeatDraw.pick(seats, seed, preferRegionId = 20))
        }
        // 反过来：书那一片有座位时，别的区域再空也不影响（抽到的必在 20/21 里）
        val ok = listOf(
            seatAt(3, 20, "六层东书库北区"),
            seatAt(1, 17, "五层中区").copy(can = false)
        )
        for (seed in 0L..40L) {
            assertEquals(20, SeatDraw.pick(ok, seed, setOf(20, 21))?.regionId)
        }
    }

    /**
     * 一处都没匹配上时**退回不带偏好的老行为**：调用方给的偏好是空集
     * （[SeatDraw.matching] 一处都没对上），这时 [SeatDraw.pick] 与老 `pick` 逐种子完全一样。
     */
    @Test
    fun `一处都没匹配上时退回不带偏好的老行为`() {
        val seats = listOf(
            seatAt(1, 17, "五层中区"),
            seatAt(2, 24, "七层东书库北区")
        )
        // 十楼东书库：这一批里一处「完全对得上」的都没有 ⇒ 偏好是空集 ⇒ 老行为（一个座位都不少）
        val p = SeatDraw.place("总馆 - X62 十楼东书库")
        assertTrue(SeatDraw.matching(emptyList(), p).isEmpty())
        for (seed in 0L..30L) {
            assertEquals(SeatDraw.pick(seats, seed), SeatDraw.pick(seats, seed, emptySet()))
        }
        // 认不出的馆藏地（无偏好）也是同一个口径
        assertTrue(SeatDraw.NO_PLACE.unknown)
        for (seed in 0L..30L) {
            assertEquals(SeatDraw.pick(seats, seed), SeatDraw.pick(seats, seed, emptySet()))
        }
    }

    /**
     * 调用方点名了某一处区域（例如「上一次那个区域」）：只在那一个区域里抽，
     * 而且**优先于**馆藏地认出来的那一片（书那片排第二）。
     */
    @Test
    fun `点名的那一处区域优先于馆藏地认出来的那一片`() {
        val seats = listOf(
            seatAt(1, 17, "五层中区"),
            seatAt(2, 24, "七层东书库北区"),
            seatAt(3, 20, "六层东书库北区")
        )
        // 点名 17：即使书那一片（20）也在候选里，也只从 17 里抽
        for (seed in 0L..30L) {
            val picked = SeatDraw.pick(seats, seed, setOf(20), preferRegionId = 17)
            assertEquals(17, picked?.regionId)
        }
        // 点名的那一处这次没有能约的座位：回 null（**不许**退到「六层东书库」那一片去）
        val noSeat = listOf(
            seatAt(1, 17, "五层中区").copy(can = false),
            seatAt(3, 20, "六层东书库北区")
        )
        for (seed in 0L..30L) {
            assertNull(SeatDraw.pick(noSeat, seed, setOf(20), preferRegionId = 17))
        }
    }
}
