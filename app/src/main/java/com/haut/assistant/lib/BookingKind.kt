package com.haut.assistant.lib

/**
 * 「我的预约」按状态分类（纯逻辑，零 Android import，JVM 单测里跑得动）。
 *
 * ## 状态码从哪来（逐字照抄平台公开接口文档，一个字都没改）
 * `0:全部 1：已预约 2:已签到 3:临时离开 4：重新返回 5:已取消 6：已签退，7：已违约`
 *
 * 这份表只讲**座位预约**（`GET /stage-api/api/seatbook/user/mybooking`）那一种记录。
 * 实测回包长这样（`_work` 里的真样本）：`{"total":n,"rows":[{...,"id":9063423,`
 * `"bookingStatus":"7","startDate":"2026-10-15 19:55:00","endDate":"2026-10-15 22:00:00",`
 * `"regionName":"五层东书库北区","seatId":756,...}]}` —— 注意 `bookingStatus` 在真回包里是
 * **字符串**（"5" / "6" / "7"），`id` 才是数字；[SeatJson.Booking.status] 本来就是个 String，
 * 所以这一层只按字符串认，不做数字转换（`"07"` 与 `"7"` 是两回事）。
 *
 * ## 认不出就回 [Kind.UNKNOWN]，绝不猜
 * 传进来的可能是空串（平台没写）、`"abc"`、`"0"`（那是「查全部」用的筛选项，不是一条记录的
 * 状态）、`"8"`、以后平台新加的码、或者 `" 5 "` 这种带空白的。除了表上那七个码，
 * 一律回 [Kind.UNKNOWN]，界面照实说「状态认不出」——
 * **猜错的代价比认不出大得多**：把一条已违约的记录说成「进行中」，用户会以为座位还在手里。
 *
 * 特别说明 `"1000"`：它**不是文档那张表里的一条记录状态**，而是「我的预约」查询里的一个
 * **过滤值**（`bookingstatus=1000` = 2 已签到 / 3 临时离开 / 4 重新返回 三个码的聚合）。
 * 本工程另外两处（[SeatJson.Booking.statusText] 与 [BookingArchive.isActive]）都把真回包里
 * 出现的 `"1000"` 当「已签到」，所以这里**跟着按 [Kind.SIGNED] 收**（结论 = 进行中）——
 * 同一份数据在同一页里出现两种说法比「认不出」更糟；这条口径在 `BookingKindTest` 里钉着。
 * 除它以外，表上没有的码（`"0"`、`"8"`、`"abc"`…）一律回 [Kind.UNKNOWN]。
 *
 * ## 分组顺序为什么是固定的（[groupOrder]）
 * 界面上这四组是**可折叠的标题块**，顺序必须是常量而不是「按数据里第一次出现的顺序」：
 *   · 顺序跟着数据变的话，同一批记录换个排序（或翻页）就会让标题块上下跳，用户刚点开的
 *     折叠块会跑到别处去；
 *   · 未读/待办要排在前面（进行中 → 已签退 → 违约 → 已取消），认不出的一律垫底，
 *     因为它是我们看不懂的东西，不该挤占用户最关心的位置。
 * 所以 [groupOfBookings] 回的 Map 也按 [groupOrder] 的次序建键（`LinkedHashMap`），
 * 调用方直接遍历就能画。
 *
 * ## 给用户看的说明句里不写冒号
 * [lineOf] 与 [summary] 是说明句，工程里有一条硬约定：说明句里不许出现半角或全角冒号
 * （详情页会按冒号切栏目）。这两个函数自己**一个冒号都不加**；[lineOf] 里唯一带冒号的
 * 是时间串里的 `19:55`（那是时间本身，不算）。为此 [lineOf] 只按状态码给结论，
 * 不把平台的 `descr` 原话拼进去 —— 那是自由文本（[BookingArchive] 的 KDoc 已说明它没有
 * 枚举约束），可能自带冒号，也会和分组给的结论打架（记录分在「已取消」组、行里却写别的）。
 */
object BookingKind {

    /** 一行里段与段之间的分隔符（与 [SeatJson.Booking.timeText] 之外的界面行同一个写法） */
    private const val SEP: String = " · "

    /**
     * 我们认得出来的状态（对应文档里那七个码）。
     *
     * 顺序按「一条预约从约上到收场」的时间线排，[UNKNOWN] 永远在最后
     * （它不是一种状态，是「我们没看懂」）。
     */
    enum class Kind { BOOKED, SIGNED, LEFT, BACK, SIGNED_OUT, VIOLATED, CANCELED, UNKNOWN }

    /**
     * 界面上的四个折叠块（外加垫底的「认不出」）。
     *
     * 声明顺序就是默认的排列顺序，但**界面要用的顺序请取 [groupOrder]**：
     * 万一以后误改了这里的声明顺序，[groupOrder] 也会跟着变，两者就不会偷偷分叉。
     */
    enum class Group { RUNNING, DONE, VIOLATED, CANCELED, UNKNOWN }

    /**
     * 状态码 → [Kind]。表就是类头 KDoc 里那七个码，外加 `"1000"`（过滤用的聚合码，
     * 见类头说明：跟着 [SeatJson.Booking.statusText] 与 [BookingArchive.isActive] 按已签到收）。
     *
     * 前后的空白先收掉（平台偶尔会写成 `" 5 "`，与 [BookingArchive.isActive]、
     * [SeatJson.Booking.statusText] 一个口径）；收完还是认不出就回 [Kind.UNKNOWN] ——
     * 空串、`"abc"`、`"0"`、`"8"`、`"07"` 全在这一支里。
     */
    fun kindOf(status: String): Kind = when (status.trim()) {
        "1" -> Kind.BOOKED
        "2", "1000" -> Kind.SIGNED
        "3" -> Kind.LEFT
        "4" -> Kind.BACK
        "5" -> Kind.CANCELED
        "6" -> Kind.SIGNED_OUT
        "7" -> Kind.VIOLATED
        else -> Kind.UNKNOWN
    }

    /**
     * 一个状态的人话。逐字按需求给的写法（`4` 平台写作「重新返回」，这里说「已返回」）。
     *
     * 认不出的状态说「状态认不出」，**不写「未知」那种含糊词，也不编一个像样的状态**
     * —— 用户看到这四个字才知道该去平台上看原话，而不是以为我们替他说清了。
     */
    fun label(kind: Kind): String = when (kind) {
        Kind.BOOKED -> "已预约"
        Kind.SIGNED -> "已签到"
        Kind.LEFT -> "临时离开"
        Kind.BACK -> "已返回"
        Kind.SIGNED_OUT -> "已签退"
        Kind.VIOLATED -> "已违约"
        Kind.CANCELED -> "已取消"
        Kind.UNKNOWN -> "状态认不出"
    }

    /**
     * 状态 → 界面上的哪一组。
     *
     * `1`/`2`/`3`/`4` 都算**进行中**：约上了、签到、临时出去、又回来了，这四条都还占着座位，
     * 分成四组对用户没有意义。`6` 是正常用完（已签退），`7` 是违约，`5` 是自己取消 ——
     * 后两者虽然都「结束了」，但对用户的含义完全不同（一个是自己撤的、一个是被平台记了账），
     * 所以要分成两组，不能合成一堆「已结束」。
     */
    fun groupOf(kind: Kind): Group = when (kind) {
        Kind.BOOKED, Kind.SIGNED, Kind.LEFT, Kind.BACK -> Group.RUNNING
        Kind.SIGNED_OUT -> Group.DONE
        Kind.VIOLATED -> Group.VIOLATED
        Kind.CANCELED -> Group.CANCELED
        Kind.UNKNOWN -> Group.UNKNOWN
    }

    /**
     * 折叠块标题。
     *
     * 两组故意叫得比 [label] 短：标题是分组（「违约」），行里那句是这一条的状态（「已违约」）。
     * 「已签退」这一组没写成「已结束」：用户一眼要知道的是「我签退了没」，
     * 「已结束」把违约、取消也一起装进去了。
     */
    fun groupTitle(g: Group): String = when (g) {
        Group.RUNNING -> "进行中"
        Group.DONE -> "已签退"
        Group.VIOLATED -> "违约"
        Group.CANCELED -> "已取消"
        Group.UNKNOWN -> "状态认不出"
    }

    /**
     * 界面画折叠块的**唯一顺序**：进行中 → 已签退 → 违约 → 已取消 → 状态认不出。
     *
     * 固定成常量的理由见类头 KDoc（顺序跟着数据变会让标题块上下跳）。返回的是只读列表，
     * 调用方改不动它。
     */
    fun groupOrder(): List<Group> = ORDER

    private val ORDER: List<Group> = listOf(
        Group.RUNNING,
        Group.DONE,
        Group.VIOLATED,
        Group.CANCELED,
        Group.UNKNOWN
    )

    /**
     * 把一批预约按组归类，**空组不放进来**，键的顺序一律按 [groupOrder]。
     *
     * 三条保证：
     *   · 每一条记录都在**恰好一组**里（连状态认不出的也在 [Group.UNKNOWN] 里，
     *     绝不静默丢掉 —— 一条预约从界面上消失，比它出现在「认不出」那一组坏得多）；
     *   · 组内保持传入顺序（平台给的次序就是用户看惯的次序，不重排）；
     *   · 组与组之间的次序与传入顺序无关（先来一批「已签退」再夹几条「进行中」，
     *     出来的键还是 [groupOrder] 那个顺序）。
     */
    fun groupOfBookings(rows: List<SeatJson.Booking>): Map<Group, List<SeatJson.Booking>> {
        val bucket = LinkedHashMap<Group, MutableList<SeatJson.Booking>>()
        for (b in rows) {
            val g = groupOf(kindOf(b.status))
            val list = bucket[g]
            if (list == null) bucket[g] = arrayListOf(b) else list.add(b)
        }
        val out = LinkedHashMap<Group, List<SeatJson.Booking>>()
        for (g in ORDER) {
            val list = bucket[g] ?: continue
            if (list.isNotEmpty()) out[g] = list
        }
        return out
    }

    /**
     * 一条预约一行说明，形如 `五层东书库北区 01桌 B座 · 19:55–22:00 · 已签退`。
     *
     * 三段依次是「在哪儿 + 约的什么 · 时段 · 状态」，**哪一段是空的就不出现那一段**
     * （不留占位、也不留多余的分隔符：全空的记录只剩「状态认不出」这一句）。
     *
     * 取字段的地方都只借现成的东西：
     *   · 位置用 [SeatJson.Booking.where] 与 [SeatJson.Booking.what]。平台的 `seatName`
     *     常常已经把区域名写在里面了（`三层东书库南区 03桌 B座`），所以 [what] 里已经含
     *     [where] 时就不再补一遍，免得出现「五层东书库北区 五层东书库北区 01桌 B座」；
     *   · 时段只用 [SeatWindow] 已有的三个函数（[SeatWindow.dateOf] / [SeatWindow.minutesOf] /
     *     [SeatWindow.hhmm]）把 `2026-10-15 19:55:00` 收成 `19:55`，**不另立一套时间解析**；
     *     只有一头写得出就照实写那一头（另一头给「到 …」）；两头都认不出，这一段就不出现；
     *     跨天的那种（`23:00` 到次日 `01:00`）只写时刻会看成倒着走，退回
     *     [SeatJson.Booking.timeText] 那句带日期的写法；
     *   · 状态用 [label]，与 [groupOfBookings] 的分组同一个判据，行里说的话和它所在的组
     *     不会互相矛盾。
     */
    fun lineOf(b: SeatJson.Booking): String {
        val parts = ArrayList<String>(3)
        val place = placeOf(b)
        if (place.isNotBlank()) parts.add(place)
        val span = spanOf(b)
        if (span.isNotBlank()) parts.add(span)
        parts.add(label(kindOf(b.status)))
        return parts.joinToString(SEP)
    }

    /**
     * 一句话汇总，形如 `进行中 2 · 已签退 1 · 违约 1`。
     *
     * 只列**非零**的组、按 [groupOrder] 排序（顺序与界面上的折叠块一致，用户能把这句话
     * 和下面那几个标题块对上）；全是 0（或者表是空的）时回「这一页没有预约记录」——
     * 这里说的是**这一页**：平台是分页给的，别让用户以为「一条预约都没有」。
     *
     * 负数按 0 处理（数不出来就别写进去），不做四舍五入也不补零项。
     */
    fun summary(counts: Map<Group, Int>): String {
        val parts = ArrayList<String>(ORDER.size)
        for (g in ORDER) {
            val n = counts[g] ?: 0
            if (n > 0) parts.add("${groupTitle(g)} $n")
        }
        if (parts.isEmpty()) return "这一页没有预约记录"
        return parts.joinToString(SEP)
    }

    // ---------------------------------------------------------------- 私用的三段

    /**
     * 第一段：在哪儿 + 约的什么。
     *
     * [SeatJson.Booking.what] 是座位名（[SeatJson.Booking.isRoom] 为 true 时是房间名），
     * [SeatJson.Booking.where] 是区域 / 楼层 / 馆。座位名一般自己就带着区域名，
     * 所以只在它**没带**的时候把区域补在前面。两样都没有就回空串（这一段不出现）。
     */
    private fun placeOf(b: SeatJson.Booking): String {
        val where = b.where.trim()
        val what = b.what.trim()
        return when {
            what.isBlank() -> where
            where.isBlank() -> what
            what.contains(where) -> what
            else -> "$where $what"
        }
    }

    /** 第二段：时段。两头都取不到就回空串（这一段不出现）。 */
    private fun spanOf(b: SeatJson.Booking): String {
        val a = clockOf(b.start)
        val z = clockOf(b.end)
        if (a.isBlank() && z.isBlank()) return ""
        if (a.isNotBlank() && z.isNotBlank()) {
            // 跨天只写时刻会看成倒着走，退回 Booking 自己那句带日期的写法
            if (SeatWindow.dateOf(b.start) != SeatWindow.dateOf(b.end)) return b.timeText
            return "$a–$z"
        }
        return if (a.isNotBlank()) a else "到 $z"
    }

    /**
     * `2026-10-15 19:55:00` → `19:55`；`19:55` 这种只写时刻的也认。
     *
     * 认不出回**空串**（不是 `时间没写` 那种句子）：这一段要能被调用方整段丢掉。
     * 拆日期的活儿全交给 [SeatWindow.dateOf]（它认得出来才说明这个串是平台那种
     * 「日期 + 时刻」的写法），这里只做「把日期那一段拿掉」这一步。
     */
    private fun clockOf(stamp: String): String {
        val s = stamp.trim()
        if (s.isBlank()) return ""
        val day = SeatWindow.dateOf(s)
        val rest = if (day.isBlank()) s else s.substring(day.length).trim()
        val mins = SeatWindow.minutesOf(rest)
        return if (mins < 0) "" else SeatWindow.hhmm(mins)
    }
}
