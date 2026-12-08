package com.haut.assistant.campusnet

/**
 * **校园网流量月报**（2026-11-30 用户要求）。
 *
 * ## 为什么是「采样差」而不是「服务器给月账单」
 * 实测这台认证服务器只给两个累积量：`all_bytes`（本次登录）与 `sum_bytes`（账号累计）。
 * **没有按月的账单接口**。所以月报只能靠**自己攒采样**：
 * 每次查一次 `rad_user_info` 就把 `(时刻, sum_bytes)` 记一条，
 * 「本月用量 = 本月最后一条 − 本月第一条」。
 *
 * ## 三条不糊弄
 * 1. **同一个自然日只留最后一条**：一天点十次不该把曲线弄成十根柱子；
 * 2. **本月样本不足两条就回 null**，界面说「这个月还没攒够两次采样」——
 *    拿 0 冒充「这个月没用流量」是错的；
 * 3. 采样**只增不减**时才可信：`sum_bytes` 若比上次小（服务器重置/换了账号），
 *    这一段差值按 0 算并标记 [Report.resetSeen] 让人知道数据断了。
 */
object TrafficMonth {

    /** 采样上限：一天一条的话够攒一年多。 */
    const val MAX_SAMPLES = 400

    /** 一次采样。 */
    data class Sample(val atMs: Long, val sumBytes: Long)

    /** 一份月报。 */
    data class Report(
        /** 本月用量（字节）；没攒够样本时为 null。 */
        val usedBytes: Long? = null,
        /** 月内已有几个采样点。 */
        val samples: Int = 0,
        /** 本月已过几天（用来算日均）。 */
        val daysInMonth: Int = 0,
        /** 观测到几天。 */
        val observedDays: Int = 0,
        /** 是否发现累计量回落（数据不连续）。 */
        val resetSeen: Boolean = false,
        /** 本月外的历史总量（最早一条到最新一条）。 */
        val allUsedBytes: Long? = null
    ) {
        val ok: Boolean get() = usedBytes != null
    }

    // ────────────────────────── 存 ──────────────────────────

    /** `ts,bytes;ts,bytes` —— 比 JSON 省一半字节，坏段直接跳过。 */
    fun encode(list: List<Sample>): String =
        list.joinToString(";") { it.atMs.toString() + "," + it.sumBytes }

    fun decode(text: String): List<Sample> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Sample>()
        for (part in text.split(";")) {
            val f = part.split(",")
            if (f.size != 2) continue
            val t = f[0].trim().toLongOrNull() ?: continue
            val b = f[1].trim().toLongOrNull() ?: continue
            if (t <= 0L || b < 0L) continue
            out.add(Sample(t, b))
        }
        return out.sortedBy { it.atMs }
    }

    /** 一天的键（本地时区）：`2026-11-30`。 */
    fun dayKey(atMs: Long): String {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
        return f.format(java.util.Date(atMs))
    }

    /** 月份键：`2026-11`。 */
    fun monthKey(atMs: Long): String {
        val f = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.ROOT)
        return f.format(java.util.Date(atMs))
    }

    /**
     * 加一条采样：**同一天只保留最后一条**（覆盖当天旧值），超上限丢最旧的。
     */
    fun add(list: List<Sample>, sample: Sample, max: Int = MAX_SAMPLES): List<Sample> {
        val day = dayKey(sample.atMs)
        val kept = list.filter { dayKey(it.atMs) != day }
        val out = (kept + sample).sortedBy { it.atMs }
        return if (out.size <= max) out else out.takeLast(max)
    }

    // ────────────────────────── 算 ──────────────────────────

    /**
     * 按某个月算报表。
     *
     * @param monthKey 形如 `2026-11`
     */
    fun report(list: List<Sample>, monthKey: String): Report {
        if (list.isEmpty()) return Report()
        val inMonth = list.filter { monthKey(it.atMs) == monthKey }
        val days = inMonth.map { dayKey(it.atMs) }.distinct().size
        var reset = false
        var used: Long? = null
        if (inMonth.size >= 2) {
            var acc = 0L
            for (i in 1 until inMonth.size) {
                val d = inMonth[i].sumBytes - inMonth[i - 1].sumBytes
                if (d < 0) reset = true else acc += d
            }
            used = acc
        }
        var all: Long? = null
        if (list.size >= 2) {
            val d = list.last().sumBytes - list.first().sumBytes
            if (d >= 0) all = d
        }
        return Report(
            usedBytes = used,
            samples = inMonth.size,
            daysInMonth = daysIn(monthKey),
            observedDays = days,
            resetSeen = reset,
            allUsedBytes = all
        )
    }

    /** 这个月一共几天（`2026-11` → 30）。认不出回 0。 */
    fun daysIn(monthKey: String): Int {
        val p = monthKey.split("-")
        if (p.size != 2) return 0
        val y = p[0].toIntOrNull() ?: return 0
        val m = p[1].toIntOrNull() ?: return 0
        if (m !in 1..12) return 0
        return java.time.YearMonth.of(y, m).lengthOfMonth()
    }

    /** 日均（按**观测到的天数**算，不是按整月天数 —— 月初只观测 3 天却说整月日均会骗人）。 */
    fun dailyAverage(usedBytes: Long?, observedDays: Int): Long? {
        if (usedBytes == null || observedDays <= 0) return null
        return usedBytes / observedDays
    }

    /** 一句人话：`本月 12.4 GB · 观测 8 天 · 日均 1.6 GB`。 */
    fun text(r: Report): String {
        if (r.usedBytes == null) {
            return if (r.samples == 0) "这个月还没攒到采样（每次查校园网会自动记一条）"
            else "这个月只攒到 " + r.samples + " 次采样，还不够算月用量（至少要两次）"
        }
        val avg = dailyAverage(r.usedBytes, r.observedDays)
        val sb = StringBuilder("本月 ")
        sb.append(CampusNetText.bytesText(r.usedBytes))
        sb.append(" · 观测 ").append(r.observedDays).append(" 天")
        if (avg != null) sb.append(" · 日均 ").append(CampusNetText.bytesText(avg))
        if (r.resetSeen) sb.append("（有采样点回落，那段按 0 算，数据不连续）")
        return sb.toString()
    }
}
