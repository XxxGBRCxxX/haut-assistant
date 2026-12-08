package com.haut.assistant.xueshi

/**
 * **按月份看学时**（2026-11-30 用户要求「支持按月份查看学时」）。
 *
 * ## 为什么按月份而不是按学期
 * 材料是按月交的（用户给的两份汇总表就分别叫「9-10月个人汇总表」「某月个人汇总表」），
 * 老师也按月催。所以「这个月攒了几学时、还差多少」比「本学期共多少」更贴近实际用法。
 *
 * ## 日期的三种情况
 * - `2026-10-31` → 归到 `2026-10`；
 * - `2026-10` → 就它；
 * - 空串 / 乱七八糟 → 归到 [NO_DATE]，单独列在最后。
 *
 * **不猜日期**：认不出的不往任何一个月里塞，否则「10 月学时」会莫名其妙变多。
 */
object XsMonth {

    /** 没写日期的那些归到这里。 */
    const val NO_DATE = ""

    /** 一个月。 */
    data class Month(
        /** `2026-10` 或 [NO_DATE]。 */
        val key: String,
        /** 给人看的：`2026年10月` / `没写日期`。 */
        val label: String,
        val hours: Double,
        val entries: List<XsEntry>
    ) {
        val count: Int get() = entries.size
    }

    /** `2026-10-31` / `2026/10` / `2026年10月` → `2026-10`；认不出回 [NO_DATE]。 */
    fun keyOf(date: String): String {
        val s = date.trim()
        if (s.isEmpty()) return NO_DATE
        val m = Regex("^(\\d{4})\\s*[-/.年]\\s*(\\d{1,2})").find(s) ?: return NO_DATE
        val y = m.groupValues[1]
        val mo = m.groupValues[2].toIntOrNull() ?: return NO_DATE
        if (mo !in 1..12) return NO_DATE
        return y + "-" + (if (mo < 10) "0" + mo else "" + mo)
    }

    /** `2026-10` → `2026年10月`。 */
    fun labelOf(key: String): String {
        if (key == NO_DATE) return "没写日期"
        val p = key.split("-")
        if (p.size != 2) return key
        val mo = p[1].toIntOrNull() ?: return key
        return p[0] + "年" + mo + "月"
    }

    /**
     * 分组。**新的月份在前**，[NO_DATE] 永远垫底。
     */
    fun group(entries: List<XsEntry>): List<Month> {
        val map = LinkedHashMap<String, MutableList<XsEntry>>()
        for (e in entries) {
            map.getOrPut(keyOf(e.date)) { ArrayList() }.add(e)
        }
        val months = map.map { (k, list) ->
            Month(key = k, label = labelOf(k), hours = list.sumOf { it.hours }, entries = list)
        }
        val dated = months.filter { it.key != NO_DATE }.sortedByDescending { it.key }
        val undated = months.filter { it.key == NO_DATE }
        return dated + undated
    }

    /** 某个月的学时（给「这个月还差多少」用）。 */
    fun hoursOf(entries: List<XsEntry>, key: String): Double =
        entries.filter { keyOf(it.date) == key }.sumOf { it.hours }

    /**
     * 一个月的一行说明：`12 学时 · 5 项（占本学期 80%）`。
     *
     * 分母为 0 时不写比例 —— 不拿 0% 冒充。
     */
    fun lineOf(m: Month, termHours: Double): String {
        val base = XsRule.hoursText(m.hours) + " 学时 · " + m.count + " 项"
        if (termHours <= 0.0) return base
        val pct = Math.round(m.hours / termHours * 100.0).toInt()
        return base + "（占本学期 " + pct + "%）"
    }
}
