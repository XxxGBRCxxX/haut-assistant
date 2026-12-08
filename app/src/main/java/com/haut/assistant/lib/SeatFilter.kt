package com.haut.assistant.lib

/**
 * 图书馆「预约」页的多选筛选（纯逻辑，零 Android import）。
 *
 * ## 四个维度，同一个维度里取并集
 * 界面上的 chips 分四组：[Query.buildings] 馆舍、[Query.layers] 楼层、[Query.dirs] 方位、
 * [Query.regions] 区域。**每一组都能多选**：用户心里想的是「三层的东书库和西书库都行」
 * 这种话，不是「先筛东、再筛西」的两步操作，所以同一组里东也勾了、西也勾了就是两个都要
 * （并集，见 [pick]）；四组之间是「与」——馆舍勾了莲花街、方位勾了东，就是莲花街里凡是带东的区域。
 *
 * 空集表示「这一维度不限」，**不是**「一个都不要」：没选就是没筛。
 *
 * ## 为什么最多只合并 [MAX_MERGE_REGIONS] 个区域
 * 平台一次只认一个区域的座位（座位图接口的 `regionid` 只收一个），所以「看座位」得按区域各拉一次。
 * 实测一个区域的座位图就有 64,665 字节（样本 `_work/lib/seat_layout.json`，那个区域 66 个座位），
 * 四个叠起来就是 250KB 上下，再多用户等不起、流量也不值当。
 * 所以 [toLoad] 无论筛出多少，最多回四个：**先按 layerId 再按 id 排序，然后截断**——
 * 排序放在截断前面，用户每次看到的才是同样那四个，不会这次少一个、下次换一个。
 *
 * ## 方位为什么从名字里认（平台没有这个字段）
 * 平台回包里只有 `regionList[].regionName` 与 `buildingLayerId`，**没有方位字段**，
 * 所以方位只能从区域名里认（[dirsOf]）。实测方位字只有 东 / 西 / 南 / 北 / 中，
 * 而且一个名字里可能占两个（`三层东书库北区` 既是东又是北），所以回的是集合不是单个字。
 * 楼层也是名字里认（[floorOf]，`五层` → 5），认不出回 0 —— **不拿 `buildingLayerId` 硬凑**：
 * 实测层 id 是 3、4、5…10 与 23，跟楼层号不是一回事。
 *
 * ## 馆舍
 * 实测只有两个：`1 莲花街图书馆`、`2 东区图书馆`（东区那层 `isOpen=0`）。
 * **`嵩山路` 不是座位馆舍**（那是藏书区），这里一个字都不提它。
 * 馆名不硬编码表，是从层名去掉楼层尾巴得来的（`莲花街图书馆三层` → `莲花街图书馆`）；
 * 认不出就不写那一段（见 [summary]）。
 */
object SeatFilter {

    /**
     * 方位字，界面上的 chips 就按这个顺序摆。
     *
     * 只有这五个（`三层东书库北区`、`五层中区`、`东阅览室`…）。
     * 顺序也是 [summary] 里方位那一段的拼接顺序，所以只在这里定一份，界面别再抄一遍。
     */
    val DIRECTIONS: List<String> = listOf("东", "西", "南", "北", "中")

    /**
     * 区域名里出现的方位字：`三层东书库北区` → 东、北 两个。
     *
     * 名字里一个方位字都没有（空串、只有楼层、乱七八糟的名字）回**空集**，不许瞎猜一个：
     * 猜错了就是把用户指到另一个书库。
     */
    fun dirsOf(regionName: String): Set<String> {
        if (regionName.isBlank()) return emptySet()
        return DIRECTIONS.filter { regionName.contains(it) }.toSet()
    }

    /**
     * 区域名里的楼层号：`五层中区` → 5、`十层西书库南区` → 10；认不出回 0。
     *
     * `东阅览室`、`西阅览室` 这类名字里根本没写楼层，回 0。**0 是「这个名字没写楼层」**，
     * 界面据此把它归到「楼层认不出」那一堆，别当成一层看。
     */
    fun floorOf(regionName: String): Int {
        val m = FLOOR_RE.find(regionName) ?: return 0
        return cnNumber(m.groupValues[1])
    }

    /**
     * 区域属于哪个馆舍：拿 `region.layerId` 去 [layers] 里找同 id 的那一层，回它的 `buildingId`。
     *
     * **找不到那一层就回 0**（传进来的层表不全、或这一层没了）。0 表示认不出，
     * 不猜成莲花街：认不出的区域在 [pick] 里只要勾了馆舍就选不中，这是故意的。
     */
    fun buildingOf(region: SeatJson.Region, layers: List<SeatJson.Layer>): Int =
        layers.firstOrNull { it.id == region.layerId }?.buildingId ?: 0

    /**
     * 一次筛选的条件。**四个维度都是多选，空集 = 不限**；[want] 是「几个人连座」。
     *
     * 多个维度之间是「与」；同一个维度内多个值是「或」（并集）——理由见 [SeatFilter] 的头注。
     *
     * @param buildings 馆舍 id（`builderInfo` 的 id：1 莲花街、2 东区）
     * @param layers 楼层 id（`layerList` 的 id，**不是楼层号**；要显示楼层号用 [floorOf]）
     * @param dirs 方位字，取值就是 [DIRECTIONS]；空集 = 不限
     * @param regions 区域 id（`regionList` 的 id）
     * @param want 几个人连座：1 = 一个人（每个可约座位都算），2/3/4 = 要几个挨着的
     */
    data class Query(
        val buildings: Set<Int> = emptySet(),
        val layers: Set<Int> = emptySet(),
        val dirs: Set<String> = emptySet(),
        val regions: Set<Int> = emptySet(),
        val want: Int = 1
    ) {
        /**
         * 选了几个维度（0…4）：界面用它决定要不要显示「清除筛选」。
         *
         * [want] **不算一个维度**：它是「约多久」那一块里的连座档位，跟筛不筛区域无关，
         * 所以只拨了连座档位时这个数还是 0、[isEmpty] 还是真。
         */
        val touched: Int
            get() {
                var n = 0
                if (buildings.isNotEmpty()) n += 1
                if (layers.isNotEmpty()) n += 1
                if (dirs.isNotEmpty()) n += 1
                if (regions.isNotEmpty()) n += 1
                return n
            }

        /** 一个维度都没选（界面据此把标题写成「还没挑区域」） */
        fun isEmpty(): Boolean = touched == 0
    }

    /**
     * 按条件筛区域，**保持 [all] 传进来的顺序**。
     *
     * 这一层不做任何重排（传进来是平台给的顺序、出去还是）：座位图该按什么顺序拉是 [toLoad] 的事，
     * 列表该按什么顺序画是界面的事，这里只负责「哪些留下」。
     */
    fun pick(all: List<SeatJson.Region>, layers: List<SeatJson.Layer>, q: Query): List<SeatJson.Region> =
        all.filter { r ->
            val byBuilding = q.buildings.isEmpty() || buildingOf(r, layers) in q.buildings
            val byLayer = q.layers.isEmpty() || r.layerId in q.layers
            val byDir = q.dirs.isEmpty() || dirsOf(r.name).any { it in q.dirs }
            val byRegion = q.regions.isEmpty() || r.id in q.regions
            byBuilding && byLayer && byDir && byRegion
        }

    /**
     * 筛选栏上那一行摘要，例如 `莲花街图书馆 · 5 层 · 东 · 3 个区域`。
     *
     * 三种形态：
     *   1. 一个维度都没选 → `还没挑区域`（这时无论连座档位拨到几都只回这一句，标题只答「挑没挑」）
     *   2. 只挑了区域 → `挑的是「五层中区」等 2 个区域`（把名字点出来，比只给数字有用）
     *   3. 其它 → 馆舍名、楼层、方位、区域个数，用 ` · ` 断开，缺哪段就不写哪段
     *
     * [Query.want] 大于 1 时在末尾补 ` · 3 连座`（want ≤ 1 不补）。
     * 馆名是从层名去掉楼层尾巴得来的，认不出就不写这一段，**不硬编一个馆名**。
     */
    fun summary(all: List<SeatJson.Region>, layers: List<SeatJson.Layer>, q: Query): String {
        if (q.isEmpty()) return "还没挑区域"
        val picked = pick(all, layers, q)
        val body =
            if (q.touched == 1 && q.regions.isNotEmpty()) regionOnly(picked)
            else parts(picked, layers, q)
        return if (q.want > 1) "$body · ${q.want} 连座" else body
    }

    /**
     * 座位格子上的字：`五层中区 01桌 B座` → `01桌 B`。
     *
     * 桌号与字母都要（一格放不下全名）：**认不出桌号就只回字母**（`散座 A座` → `A`），
     * 两样都认不出就照原样回座位名，一个字都不编。
     * 桌号认得出、字母认不出这种「半认得出」也只回桌号 —— 有它至少能对上桌。
     */
    fun seatLabel(seat: SeatJson.Seat): String {
        val table = SeatPick.tableOf(seat.name)
        val letter = SeatPick.letterOf(seat)
        return when {
            table.isNotBlank() && letter.isNotBlank() -> "$table $letter"
            table.isNotBlank() -> table
            letter.isNotBlank() -> letter
            else -> seat.name
        }
    }

    /** 一次最多合并几个区域的座位（一个区域的座位图就有六万多字节，见本 object 的头注） */
    const val MAX_MERGE_REGIONS: Int = 4

    /**
     * 这一次到底该拉哪几个区域的座位。
     *
     * 判定就是 [pick] 的结果 —— 用户明确勾了区域时，`regions` 那一维已经把结果收到那几个 id 上，
     * 所以「优先用勾的那些」不用另写一条分支。然后**按 layerId、再按 id 排序，截断到
     * [MAX_MERGE_REGIONS] 个**；排序在截断前面，超过四个时留哪四个是定死的。
     *
     * **不按 `canBook` 过滤**：`canBook=false` 只说明这个区域今天不能约，
     * 它的座位图照样有得看（哪个位置空着、只剩哪儿），拿可约性当拉不拉的判据会凭空少掉一片。
     */
    fun toLoad(all: List<SeatJson.Region>, layers: List<SeatJson.Layer>, q: Query): List<SeatJson.Region> =
        pick(all, layers, q)
            .sortedWith(compareBy<SeatJson.Region>({ it.layerId }, { it.id }))
            .take(MAX_MERGE_REGIONS)

    // ---------------------------------------------------------------- 内部

    /** 只挑了区域时的说法：一个名字，或者名字加个数 */
    private fun regionOnly(picked: List<SeatJson.Region>): String {
        val first = picked.firstOrNull() ?: return "挑的区域这次没在列表里"
        return if (picked.size <= 1) {
            "挑的是「${first.name}」"
        } else {
            "挑的是「${first.name}」等 ${picked.size} 个区域"
        }
    }

    /** 馆舍 / 楼层 / 方位 / 区域个数这四段，缺的跳过，用 ` · ` 接起来 */
    private fun parts(picked: List<SeatJson.Region>, layers: List<SeatJson.Layer>, q: Query): String {
        val out = ArrayList<String>()
        if (q.buildings.isNotEmpty()) {
            val names = q.buildings.sorted().mapNotNull { buildingNameOf(it, layers) }.distinct()
            if (names.isNotEmpty()) out.add(names.joinToString("、"))
        }
        if (q.layers.isNotEmpty()) {
            val floors = q.layers
                .mapNotNull { id -> layers.firstOrNull { it.id == id } }
                .map { floorOf(it.name) }
                .filter { it > 0 }
                .distinct()
                .sorted()
            if (floors.isNotEmpty()) out.add(floors.joinToString("、") + " 层")
        }
        if (q.dirs.isNotEmpty()) {
            val dirs = DIRECTIONS.filter { it in q.dirs }
            if (dirs.isNotEmpty()) out.add(dirs.joinToString("、"))
        }
        out.add("${picked.size} 个区域")
        return out.joinToString(" · ")
    }

    /** 馆名：拿这一馆任意一层的层名去掉楼层尾巴；认不出回 null（这一段就不写） */
    private fun buildingNameOf(buildingId: Int, layers: List<SeatJson.Layer>): String? {
        val layer = layers.firstOrNull { it.buildingId == buildingId } ?: return null
        val stripped = FLOOR_TAIL_RE.replace(layer.name.trim(), "").trim()
        return stripped.ifBlank { null }
    }

    /** 名字里的 `X层`（认一到九十九：`五层` → 五、`十一层` → 十一） */
    private val FLOOR_RE = Regex("([一二三四五六七八九十]{1,3})层")

    /** 层名结尾的楼层（`莲花街图书馆三层` 去掉「三层」就是馆名） */
    private val FLOOR_TAIL_RE = Regex("[一二三四五六七八九十]{1,3}层$")

    private val CN_DIGITS = mapOf(
        '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )

    /** 中文数字：`五` → 5、`十` → 10、`十二` → 12、`二十三` → 23；认不出回 0 */
    private fun cnNumber(text: String): Int {
        val t = text.trim()
        if (t.isEmpty()) return 0
        val ten = t.indexOf('十')
        if (ten < 0) return CN_DIGITS[t[0]] ?: 0
        val high = if (ten == 0) 1 else CN_DIGITS[t[ten - 1]] ?: 0
        val low = if (ten == t.length - 1) 0 else CN_DIGITS[t[ten + 1]] ?: 0
        return high * 10 + low
    }
}
