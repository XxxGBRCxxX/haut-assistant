package com.haut.assistant.ui

import com.haut.assistant.net.api.WanxiaoApi

/**
 * 把完美校园给的「日期 → 用量」序对转成 [StatsChart.Series]，喂给 [com.haut.assistant.ui.common.GdLineChart]。
 *
 * ## 为什么单独一个文件
 *
 * 转换是纯函数（不碰 Compose、不碰网络），这样能直接写单测钉住：
 * 服务器给的值是**字符串**，有空的、有带单位的、有压根不是数字的，
 * 这些都得在这里挡掉，不能让 NaN 漏到图上。
 *
 * ## 两条口径，如实写在图的 note 里
 *
 * - 服务器给的是**整月数据**，界面上只画你点开的那一段
 * - 单位是「度」，不是「元」—— 电价另有一行，别混
 */
object WaterChart {

    /** 纵轴单位。**度数**，不是金额。 */
    const val UNIT_KWH = "度"

    /**
     * @param rows 形如 `[("7-08", "1.23"), ("7-09", "0.98")]`，按时间正序
     * @param name 图的名字，比如「近 7 天用电」
     */
    fun series(rows: List<Pair<String, String>>, name: String): StatsChart.Series {
        val points = ArrayList<StatsChart.Point>(rows.size)
        var skipped = 0
        for ((rawLabel, rawValue) in rows) {
            val v = parseKwh(rawValue)
            val label = shortLabel(rawLabel)
            if (v == null) {
                // 认不出的那几天**不画**，但在 note 里说清楚少了几条 —— 不拿 0 充数
                skipped++
                continue
            }
            points.add(
                StatsChart.Point(
                    label = label,
                    value = v.toFloat(),
                    valueText = trimKwh(v),
                    detail = "$rawLabel：${trimKwh(v)} 度"
                )
            )
        }

        val note = buildString {
            append("数据由完美校园提供，按天统计；单位是度，不是钱（电价在下面单独一行）")
            if (skipped > 0) {
                append("。有 ")
                append(skipped)
                append(" 天的数值服务器没给或者是空的，那些天没画进曲线")
            }
        }

        return StatsChart.Series(name = name, unit = UNIT_KWH, points = points, note = note)
    }

    /**
     * 解析服务器给的用电量字符串。
     *
     * 见得到的形态：「1.23」「1.23度」「0」「 」（空）「--」。
     * **认不出就回 null**，不默认 0 —— 0 度是「那天真没用」，跟「没数据」是两回事。
     */
    fun parseKwh(raw: String?): Double? {
        val s = (raw ?: "").trim()
        if (s.isEmpty()) return null
        // 去掉可能带的单位尾巴
        val cleaned = s.removeSuffix("度").removeSuffix("kWh").removeSuffix("KWH").trim()
        val v = cleaned.toDoubleOrNull() ?: return null
        // 负数在用电量里不可能是真的（服务器出错会给 -1 之类）
        if (v < 0) return null
        return v
    }

    /** 横轴短标签：`2026-07-08` 或 `07-08` 都收成 `07-08`；认不出就原样返回。 */
    fun shortLabel(raw: String): String {
        val s = (raw ?: "").trim()
        if (s.isEmpty()) return "?"
        // 2026-07-08 / 2026/07/08 → 07-08
        val m = Regex("""^\d{4}[-/](\d{1,2})[-/](\d{1,2})$""").find(s)
        if (m != null) {
            val mm = m.groupValues[1].padStart(2, '0')
            val dd = m.groupValues[2].padStart(2, '0')
            return "$mm-$dd"
        }
        return s
    }

    /** 1.230 → "1.23"，2.0 → "2"，0.005 → "0.01"。不摆一串没意义的小数。 */
    fun trimKwh(v: Double): String {
        val r = Math.round(v * 100.0) / 100.0
        return if (r == Math.floor(r)) r.toInt().toString() else r.toString()
    }

    /** 近 7 天 / 近 3 月两条曲线的名字。 */
    fun weekName(): String = "近 7 天用电"

    fun monthName(): String = "近 3 个月用电"

    /** 房间的 `week` 为空时用来提示的话。**别写成「暂无数据」**，要说清是服务器没给。 */
    fun emptyHint(isWeek: Boolean): String =
        if (isWeek) "服务器这次没返回近 7 天的逐日用量。"
        else "服务器这次没返回近 3 个月的逐月用量。"
}
