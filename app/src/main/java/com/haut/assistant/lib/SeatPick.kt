package com.haut.assistant.lib

/**
 * 「几个人坐一起」的算账（纯逻辑，零 Android import）。
 *
 * ## 为什么要自己算
 * 平台有一个 `/api/seatbook/continuitybooking/query`，但 2026-10-15 实测**它并不分组**：
 * 同一个区域、同一个时间窗下，它回的 `seatList` 与 `layout/query?isCan=1` **逐条相同**
 * （样本 `_work/lib/seat_hit.json` 里两边都是那 4 个 `isCan=1` 的座位）。
 * 也就是说「哪几个座位连在一起」得按座位名自己推。
 *
 * ## 座位名的规律（实测）
 * `三层东书库南区 03桌 B座` —— 前面是区域名，中间是桌号（`01桌`…`11桌`），最后是座号字母
 * （`A`…`F`，也见过 `I`：`06桌 I座`）。**同一桌内字母相邻就是挨着坐**，
 * 所以「N 个连座」= 同一桌里 N 个**连续字母**、且**每一个都 `isCan=1`**。
 *
 * 名字里没有「桌」的座位（如果有别的馆是散座）**不参与连座计算** ——
 * 认不出相邻关系时说「这几个挨着」就是骗人。
 */
object SeatPick {

    /** `三层东书库南区 03桌 B座` → `03桌`；认不出回空串 */
    fun tableOf(seatName: String): String {
        val m = TABLE_RE.find(seatName) ?: return ""
        return m.value
    }

    /** 座号字母：优先用平台给的 `seatShortName`（实测就是 `B`），没有才从名字里抠 */
    fun letterOf(seat: SeatJson.Seat): String {
        val s = seat.short.trim()
        if (s.isNotEmpty()) return s
        return LETTER_RE.find(seat.name)?.groupValues?.get(1)?.trim().orEmpty()
    }

    /** 一串连着的座位 */
    data class Block(val table: String, val seats: List<SeatJson.Seat>) {
        /**
         * 座位字母区间，如 `A–C`（只串了一个座位时就是它自己那一个字母）。
         *
         * 用 `–`（U+2013）而不是半角 `-`：座位名本身是半角连字符风格，
         * 中文里看着容易误解成减号。
         */
        val range: String
            get() {
                val a = seats.firstOrNull()?.short.orEmpty()
                val b = seats.lastOrNull()?.short.orEmpty()
                return if (seats.size <= 1) a else "$a–$b"
            }

        /**
         * 完整的一行标题，如 `03桌 B–D 座（3 个）`；只串了一个座位时是 `03桌 B 座（1 个）`
         * （[range] 那时就是它自己那一个字母，拼出来照样是一句整话）。
         *
         * 字母不是从 A 开始时也照样这么写（`06桌 I–K 座`）。
         * **注意它自带桌号与个数**：界面上要用 `LibText.blockLine`（那句说的是「3 个连座」），
         * 别把 label 拼进另一句话里，否则桌号与个数会出现两遍。
         */
        val label: String
            get() = "$table $range 座（${seats.size} 个）"
    }

    /**
     * 找所有「同一桌、字母连续、都可约、个数 ≥ [want]」的座位串。
     *
     * 同一桌如果有 `A B C D` 四个都空着，[want] = 2 时回的是**一整串** `A–D`
     * （不是三条两连座）：界面上让用户从这一串里挑一个，自己决定坐哪。
     * 排序：先按桌号（字典序，`01` < `02`），同桌按起始字母。
     *
     * ## 连座档位是 1 / 2 / 3 / 4
     * [want] ≤ 1 是**一个人坐**：每一个 `can` 的座位各成一块（`Block(table, listOf(seat))`），
     * 不要求相邻，也不要求桌号认得出来（一个人没有什么可猜的，认不出桌号那也是他自己那张座）。
     * [want] = 2/3/4 才走上面那套连座算账：同一桌、字母连续、个个都可约、个数够 [want]；
     * 一个都凑不出来就回空表（不是「有几个给几个」）。
     *
     * 单座为什么不另开一条路：界面拿的是**同一份座位数据、同一套排序**（先桌号、同桌按起始字母，
     * 见 [ORDER]），单座与连座得能在同一个列表里挨着排下来，所以两种都装进 [Block] 这一个模型，
     * 界面只管拿 `LibText.blockLine` 画一行。
     */
    fun blocks(seats: List<SeatJson.Seat>, want: Int): List<Block> {
        if (want <= 1) {
            return seats
                .filter { it.can }
                .map { Block(tableOf(it.name), listOf(it)) }
                .sortedWith(ORDER)
        }
        val out = ArrayList<Block>()
        val byTable = seats
            .filter { it.can }
            .mapNotNull { s ->
                val t = tableOf(s.name)
                if (t.isBlank()) null else t to s
            }
            .groupBy({ it.first }, { it.second })
        for ((table, list) in byTable) {
            val sorted = list.sortedBy { letterOf(it) }
            var run = ArrayList<SeatJson.Seat>()
            fun flush() {
                if (run.size >= want) out.add(Block(table, run.toList()))
                run = ArrayList()
            }
            for (s in sorted) {
                val prev = run.lastOrNull()
                if (prev == null) {
                    run.add(s)
                } else if (isNext(letterOf(prev), letterOf(s))) {
                    run.add(s)
                } else {
                    flush()
                    run.add(s)
                }
            }
            flush()
        }
        return out.sortedWith(ORDER)
    }

    /**
     * 列表顺序：**能约的排前面**（用户要的是「我现在能坐哪」），
     * 同组内按桌号 + 字母排；不能约的排后面，顺序也一样。
     *
     * 用稳定排序而不是分组再拼，保证「同样一份数据每次都是同一个顺序」
     * （与 `net/api/ExamTable.columnOrder` 同一条规矩：排版不许随平台给的顺序变）。
     */
    fun order(seats: List<SeatJson.Seat>): List<SeatJson.Seat> =
        seats.sortedWith(compareByDescending<SeatJson.Seat> { it.can }.thenBy { tableOf(it.name) }.thenBy { letterOf(it) })

    /**
     * 座号字母是不是紧挨着的下一个（`A`→`B`；`F`→`G`；`I`→`J`）。
     *
     * **两端都必须是单个 A-Za-z**，而且大小写不同也算相邻（统一按大写比）：
     * 只比字符差的话 `Z`→`[`、`9`→`:`、`z`→`{` 也会被当成相邻
     * （平台真回的是单字母大写，但短名是平台说了算的字段，不能让一个怪值把两排座位粘起来）。
     */
    private fun isNext(a: String, b: String): Boolean {
        val ca = a.trim().firstOrNull()?.uppercaseChar() ?: return false
        val cb = b.trim().firstOrNull()?.uppercaseChar() ?: return false
        if (ca !in 'A'..'Z' || cb !in 'A'..'Z') return false
        return cb - ca == 1
    }

    /**
     * 块与块之间的顺序：先桌号（字典序，`01` < `02`），同桌按起始字母。
     *
     * 单座（[blocks] 的 want ≤ 1 那一路）与连座共用这一份：同一份数据、同一套排序，
     * 两种块才能在界面上挨着排下来。桌号认不出时是空串，空串在字典序里最小 ——
     * 那几张「桌号认不出」的块排在整列最前面，位置是定死的（不是随平台给的顺序飘）。
     */
    private val ORDER: Comparator<Block> = compareBy<Block>({ it.table }, { letterOf(it.seats.first()) })

    private val TABLE_RE = Regex("[0-9]+桌")

    private val LETTER_RE = Regex("([A-Za-z])座")
}
