package com.haut.assistant.lib

/**
 * 「从座位图里随机挑一个空位」的选法，以及**「按书所在的书库优先」那一条匹配规则**
 * （纯逻辑，**零 Android import**，也不用 `java.time`）。
 *
 * ## 为什么要单独一层
 * 「预约」那一页（`ui/lib/LibBookPane.kt` 的 `LibSeatSection`）是用户自己一格一格点座位；
 * 而**从一本检索结果去约座位**（书的列表/详情里那颗「预约」按钮，2026-10-16 用户的要求）
 * 给的是两条路 ——「随机选一个空位」与「展开自己挑」。随机那条需要一个**能被单测钉住**的选法：
 * 直接写 `Random()` 的话，单测只能说「结果在候选里」，出了问题也复现不了
 * （与 `assistant/BookPlan.pickCandidate` 是同一条理由）。
 *
 * ## 随机是怎么做的
 * **同样输入必给同样输出**：先把座位筛成「现在能约的」、按现成的 [SeatPick.order] 排好，
 * 再按调用方给的 [seed] 算一个稳定哈希取一个下标。抽签的随机性**由调用方给**
 * （点一次换一个种子），这一层不碰时钟、不碰 `Random()`，所以两件事都钉得住：
 * 同一份候选 + 同一个种子 = 同一个座位；换一个种子就是另一场抽签。
 *
 * ## 「空位」只认接口给的 `can`
 * 判据**只有** [SeatJson.Seat.can]（平台回包里的 `isCan`）。不拿 `status`、也不拿
 * `open` 去猜 —— 猜错的后果是把一个已经被人占着的座位端上去，用户白跑一趟。
 *
 * ## 按「书所在的书库」优先（用户 2026-10-17 的要求）
 * 用户的原话是「显示高等数学在六楼东书库后，随机预约六楼东书库的座位，或是手动选择
 * 六楼东书库的座位」。所以这里多了一步：从**馆藏地字符串**里尽可能认出这个书库，
 * 再拿它去和区域名对（[placeOf] / [rank] / [matching]，判据全在这一层，界面只转调）。
 *
 * 四件事写明白：
 *  · **认得出才排前面**。认不出（空串、只有「总馆」、只有方位没有层号…）一律落回
 *    [ShelfPlace.unknown] ＝ 无偏好，**退回现在的行为**（[rank] 原样把候选还回去），
 *    绝不默认成某一层 —— 猜错就是把用户指到另一个书库，比不优化更坏。
 *  · **顺序是稳的**。同分保持调用方给的先后（[rank] 用的是稳定排序），所以「同一个种子
 *    挑到同一个座位」这件事在有了偏好之后照样成立。
 *  · **「先试哪一处」由 [rank] 排**：完全对得上的排最前，只对得上一部分的（例如书在六楼
 *    东书库、只有七层东书库能约）紧随其后 —— 随机那条路就是按这个先后**逐处问座位图**的。
 *  · **抽签只在书那一片里**：随机那条路拿到某一处的座位图之后就交给 [pick]，它只在
 *    [matching] 算出来的那几个区域的座位里抽；那一片今天满员时【回 `null` 并如实说
 *    「这一片里没空位」】，**不许悄悄把他约到别的楼层去**（他拿着书会去六楼找）。
 *    所以「找不到再往别的区域找」这句话，说的是 [rank] 排出来的**试的顺序**，
 *    不是「随便挑一个不相关的座位顶上」。
 *
 * ## 嵩山路那一句（[sameBuildingLocked]）
 * 馆藏地里出现 `嵩山路`（真数据里长这样 —— `总馆 - 01 嵩山路流通库`）时，那一片的座位
 * **平台现在没开放**：嵩山路就是平台里的「东区图书馆」（`buildingId` 2，见
 * `assistant/BookPlan.Campus.SONGSHAN`），它那一层的 `isOpen` 实测是 **0**、
 * 座位图接口回 **`code 1111`**、正文是空的 —— 所以是真约不上，不是我们偷懒。
 * 这一句是**如实说**，不是免责；判据只认这三个字，认不出就不提它。
 */
object SeatDraw {

    /**
     * 这一次能约的候选座位：先只留 `can` 为真的，顺序用现成的 [SeatPick.order]
     * （能约的排前面、同一桌按座号字母、桌号认不出的排在最后那一档）。
     *
     * 顺序**不跟着平台给的先后走**：同一份座位图换个顺序（或者平台改了返回顺序）
     * 挑出来的必须是同一个座位，否则用户每次刷新看到的都是另一个座位、事后也说不清。
     */
    fun candidates(seats: List<SeatJson.Seat>): List<SeatJson.Seat> =
        SeatPick.order(seats.filter { it.can })

    // ---------------------------------------------------------- 按书所在的书库优先

    /**
     * 从一条馆藏地里认出来的「这本书在哪一片」。
     *
     * 三个字段**各自独立**、认不出就是 `null`（或空集）：层号认不出、方位认不出、
     * 书库那段认不出，都不许拿别的字段顶上，更不许默认成某一层。
     *
     * @param floor 层号（`六楼` / `6层` / `六层` → 6）；**认不出回 `null`**
     * @param dirs 方位字（东 / 西 / 南 / 北 / 中），取自 `东书库` 那种**方位加地点词**的写法；
     *   认不出回空集
     * @param tags 书库那一段（`东书库` / `东阅览室` / `中区`）；认不出回空集
     */
    data class ShelfPlace(
        val floor: Int? = null,
        val dirs: Set<String> = emptySet(),
        val tags: Set<String> = emptySet()
    ) {
        /** 三样一个都没认出来（＝无偏好，[rank] 会把候选原样还回去） */
        val unknown: Boolean get() = floor == null && dirs.isEmpty() && tags.isEmpty()

        /** 认出来的那几段，给界面拼说明句用：`六楼、东、东书库`；一个都没认出来回空串 */
        val text: String
            get() {
                val parts = ArrayList<String>(3)
                if (floor != null) parts.add("${floor}楼")
                parts.addAll(dirs)
                parts.addAll(tags)
                return parts.joinToString("、")
            }
    }

    /** 无偏好。认不出馆藏地时用它，**不要用别的层顶上**。 */
    val NO_PLACE: ShelfPlace = ShelfPlace()

    /** 一本纸本书真正会用到的那一处馆藏地（[OpacJson.Holding.where] 那条临时馆藏地优先的口径不变） */
    fun placeOf(h: OpacJson.Holding?): ShelfPlace = place(h?.where.orEmpty())

    /**
     * 馆藏地字符串 → [ShelfPlace]。**认不出就回 [NO_PLACE]，不猜。**
     *
     * ## 认的是什么
     *  · **层号**：`[中文数字或阿拉伯数字]楼` 或 `[中文数字或阿拉伯数字]层`（`六楼` / `6层` /
     *    `六层` → 6）。真数据里的馆藏地形如 `总馆 - X62 六楼东书库`。同一个字符串里出现
     *    不止一处楼层写法时**取最大的那个**（`六楼东书库七层` 那种笔误取 7），这样挑中的
     *    不会是一个明显不是主层的数字。**认不出的（`二十五楼`、`零楼`、`0楼`）一律算没层号**。
     *  · **方位与书库**：先认 `东书库` / `西书库` / `东阅览室` 这种**方位加地点词**的连写，
     *    认到就把它整个当作一格；否则认 `东区` / `中区` / `南区` 这种**方位加单个位置字**。
     *    连写那一格**只取第一个**（`东书库` 已经说清方位了，后面再出现一个字多半是别的话）。
     *    `中` 单独出现**不算方位**（`总馆` 里那个「中」不在，但 `中区` 这种才认）。
     *
     * ## 刻意不认的（认了就回无偏好）
     *  · `总馆`、`总馆 - X62`、空串、`图书馆没写馆藏地` 这类 —— 里面没有楼层也没有书库方位；
     *  · 层号写着 `0楼` 的（当认不出；0 不是任何一层）。
     *
     * 单测钉着十几种写法，见 `SeatDrawTest` 的「从馆藏地认书库」那一组。
     */
    fun place(where: String): ShelfPlace {
        val t = where.trim()
        if (t.isEmpty()) return NO_PLACE
        val floor = placeFloor(t)
        val pair = placePair(t)
        return ShelfPlace(floor = floor, dirs = pair.first, tags = pair.second)
    }

    // ---------------------------------------------------------- 认与对（内部）

    /**
     * 馆藏地里的层号：`[数字]楼` 或 `[数字]层`。
     *
     * 同一个字符串里出现不止一处这种写法时取**最大**的那个；认不出的（`二十五楼`、`零楼`、
     * `0楼`）当没层号（回 `null`）。
     */
    private fun placeFloor(text: String): Int? {
        val hits = FLOOR_RE.findAll(text).mapNotNull { cnNumber(it.groupValues[1]).takeIf { n -> n > 0 } }
        return hits.maxOrNull()
    }

    /**
     * 馆藏地里那两段「方位」与「书库」。
     *
     * 三条路，按顺序试：
     *  ① [`东书库` / `东阅览室` 这种**方位加地点词的连写**]：`tags` 收**整个连写**（`东书库`），
     *     `dirs` 只收它**首字**（`东`）—— 首字**不许**进 `tags`：`书在七层东书库` 对
     *     `七层东书库北区` 应当是「方位对得上、书库也对得上，可**层号对不上**」＝**不算完全对得上**；
     *     首字要是也进了 tags，`tags` 就能被单独满足，那一处会被误当成「完全对得上」
     *     （真 JUnit 抓到过这一条：期望 2 分，实际 102 分）。
     *     认完连写**再看一眼紧跟其后**还有没有别的方位字（`东书库北区` 那种两条都写全的写法）；
     *  ② [WORD_RE]：方位加单个位置字（`东区` / `南区` / `西侧`）—— `dirs` 收首字、`tags` 收整段；
     *  ③ [midZone]：只写「中区」、前头没有方位字的写法（`五层中区`）。
     */
    private fun placePair(text: String): Pair<Set<String>, Set<String>> {
        val tag = PAIR_WORDS.firstOrNull { text.contains(it) }
        if (tag != null) {
            val dirs = HashSet<String>()
            dirs.add(tag.take(1))
            // 连写之后紧跟的第一个字若还是方位字（`东书库北区`），把「北」也收进方位那一格
            val after = text.substringAfter(tag).take(1)
            DIR_WORDS.firstOrNull { after.contains(it) }?.let { dirs.add(it) }
            return dirs to setOf(tag)
        }
        val m = WORD_RE.find(text) ?: return midZone(text)
        val dirs = HashSet<String>()
        dirs.add(m.groupValues[1])
        val after = m.groupValues[2]
        DIR_WORDS.firstOrNull { after.contains(it) }?.let { dirs.add(it) }
        return dirs to setOf(m.groupValues[1] + m.groupValues[2])
    }

    /**
     * 最后那条退路：**只写「中区」**、前头没有方位字的写法（`五层中区`）。
     *
     * 为什么必须有它：[WORD_RE] 认的是「方位字 + 一个位置字」（`东区`），`中` 不在
     * [DIR_WORDS] 里（它单独出现不算方位），所以 `五层中区` 在 [placePair] 前两条路里
     * 一条都走不通 —— 少了这条退路，`五层中区` 会落成「无偏好」，
     * 于是「书在五层中区」的书一点优先都拿不到（真机上就是「明明写着五层中区，却约到别处去」）。
     *
     * 方位那一格收 `中`、书库那一格收 `中区`：这样「对得上几分」那套判据照样能用
     * （区域名 `五层中区` 含 `中` 也含 `中区`）。
     * 真正的「认不出」（没有 `中` 字、或者另有别的方位字）回**空集对**。
     */
    private fun midZone(text: String): Pair<Set<String>, Set<String>> =
        if (text.contains(MID_ONLY) && DIR_WORDS.none { text.contains(it) }) {
            setOf(MID_ONLY) to setOf(MID_ONLY + SIDE_CHAR)
        } else {
            emptySet<String>() to emptySet()
        }

    /**
     * 一个区域名与 [preferred] 对上了几分：层号对上 1 分、方位对上 1 分、书库那一段对上 1 分
     * （[strict] 就是「有几样认出来的，就得了几分」）。
     *
     * 层号先认区域名里的（`六层东书库北区` → 6）；认不出就不给分 —— 这一层拿不到层名，
     * 所以**不拿别的东西凑**（界面那一侧传下来的层表在 `LibBookPane` 里，判据在那一层）。
     */
    private fun score(region: SeatJson.Region, preferred: ShelfPlace): Int = scoreOf(region.name, preferred)

    /** [score] 的字符串版：座位只知道自己挂在哪个区域名下，所以拿区域名替它算。 */
    private fun scoreOf(regionName: String, preferred: ShelfPlace): Int {
        var n = 0
        if (matchFloor(preferred.floor, floorNamed(regionName))) n += 1
        if (preferred.dirs.any { regionName.contains(it) }) n += 1
        if (preferred.tags.any { regionName.contains(it) }) n += 1
        return n
    }

    /**
     * **完全对得上**：认出来的那几样（层号 / 方位 / 书库）全都在区域名里。
     *
     * 判据必须**反着写**（「认得出来的一个都不许漏」而不是「对上一样就算」）：
     * 书在六楼东书库、座位约到七层东书库去，用户是会看出来的 —— 那就不算「先在那一处找」。
     * 三样一样都认不出来时回 `false`（无偏好不算「完全对得上」，见 [ShelfPlace.unknown]）。
     *
     * ## 「层号根本没认出来」不算完全对得上
     * 书那一条只写了 `东书库`（没有层号）时，[ShelfPlace.floor] 是 `null`。
     * 这时候**不许**把「没认出层号」当成「哪一层都行」：`七层东书库北区` 照样回 `false`
     * （真 JUnit 抓到过：把它算成完全对得上之后，书在「东书库」的时候
     * `rankKey(七层东书库北区)` 得 102 分、`rankKey(六层东书库北区)` 也是 102 分，
     * 两处被当成一样靠前）。层号没认出来时它落进「对得上一部分」那一档（2 分），
     * 与别的同分区域一起按 [rank] 的先后排在「全对上」那些的后面 —— 这才和 KDoc 说的一致。
     *
     * 每一样都是「**任一命中即可**」：
     *  · 层号：两边都认得出、而且相等（[matchFloor]）；
     *  · 方位：[ShelfPlace.dirs] 里有一个字出现在区域名里（`东书库北区` 对上 `{东, 北}`）；
     *  · 书库：[ShelfPlace.tags] 里有一段出现在区域名里（`东书库` 这一段，**整段**，见 [placePair]）。
     */
    private fun strict(regionName: String, preferred: ShelfPlace): Boolean {
        if (preferred.unknown) return false
        if (!matchFloor(preferred.floor, floorNamed(regionName))) return false
        if (preferred.dirs.isNotEmpty() && preferred.dirs.none { regionName.contains(it) }) return false
        if (preferred.tags.isNotEmpty() && preferred.tags.none { regionName.contains(it) }) return false
        return true
    }

    /** `六层东书库北区` → 6；认不出回 0 */
    private fun floorNamed(name: String): Int = FLOOR_RE.find(name)?.let { cnNumber(it.groupValues[1]) } ?: 0

    /** 层号对不对得上：两边都认得出、而且相等才算 */
    private fun matchFloor(a: Int?, b: Int): Boolean = a != null && b > 0 && a == b

    /**
     * 层号那一格里的数字：阿拉伯数字原样读（`6` → 6），中文数字按十位读
     * （`五` → 5、`十` → 10、`十二` → 12、`二十三` → 23）；认不出回 **0**。
     *
     * 只认 [CN_DIGITS] 里那九个字与 `十`，`两` 之类的一律算认不出 —— 楼层号不会用到它们。
     * **阿拉伯数字要先单独收口**：`CN_DIGITS['6']` 是不存在的，漏了这一步的话
     * `6层` / `6楼` 会被当成「层号认不出」（单测真抓到过这一条）。
     */
    private fun cnNumber(text: String): Int {
        val t = text.trim()
        if (t.isEmpty()) return 0
        t.toIntOrNull()?.let { return if (it > 0) it else 0 }
        val ten = t.indexOf('十')
        if (ten < 0) return CN_DIGITS[t[0]] ?: 0
        val high = if (ten == 0) 1 else CN_DIGITS[t[ten - 1]] ?: 0
        val low = if (ten == t.length - 1) 0 else CN_DIGITS[t[ten + 1]] ?: 0
        return high * 10 + low
    }

    /**
     * 已经按「能约」筛好、并且该按什么顺序试也排好的一批区域 → **把与 [preferred]
     * 同书库的排到最前面**（同一栋馆舍里挑座位用）。
     *
     * ## 两档，判据都是「认出来的那几样对不对得上」
     *  · **完全对得上**（[strict]：层号、方位、书库三样里认出来的那几样全对上，例如
     *    `六楼东书库` 对上 `六层东书库北区`）—— 排在**最前面**；
     *  · **对得上一部分**（只对上方位或只对上书库，例如 `七层东书库北区`）——
     *    排在完全对得上的后面，对上的项多的先来；
     *  · **一样都对不上**（0 分）—— 排在最后，保持传进来的先后。
     *
     * 排序是**稳定**的：同分保持传进来的先后，所以 [BookPlan.regionOrder] 那一套
     * （可约座位多的排前面）在每一档里面照样生效。
     *
     * [preferred] 认不出（[ShelfPlace.unknown]）时**原样回**（＝现在的行为），
     * 一批都没有对得上时也**原样回** —— 这两件事都要在界面文案里说清
     * （`LibText.BOOK_SEAT_PREFER_NOTE`）。**只排先后，不排除任何区域**。
     */
    fun rank(regions: List<SeatJson.Region>, preferred: ShelfPlace): List<SeatJson.Region> {
        if (regions.isEmpty() || preferred.unknown) return regions
        // 排序键：**完全对得上的先来，再按对上的项数**（写成一个整数，好读也好单测）
        return regions.sortedWith(compareByDescending { rankKey(it.name, preferred) })
    }

    /**
     * [rank] 的排序键：完全对得上 = 100 起步（对上的项数越多样数越高），只对上一部分 = 0…3。
     *
     * 抽成单独一个函数只为一件事：**这个键本身能在单测里直接钉住**（不用绕着排序去看结果），
     * 而排序只负责按它排（稳定排序，同分保持原顺序）。
     */
    fun rankKey(regionName: String, preferred: ShelfPlace): Int {
        if (preferred.unknown) return 0
        val n = scoreOf(regionName, preferred)
        return if (strict(regionName, preferred)) 100 + n else n
    }

    /**
     * [rank] 之后**完全对得上**的那几处（一个都没有就是空表）。
     *
     * 判据是 [strict]：认出来的那几样（层号 / 方位 / 书库）必须**全都**出现在区域名里。
     * 只要有一处完全对得上，界面就可以照实说「先在那一处找」；一处都没有时调用方说
     * 「没找到对得上的，按能约的几处按顺序问」（[LibText.bookSeatNoMatchNote]）。
     */
    fun matching(regions: List<SeatJson.Region>, preferred: ShelfPlace): List<SeatJson.Region> {
        if (regions.isEmpty() || preferred.unknown) return emptyList()
        return regions.filter { strict(it.name, preferred) }
    }

    /**
     * 馆藏地是不是**嵩山路校区**那一片的（真数据里长这样 —— `总馆 - 01 嵩山路流通库`）。
     *
     * 认这三个字就够了：那一片就是平台里的「东区图书馆」（`buildingId` 2），它那一层的
     * `isOpen` 实测是 0、座位图接口回 `code 1111`、正文是空的 ⇒ **现在真约不上**。
     * 调用方拿到 `true` 时应当**一条路都不给**（连座位图都不去要），只如实说明 + 留一颗
     * 能去「预约」那一格的按钮（见 `LibText.BOOK_SEAT_SONGSHAN`）。
     */
    fun sameBuildingLocked(where: String): Boolean = where.contains(SHONGSHAN_MARK)

    /**
     * 带回区域偏好的[挑一个][pick]。
     *
     * 与不带偏好的那一个的分工：这一个**先把「书所在那一片」那几个区域 id 交进来**
     * （[preferredRegionIds]，调用方用 [matching] 算出来的），抽签只在**落在那几个区域里**的
     * 座位上做 —— 书在六楼东书库时，抽出来的就是六层东书库北/南那两处的座位
     * （用户要的「随机预约六楼东书库的座位」）。
     *
     * ## 三条出口（判据一条都不许含糊）
     *  ① [preferredRegionIds] 里有座位 → 只在那些座位里按种子抽；
     *  ② 书所在那一片在这一批里**一个能约的座位都没有** → 回 `null`。
     *     **不许放宽**：用户要的是「先在六楼东书库那一片找」，那一处今天满员就该如实说
     *     「这一片里没空位」，而不是悄悄把他约到七层东书库去（他会按书的位置去六楼找）；
     *  ③ [preferredRegionIds] 是空集（[matching] 一处都没对上，或者调用方没给）→
     *     落回 [pick] 的老行为，一个座位都不少（「匹配不到才退回现在的行为」）。
     *
     * @param preferredRegionIds 「与书同书库」的那几个区域 id（[matching] 的结果）。
     *   空集 = 没有偏好 = 走老行为
     * @param preferRegionId 已经定死要用的那一处区域（0 = 没有）。**优先于另外两个**：
     *   调用方自己认出了区域时（例如「上一次那个区域」）以它为准，这一层不覆盖它。
     *   这种情况下判据同样是硬的：那一处里没有能约的座位就回 `null`
     * @return 挑中的座位；这一片里没有能约的座位、或者一个可约的都没有时回 `null`
     */
    fun pick(
        seats: List<SeatJson.Seat>,
        seed: Long,
        preferredRegionIds: Set<Int> = emptySet(),
        preferRegionId: Int = 0
    ): SeatJson.Seat? {
        val list = candidates(seats)
        if (list.isEmpty()) return null
        // ① 调用方自己认出了区域（例如「上一次那个区域」）：只在那一片里抽，一处都没有回 null
        if (preferRegionId > 0) {
            val id = indexOfRegion(list, preferRegionId, seed)
            return if (id < 0) null else list[id]
        }
        // ② 没有偏好（一处都没对上，或者调用方没给）：老行为，一个座位都不少
        if (preferredRegionIds.isEmpty()) return list[indexOf(list.size, seed)]
        // ③ 书所在那一片：只在这些座位上抽；这一片今天满员就如实回 null，绝不放宽到别的区域
        val index = indexOf(list.size, seed) { list[it].regionId in preferredRegionIds }
        return if (index < 0) null else list[index]
    }

    /**
     * 只认「这一批座位里有没有 [regionId] 那一处」的下标。
     *
     * [pick] 在处理「调用方点名的那一处区域」时用它：座位名里没有区域 id，能对的是
     * `SeatJson.Seat.regionId`（平台在每条座位上给了 `buildingLayerRegionId`）。
     * 一处都没抽到时回 **-1**（这时**不许放宽到全量**：那会变成「在别的区域里挑了一个」，
     * 与用户点开的那一处无关）。
     */
    private fun indexOfRegion(list: List<SeatJson.Seat>, regionId: Int, seed: Long): Int =
        indexOf(list.size, seed) { list[it].regionId == regionId }

    /**
     * 按种子算一个落在 `0 until count` 里的下标，但**只认 [allow] 为真的那些位置**。
     *
     * 用在哪：[pick] 只肯在「与馆藏地同书库」或「调用方点名的那一处区域」里抽，
     * 就得先知道那几处落在候选的第几位（`allow` 是与候选**逐位对应**的一串判断）。
     *
     * [allow] 为真的位置一个都没有时回 **-1**：那是**这一片里没有可约的座位**，
     * **不许悄悄退回全量** —— 悄悄退回去的后果是「以为只在六楼东书库那一片抽」，
     * 实际在整个馆里抽。用户原话是找不到再去别的区域，那句话由 [pick] 那一层挑明了写，
     * 不藏在这里。
     */
    fun indexOf(count: Int, seed: Long, allow: (Int) -> Boolean): Int {
        if (count <= 0) return -1
        val hits = (0 until count).filter(allow)
        if (hits.isEmpty()) return -1
        return hits[indexOf(hits.size, seed)]
    }

    /**
     * 从候选里挑一个。
     *
     * **先自己筛一遍**（[candidates]），所以调用方把整份座位图（含不可约的那些）交进来也对：
     * 「不可约的座位永远挑不中」这件事由这一层保证，不由调用方保证。
     *
     * @param seed 抽签的种子。同一个种子 + 同一份候选 = 同一个座位；换种子就是另一场抽签
     * @return 挑中的座位；**一个可约的都没有时回 `null`**（不拿一个不可约的顶上）
     */
    fun pick(seats: List<SeatJson.Seat>, seed: Long): SeatJson.Seat? {
        val list = candidates(seats)
        if (list.isEmpty()) return null
        return list[indexOf(list.size, seed)]
    }

    /**
     * 按种子算一个落在 `0 until count` 里的下标。
     *
     * [count] 不大于 1 时恒回 0（只有一个候选就是它，不必也不许取模）。
     */
    fun indexOf(count: Int, seed: Long): Int {
        if (count <= 1) return 0
        // `ushr` 之后一定非负，`%` 也就不可能回负数
        return ((mix(seed) ushr 1) % count).toInt()
    }

    /**
     * 把种子搅成一串看不出规律的长整数。
     *
     * 只用加减乘与异或（Kotlin 的 `Long` 溢出按补码回绕，正是这里要的），
     * 所以同一台设备、同一份候选、同一个种子，什么时候算都是同一个结果。
     * 三个魔数就是那一族标准混法的常数，写成负数字面量是为了不超出 `Long` 的范围。
     */
    private fun mix(seed: Long): Long {
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    // ---------------------------------------------------------- 常量

    /** 嵩山路校区在馆藏地里的那三个字（真数据 —— `总馆 - 01 嵩山路流通库`） */
    private const val SHONGSHAN_MARK = "嵩山路"

    /** 单独出现也算方位的那个字（`五层中区` 里的「中」）；别的方位字要跟着位置字才算 */
    private const val MID_ONLY = "中"

    /**
     * 方位字，与 `lib/SeatFilter.DIRECTIONS` 同一套五个字。
     *
     * **各写一份是故意的**：那一份是界面筛选 chips 的顺序，这一份是馆藏地解析要认的字，
     * 两边要改的理由不一样（界面加一个字就得让它出现在筛选栏上，这里加一个字只是多认一种写法）。
     */
    private val DIR_WORDS: List<String> = listOf("东", "西", "南", "北")

    /**
     * 方位加地点词的连写（先认这一批，认到就整格拿走）。
     *
     * 顺序就是匹配顺序：`东书库` 排在 `东阅览室` 前头只是因为它更长一档、先认更稳，
     * 两者不会同时出现在一个馆藏地里。
     */
    private val PAIR_WORDS: List<String> = listOf(
        "东书库", "西书库", "南书库", "北书库",
        "东阅览室", "西阅览室", "南阅览室", "北阅览室"
    )

    /**
     * 方位加单个位置字的写法：`东区` / `南区` / `西侧` / `北座` / `东库`。
     *
     * **方位字与位置字必须相邻**（`东区` 认、`东 区` 那种中间隔字的不认）。
     * 这一条不是洁癖，是**真踩过的坑**：有人把这条正则写成允许中间隔一个字的样子
     * （`[东西南北]区` 换成 `[东西南北].?区`），于是 `东书库` 被认成 `东区`（`东` + `书` + … 不对，
     * 是 `东` 后面隔一个字再撞上 `区` 这类写法），后果是书在「六楼东书库」时
     * `七层东书库北区` 被算成「完全对得上」（真 JUnit 抓到：期望 2 分、实际 102 分）。
     * 所以这条正则**只认相邻两个字**，一个字都不许放宽。
     */
    private val WORD_RE = Regex("([东西南北])(区|侧|座|库)")

    /**
     * [WORD_RE] 里那个「位置字」在「中区」这一种写法上用的那个字（`中` + 它 = `中区`）。
     *
     * 单独抽成常量只为一件事：正则里的 `区` 与 [midZone] 拼出来的 `中区` 必须是同一个字，
     * 两处各写一遍迟早会一边改了另一边没改（那会让 `五层中区` 又落回「无偏好」）。
     */
    private const val SIDE_CHAR = "区"

    /**
     * `[数字]楼` 或 `[数字]层`：数字可以是中文（一到九十九，与 `lib/SeatFilter` 同一个口径）
     * 也可以是阿拉伯数字。
     *
     * 前面那条 `(?<![一二三四五六七八九十])` 是必须的：`三层东书库八层` 这种笔误里，
     * 没有它的话「三层东」里那个「三层」也会被当一处楼层；有了它只会认到「八层」
     * （前面的「三」是中文数字，就把那个候选位置挡掉）。认出来的数字还要过 [cnNumber]：
     * 「二十五」这种三段以上的写法认不出，于是整条落成「层号认不出」——**不猜**。
     */
    private val FLOOR_RE = Regex("(?<![一二三四五六七八九十])([0-9]{1,3}|[一二三四五六七八九十]{1,2})[楼层]")

    private val CN_DIGITS = mapOf(
        '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )
}
