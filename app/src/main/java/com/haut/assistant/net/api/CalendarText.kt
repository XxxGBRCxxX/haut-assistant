package com.haut.assistant.net.api

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * 教务校历（隐藏字段 rcStr）的解析与展示。
 *
 * 校历藏在首页区域五 / 区域六返回的 HTML 里，是一个隐藏输入框：
 *     input#rcStr 的 value
 * value 的形态是「事件ID!one!事件名称!one!开始日期!one!结束日期!two!」这样的三段式：
 *
 * - 先按 !two! 切成多个事件；
 * - 每段再按 !one! 切成四个字段：id、名称、开始日期、结束日期。
 *
 * 真实样例（一段）：「5A269381765A371FE0635FFE12AC4DF5!one!考试通道周!one!2027-01-11!one!2027-01-17!two!」
 *
 * 这一层是纯逻辑：零 Android 依赖，只 import java.time 与 Kotlin 标准库，
 * 于是它能被普通 JVM 单元测试钉住 —— 校历在屏幕上画成什么样，全部取决于这里的几个决定。
 *
 * ## 三处取舍（宁可少一条，也不画一条错的）
 * 1. 结束日期早于开始日期的整条丢掉：跨不回去的区间画出来只会让用户看错，
 *    而校历这种「一眼扫过去」的页面，一条错的比少一条更糟；
 * 2. 字段数不足 4 的整条丢掉：字段少一个就说明版式变了，猜出来的名称与日期没有可信度
 *    （第 5、6 段是地点与备注，**可有可无**：河工大这一版实测就只有四段）；
 * 3. 日期只认 yyyy-MM-dd 与 yyyy-M-d（不补零也认，2027-1-5 视为 2027-01-05），
 *    解析不出来的整条丢掉；输出一律规范化成 yyyy-MM-dd，靠 java.time 的 toString 补零。
 */
object CalendarText {

    /**
     * 校历里的一条事件。日期字段都是规范化之后的 yyyy-MM-dd。
     *
     * ## 后两个字段是「有就显示、没有就算了」
     * 河工大这一版 `rcStr` 实测只有四段（id / 名称 / 开始 / 结束），**没有地点与备注**，
     * 所以这两个字段默认空串、界面上也就一个字都不写（见 `CalendarScreenText.eventBody`）。
     * 教务哪天把这两列加上（第 5、6 段），[parse] 会照收、界面照写 ——
     * 不用再改一遍解析与排版。**没有就绝不编一个「待定」出来**：那是在替教务说话。
     *
     * 放在末尾且带默认值：`Event(id, name, start, end)` 这种四处都在用的四参调用一字不用改。
     */
    data class Event(
        val id: String,
        val name: String,
        val start: String,
        val end: String,
        /** 地点，教务没给就是空串 */
        val place: String = "",
        /** 备注，教务没给就是空串 */
        val note: String = ""
    )

    /**
     * 按年月分好的一组事件（校历页「全部事件」那一块的一节）。
     *
     * [year] / [month] 是分开的两个数而不是一个字符串：界面要写成「2026 年 1 月」，
     * 而分组键必须是 `2026-01`（**只按月份数字分组会把今年 1 月与明年 1 月并成一块**，
     * 跨学年、跨年的校历立刻就错了）。[key] 就是那个键，[events] 已按日期排好。
     */
    data class MonthGroup(
        val key: String,
        val year: Int,
        val month: Int,
        val events: List<Event>
    )

    /**
     * 教务自己在校历页上写着的学期范围。
     *
     * 页面上有一句「2025-2026学年第一学期(2025-09-01至2026-01-11)」，
     * 它比用户手工填的「第一周周一」可靠 —— 这是学校自己给的。所以：
     * 用户还没填过第一周周一时，用这里的 [start] 兜底（**只在空着时填，绝不覆盖用户填过的值**）。
     *
     * [label] 是那整句话（原样留着，界面上直接显示，不做改写）；
     * [xnm] 是 `2025-2026` 这一段。**不带 xqm**：把「第一学期」换算成教务的 `3` 属于 `Mappers`
     * 那一层的活，这里再转一次就成了第二个真相源。
     */
    data class Term(val label: String, val xnm: String, val start: String, val end: String)

    /** 事件分隔符 */
    private const val EVENT_SEP = "!two!"

    /** 字段分隔符 */
    private const val FIELD_SEP = "!one!"

    /** 严格模式的日期格式：uuuu 而不是 yyyy（ResolverStyle.STRICT 下 yyyy 用来表示纪年，会误伤） */
    private val DATE_PATTERNS = listOf(
        DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ISO_LOCAL_DATE
    )

    /**
     * 解析页面 HTML 里的校历。
     *
     * 找不到 rcStr、或它的 value 是空串时回空列表 —— 这个函数不抛异常。
     * 事件的 id 与名称都必须非空、两个日期都必须能解析，否则整条丢掉（不猜、不补）。
     * 按 id 去重（保留第一次出现的），最后按「开始日期升序 -> 结束日期升序 -> 名称」排序。
     */
    fun parse(html: String): List<Event> {
        val raw = findValue(html) ?: return emptyList()
        if (raw.isEmpty()) return emptyList()

        val out = ArrayList<Event>(8)
        val seen = HashSet<String>(16)
        for (chunk in raw.split(EVENT_SEP)) {
            val parts = chunk.split(FIELD_SEP)
            // 字段数不足 4 的整条丢掉：版式变了就宁可空着
            if (parts.size < 4) continue
            val id = parts[0].trim()
            val name = parts[1].trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val start = canonical(parts[2]) ?: continue
            val end = canonical(parts[3]) ?: continue
            // 结束早于开始：丢掉。跨不回去的区间画出来只会让人看错。
            if (end < start) continue
            if (!seen.add(id)) continue
            // 第 5、6 段是地点与备注：有就收，没有就是空串。
            // 不 Trim 掉整段（它们可能只有空白）—— 界面只看是不是空串。
            val place = if (parts.size >= 5) parts[4].trim() else ""
            val note = if (parts.size >= 6) parts[5].trim() else ""
            out.add(Event(id, name, start, end, place, note))
        }

        // 稳定的三重排序：开始日期 -> 结束日期 -> 名称
        return out.sortedWith(compareBy<Event>({ it.start }, { it.end }, { it.name }))
    }

    /**
     * 命中某一天的事件，首尾两天都算命中（含首尾），顺序与入参一致。
     * 日期参数解析不了时回空列表。
     */
    fun onDate(events: List<Event>, date: String): List<Event> {
        val day = canonical(date) ?: return emptyList()
        return events.filter { day in it.start..it.end }
    }

    /**
     * 某一天的事件名，用「、」连起来；没有就回空串。
     * 最多显示 2 个，超过 2 个时在末尾加「等 N 项」（N 是命中总数）。
     */
    fun labelOf(events: List<Event>, date: String): String {
        val hit = onDate(events, date)
        if (hit.isEmpty()) return ""
        if (hit.size <= 2) return hit.joinToString("、") { it.name }
        return hit.take(2).joinToString("、") { it.name } + "等" + hit.size + "项"
    }

    /** 一天的写成 2027-01-11；跨天的写成 2027-01-11 至 2027-01-17。 */
    fun spanText(event: Event): String {
        if (event.start.isEmpty()) return ""
        return if (event.start == event.end) event.start else event.start + " 至 " + event.end
    }

    /** 含首尾的天数；日期非法或结束早于开始时回 0。 */
    fun daysOf(event: Event): Int {
        val a = parseDate(event.start) ?: return 0
        val b = parseDate(event.end) ?: return 0
        if (b.isBefore(a)) return 0
        return (b.toEpochDay() - a.toEpochDay()).toInt() + 1
    }

    /**
     * 与 [from, to] 有交集的事件（交集为空也算没有）。
     * from / to 解析不了、或 from 晚于 to 时回空列表。
     */
    fun inRange(events: List<Event>, from: String, to: String): List<Event> {
        val a = canonical(from) ?: return emptyList()
        val b = canonical(to) ?: return emptyList()
        if (b < a) return emptyList()
        return events.filter { it.end >= a && it.start <= b }
    }

    /** 去重且保持顺序的事件名（截断交给调用方，这里不截）。 */
    fun distinctNames(events: List<Event>): List<String> {
        val out = ArrayList<String>(events.size)
        for (e in events) {
            if (e.name.isEmpty()) continue
            if (!out.contains(e.name)) out.add(e.name)
        }
        return out
    }

    // ---- 按月份分组（校历页「全部事件」那一块）----

    /**
     * 这条事件归哪个月：`2026-01` 这样的**年月键**。开始日期读不出来时回空串。
     *
     * 画面上那一份「全部事件」按它分组，不在这一层做任何排序以外的加工。
     */
    fun monthKey(event: Event): String = parseDate(event.start)?.let { keyOf(it) } ?: ""

    /**
     * 按「开始日期所在的那个月」把事件分组，月份按键（年月）升序、月内按日期升序。
     *
     * ## 为什么按年月键而不是月份数字
     * 校历是跨年的（上学期 9 月到次年 1 月、下学期 2 月到 7 月）。只按月份数字分组
     * 会把今年 1 月与明年 1 月并成一块 —— 跨学年、跨年的校历立刻就错了。
     *
     * ## 跨月事件只归到开始那个月
     * 「开始日期」是它唯一确定的归属；学期考试周这类事件本来就惯常按开始月份看。
     * 跨出去的那部分由调用方标一句「并延续到 X 月」（见 `CalendarScreenText.spanNote`），
     * 于是用户不会以为它「只在这个月」。
     *
     * 开始日期读不出来的事件进不了任何一组（调用方用 [undated] 把它们单独说清楚，
     * **不许**丢掉不提），月内顺序与 [parse] 一致：开始日期 -> 结束日期 -> 名称。
     */
    fun monthGroups(events: List<Event>): List<MonthGroup> {
        val buckets = LinkedHashMap<String, MutableList<Event>>()
        for (e in events) {
            val key = monthKey(e)
            if (key.isEmpty()) continue
            buckets.getOrPut(key) { ArrayList() }
                .add(e)
        }
        return buckets.keys.sorted().map { key ->
            val list = buckets.getValue(key)
            val day = parseDate(key + "-01")
            MonthGroup(
                key = key,
                year = day?.year ?: 0,
                month = day?.monthValue ?: 0,
                events = list.sortedWith(compareBy<Event>({ it.start }, { it.end }, { it.name }))
            )
        }
    }

    /** 开始日期读不出来、进不了任何月份分组的事件（界面要如实说「日期认不出来」）。 */
    fun undated(events: List<Event>): List<Event> =
        events.filter { monthKey(it).isEmpty() }

    /**
     * 这条事件是否越过了它自己那个月的月底。
     *
     * 用它决定要不要在那一行后面标「并延续到 2026 年 1 月」——
     * 不标的话「2026-01-28 至 2026-02-03」在被切开的两块里各看一半，很容易误读。
     */
    fun spansMonth(event: Event): Boolean {
        val a = parseDate(event.start) ?: return false
        val b = parseDate(event.end) ?: return false
        return keyOf(a) != keyOf(b)
    }

    /** 一个月（年 + 月）的原始键 `2026-01`；月份不在 1..12 或年份不合理时回空串。 */
    private fun keyOf(d: LocalDate): String {
        val y = d.year
        val m = d.monthValue
        if (y < MIN_YEAR || m < 1 || m > 12) return ""
        return y.toString().padStart(4, '0') + "-" + m.toString().padStart(2, '0')
    }

    /** 年份的下限：比这还早的「年份」多半是解析出了别的数字，不认。 */
    private const val MIN_YEAR = 1900

    // ---- 私有：日期 ----

    /**
     * 只认日期，不认时间。YYYY-M-D 与 YYYY-MM-DD 都收。
     * 注意：LocalDate.parse 对 2027-1-5 会抛异常，所以两种格式都要试。
     */
    private fun parseDate(text: String): LocalDate? {
        val s = text.trim()
        if (s.isEmpty()) return null
        for (fmt in DATE_PATTERNS) {
            val d = runCatching { LocalDate.parse(s, fmt) }.getOrNull()
            if (d != null) return d
        }
        return null
    }

    /**
     * 解析成规范化的 yyyy-MM-dd。
     * 输出只经过 LocalDate.toString，所以补零、位数这些一律由 java.time 说了算，不手写。
     */
    private fun canonical(text: String): String? = parseDate(text)?.toString()

    /**
     * 从校历页 HTML 里读学期范围（页面上那句「2025-2026学年第一学期(2025-09-01至2026-01-11)」）。
     *
     * 三个宽容点，都是为了「学校换个写法也还认得出来」：
     * 1. 学期那个字认阿拉伯数字 1-4 与中文 一-四（`第一学期` / `1学期` 都见过）；
     * 2. 括号认半角 `()` 与全角 `（）`，日期之间认 `至`；
     * 3. 开始/结束日期用与事件同一套 [canonical] 规范化（`2025-9-1` 也认），
     *    规范不出来就整条回 null —— 宁可不显示，也不显示一个错的开学日期。
     *
     * 找不到、或者日期说不清时回 null。调用方据此**一个字都不填**。
     */
    fun termRange(html: String): Term? {
        val m = TERM_RE.find(html) ?: return null
        val xnm = m.groupValues[1] + "-" + m.groupValues[2]
        val start = canonical(m.groupValues[4]) ?: return null
        val end = canonical(m.groupValues[5]) ?: return null
        return Term(label = m.value, xnm = xnm, start = start, end = end)
    }

    /** 学期范围那句话的正则（见 [termRange] 的宽容点）。 */
    private val TERM_RE = Regex(
        "(\\d{4})-(\\d{4})\\s*学年\\s*(?:第)?\\s*([一二三四1-4])\\s*学期\\s*[（(]\\s*(\\S{6,12}?)\\s*至\\s*(\\S{6,12}?)\\s*[)）]"
    )

    // ---- 私有：从 HTML 里取 rcStr 的 value ----

    /**
     * 找 rcStr 的 value。
     *
     * 认这四种写法（id 在前 / value 在前，半角单引号 / 半角双引号）：
     *   id='rcStr' value='...'
     *   id="rcStr" value="..."
     *   value='...' id='rcStr'
     *   value="..." id="rcStr"
     * 找不到回 null，value 是空串回空串。
     *
     * 为什么用两套正则而不是一个：两个属性之间可能还有别的属性，
     * 但 value 的正文必须原样抓出来（里面有 !one! !two! 这种分隔符，
     * 不能用「除引号以外的任意字符」去凑）。
     *
     * 本文件里不出现半角双引号（工程有 check-quotes 脚本），所以字符集一律用单引号包。
     */
    private fun findValue(html: String): String? {
        val idAttr = listOf(
            "id\\s*=\\s*'rcStr'",
            "id\\s*=\\s*\"rcStr\""
        )
        val valueAttr = listOf(
            "value\\s*=\\s*'([^']*)'",
            "value\\s*=\\s*\"([^\"]*)\""
        )

        val tag = "<input\\s[^<>]*"
        val patterns = ArrayList<String>(8)
        for (a in idAttr) {
            for (v in valueAttr) {
                // id 在前
                patterns.add(tag + a + "[^<>]*" + v)
                // value 在前
                patterns.add(tag + v + "[^<>]*" + a)
            }
        }
        for (p in patterns) {
            val m = Regex(p, RegexOption.IGNORE_CASE).find(html)
            if (m != null) return m.groupValues[1]
        }
        return null
    }
}
