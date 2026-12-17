package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.db.ScheduleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleCustomTimeTest {
    @Test fun 合法时段会补成时间区间并算出长度() {
        assertEquals("08:05-09:40", ScheduleLayer.customTime("08:05", "09:40"))
        assertEquals(95, ScheduleLayer.durationMinutes("08:05", "09:40"))
    }

    @Test fun 非法或倒置的时段回空() {
        assertNull(ScheduleLayer.customTime("8:00", "09:00"))
        assertNull(ScheduleLayer.customTime("25:00", "26:00"))
        assertNull(ScheduleLayer.customTime("10:00", "10:00"))
        assertNull(ScheduleLayer.customTime("11:00", "10:00"))
    }

    @Test fun 自定义时段优先于节次时间显示() {
        val e = ScheduleEntity(accountId = 1, title = "小组讨论", day = 2, startPeriod = 1, endPeriod = 2,
            weeks = "1-20", startTime = "08:05", endTime = "09:40")
        val block = ScheduleLayer.blocks(listOf(e), 1, TimeEngine.TimeRule()).single()
        assertEquals("08:05-09:40", block.timeText)
    }
}
