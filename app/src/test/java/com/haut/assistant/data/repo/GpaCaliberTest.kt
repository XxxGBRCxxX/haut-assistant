package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「绩点双口径」——同一张表里教务给一部分课绩点、另一部分不给时，
 * 混算出来的那个数字既不是教务口径也不是本地口径，所以两种各算一个摆出来。
 *
 * 钉的是三件事：①只有一种口径时不许显示那一句（否则用户以为还有别的）；
 * ②两种都有时两个数各自对得上；③成绩总览与成绩页用同一套口径。
 */
class GpaCaliberTest {

    private fun g(
        kch: String,
        xf: String,
        cj: String,
        jd: String,
        xfjd: String = ""
    ) = Grade(
        kch = kch, kcmc = kch, xf = xf, cj = cj, jd = jd, xfjd = xfjd,
        kslx = "", xnm = "2025-2026", xqm = "1"
    )

    @Test
    fun `全是教务绩点时只有一种口径 不显示那句`() {
        val r = GpaStat.compute(
            listOf(
                g("C1", "4", "90", "4.0"),
                g("C2", "2", "80", "3.0")
            )
        )
        assertNotNull(r.gpaJw)
        assertNull(r.gpaLocal)
        assertEquals("", r.caliber)
        assertEquals(r.gpa!!, r.gpaJw!!, 1e-9)
    }

    @Test
    fun `全是本地换算时同样不显示那句`() {
        val r = GpaStat.compute(
            listOf(
                g("C1", "4", "90", ""),
                g("C2", "2", "80", "")
            )
        )
        assertNull(r.gpaJw)
        assertNotNull(r.gpaLocal)
        assertEquals("", r.caliber)
    }

    @Test
    fun `两种口径都有时各算一个 且混算值介于两者之间`() {
        val r = GpaStat.compute(
            listOf(
                g("C1", "4", "90", "4.0"),
                g("C2", "2", "80", "3.0"),
                g("C3", "3", "85", "")
            )
        )
        assertEquals(2.0, r.jwCourses.toDouble(), 1e-9)
        assertEquals(1.0, r.localCourses.toDouble(), 1e-9)
        assertEquals((4.0 * 4 + 3.0 * 2) / 6.0, r.gpaJw!!, 1e-9)
        assertEquals(3.5, r.gpaLocal!!, 1e-9)
        assertTrue(r.caliber.contains("教务口径"))
        assertTrue(r.caliber.contains("本地估算"))
        assertTrue(r.caliber.contains("2 门"))
        assertTrue(r.caliber.contains("1 门"))
        // 混算 = 所有能算绩点的课按学分加权
        assertEquals((16.0 + 6.0 + 3.5 * 3) / 9.0, r.gpa!!, 1e-9)
    }

    @Test
    fun `缓考免修两边都不进`() {
        val r = GpaStat.compute(
            listOf(
                g("C1", "4", "90", "4.0"),
                g("C2", "2", "缓考", ""),
                g("C3", "3", "85", "")
            )
        )
        assertEquals(1.0, r.jwCourses.toDouble(), 1e-9)
        assertEquals(1.0, r.localCourses.toDouble(), 1e-9)
    }

    @Test
    fun `一门都算不出绩点时两个口径都是 null 且不显示那句`() {
        val r = GpaStat.compute(listOf(g("C1", "4", "缓考", "")))
        assertNull(r.gpa)
        assertNull(r.gpaJw)
        assertNull(r.gpaLocal)
        assertEquals("", r.caliber)
    }

    @Test
    fun `绩点 0 是合法值 不能被当成没给`() {
        val r = GpaStat.compute(listOf(g("C1", "4", "60", "0")))
        assertNotNull(r.gpaJw)
        assertEquals(0.0, r.gpaJw!!, 1e-9)
        assertNull(r.gpaLocal)
    }

    @Test
    fun `成绩总览与成绩页用同一套口径`() {
        val s = com.haut.assistant.net.api.gradeSummaryOf(
            listOf(
                g("C1", "4", "90", "4.0"),
                g("C2", "3", "85", "")
            )
        )
        assertEquals((4.0 * 4) / 4.0, s.gpaJw!!, 1e-9)
        assertEquals(3.5, s.gpaLocal!!, 1e-9)
        assertTrue(s.caliber.contains("教务口径"))
        assertTrue(s.caliber.contains("本地估算"))
    }

    @Test
    fun `口径说明里两位小数固定用点号`() {
        val s = com.haut.assistant.net.api.gradeSummaryOf(
            listOf(
                g("C1", "4", "90", "4"),
                g("C2", "3", "85", "")
            )
        )
        assertTrue(s.caliber.contains("4.00"))
        assertTrue(!s.caliber.contains("4,00"))
    }
}
