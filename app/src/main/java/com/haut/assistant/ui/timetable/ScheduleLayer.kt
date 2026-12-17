package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.db.ScheduleEntity

/**
 * 把用户日程摊进课表网格。纯逻辑，方便单测。
 */
object ScheduleLayer {

    const val DEFAULT_WEEKS = "1-20"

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
            val time = if (start.isNotEmpty() && end.isNotEmpty()) "$start-$end" else ""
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
