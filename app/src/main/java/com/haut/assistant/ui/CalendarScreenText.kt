package com.haut.assistant.ui

import com.haut.assistant.net.api.CalendarText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * 「校历」这一页要显示的每一行文字。
 *
 * ## 为什么单独一层
 * 「校历算得对不对」和「画得对不对」是两件事：前者用普通 JVM 单测就能逐条钉住，
 * 后者只能到设备上看。所以凡是会上屏的字都在这里生成，页面只负责把它们摆上去。
 * 这一层**零 Android 依赖**（只 import `java.time` 与 [CalendarText]），
 * [CalendarScreenTextTest] 直接喂事件列表与日期。
 *
 * ## 一条不许破的规矩：不许把「没拉到」说成「没有安排」
 * 「这次没拉到校历」与「拉到了、这段时间真的没排事情」对用户是两件事：
 * 前者该重试，后者才该放心。而这两种情况在数据上**都表现为一个空列表**，
 * 靠 `events.isEmpty()` 是分不出来的 —— 所以每个会说「没有安排」的函数都要一个
 * 显式的 `loaded` 参数：调用方必须当场表态这次到底拉没拉到，猜不了也躲不掉。
 * （与 `GdPage` 把 `onBack` 设成可空是同一个道理：不给默认值，逼调用方想一下。）
 *
 * ## 日期一律由调用方传入
 * 这一层**不读系统时间**，读时钟的地方只有页面那一处。否则每个月的 29 号、
 * 每年的最后一天都会有一条测试莫名其妙地红，而且「今天」到底是什么时候
 * 在测试里根本钉不住。
 */
object CalendarScreenText {

    /** 「接下来 N 天」的 N：顶部那块「今天」之外再往后看一周。 */
    const val WEEK_DAYS = 7

    /** 今天真的没有安排 */
    const val NO_TODAY = "今天校历上没有安排"

    /** 这段区间真的没有安排 */
    const val NO_RANGE = "这几天校历上没有安排"

    /** 拉到了、但整份校历里一条事件都没有（与「没拉到」是两件事） */
    const val NO_EVENT_AT_ALL = "这次拉到的校历里一条事件也没有"

    /** 没拉到校历（今天那一块） */
    const val NOT_LOADED_TODAY = "校历还没拉到，今天有没有安排还不知道"

    /** 没拉到校历（区间那一块） */
    const val NOT_LOADED_RANGE = "校历还没拉到，这几天有没有安排还不知道"

    /** 没拉到校历（总览那一行）。**不许改写成「0 条事件」**。 */
    const val NOT_LOADED_ALL = "校历还没拉到，这次一共有几条事件也说不准"

    /** 日期本身认不出来（抬头、或某一行的事件起止） */
    const val DATE_UNKNOWN = "日期认不出来"

    /** 今天这个日期认不出来 */
    const val TODAY_DATE_UNKNOWN = "今天这个日期认不出来，先刷新一次"

    /** 区间两端的日期认不出来，或者前后颠倒了 */
    const val RANGE_UNKNOWN = "这段时间的日期认不出来，先刷新一次"

    /** 事件的天数算不出来（起止日期里有一个不合法） */
    const val DAYS_UNKNOWN = "天数认不出来"

    /** 事件没有名字时的占位（[CalendarText.parse] 不会产出这种事件，防的是手工造的） */
    const val NAME_UNKNOWN = "未命名"

    /** 「全部事件」那一块的段落标题 */
    const val ALL_EVENTS_TITLE = "全部事件（按月）"

    /** 没拉到校历（「全部事件」那一块） */
    const val NOT_LOADED_ALL_EVENTS = "校历还没拉到，这学期一共有哪些事件、在哪几个月都还不知道"

    /** 月份标题上那句「共 N 条」里的 N 算得出、但一条都没有时（理论上到不了，防的是手工造的组） */
    const val MONTH_EMPTY = "这个月没有事件"

    /** 事件的地点前缀（教务给了第 5 段才写） */
    const val PLACE_PREFIX = "地点："

    /** 事件的备注前缀（教务给了第 6 段才写） */
    const val NOTE_PREFIX = "备注："

    // ---------------------------------------------------------------- 抬头

    /**
     * 顶部那句「今天是 2026-10-13 星期二」。
     *
     * 日期由调用方传（页面从 [java.time.LocalDate.now] 取），认不出就如实说认不出 ——
     * **不许**编一个「星期一」出来：抬头写错星期，下面整块安排都会被看错。
     */
    fun header(date: String): String {
        val d = dayOf(date) ?: return DATE_UNKNOWN
        return "今天是 " + d.toString() + " " + weekdayZh(d)
    }

    // ---------------------------------------------------------------- 今天

    /**
     * 今天有哪几件事，一行一件（`名称 · 起止 · 共几天`）。
     *
     * @param loaded 这次到底拉没拉到校历。false 时**只**说没拉到，绝不落到
     *   [NO_TODAY] —— 那会把「不知道」说成「没有」。
     */
    fun todayLines(
        events: List<CalendarText.Event>,
        date: String,
        loaded: Boolean
    ): List<String> {
        if (!loaded) return listOf(NOT_LOADED_TODAY)
        if (dayOf(date) == null) return listOf(TODAY_DATE_UNKNOWN)
        val hit = CalendarText.onDate(events, date)
        if (hit.isEmpty()) return listOf(NO_TODAY)
        return hit.map { rowOf(it) }
    }

    // ---------------------------------------------------------------- 一段区间

    /**
     * [from, to] 这几天里的事件，按开始日期排序，一行一件。
     *
     * `from` / `to` 认不出来、或 `from` 晚于 `to` 时**不当成「没有安排」**：
     * 那多半是调用方算错了日期，说成「这几天没排事情」就是在替教务打包票。
     */
    fun weekLines(
        events: List<CalendarText.Event>,
        from: String,
        to: String,
        loaded: Boolean
    ): List<String> {
        if (!loaded) return listOf(NOT_LOADED_RANGE)
        val a = dayOf(from)
        val b = dayOf(to)
        if (a == null || b == null || b.isBefore(a)) return listOf(RANGE_UNKNOWN)
        // inRange 保留入参顺序，而调用方可能给的是任意顺序（缓存读回来、手工造的事件），
        // 所以这里显式再排一次：开始日期 -> 结束日期 -> 名称，与 CalendarText.parse 一致。
        val hit = CalendarText.inRange(events, from, to)
            .sortedWith(compareBy<CalendarText.Event>({ it.start }, { it.end }, { it.name }))
        if (hit.isEmpty()) return listOf(NO_RANGE)
        return hit.map { rowOf(it) }
    }

    /**
     * 「接下来 7 天（2026-10-14 至 2026-10-20）」这样的段落标题。
     *
     * 区间算不出来时只留「接下来 7 天」这半句，**不写一对空日期**。
     */
    fun rangeTitle(days: Int, from: String, to: String): String {
        val head = if (days <= 0) "接下来" else "接下来 " + days + " 天"
        if (dayOf(from) == null || dayOf(to) == null) return head
        return head + "（" + from + " 至 " + to + "）"
    }

    // ---------------------------------------------------------------- 总览

    /**
     * 一整行的总览：一共几条事件、覆盖到哪一天。
     *
     * 名称重复时补一句「几种名称」—— 教务把同一次考试拆成好几条是很常见的，
     * 只说「12 条」会让人以为有 12 件事。日期一条都认不出时**不报覆盖范围**。
     */
    fun overviewLine(events: List<CalendarText.Event>, loaded: Boolean): String {
        if (!loaded) return NOT_LOADED_ALL
        if (events.isEmpty()) return NO_EVENT_AT_ALL
        val names = CalendarText.distinctNames(events).size
        val nameNote = if (names < events.size) "（" + names + " 种名称）" else ""
        val dated = events.filter { CalendarText.daysOf(it) > 0 }
        if (dated.isEmpty()) {
            return "一共 " + events.size + " 条事件" + nameNote + "，但没有一条的日期认得出"
        }
        val first = dated.minOf { it.start }
        val last = dated.maxOf { it.end }
        return "一共 " + events.size + " 条事件" + nameNote + "，从 " + first + " 到 " + last
    }

    // ---------------------------------------------------------------- 按月分组

    /**
     * 「全部事件」那一块要摆的**一行**：月份标题那一行，或者一条事件那一行。
     *
     * @param lead 行首那截文字。月份标题行就是标题（如「2025 年 9 月 · 共 2 条事件」），
     *   事件行就是日期那截（如「2025-09-15」）。
     * @param body 行尾那段说明，可空。事件行是「标题 · 起止 · 共几天 · 地点 · 备注」，
     *   月份标题行为空。
     */
    data class MonthRow(val lead: String, val body: String = "")

    /**
     * 「2025 年 9 月 · 共 2 条事件」这样的月份小节标题。
     *
     * `key` 认不出来时（分组是外面造出来的）**不编月份**，直接把 key 原样写出来 ——
     * 写一个错的月份会把事件归到错的那个月。
     */
    fun monthTitle(key: String, count: Int): String {
        val head = monthNameOf(key) ?: key
        return if (count <= 0) head + " · " + MONTH_EMPTY else head + " · 共 " + count + " 条事件"
    }

    /**
     * 「全部事件」那一块的每一行，**按年月键升序、月内按日期升序**。
     *
     * ## 版式（与页面上的摆法逐字对应）
     * 每个有内容的月份一节：先一行月份标题，再是这个月的事件各一行。
     * 事件行 = 日期 + 名称 + 起止 + 共几天（+ 有的话：地点、备注、延续到几月、当天第几条）。
     * 日期写成完整的年月日，不用「09-15」这种缩写。
     *
     * ## 为什么不与「今天 / 接下来 7 天」重复到看不出关系
     * 上面那两块是**当前视角**（今天是哪天、这一周要准备什么），只挑命中今天与本周的事件；
     * 这一块是**全量索引**（这一学期到底有哪些事件、第一个月是哪个月）。
     * 同一件事因此会出现在两处 —— 这是有意的，页面在「今天」那一节前写明了分工。
     *
     * ## 日期认不出来的那些**不许消失**，也不许看着像真日期
     * 它们进不了任何月份分组（没有月份就无处可归）。这里把它们统一放在
     * 「日期认不出来」那一节，行首写教务写的原文（可能是空的，也可能是一串
     * 认不出的数字），说明段由 [undatedBody] 生成：**先说「日期认不出来」，
     * 再把原文如实附在括号里** —— 丢掉不提等于悄悄吃了教务的数据，而原文写成一行
     * 跟一条真日期长得一模一样，用户会当成安排去准备。
     *
     * ## 同一天好几条
     * 同一天里有多条事件时，每条后面补一句「同一天还有 N 条」—— 教务把同一次考试
     * 拆成好几条很常见，只写「同一天」两张一模一样的行用户会以为界面重了。
     *
     * @param loaded 这次到底拉没拉到校历。false 时只说没拉到，绝不落到「一条事件也没有」。
     */
    fun monthRows(events: List<CalendarText.Event>, loaded: Boolean): List<MonthRow> {
        if (!loaded) return listOf(MonthRow(NOT_LOADED_ALL_EVENTS))
        val out = ArrayList<MonthRow>(events.size + 8)
        for (g in CalendarText.monthGroups(events)) {
            out.add(MonthRow(monthTitle(g.key, g.events.size)))
            for (e in g.events) {
                out.add(MonthRow(eventLead(e), eventBody(e) + sameDaySuffix(e, g.events)))
            }
        }
        // 日期认不出来的那一节按**名称**排：`CalendarText.undated` 保持入参顺序（那是它的
        // API 契约，`CalendarTextTest` 钉着），教务给的顺序本来也没什么道理，界面上按名字排才稳定。
        // 行首用**事件名**，不能用 `eventLead`：那里摆的正是认不出来的那一串原始日期
        // （`2026-13-45`），搁在行首会被读成一个真实安排 —— 与这一节的用意正好相反。
        val undated = CalendarText.undated(events).sortedBy { it.name }
        if (undated.isNotEmpty()) {
            out.add(MonthRow(DATE_UNKNOWN_SECTION))
            for (e in undated) {
                val name = e.name.trim().ifEmpty { NAME_UNKNOWN }
                out.add(MonthRow(name, eventBody(e)))
            }
        }
        if (out.isEmpty()) {
            // body 故意不空：这一行是「一句话」，不是月份标题（界面上靠 body 空不空分两种样子）
            out.add(MonthRow("一条事件也没有", NO_EVENT_AT_ALL))
        }
        return out
    }

    /** 「日期认不出来」那一小节的标题 */
    const val DATE_UNKNOWN_SECTION = "日期认不出来的事件"

    /**
     * 事件行的行首：完整年月日（`2025-09-15`）。
     *
     * 开始日期认不出来时写 [DATE_UNKNOWN]，**不写一个「开始日期」的空位** ——
     * 用户看到空位只会以为这一行没排好。
     */
    fun eventLead(e: CalendarText.Event): String {
        val start = e.start.trim()
        return if (start.isEmpty()) DATE_UNKNOWN else start
    }

    /**
     * 事件行的说明段：`名称 · 起止 · 共几天`，后面按需接地点、备注、跨月提示；
     * 日期认不出来时改成 [undatedBody]（先说认不出来，再如实附上教务原文）。
     *
     * 与 [rowOf]（今天 / 这几天 / 点开某天都用它）的区别有两个：
     * 1. 这条是按月列表里的，**可能要多说一句「并延续到 X 月」** —— 今天那一块本来就是
     *    「今天命中」，说延续反而啰嗦；按月索引里不说就会让跨月的事件看着只属于一个月；
     * 2. 日期读不出来的行**要先说「日期认不出来」**，不能说成 `2026-13-45 至 2026-13-50`
     *    这种看着像真日期的数字（理由见 [undatedBody]）。
     */
    fun eventBody(e: CalendarText.Event): String {
        val extras = extraOf(e)
        val base = if (CalendarText.monthKey(e).isEmpty()) undatedBody(e) else rowOf(e)
        if (extras.isEmpty()) return base
        return base + " · " + extras.joinToString(" · ")
    }

    /**
     * 日期认不出来的事件那一行：先说「日期认不出来」，再把教务原文如实附上。
     *
     * ## 为什么先说认不出来、而不是只写教务原文
     * `2026-13-45 至 2026-13-50` 写成一行跟一条真日期**长得一模一样**，
     * 读屏念出来也是「二〇二六年十三月四十五日」。前面不写「日期认不出来」，
     * 用户会把它当成一个安排去准备。所以判据那一句必须在**行首**，原文放在括号里当证据。
     *
     * ## 为什么还要附原文
     * 只写「日期认不出来」用户没法向我们说清是哪一条、也没法自己去教务核；
     * 原文是这条事件唯一能对上号的东西。教务一个字都没写时不编括号内容。
     */
    fun undatedBody(e: CalendarText.Event): String {
        val start = e.start.trim()
        val end = e.end.trim()
        val raw = when {
            start.isEmpty() && end.isEmpty() -> ""
            start.isEmpty() -> end
            end.isEmpty() || end == start -> start
            else -> start + " 至 " + end
        }
        // 教务一个字都没写：说清是**它没写**，而不是我们没读出来 ——
        // 只写「日期认不出来」用户会以为是解析失败，跑去刷新也刷不出日期来
        return if (raw.isEmpty()) {
            DATE_UNKNOWN + "（教务没写日期）"
        } else {
            DATE_UNKNOWN + "（教务写的是 " + raw + "）"
        }
    }

    /**
     * 事件行的附加段（地点 / 备注 / 跨月提示），按固定顺序拼；三个都没有时回空列表。
     *
     * 单独拗成一个函数是为了让 [eventBody] 与 [rowOf] 的分工看得清楚：
     * `rowOf` 负责「名称 · 起止 · 共几天」，这里只负责那三样可有可无的补充。
     */
    fun extraOf(e: CalendarText.Event): List<String> {
        val extras = ArrayList<String>(3)
        if (e.place.isNotBlank()) extras.add(PLACE_PREFIX + e.place.trim())
        if (e.note.isNotBlank()) extras.add(NOTE_PREFIX + e.note.trim())
        val span = spanNote(e)
        if (span.isNotBlank()) extras.add(span)
        return extras
    }

    /**
     * 跨月时后面那句「并延续到 2026 年 1 月」；不跨月、或日期认不出来时回空串。
     *
     * 跨年的月份由 [monthNameOf] 带上年份，不会指错月份。
     */
    fun spanNote(e: CalendarText.Event): String {
        if (!CalendarText.spansMonth(e)) return ""
        // 用「结束日期到结束日期」造一个只为了取月份的事件（monthKey 只看开始日期）
        val to = monthNameOf(CalendarText.monthKey(CalendarText.Event(e.id, e.name, e.end, e.end)))
        if (to.isNullOrBlank()) return ""
        return "并延续到 " + to
    }

    /**
     * 「2026 年 1 月」；`key` 不是 `yyyy-MM` 时回 null。
     *
     * 年份一律写出来：校历跨年，只写「1 月」会让用户分不清是这个学期还是下个学期。
     */
    fun monthNameOf(key: String): String? {
        val s = key.trim()
        if (s.length != 7 || s[4] != '-') return null
        val year = s.substring(0, 4).toIntOrNull() ?: return null
        val month = s.substring(5, 7).toIntOrNull() ?: return null
        if (month < 1 || month > 12) return null
        return year.toString() + " 年 " + month + " 月"
    }

    /**
     * 同一天还有别的事件时补的那一句；只有一条时不补。
     *
     * 用「开始日期相同」判断同一天：按月列表里一条事件只出现在它开始的那个月，
     * 拿结束日期去比会把「这一段时间内有几条」也搅进来，那不是这一行要说的事。
     */
    fun sameDaySuffix(e: CalendarText.Event, monthEvents: List<CalendarText.Event>): String {
        val day = e.start.trim()
        if (day.isEmpty()) return ""
        val same = monthEvents.count { it.start.trim() == day }
        if (same <= 1) return ""
        return " · 同一天还有 " + (same - 1) + " 条"
    }

    // ---------------------------------------------------------------- 日期工具

    /**
     * 日期往后推几天，认不出回空串。
     *
     * 页面用 `addDays(今天, 1)` 与 `addDays(今天, WEEK_DAYS)` 算出「接下来」那一段。
     * 回空串时上层会因为区间认不出而说「日期认不出来」，**不会**说成「没有安排」。
     */
    fun addDays(date: String, days: Int): String {
        val d = dayOf(date) ?: return ""
        return d.plusDays(days.toLong()).toString()
    }

    // ---------------------------------------------------------------- 课表网格上标事件

    /**
     * 显示的第 [week] 周对应的周一（`yyyy-MM-dd`）；算不出来回空串。
     *
     * [firstMondayIso] 是「本学期第一周的周一」（设置里那一项，或学期起始日）。
     * `week <= 0`、或者 firstMonday 认不出来时回空串 —— 上层据此**一个字都不标**，
     * 而不是把事件标到错的日期上。标错比不标糟得多：用户会按错的那几天去准备考试。
     */
    fun mondayOfWeek(week: Int, firstMondayIso: String): String {
        if (week <= 0) return ""
        val base = dayOf(firstMondayIso) ?: return ""
        return base.plusWeeks((week - 1).toLong()).toString()
    }

    /**
     * 这一周里每天有哪些事件：列号（1 = 周一 … 7 = 周日） → 事件名列表。
     *
     * 只列**真有事件**的那几天（没有事件的日期不出现在 map 里，上层不必再过滤一遍）。
     * [mondayIso] 认不出来时回空 map（同上：宁可什么都不标）。
     *
     * 名字为空的丢掉：在网格上标一个空角标等于没标；同一天的重名只留一个
     * （教务一天挂两条同名事件时，标两遍也还是那一行字）。
     */
    fun eventsByDay(events: List<CalendarText.Event>, mondayIso: String): Map<Int, List<String>> {
        val monday = dayOf(mondayIso) ?: return emptyMap()
        val out = LinkedHashMap<Int, List<String>>()
        for (i in 0 until WEEK_DAYS) {
            val date = monday.plusDays(i.toLong()).toString()
            val names = CalendarText.onDate(events, date)
                .map { it.name.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            if (names.isNotEmpty()) out[i + 1] = names
        }
        return out
    }

    /**
     * 网格角标上那一行字：最多 [max] 个事件名，多出来的写「等 N 项」。
     *
     * 与 [CalendarText.labelOf] 的区别是**这里能指定上限**（课表列宽只有 78dp，
     * 两个名字就够挤了），并且保留「等 N 项」这个说法，不假装只有列出来那几个。
     */
    fun dayBadge(names: List<String>, max: Int = 2): String {
        val list = names.filter { it.isNotBlank() }
        if (list.isEmpty()) return ""
        if (max <= 0 || list.size <= max) return list.joinToString("、")
        return list.take(max).joinToString("、") + "等" + list.size + "项"
    }

    /**
     * 点某一天弹出来的那几行详情：`名称 · 起止 · 共几天`，与校历页同一套说法
     * （[rowOf]）—— 同一个事件在两个页面上写两个样子，用户会以为是两件事。
     */
    fun dayDetailLines(events: List<CalendarText.Event>, date: String): List<String> {
        if (dayOf(date) == null) return listOf(DATE_UNKNOWN)
        val hit = CalendarText.onDate(events, date)
        if (hit.isEmpty()) return listOf(NO_TODAY)
        return hit.map { rowOf(it) }
    }

    /**
     * 只认日期的宽松解析：`2027-1-5` 与 `2027-01-05` 都收。
     *
     * 为什么这里又写了一遍（[CalendarText] 里那份是私有的）：这一层需要知道
     * **「日期本身认不认得出来」**，而不能拿 `inRange` 的空结果当判据 ——
     * 那正好会把「区间写错了」说成「这几天没有安排」，是本文件最要避免的那件事。
     * 两个实现都是同一个格式表，认法逐字相同。
     */
    private fun dayOf(text: String): LocalDate? {
        val s = text.trim()
        if (s.isEmpty()) return null
        for (fmt in DATE_PATTERNS) {
            val d = runCatching { LocalDate.parse(s, fmt) }.getOrNull()
            if (d != null) return d
        }
        return null
    }

    /** 严格模式用 uuuu 而不是 yyyy（ResolverStyle.STRICT 下 yyyy 表示纪年，会误伤） */
    private val DATE_PATTERNS = listOf(
        DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ISO_LOCAL_DATE
    )

    private fun weekdayZh(d: LocalDate): String = when (d.dayOfWeek.value) {
        1 -> "星期一"
        2 -> "星期二"
        3 -> "星期三"
        4 -> "星期四"
        5 -> "星期五"
        6 -> "星期六"
        else -> "星期日"
    }

    // ---------------------------------------------------------------- 单行排版

    /**
     * 一行 `名称 · 起止 · 共几天`。
     *
     * 起止写不出来（开始日期是空的）就**不写一个假的区间**；天数算不出来
     * （日期里有一个不合法）就写「天数认不出来」，而不是凑一个 1 天 ——
     * 这条事件是教务给的原样，读不出来就得说读不出来。
     */
    private fun rowOf(e: CalendarText.Event): String {
        val name = if (e.name.isBlank()) NAME_UNKNOWN else e.name
        val span = CalendarText.spanText(e)
        if (span.isBlank()) return name + " · " + DATE_UNKNOWN
        val days = CalendarText.daysOf(e)
        if (days <= 0) return name + " · " + span + " · " + DAYS_UNKNOWN
        return name + " · " + span + " · 共 " + days + " 天"
    }

    // ---------------------------------------------------------------- 本机缓存用的编码

    /** 事件分隔符，与 [CalendarText] 里那一套逐字相同 */
    private const val EVENT_SEP = "!two!"

    /** 字段分隔符，同上 */
    private const val FIELD_SEP = "!one!"

    /** 缓存正文的包装（把编码串还原成 [CalendarText.parse] 认的那种隐藏输入框） */
    private const val CACHE_TAG_HEAD = "<input id='rcStr' value='"
    private const val CACHE_TAG_TAIL = "'>"

    /**
     * 把事件列表编码成 `rcStr` 的原文格式（`id!one!名称!one!开始!one!结束!two!`），
     * 供本机缓存落盘。
     *
     * 为什么不缓存整页 HTML：那一段 HTML 有几十 KB，把 `SharedPreferences` 当数据库用
     * 是拿错工具了。编码成这一串之后，读回来只要再喂给 [CalendarText.parse] 就行 ——
     * **解析仍然只有那一个实现**，不会多出第二套「缓存怎么读」的逻辑。
     *
     * 编码不出来的整条丢掉（正文里带 `!one!` / `!two!`、或者带引号会让它以别的样子被读回来）：
     * 宁可缓存里少一条，也不要写出一段读回来会变成另一件事的字符串。
     */
    fun encode(events: List<CalendarText.Event>): String {
        val sb = StringBuilder()
        for (e in events) {
            if (!encodable(e)) continue
            sb.append(e.id).append(FIELD_SEP)
                .append(e.name).append(FIELD_SEP)
                .append(e.start).append(FIELD_SEP)
                .append(e.end).append(EVENT_SEP)
        }
        return sb.toString()
    }

    /**
     * 把 [encode] 写出来的正文读回事件列表。
     *
     * 做法是包成一个最小可用的隐藏输入框再交给 [CalendarText.parse]：于是
     * 「缓存怎么读回来」与「教务给的怎么解析」走的是同一段代码。
     * 上一次拉到的是「一条事件都没有」时编码是空串，读回来同样是空列表。
     */
    fun parseEncoded(text: String): List<CalendarText.Event> =
        CalendarText.parse(CACHE_TAG_HEAD + text + CACHE_TAG_TAIL)

    private fun encodable(e: CalendarText.Event): Boolean {
        if (e.id.isBlank() || e.name.isBlank()) return false
        if (e.start.isBlank() || e.end.isBlank()) return false
        for (s in listOf(e.id, e.name, e.start, e.end)) {
            if (s.contains(EVENT_SEP) || s.contains(FIELD_SEP)) return false
            if (s.contains('\'')) return false
            // 半角双引号按码位写，免得这一行本身被引号检查盯上
            if (s.contains('\u0022')) return false
            // 尖括号也不行：CalendarText.parse 找隐藏框时正文里不能出现 < 或 >，
            // 名字里带一个 < 会让整段缓存读回来变成空的。
            if (s.contains('<') || s.contains('>')) return false
        }
        return true
    }

    // ---------------------------------------------------------------- 这一页到底拉没拉到

    /**
     * 教务回的这一段里有没有校历那个隐藏框（`input#rcStr`）。
     *
     * 这一句是**「这次到底拉没拉到」的唯一判据**：它是 true 而 [CalendarText.parse]
     * 回空列表，说明教务就是没排事件（该说「没有安排」）；它是 false 就只是没拉到
     * （该说「没拉到、先刷新」）。两者在界面上是两句完全不同的话。
     *
     * 判据的写法和 [CalendarText] 找 rcStr 时用的那两条正则逐字相同（只挑 id 那一半，
     * 因为 value 可能正好是空串）。教务哪天把这个 id 改名，这里会跟着一起认不出来 ——
     * 认不出来的后果是「说没拉到、让人重试」，比反过来替教务保证「没有安排」安全。
     */
    fun hasCalendar(html: String): Boolean =
        RC_STR_ID.containsMatchIn(html)

    private val RC_STR_ID = Regex(
        "id\\s*=\\s*'rcStr'|id\\s*=\\s*\"rcStr\"",
        RegexOption.IGNORE_CASE
    )
}
