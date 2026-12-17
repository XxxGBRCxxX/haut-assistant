package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.net.api.CalendarText
import java.time.LocalDate

/**
 * 校历事件摊进课表的**全部判据**：哪些标在列头上、哪些画进格子里、落在第几节。
 *
 * ## 两类事件，判据只能来自字段
 * 教务这一版的校历（[CalendarText.Event]）只有 id / 名称 / 开始日期 / 结束日期
 * （另外两个字段是可选的地点与备注），日期一律被 `CalendarText.parse` 规范化成 `yyyy-MM-dd`：
 * **字段里根本没有「当天的起止时刻」这一项**。于是本层分成两条路：
 *
 *   1. [marks] —— **整天事件**：按天标在列头上。真实数据走的全是这一条。
 *   2. [timedBlocks] —— **精确到某天某时间段的事件**：只有 [timeOfDay] **真的**从字段里
 *      读出 `HH:mm`、而且结束晚于开始时，才画进格子里。
 *
 * 真实数据里第 2 条**恒为空**。这不是没写完，是教务没给：判不出来的一律按整天事件处理，
 * **绝不拿「看起来像」去编一个时段出来** —— 编出来的活动时刻会被用户当成真的去准备。
 * 哪一天教务真的把时刻写进字段，这一条路自动就通了，界面一个字都不用改。
 *
 * ## 为什么算在这里而不是画的那一层
 * [WeekGrid] 只画画（它的 KDoc 里写着这条分工）。一个事件属不属于这一周、
 * 是整天还是时段、时段落在第几节，全是能单测的算术，见 EventLayerTest。
 *
 * ## 与校历页的关系
 * 角标文字（「等 N 项」那种写法）这一层自己拼，没有去调 `CalendarScreenText.dayBadge`：
 * 这一层刻意只依赖纯 JVM 的东西（[CalendarText] / [TimeEngine] / java.time），
 * 单测才跑得起来，也不会为了四个字的拼接把 ui 层整个拖进来。两处写法必须一致。
 */
object EventLayer {

    /** 一周七天，列号与 [WeekLayout] 的七列一致（1 = 周一 … 7 = 周日）。 */
    const val DAYS = 7

    /** 列头上最多写几个事件名。窄列（一屏七列时约 51dp）放不下两个名字。 */
    const val BADGE_MAX_NARROW = 1

    /** 列头宽裕时最多写几个事件名（与校历页的 `dayBadge` 默认值一致）。 */
    const val BADGE_MAX = 2

    /** 字段里的时刻长这样。整条日期串里没有冒号时**一个都匹配不到**，这正是我们要的保守。 */
    private val TIME_RE = Regex("(\\d{1,2}):(\\d{2})")

    /**
     * 按天标记：某一天有哪几件事，以及其中有几件是跨天的。
     *
     * @param names 已去重、已丢掉空名字，顺序与 [CalendarText.onDate] 一致（按开始日期排好的）
     * @param multiDay 其中「开始日期 ≠ 结束日期」的条数。跨天的事只标其中一天会让人以为只考一天
     */
    data class DayMark(
        val day: Int,
        val date: String,
        val names: List<String>,
        val multiDay: Int = 0
    ) {
        val count: Int get() = names.size

        val has: Boolean get() = names.isNotEmpty()

        /**
         * 列头上写的那一行字：最多 [max] 个名字，多出来的写「等 N 项」。
         *
         * 与 `CalendarScreenText.dayBadge` 同一套说法（同一个事件在两个页面上写两个样，
         * 用户会以为是两件事）。N 用的是**命中总数**，不假装只有列出来那几个。
         */
        fun badge(max: Int = BADGE_MAX): String {
            if (names.isEmpty()) return ""
            if (max <= 0 || names.size <= max) return names.joinToString("、")
            return names.take(max).joinToString("、") + "等" + names.size + "项"
        }
    }

    /**
     * 画进格子里的一块校历活动。
     *
     * @param timeText 活动自己的时刻，`HH:mm-HH:mm`。来源是字段里真写着的时刻，不是算出来的
     * @param startPeriod / endPeriod 与课表格子同一套节次坐标，已夹到 1..[maxPeriod]
     */
    data class Block(
        val day: Int,
        val name: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val timeText: String,
        val place: String = "",
        /** 用户日程的数据库 id；校历事件为 0 */
        val id: Long = 0L
    ) {
        /** 与 `WeekLayout.Cell.key` 同一个用途：给 Compose 做 key，也用来去重 */
        val key: String get() = "evt#$day#$startPeriod-$endPeriod#$name" + (if (id != 0L) "#$id" else "")

        val periodLabel: String
            get() = if (startPeriod == endPeriod) "第 $startPeriod 节" else "第 $startPeriod-$endPeriod 节"
    }

    // ---------------------------------------------------------------- 判据

    /**
     * 这条事件的字段里**真的**写了当天的起止时刻吗；写不清就回 null。
     *
     * 起止两个字段都得有 `HH:mm`、而且结束要晚于开始；差一秒都不认（回 null = 按整天事件处理）。
     * 只认「分钟数」，不认时区、不认跨天：跨天的事件本来就该按天标。
     */
    fun timeOfDay(event: CalendarText.Event): Pair<Int, Int>? {
        val a = minutesIn(event.start) ?: return null
        val b = minutesIn(event.end) ?: return null
        if (b <= a) return null
        return a to b
    }

    /** 有当天的起止时刻（画进格子）还是整天（标列头）。 */
    fun isTimed(event: CalendarText.Event): Boolean = timeOfDay(event) != null

    /** 这一周里每天有哪些**整天**事件。算不出周一时回空表（一个字都不标）。 */
    fun marks(events: List<CalendarText.Event>, mondayIso: String): Map<Int, DayMark> {
        val monday = dateOf(mondayIso) ?: return emptyMap()
        if (events.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Int, DayMark>()
        for (i in 0 until DAYS) {
            val date = monday.plusDays(i.toLong())
            val hit = hitsOn(events, date).filter { !isTimed(it) }
            val names = hit.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
            if (names.isEmpty()) continue
            out[i + 1] = DayMark(
                day = i + 1,
                date = date.toString(),
                names = names,
                multiDay = hit.count { !sameDay(it.start, it.end) }
            )
        }
        return out
    }

    /**
     * 这一周里能画进格子的**时段事件**，按天、按起始节次排好。
     *
     * 一条都算不出来时回空表：宁可什么都不画，也不画一个位置不对的活动。
     * 落在作息之外（第 1 节之前、第 11 节之后）的时段**整条丢掉** ——
     * 课表上没有那一格，硬塞到第一节上会让用户以为活动是早上 8:30 开始的。
     */
    fun timedBlocks(
        events: List<CalendarText.Event>,
        mondayIso: String,
        rule: TimeEngine.TimeRule,
        maxPeriod: Int = WeekLayout.MAX_PERIOD
    ): List<Block> {
        val monday = dateOf(mondayIso) ?: return emptyList()
        if (events.isEmpty()) return emptyList()
        val slots = TimeEngine.buildSlots(maxPeriod, rule)
        val out = ArrayList<Block>()
        for (i in 0 until DAYS) {
            val date = monday.plusDays(i.toLong())
            for (e in hitsOn(events, date)) {
                val range = timeOfDay(e) ?: continue
                val periods = periodsOf(slots, range.first, range.second, maxPeriod) ?: continue
                out.add(
                    Block(
                        day = i + 1,
                        name = e.name.trim(),
                        startPeriod = periods.first,
                        endPeriod = periods.second,
                        timeText = clock(range.first) + "-" + clock(range.second),
                        place = e.place.trim()
                    )
                )
            }
        }
        return out.sortedWith(compareBy({ it.day }, { it.startPeriod }, { it.name }))
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 命中某一天的事件（含首尾）。
     *
     * 与 `CalendarText.onDate` 的区别：那边是拿**字符串区间**比的，字段里带上时刻
     * （例如 `2025-09-01T09:00`）时 `2025-09-01` 会比它小、判不中；这一层先取出日期部分再比。
     * 纯日期的数据两条路结果逐字相同。
     */
    private fun hitsOn(events: List<CalendarText.Event>, date: LocalDate): List<CalendarText.Event> {
        val iso = date.toString()
        return events.filter { e ->
            val s = dateOf(e.start) ?: return@filter false
            val t = dateOf(e.end) ?: return@filter false
            iso >= s.toString() && iso <= t.toString()
        }
    }

    /**
     * 从字段里取出日期。只认前 10 个字符的 `yyyy-MM-dd`，认不出再试整串，
     * 都认不出回 null（那一条事件整条丢掉，不猜）。
     */
    private fun dateOf(text: String): LocalDate? {
        val t = text.trim()
        if (t.isEmpty()) return null
        runCatching { LocalDate.parse(t.take(10)) }.getOrNull()?.let { return it }
        return runCatching { LocalDate.parse(t) }.getOrNull()
    }

    private fun sameDay(a: String, b: String): Boolean {
        val x = dateOf(a) ?: return false
        val y = dateOf(b) ?: return false
        return x == y
    }

    /** 串里的第一个 `HH:mm` 换算成「当天第几分钟」；没有、或者不合法就回 null。 */
    private fun minutesIn(text: String): Int? {
        val m = TIME_RE.find(text) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return h * 60 + min
    }

    /** 分钟数 -> `HH:mm`。自己拼，不走 Locale 相关的格式化。 */
    private fun clock(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return (if (h < 10) "0" else "") + h + ":" + (if (m < 10) "0" else "") + m
    }

    /**
     * 一个时间区间盖住了第几节到第几节（有交集就算盖住）。
     *
     * 完全落在作息之外时回 null —— 调用方据此丢掉这条，**不许**夹到第一节上。
     */
    private fun periodsOf(
        slots: Map<Int, Pair<String, String>>,
        startMin: Int,
        endMin: Int,
        maxPeriod: Int
    ): Pair<Int, Int>? {
        var first = 0
        var last = 0
        for (p in 1..maxPeriod) {
            val s = slots[p] ?: continue
            val a = TimeEngine.toMinutes(s.first) ?: continue
            val b = TimeEngine.toMinutes(s.second) ?: continue
            if (a < endMin && b > startMin) {
                if (first == 0) first = p
                last = p
            }
        }
        return if (first == 0) null else first to last
    }
}
