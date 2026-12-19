package com.haut.assistant.ui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileExtrasTest {

    @Test fun solarTermsOf2026Have24InOrderAndKnownDates() {
        val terms = ProfileExtras.solarTerms(2026)
        assertEquals(24, terms.size)
        assertEquals(LocalDate.of(2026, 1, 5), terms.first { it.name == "小寒" }.date)
        assertEquals(LocalDate.of(2026, 2, 4), terms.first { it.name == "立春" }.date)
        assertEquals(LocalDate.of(2026, 12, 22), terms.first { it.name == "冬至" }.date)
        assertTrue(terms.zipWithNext().all { (a, b) -> !b.date.isBefore(a.date) })
    }

    @Test fun nextFestivalOrTermIsTodayOrLaterAndAcrossYear() {
        val f = ProfileExtras.nextFestivalOrTerm(LocalDate.of(2026, 12, 30))
        assertNotNull(f)
        assertEquals("元旦", f!!.name)
        assertEquals(LocalDate.of(2027, 1, 1), f.date)
        val same = ProfileExtras.nextFestivalOrTerm(LocalDate.of(2025, 1, 1))
        assertEquals("元旦", same?.name)
        assertEquals("节日", same?.kind)
    }

    @Test fun festivalLineShowsCountdown() {
        val line = ProfileExtras.festivalLine(LocalDate.of(2025, 9, 9))
        assertTrue(line != null && line.contains("教师节") == false)
        assertTrue(line!!.contains("还有 1 天"))
    }

    @Test fun bmiParsesHeightWeightAndRejectsBadValues() {
        val bmi = ProfileExtras.bmiOf("165.3/85.4")
        assertNotNull(bmi)
        assertEquals(31.3, bmi!!, 0.1)
        assertEquals("肥胖", ProfileExtras.bmiGrade(bmi))
        assertEquals(165.3, ProfileExtras.heightWeight("165.3/85.4")!!.first, 0.01)
        assertNull(ProfileExtras.bmiOf("85.4"))
        assertNull(ProfileExtras.bmiOf("50/80"))
        assertEquals("正常", ProfileExtras.bmiGrade(22.0))
        assertEquals("偏瘦", ProfileExtras.bmiGrade(17.0))
        assertEquals("超重", ProfileExtras.bmiGrade(26.0))
    }

    @Test fun layoutNormalizeMoveVisibleAndHidden() {
        val def = ProfileExtras.defaultOrder
        assertTrue(def.contains("LIB_RES"))
        val ordered = ProfileExtras.move(def, "DOWNLOAD", -2)
        assertEquals(def.indexOf("DOWNLOAD") - 2, ordered.indexOf("DOWNLOAD"))
        val normalized = ProfileExtras.normalize(listOf("HUYOU", "UNKNOWN", "WATER", "HUYOU"))
        assertEquals(listOf("HUYOU", "WATER"), normalized.take(2))
        assertEquals(def.size, normalized.size)
        assertEquals(listOf("HUYOU"), ProfileExtras.visible(normalized, setOf("WATER") + (def - setOf("HUYOU", "WATER")).toSet()))
        assertFalse(ProfileExtras.visible(def, emptySet()).contains("NOT_A_CARD"))
        assertEquals(setOf("WATER"), ProfileExtras.decodeHidden(" WATER,not ").filter { it == "WATER" }.toSet())
    }
}
