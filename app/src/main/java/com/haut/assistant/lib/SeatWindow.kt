package com.haut.assistant.lib

/**
 * 预约时间窗的计算。
 *
 * ## 为什么单独一个类
 * 智慧空间的接口只认「当天、`yyyy-MM-dd HH:mm`、且开始时间不早于现在」这一种窗口
 * （实测：给第二天 → `code=500 seat.10057`；只给 `HH:mm` → `seat.10094`；
 * 开始时间早于现在 → 座位全变成不可约）。**写接口（`addbooking`）还要带上秒**
 * （`yyyy-MM-dd HH:mm:00`，少写秒回 `code=500` 且 `msg` 是 null），换算见 [exact]。
 * 界面上的选择（约几小时、到闭馆为止）都要换算成这个格式，所以把换算收在这里，
 * 能单测、也就一处会错。
 *
 * 这里**不做时区/夏令时**那类计算：只用同一个字符串里的日期与时分，
 * 好让「今天」这个概念由调用方（服务器的 `getDefaultTime`）给。
 */
object SeatWindow {

    /** `2026-10-15 16:12:00` → `2026-10-15`（认不出回空串） */
    fun dateOf(stamp: String): String {
        val s = stamp.trim()
        if (s.length < 10) return ""
        val head = s.substring(0, 10)
        return if (head.count { it == '-' } == 2 && head.all { it.isDigit() || it == '-' }) head else ""
    }

    /** `2026-10-15` + `16:12` → `2026-10-15 16:12`（任一段认不出回空串） */
    fun stamp(date: String, time: String): String {
        val d = date.trim()
        val t = norm(time)
        if (d.isBlank() || t.isBlank()) return ""
        return "$d $t"
    }

    /**
     * 写接口（`addbooking`）要的写法：`2026-10-15 16:12` → `2026-10-15 16:12:00`。
     *
     * 实测少写这个 `:00` 会回 HTTP 200 + `code=500`（`msg` 是 null），
     * 看着像「服务器没写原因」，其实就是格式不对。已经带秒的原样回；
     * 认不出的也原样回 —— 让服务器用它自己的话告诉我们哪儿不对。
     */
    fun exact(stamp: String): String {
        val s = stamp.trim()
        val date = dateOf(s)
        if (date.isBlank()) return s
        val time = s.substring(10).trim()
        if (time.length >= 8) return s
        val t = norm(time)
        if (t.isBlank()) return s
        return "$date $t:00"
    }

    /** `16:12` → 972；`16:12:30` 也认；认不出回 -1 */
    fun minutesOf(time: String): Int {
        val t = norm(time)
        if (t.isBlank()) return -1
        val h = t.substring(0, 2).toIntOrNull() ?: return -1
        val m = t.substring(3, 5).toIntOrNull() ?: return -1
        return h * 60 + m
    }

    /** 972 → `16:12`（超过一天就夹到 23:59） */
    fun hhmm(minutes: Int): String {
        val v = minutes.coerceIn(0, 23 * 60 + 59)
        return two(v / 60) + ":" + two(v % 60)
    }

    /**
     * 从 [start]（`HH:mm`）起约 [hours] 小时，但**不超过闭馆** [close]。
     *
     * 开始时间认不出、或者已经过了闭馆时间，回空串 —— 界面据此不显示这个档，
     * 而不是画一个约不成的按钮。
     */
    fun endOf(start: String, hours: Int, close: String): String {
        val a = minutesOf(start)
        val c = minutesOf(close)
        if (a < 0 || c < 0) return ""
        if (a >= c) return ""
        val want = a + hours.coerceAtLeast(1) * 60
        return hhmm(if (want > c) c else want)
    }

    /**
     * 能选的时长（小时）：1、2、3…直到闭馆；最少 1 档。
     *
     * 闭馆前不足一小时也给 1 档（`endOf` 会把它夹到闭馆，等于「到闭馆为止」）。
     */
    fun lengths(start: String, close: String): List<Int> {
        val a = minutesOf(start)
        val c = minutesOf(close)
        if (a < 0 || c < 0 || a >= c) return emptyList()
        val whole = (c - a) / 60
        val n = if (whole < 1) 1 else whole
        return (1..n.coerceAtMost(8)).toList()
    }

    /** 人话：`10 月 15 日 16:12 到 18:12（2 小时）` */
    fun label(date: String, start: String, end: String): String {
        val d = dayMonth(date)
        val a = norm(start)
        val b = norm(end)
        if (a.isBlank() || b.isBlank()) return ""
        val mins = minutesOf(b) - minutesOf(a)
        val span = if (mins > 0) "（${mins / 60} 小时${if (mins % 60 > 0) "${mins % 60} 分钟" else ""}）" else ""
        return "$d $a 到 $b$span"
    }

    /** `2026-10-15` → `10 月 15 日`；认不出原样回 */
    fun dayMonth(date: String): String {
        val d = date.trim()
        if (d.length < 10) return d
        val m = d.substring(5, 7).toIntOrNull() ?: return d
        val day = d.substring(8, 10).toIntOrNull() ?: return d
        return "$m 月 $day 日"
    }

    /** `16:12:00` / `16:12` → `16:12`；认不出回空串 */
    private fun norm(time: String): String {
        val t = time.trim()
        if (t.length < 5) return ""
        val hh = t.substring(0, 2)
        if (t[2] != ':') return ""
        val mm = t.substring(3, 5)
        if (!hh.all { it.isDigit() } || !mm.all { it.isDigit() }) return ""
        return "$hh:$mm"
    }

    private fun two(v: Int): String = if (v < 10) "0$v" else v.toString()
}
