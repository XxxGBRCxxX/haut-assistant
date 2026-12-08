package com.haut.assistant.run

/**
 * 跑步时间窗判断。
 *
 * 学校规则里有 `timeFragment`（如 `06:00-22:30`）和 `morningTimeFragment`（晨跑时段）。
 * 在窗外提交，服务端会判「不在有效时段」，白耗一次额度 —— 所以提交前先自己拦一句。
 *
 * 纯函数、不碰网络，单测可以直接喂时间串。
 */
object RunWindow {

    /**
     * 解析 `HH:mm-HH:mm` 这种串。
     *
     * 认得的写法：`06:00-22:30`、`6:00-22:30`、`06:00~22:30`。
     * 认不出来回 null（**不猜**：宁可放行让服务端判，也不要凭空拦住用户）。
     */
    fun parse(fragment: String): Pair<Int, Int>? {
        val t = fragment.trim().replace("~", "-").replace("—", "-").replace("～", "-")
        if (t.isBlank()) return null
        val parts = t.split("-").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size != 2) return null
        val a = toMinutes(parts[0]) ?: return null
        val b = toMinutes(parts[1]) ?: return null
        return a to b
    }

    private fun toMinutes(s: String): Int? {
        val p = s.split(":")
        if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    /**
     * 现在能不能跑。
     *
     * @param fragment 规则里的时间片（`06:00-22:30`）
     * @param minuteOfDay 现在是一天中的第几分钟（0–1439）
     * @return true = 在窗内（或窗解析不了，放行）；false = 明确在窗外
     */
    fun canRunNow(fragment: String, minuteOfDay: Int): Boolean {
        val (from, to) = parse(fragment) ?: return true
        // 跨零点的窗口（如 22:00-02:00）按「两段」处理
        return if (from <= to) {
            minuteOfDay in from..to
        } else {
            minuteOfDay >= from || minuteOfDay <= to
        }
    }

    /** 给界面用的一句话；窗解析不了就回空串（不打扰用户）。 */
    fun describe(fragment: String): String {
        val (from, to) = parse(fragment) ?: return ""
        fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)
        return "学校允许的跑步时段：" + hhmm(from) + "–" + hhmm(to)
    }
}
