package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.db.ScheduleEntity

/**
 * 把用户日程摊进课表网格。纯逻辑，方便单测。
 */
object ScheduleLayer {

    const val DEFAULT_WEEKS = "1-20"
    private val CLOCK = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

    /** 合法的自定义时段：起止都是 HH:mm，且结束晚于开始；否则回 null。 */
    fun customTime(start: String, end: String): String? {
        val a = start.trim()
        val b = end.trim()
        if (!CLOCK.matches(a) || !CLOCK.matches(b)) return null
        if (minutes(b) <= minutes(a)) return null
        return "$a-$b"
    }

    /** 自定义时段长度（分钟）；时段不合法回 null。 */
    fun durationMinutes(start: String, end: String): Int? {
        val t = customTime(start, end) ?: return null
        return minutes(t.substring(6)) - minutes(t.substring(0, 5))
    }

    private fun minutes(clock: String): Int =
        clock.substring(0, 2).toInt() * 60 + clock.substring(3, 5).toInt()

    fun inWeek(event: ScheduleEntity, week: Int): Boolean {
        if (week <= 0) return true
        return WeekParser.weeks(event.weeks).contains(week)
    }

    fun blocks(
        events: List<ScheduleEntity>,
        week: Int,
        rule: TimeEngine.TimeRule,
        maxPeriod: Int = WeekLayout.MAX_PERIOD
    ): List<EventLayer.Block> {
        if (events.isEmpty()) return emptyList()
        val slots = TimeEngine.buildSlots(maxPeriod, rule)
        val out = ArrayList<EventLayer.Block>()
        for (e in events) {
            val name = e.title.trim()
            if (name.isEmpty() || e.day !in 1..7) continue
            if (!inWeek(e, week)) continue
            val a = e.startPeriod.coerceIn(1, maxPeriod)
            val z = e.endPeriod.coerceIn(a, maxPeriod)
            val start = slots[a]?.first.orEmpty()
            val end = slots[z]?.second.orEmpty()
            val time = customTime(e.startTime, e.endTime)
                ?: if (start.isNotEmpty() && end.isNotEmpty()) "$start-$end" else ""
            out.add(
                EventLayer.Block(
                    day = e.day,
                    name = name,
                    startPeriod = a,
                    endPeriod = z,
                    timeText = time,
                    place = e.place.trim(),
                    id = e.id
                )
            )
        }
        return out.sortedWith(compareBy({ it.day }, { it.startPeriod }, { it.name }, { it.id }))
    }
}
