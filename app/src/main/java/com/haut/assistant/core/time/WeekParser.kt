package com.haut.assistant.core.time

/**
 * 把正方教务返回的「周次」字段解析成具体周号集合。
 *
 * 现场见到的形态（要全部认）：
 *   「1-16」           连续周
 *   「1-16周」         带「周」后缀
 *   「1-8,10-16」      分段
 *   「1-16周(单)」     单周
 *   「1-16(双)」       双周
 *   「1,3,5,7」        逐个列出
 *   「第1-16周」       带「第」
 *   「3」              只有一周
 *   「9周,12周,15-17周(单)」  **单周号与区间、单双混在同一串里**（见下）
 *
 * 设计取舍：**不做整串正则匹配**，而是按逗号切段、每段各自宽松扫描。
 * 教务系统的措辞每学期都可能改（加「周」、加「第」、括号用全角半角），
 * 整串匹配会在改版那天集体解析失败，而失败的表现是「课表全空」——
 * 用户看到的是「这 app 坏了」，不是「这学期格式变了」。
 *
 * ## 2026-10-22 修掉的那个真 bug（用户报「第九周晚上应有一门英语课，软件里没有」）
 *
 * 真账号拉到的原始回包（`_work/zf/kb_2026_3.json`）里，周二第 9-10 节那门
 * 大学英语（一）的 `zcd` 是 **「9周,12周,15-17周(单)」**。
 *
 * 旧实现**整串只扫一次区间**：正则先命中 `15-17`，把 `foundRange` 置为真，
 * 于是整串跳过「逐周列举」那条分支 ⇒ 前面的 `9周` 与 `12周` 被**整段丢掉**；
 * 同时 `(单)` 被当成整串的单双标记，套用到所有周上。
 * 最终解析出 `{15, 17}`，第 9 周自然就没有这门课。
 *
 * 现在按 `,` / `，` / `、` / `;` 切段，**每段各自**认区间或单周号，
 * 单双标记也**只在它所在的那一段里生效**。上面的串因此解析成 `{9, 12, 15, 17}`。
 */
object WeekParser {

    /** 解析出的结果。失败时 weeks 为空且 reason 说明原因。 */
    data class Result(val weeks: Set<Int>, val parity: Parity, val raw: String, val reason: String) {
        val ok: Boolean get() = weeks.isNotEmpty()
    }

    enum class Parity { NONE, ODD, EVEN }

    /** 区间写法：`1-16`、`1~16`、`1—16`、`1－16` */
    private val RANGE = Regex("""(\d{1,2})\s*[-~—－]\s*(\d{1,2})""")

    /** 单个周号 */
    private val NUM = Regex("""\d{1,2}""")

    /** 中文/符号混用的「双」写法统一到这里 */
    private fun detectParity(text: String): Parity {
        if (text.contains("单")) return Parity.ODD
        if (text.contains("双")) return Parity.EVEN
        return Parity.NONE
    }

    /** 这一周在不在这个单双侧 */
    private fun passParity(week: Int, parity: Parity): Boolean = when (parity) {
        Parity.ODD -> week % 2 == 1
        Parity.EVEN -> week % 2 == 0
        Parity.NONE -> true
    }

    fun parse(raw: String): Result {
        val text = raw.trim()
        if (text.isEmpty()) return Result(emptySet(), Parity.NONE, raw, "周次是空的")
        if (text.contains("未安排")) return Result(emptySet(), Parity.NONE, raw, "教务系统写的是「未安排」")

        val weeks = sortedSetOf<Int>()
        var parity: Parity = Parity.NONE

        // 按段解析：段与段之间互不影响（「9周,12周,15-17周(单)」的左半边不能吃右半边的单双）
        for (seg in text.split(',', '，', '、', ';', '；')) {
            val s = seg.trim()
            if (s.isEmpty()) continue

            val segParity = detectParity(s)
            val m = RANGE.find(s)
            if (m != null) {
                val a = m.groupValues[1].toIntOrNull()
                val b = m.groupValues[2].toIntOrNull()
                if (a != null && b != null) {
                    val lo = minOf(a, b)
                    // 防御：教务出过一次「1-60」的脏数据，别把学期读到十年后
                    val hi = minOf(maxOf(a, b), MAX_WEEKS)
                    for (w in lo..hi) {
                        if (passParity(w, segParity)) weeks.add(w)
                    }
                    if (segParity != Parity.NONE) parity = segParity
                }
            } else {
                // 这一段没有区间，就是逐周列举（「9周」「12」「第3周」）
                var hit = false
                for (t in NUM.findAll(s)) {
                    val n = t.value.toIntOrNull() ?: continue
                    if (n !in 1..MAX_WEEKS) continue
                    hit = true
                    if (passParity(n, segParity)) weeks.add(n)
                }
                if (hit && segParity != Parity.NONE) parity = segParity
            }
        }

        if (weeks.isEmpty()) {
            return Result(emptySet(), parity, raw, "认不出周次里的周号")
        }
        return Result(weeks, parity, raw, "")
    }

    /** 只要周号集合，界面绝大多数地方用这个 */
    fun weeks(raw: String): Set<Int> = parse(raw).weeks

    /**
     * 「这一节在这一周到底上不上」的三态判定（2026-12-14）。
     *
     * ## 为什么必须是三态
     *
     * 旧的写法到处是 `week !in WeekParser.weeks(s.weeks)`，它把**认不出的周次**
     * （`未安排`、改版后的新措辞）和**这一周不上**当成同一件事。
     * 用在「下一节课」上只是漏报一门课，用在「自习找空教室」上就是
     * **把有课的教室说成空着** —— 学生推门进去撞一屋子人。
     *
     * 所以这里把「认不出」单独拿出来，由调用方按自己的风险方向决定：
     * 找空教室必须把它当**有课**（[Fit.UNKNOWN] 不等于空），
     * 排下一节课可以把它当场上、也可以照旧跳过，但**不许假装自己知道**。
     */
    enum class Fit {
        /** 这一周确实上。 */
        YES,

        /** 这一周确实不上（周次解析出来了，但不含这一周）。 */
        NO,

        /** 周次写了，但认不出里面的周号 —— **不敢说不上**。 */
        UNKNOWN
    }

    /**
     * @param week 教学周；`<= 0` 表示不按周次过滤
     */
    fun fit(raw: String, week: Int): Fit {
        val text = raw.trim()
        if (text.isEmpty()) return Fit.YES      // 空串 = 每周都上（与课表网格同一口径）
        if (week <= 0) return Fit.YES           // 调用方说不按周次筛
        val parsed = parse(text)
        if (!parsed.ok) return Fit.UNKNOWN
        return if (week in parsed.weeks) Fit.YES else Fit.NO
    }

    /**
     * 「这一段这一周会不会上」的**保守判据**：[Fit.UNKNOWN] 一律按**会上**算。
     *
     * 什么时候用这个、什么时候用 [fit]：
     * - **排下一节课 / 今天有什么课 / 课表网格**用这个 —— 写错的代价是「多提醒一次」或
     *   「多列一门课」，用户顶多白跑一趟；
     * - **找空教室**反过来，UNKNOWN 必须当**有课**（那是 [timetable.FreeRoom] 的口径：
     *   宁可少报一间空的，也不让人推门撞一屋子人）—— 两处方向一致，但理由相反：
     *   前者怕漏课，后者怕占座。
     *
     * 用药量提醒：这不是「猜」，是把**证据不足**明确折算成安全的一侧；界面要照实说，
     * 不许把「按会上算」讲成「确认这周有课」。
     */
    fun mayOccur(raw: String, week: Int): Boolean = fit(raw, week) != Fit.NO

    /**
     * 把周号集合反写成教务那种紧凑写法（「1-8,10-16」），用于本地课表回显。
     * 单双不还原成「(单)」—— 还原成显式周号更不会产生歧义。
     */
    fun format(weeks: Collection<Int>): String {
        val sorted = weeks.filter { it in 1..MAX_WEEKS }.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val sb = StringBuilder()
        var start = sorted[0]
        var prev = sorted[0]
        for (k in 1..sorted.size) {
            val cur = sorted.getOrNull(k)
            if (cur == null || cur != prev + 1) {
                if (sb.isNotEmpty()) sb.append(',')
                if (start == prev) sb.append(start) else sb.append(start).append('-').append(prev)
                if (cur != null) {
                    start = cur
                    prev = cur
                }
            } else {
                prev = cur
            }
        }
        return sb.toString()
    }

    /**
     * 把教务返回的原始周次串收成统一写法。
     *
     * 关键取舍：**认不出来时原样返回，绝不回空串**。
     * 空串在课表上的含义是「每周都上」，所以一旦这里把认不出的写法吞成「」，
     * 用户看到的会是「这门课突然变成天天有」。宁可留着他看不懂的原文，
     * 让界面上照原样显示、用户自己能看出教务改了措辞。
     */
    fun normalize(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        val parsed = parse(t)
        if (!parsed.ok) return t
        return format(parsed.weeks).ifBlank { t }
    }

    /** 一个学期最多这么多周。教务脏数据（「1-60」）与手滑输入都靠它兜底。 */
    const val MAX_WEEKS = 30
}
