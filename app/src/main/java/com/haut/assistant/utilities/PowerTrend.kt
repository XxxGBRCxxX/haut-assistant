package com.haut.assistant.utilities

/**
 * **宿舍用电趋势**（2026-11-30 用户要求）。
 *
 * ## 数据从哪来
 * 完美校园那次查询会给 `todayKwh`（今日用电度数）与 `remainYuan`（余额）。
 * 服务器**没有历史曲线接口**，所以只能自己攒：每次查成功就把 `(日期, 今日度数)` 记一条，
 * 同一自然日只留最后一条（当天晚些时候的读数更接近全天）。
 *
 * ## 三条不糊弄
 * 1. **样本不足两天就不给平均** —— 一天的数算不出趋势；
 * 2. **缺的日子不补 0**：某天没查就是没查，补 0 会让「日均」看起来突然变低；
 * 3. 估算「这个月大概多少度」时按**观测到的平均**乘天数，并注明是估算。
 */
object PowerTrend {

    /** 采样上限（一天一条够留一年多）。 */
    const val MAX_SAMPLES = 400

    /** 一天一条采样。 */
    data class Sample(val dayMs: Long, val todayKwh: Double)

    /** 趋势结果。 */
    data class Report(
        val days: Int = 0,
        val averageKwh: Double? = null,
        val maxKwh: Double? = null,
        val maxDay: String = "",
        val lastKwh: Double? = null,
        /** 按观测均值估的整月用电（度）；算不出为 null。 */
        val monthEstimate: Double? = null
    ) {
        val ok: Boolean get() = days >= 2 && averageKwh != null
    }

    fun dayKey(ms: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(ms))

    fun encode(list: List<Sample>): String =
        list.joinToString(";") { it.dayMs.toString() + "," + trim(it.todayKwh) }

    fun decode(text: String): List<Sample> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Sample>()
        for (part in text.split(";")) {
            val f = part.split(",")
            if (f.size != 2) continue
            val t = f[0].trim().toLongOrNull() ?: continue
            val v = f[1].trim().toDoubleOrNull() ?: continue
            if (t <= 0L || v < 0.0) continue
            out.add(Sample(t, v))
        }
        return out.sortedBy { it.dayMs }
    }

    /** 加一条：同一天覆盖旧值。 */
    fun add(list: List<Sample>, sample: Sample, max: Int = MAX_SAMPLES): List<Sample> {
        val d = dayKey(sample.dayMs)
        val kept = list.filter { dayKey(it.dayMs) != d }
        val out = (kept + sample).sortedBy { it.dayMs }
        return if (out.size <= max) out else out.takeLast(max)
    }

    /**
     * 算趋势。**只算最近 [recentDays] 天**（默认 14 天），更早的不参与 ——
     * 上个月的空调电和这个月不是一个量级，混在一起平均没有意义。
     */
    fun report(list: List<Sample>, recentDays: Int = 14, nowMs: Long = System.currentTimeMillis()): Report {
        if (list.isEmpty()) return Report()
        val cutoff = nowMs - recentDays.toLong() * 86400_000L
        val use = list.filter { it.dayMs >= cutoff }
        if (use.isEmpty()) return Report()
        val values = use.map { it.todayKwh }
        // **一天数据算不出趋势**：平均就是它自己，报出去等于没说
        val avg = if (values.size >= 2) values.average() else null
        val maxIdx = values.indices.maxByOrNull { values[it] } ?: 0
        val monthEstimate = avg?.times(30.0)
        return Report(
            days = use.size,
            averageKwh = avg,
            maxKwh = values[maxIdx],
            maxDay = dayKey(use[maxIdx].dayMs),
            lastKwh = use.last().todayKwh,
            monthEstimate = monthEstimate
        )
    }

    /** 一句人话：`近 7 天日均 2.4 度 · 最高 5.1 度（11-28）· 按这个速度一个月约 72 度`。 */
    fun text(r: Report): String {
        if (r.days == 0) return "还没有采样：查一次水电就会记一条。"
        if (!r.ok) {
            return "只攒到 " + r.days + " 天数据，还不够看趋势（至少要两天）。" +
                (r.lastKwh?.let { "今天 " + trim(it) + " 度。" } ?: "")
        }
        val sb = StringBuilder()
        sb.append("近 ").append(r.days).append(" 天日均 ").append(trim(r.averageKwh ?: 0.0)).append(" 度")
        r.maxKwh?.let {
            val d = r.maxDay.substringAfter('-', "")
            sb.append(" · 最高 ").append(trim(it)).append(" 度")
            if (d.isNotBlank()) sb.append("（").append(r.maxDay.substring(5)).append("）")
        }
        r.monthEstimate?.let { sb.append(" · 按这个速度一个月约 ").append(Math.round(it).toString()).append(" 度") }
        return sb.toString()
    }

    /** 柱子高度用的比例（相对最大值），给界面画迷你柱图。 */
    fun ratios(list: List<Sample>, recentDays: Int = 14, nowMs: Long = System.currentTimeMillis()): List<Float> {
        val cutoff = nowMs - recentDays.toLong() * 86400_000L
        val use = list.filter { it.dayMs >= cutoff }
        val max = use.maxOfOrNull { it.todayKwh } ?: 0.0
        if (max <= 0.0) return use.map { 0f }
        return use.map { (it.todayKwh / max).toFloat().coerceIn(0f, 1f) }
    }

    private fun trim(v: Double): String =
        if (Math.abs(v - Math.round(v).toDouble()) < 0.005) Math.round(v).toString()
        else String.format(java.util.Locale.US, "%.2f", v)
}
