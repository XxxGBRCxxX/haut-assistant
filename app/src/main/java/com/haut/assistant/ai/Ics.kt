package com.haut.assistant.ai

/**
 * **课表 ↔ .ics**（2026-12-01 用户要求「课表导出 .ics / 导入」）。
 *
 * ics 是纯文本（RFC 5545），自己拼/自己解最省事：
 * - 导出：每周重复的 `VEVENT`（`RRULE:FREQ=WEEKLY;COUNT=n`），带 `DTSTART;TZID=Asia/Shanghai`；
 * - 导入：只认**同一门课**的 `SUMMARY`/`DTSTART`/`DTEND`/`RRULE`，其余字段忽略（不假装支持全部 ics）。
 *
 * 纯逻辑，零 android 依赖。
 */
object Ics {

    /** 一门课（导出用）。 */
    data class Event(
        val title: String,
        val dayOfWeek: Int,      // 1=周一 … 7=周日
        val startMin: Int,       // 从 0 点起的分钟
        val endMin: Int,
        val weeks: Int = 16,     // 重复多少周
        val location: String = "",
        val teacher: String = ""
    )

    /** 学期第一周的周一（用来算第一次上课的日期）。 */
    data class TermStart(val year: Int, val month: Int, val day: Int)

    private fun pad(n: Int) = if (n < 10) "0$n" else "$n"

    /** 生成整份 ics 文本。 */
    fun export(events: List<Event>, termStart: TermStart, termName: String = "本学期课表"): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//HAUT Assistant//CN\r\nCALSCALE:GREGORIAN\r\n")
        sb.append("X-WR-CALNAME:").append(esc(termName)).append("\r\n")
        val first = dayPlus(termStart, 0)     // 周一
        for (e in events) {
            val start = dayPlus(first, e.dayOfWeek - 1)
            val dtStart = "${start.year}${pad(start.month)}${pad(start.day)}T${pad(e.startMin / 60)}${pad(e.startMin % 60)}00"
            val dtEnd = "${start.year}${pad(start.month)}${pad(start.day)}T${pad(e.endMin / 60)}${pad(e.endMin % 60)}00"
            sb.append("BEGIN:VEVENT\r\n")
            sb.append("UID:").append(System.nanoTime()).append("-").append(e.dayOfWeek)
                .append(e.startMin).append("@haut.assistant\r\n")
            sb.append("SUMMARY:").append(esc(e.title)).append("\r\n")
            sb.append("DTSTART;TZID=Asia/Shanghai:").append(dtStart).append("\r\n")
            sb.append("DTEND;TZID=Asia/Shanghai:").append(dtEnd).append("\r\n")
            if (e.location.isNotBlank()) sb.append("LOCATION:").append(esc(e.location)).append("\r\n")
            if (e.teacher.isNotBlank()) sb.append("DESCRIPTION:").append(esc(e.teacher)).append("\r\n")
            sb.append("RRULE:FREQ=WEEKLY;COUNT=").append(e.weeks.coerceIn(1, 30)).append("\r\n")
            sb.append("END:VEVENT\r\n")
        }
        sb.append("END:VCALENDAR\r\n")
        return sb.toString()
    }

    /** 解析：只取 SUMMARY / DTSTART / DTEND（忽略时区换算，按本地时间直读）。 */
    fun parse(text: String): List<Event> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Event>()
        for (block in text.split("BEGIN:VEVENT").drop(1)) {
            val body = block.substringBefore("END:VEVENT")
            val title = Regex("SUMMARY:(.+)").find(body)?.groupValues?.get(1)?.let(::unesc)?.trim().orEmpty()
            val ds = Regex("DTSTART[^:]*:(\\d{8}T\\d{6})").find(body)?.groupValues?.get(1).orEmpty()
            val de = Regex("DTEND[^:]*:(\\d{8}T\\d{6})").find(body)?.groupValues?.get(1).orEmpty()
            if (title.isBlank() || ds.length < 13) continue
            val y = ds.substring(0, 4).toIntOrNull() ?: continue
            val mo = ds.substring(4, 6).toIntOrNull() ?: continue
            val d = ds.substring(6, 8).toIntOrNull() ?: continue
            val sh = ds.substring(9, 11).toIntOrNull() ?: 0
            val sm = ds.substring(11, 13).toIntOrNull() ?: 0
            val eh = if (de.length >= 13) de.substring(9, 11).toIntOrNull() ?: (sh + 2) else sh + 2
            val em = if (de.length >= 13) de.substring(11, 13).toIntOrNull() ?: 0 else sm
            val weeks = Regex("COUNT=(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 16
            out.add(
                Event(
                    title = title,
                    dayOfWeek = dayOfWeek(y, mo, d),
                    startMin = sh * 60 + sm,
                    endMin = eh * 60 + em,
                    weeks = weeks,
                    location = Regex("LOCATION:(.+)").find(body)?.groupValues?.get(1)?.let(::unesc)?.trim().orEmpty(),
                    teacher = Regex("DESCRIPTION:(.+)").find(body)?.groupValues?.get(1)?.let(::unesc)?.trim().orEmpty()
                )
            )
        }
        return out
    }

    /** 1970 起的天数 → 周几（1=周一…7=周日）。用蔡勒公式的变体，避免 java.time 在低版本上的坑。 */
    fun dayOfWeek(y: Int, m: Int, d: Int): Int {
        var yy = y
        var mm = m
        if (mm < 3) { mm += 12; yy -= 1 }
        val k = yy % 100
        val j = yy / 100
        val h = (d + (13 * (mm + 1)) / 5 + k + k / 4 + j / 4 + 5 * j) % 7   // 0=周六
        val iso = ((h + 5) % 7) + 1                                        // 1=周一 … 7=周日
        return iso
    }

    private fun dayPlus(start: TermStart, addDays: Int): TermStart {
        var y = start.year
        var m = start.month
        var d = start.day + addDays
        val len = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        fun leap(yy: Int) = (yy % 4 == 0 && yy % 100 != 0) || yy % 400 == 0
        while (true) {
            val dim = len[m - 1] + if (m == 2 && leap(y)) 1 else 0
            if (d <= dim) break
            d -= dim
            m += 1
            if (m > 12) { m = 1; y += 1 }
        }
        return TermStart(y, m, d)
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace(",", "\\,")
        .replace(";", "\\;").replace("\n", "\\n")

    private fun unesc(s: String) = s.replace("\\n", "\n").replace("\\,", ",")
        .replace("\\;", ";").replace("\\\\", "\\")
}
