package com.haut.assistant.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import java.time.LocalDate
import java.time.LocalTime

/**
 * **课表导出成系统日历（.ics）**（2026-11-30）。
 *
 * ## 为什么这件比「再画一遍课表」有用
 * 手机自带的日历能**在锁屏上提醒**、能和别的设备同步、能定「提前 10 分钟」——
 * 这些本应用都做不到（做也只能做成又一个通知）。导一次，整学期的课就在系统日历里了。
 *
 * ## 三条实现决定
 * 1. **一周一条事件，而不是每条课一条 RRULE**：周次经常不连续（`1-8,10-16`），
 *    用 RRULE + EXDATE 拼很容易出错（少写一个 EXDATE 就多出一堆不存在的课）。
 *    这里按「这门课这个星期几、这一周上不上」逐条摊开 —— 条数多一点，但**对得上课表**。
 * 2. **全部按本地时间写**（`DTSTART;TZID=Asia/Shanghai`）：学生看的是北京时间，
 *    写 UTC 会差 8 小时（曾见过导出后课全在凌晨的 bug）。
 * 3. 时间取 [TimeEngine] 算出来的**真实起止**（用户自定义的上课时间也算进去），
 *    不用教务的钟点 —— 与课表页显示的一致。
 */
object IcsExport {

    /** 一条待写入的日历事件。 */
    data class Event(
        val summary: String,
        val location: String,
        val date: LocalDate,
        val start: LocalTime,
        val end: LocalTime,
        val description: String = ""
    )

    /** 日历时区：学生看的都是北京时间。 */
    const val TZID = "Asia/Shanghai"

    /**
     * 把课表摊成事件。
     *
     * @param semesterStart 开学第一天（第 1 周周一往前推到周一）
     * @param weeks 要导出哪几周（一般 1..20）；空表示按每门课自己的周次全导
     */
    fun events(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        semesterStart: LocalDate,
        weeks: List<Int> = (1..20).toList()
    ): List<Event> {
        val out = ArrayList<Event>()
        // 开学那天不一定是周一：把它归到「第 1 周的周一」
        val week1Monday = semesterStart.minusDays((semesterStart.dayOfWeek.value - 1).toLong())
        for (c in courses) {
            for (s in c.sections) {
                if (s.day !in 1..7) continue
                // 用 TimeEngine 算这一天的真实起止（与课表页同源）
                val dayCourses = listOf(
                    TimeEngine.CourseTime(
                        key = c.id.toString() + "#" + s.slotKey,
                        name = c.name,
                        startPeriod = s.startPeriod,
                        endPeriod = s.endPeriod,
                        override = c.override
                    )
                )
                val slot = TimeEngine.buildDay(dayCourses, rule)
                    .firstOrNull { it.startPeriod == s.startPeriod && it.endPeriod == s.endPeriod }
                    ?: continue
                val st = parseTime(slot.start) ?: continue
                val en = parseTime(slot.end) ?: continue
                val secWeeks = if (s.weeks.isBlank()) emptySet() else WeekParser.weeks(s.weeks)
                for (w in weeks) {
                    // 空周次 = 每周；否则只导这一周上的
                    if (secWeeks.isNotEmpty() && w !in secWeeks) continue
                    val date = week1Monday.plusWeeks((w - 1).toLong()).plusDays((s.day - 1).toLong())
                    out.add(
                        Event(
                            summary = c.name,
                            location = s.room.trim(),
                            date = date,
                            start = st,
                            end = en,
                            description = buildString {
                                append("第 ").append(w).append(" 周 · 第 ")
                                    .append(s.startPeriod)
                                if (s.endPeriod != s.startPeriod) append("-").append(s.endPeriod)
                                append(" 节")
                                val t = s.teacher.trim().ifBlank { c.teacher.trim() }
                                if (t.isNotBlank()) append(" · ").append(t)
                            }
                        )
                    )
                }
            }
        }
        return out.sortedBy { it.date.atStartOfDay() }
    }

    /** `08:30` → 本地时间；认不出回 null（**不补 08:00**，那会把课写到错的钟点）。 */
    fun parseTime(text: String): LocalTime? {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").find(text.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val mi = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || mi !in 0..59) return null
        return LocalTime.of(h, mi)
    }

    /** 生成整份 .ics 文本。 */
    fun build(events: List<Event>, calendarName: String = "课程表"): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCALENDAR\r\n")
        sb.append("VERSION:2.0\r\n")
        sb.append("PRODID:-//HAUT Assistant//Timetable//CN\r\n")
        sb.append("CALSCALE:GREGORIAN\r\n")
        sb.append("METHOD:PUBLISH\r\n")
        sb.append("X-WR-CALNAME:").append(esc(calendarName)).append("\r\n")
        sb.append("X-WR-TIMEZONE:").append(TZID).append("\r\n")
        for (e in events) {
            sb.append("BEGIN:VEVENT\r\n")
            // UID 要稳定（同一门课同一时段同一日期，重新导出不会变成两条）
            sb.append("UID:").append(uidOf(e)).append("\r\n")
            sb.append("DTSTAMP:").append(stamp(java.time.LocalDateTime.now())).append("\r\n")
            sb.append("DTSTART;TZID=").append(TZID).append(":")
                .append(e.date.format(DATE)).append("T").append(e.start.format(TIME)).append("\r\n")
            sb.append("DTEND;TZID=").append(TZID).append(":")
                .append(e.date.format(DATE)).append("T").append(e.end.format(TIME)).append("\r\n")
            sb.append("SUMMARY:").append(esc(e.summary)).append("\r\n")
            if (e.location.isNotBlank()) sb.append("LOCATION:").append(esc(e.location)).append("\r\n")
            if (e.description.isNotBlank()) sb.append("DESCRIPTION:").append(esc(e.description)).append("\r\n")
            // 提前 10 分钟提醒：这是导入日历最大的意义（锁屏能看到）
            sb.append("BEGIN:VALARM\r\n")
            sb.append("TRIGGER:-PT10M\r\n")
            sb.append("ACTION:DISPLAY\r\n")
            sb.append("DESCRIPTION:").append(esc(e.summary)).append("\r\n")
            sb.append("END:VALARM\r\n")
            sb.append("END:VEVENT\r\n")
        }
        sb.append("END:VCALENDAR\r\n")
        return sb.toString()
    }

    private val DATE = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")
    private val TIME = java.time.format.DateTimeFormatter.ofPattern("HHmmss")

    private fun stamp(dt: java.time.LocalDateTime): String =
        dt.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")) + "Z"

    private fun uidOf(e: Event): String =
        (e.date.toString() + "-" + e.start.format(TIME) + "-" + e.summary)
            .replace(" ", "")
            .hashCode().toUInt().toString(16) + "@haut-assistant"

    /**
     * ICS 转义：`\` `;` `,` 换行都要转。
     *
     * 课程名里的逗号（`体育（篮球，足球）`）不转就会把 SUMMARY 切成两段，
     * 日历里显示成半截名字。
     */
    fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")

    /** 一句总结：`导出 240 条事件（18 门课 · 第 1-20 周）`。 */
    fun summary(count: Int, courses: Int, weeks: Int): String =
        "导出 " + count + " 条事件（" + courses + " 门课 · 第 1-" + weeks + " 周）"
}
