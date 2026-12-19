package com.haut.assistant.exam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ExamCalendarTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test fun builtInCoversRequiredCategoriesAndIsMarkedReference() {
        val all = ExamCalendar.builtIn()
        assertTrue(all.size > 50)
        val cats = all.map { it.cat }.toSet()
        assertTrue(ExamCalendar.Cat.MANDARIN in cats)
        assertTrue(ExamCalendar.Cat.NCRE in cats)
        assertTrue(ExamCalendar.Cat.TEACHER in cats)
        assertTrue(ExamCalendar.Cat.POSTGRAD in cats)
        assertTrue(ExamCalendar.Cat.ACCOUNTING in cats)
        assertTrue(ExamCalendar.Cat.COMPETITION in cats)
        assertFalse(ExamCalendar.Cat.DRIVING in cats)
        assertTrue(all.all { it.estimated })
        assertTrue(all.all { it.url.isNotBlank() })
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.sortedBy { it.date }, all)
    }

    @Test fun upcomingOnlyKeepsFutureWindow() {
        val today = LocalDate.of(2026, 12, 19)
        val evs = listOf(
            ExamCalendar.Event("a", ExamCalendar.Cat.NCRE, "past", ExamCalendar.Stage.EXAM,
                LocalDate.of(2026, 12, 18), "", "", true),
            ExamCalendar.Event("b", ExamCalendar.Cat.NCRE, "today", ExamCalendar.Stage.EXAM,
                today, "", "", true),
            ExamCalendar.Event("c", ExamCalendar.Cat.NCRE, "later", ExamCalendar.Stage.EXAM,
                LocalDate.of(2027, 1, 5), "", "", true),
            ExamCalendar.Event("d", ExamCalendar.Cat.NCRE, "far", ExamCalendar.Stage.EXAM,
                LocalDate.of(2029, 1, 5), "", "", true)
        )
        val up = ExamCalendar.upcoming(evs, today, daysAhead = 60)
        assertEquals(listOf("b", "c"), up.map { it.id })
    }

    @Test fun customEventsRoundTripAndValidation() {
        assertNull(ExamCalendar.customEvent("", "2027-01-01", ExamCalendar.Cat.DRIVING))
        assertNull(ExamCalendar.customEvent("科目一", "2027-13-01", ExamCalendar.Cat.DRIVING))
        val e = ExamCalendar.customEvent("科目一", "2027-03-14", ExamCalendar.Cat.DRIVING)
        assertNotNull(e)
        assertTrue(e!!.custom)
        assertFalse(e.estimated)
        assertEquals(LocalDate.of(2027, 3, 14), e.date)
        val json = ExamCalendar.encodeCustom(listOf(e))
        val back = ExamCalendar.decodeCustom(json)
        assertEquals(1, back.size)
        assertEquals(e.id, back[0].id)
        assertEquals("科目一", back[0].title)
        assertEquals(ExamCalendar.Cat.DRIVING, back[0].cat)
        assertTrue(ExamCalendar.decodeCustom("broken").isEmpty())
    }

    @Test fun idsEncodingIsStableAndIgnoresBlank() {
        val s = ExamCalendar.encodeIds(setOf("a", "b", ""))
        assertEquals(setOf("a", "b"), ExamCalendar.decodeIds(s))
        assertTrue(ExamCalendar.decodeIds("").isEmpty())
    }

    @Test fun remindersSkipPastTimesAndUseNineAm() {
        val e = ExamCalendar.Event("x", ExamCalendar.Cat.NCRE, "考试", ExamCalendar.Stage.EXAM,
            LocalDate.of(2027, 1, 10), "", "", true)
        val now = LocalDateTime.of(2027, 1, 1, 0, 0).atZone(zone).toInstant().toEpochMilli()
        val times = ExamCalendar.reminderTimes(e, now, zone)
        assertEquals(2, times.size)
        val expectedDay = LocalDateTime.of(2027, 1, 10, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val expectedWeek = LocalDateTime.of(2027, 1, 3, 9, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(listOf(expectedWeek, expectedDay), times)

        val late = LocalDateTime.of(2027, 1, 8, 10, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(listOf(expectedDay), ExamCalendar.reminderTimes(e, late, zone))

        val after = LocalDateTime.of(2027, 1, 11, 0, 0).atZone(zone).toInstant().toEpochMilli()
        assertTrue(ExamCalendar.reminderTimes(e, after, zone).isEmpty())
    }
}
