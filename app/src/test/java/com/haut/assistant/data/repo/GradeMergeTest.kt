package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 同课多考次合并（[GradeMerge]）与两处汇总的接线。
 *
 * 这批用例钉的是**用户真的会遇到的那几种形态**：重修、补考、缓考后又考、代码为空。
 */
class GradeMergeTest {

    private fun g(
        kch: String = "C1",
        kcmc: String = "高等数学",
        xf: String = "4",
        cj: String = "90",
        jd: String = "4.0",
        xfjd: String = "",
        kslx: String = "",
        xnm: String = "2025-2026",
        xqm: String = "1"
    ) = Grade(
        kch = kch, kcmc = kcmc, xf = xf, cj = cj, jd = jd, xfjd = xfjd,
        kslx = kslx, xnm = xnm, xqm = xqm
    )

    @Test
    fun `空表与单条都原样返回`() {
        val empty = GradeMerge.byBest(emptyList())
        assertEquals(0, empty.list.size)
        assertEquals(0, empty.groups)
        assertEquals("", empty.note)

        val one = GradeMerge.byBest(listOf(g()))
        assertEquals(1, one.list.size)
        assertFalse(one.merged)
        assertEquals("", one.note)
    }

    @Test
    fun `同课重修两次留好的一次并记一条说明`() {
        val m = GradeMerge.byBest(
            listOf(
                g(cj = "55", jd = "0", xqm = "1"),
                g(cj = "90", jd = "4.0", xqm = "2")
            )
        )
        assertEquals(1, m.list.size)
        assertEquals("90", m.list[0].cj)
        assertEquals(1, m.groups)
        assertEquals(1, m.dropped)
        assertTrue(m.note.contains("按最好的一次合并"))
    }

    @Test
    fun `课程代码为空绝不合并`() {
        val m = GradeMerge.byBest(
            listOf(
                g(kch = "", cj = "55", jd = "0"),
                g(kch = "  ", cj = "90", jd = "4.0")
            )
        )
        assertEquals(2, m.list.size)
        assertFalse(m.merged)
        assertEquals("", m.note)
    }

    @Test
    fun `缓考那条不参与挑选 留能算出绩点的那次`() {
        val m = GradeMerge.byBest(
            listOf(
                g(cj = "缓考", jd = ""),
                g(cj = "88", jd = "3.7")
            )
        )
        assertEquals(1, m.list.size)
        assertEquals("88", m.list[0].cj)
    }

    @Test
    fun `绩点一样时留更晚的那个学期`() {
        val m = GradeMerge.byBest(
            listOf(
                g(cj = "85", jd = "3.7", xnm = "2024-2025", xqm = "2"),
                g(cj = "85", jd = "3.7", xnm = "2025-2026", xqm = "1")
            )
        )
        assertEquals(1, m.list.size)
        assertEquals("2025-2026", m.list[0].xnm)
    }

    @Test
    fun `GpaStat 学分只算一次 绩点用最好那次 挂科数不再多算`() {
        val r = GpaStat.compute(
            listOf(
                g(kch = "C1", xf = "4", cj = "55", jd = "0", xqm = "1"),
                g(kch = "C1", xf = "4", cj = "90", jd = "4.0", xqm = "2"),
                g(kch = "C2", kcmc = "大学物理", xf = "2", cj = "80", jd = "3.0")
            )
        )
        assertEquals(2, r.count)
        assertEquals(6.0, r.totalCredit, 1e-9)
        assertEquals(6.0, r.earnedCredit, 1e-9)
        assertEquals(0, r.failedCount)
        assertNotNull(r.gpa)
        assertEquals((4.0 * 4 + 3.0 * 2) / 6.0, r.gpa!!, 1e-9)
        assertTrue(r.formula.contains("按最好的一次合并"))
    }

    @Test
    fun `没有重复记录时口径说明里不许出现合并那句话`() {
        val r = GpaStat.compute(
            listOf(
                g(kch = "C1", cj = "90", jd = "4.0"),
                g(kch = "C2", kcmc = "大学物理", cj = "80", jd = "3.0")
            )
        )
        assertEquals(2, r.count)
        assertFalse(r.formula.contains("合并"))
    }

    @Test
    fun `成绩总览也走同一套合并并给出说明`() {
        val s = com.haut.assistant.net.api.gradeSummaryOf(
            listOf(
                g(kch = "C1", xf = "4", cj = "50", jd = "0", xqm = "1"),
                g(kch = "C1", xf = "4", cj = "92", jd = "4.2", xqm = "2")
            )
        )
        assertEquals(1, s.count)
        assertEquals(4.0, s.totalCredit, 1e-9)
        assertEquals(4.2, s.gpa, 1e-9)
        assertEquals(0, s.failedCount)
        assertTrue(s.mergeNote.contains("按最好的一次合并"))
    }

    @Test
    fun `一门课挂过又没过时仍算一门挂科`() {
        val r = GpaStat.compute(
            listOf(
                g(kch = "C1", cj = "40", jd = "0", xqm = "1"),
                g(kch = "C1", cj = "55", jd = "0", xqm = "2")
            )
        )
        assertEquals(1, r.count)
        assertEquals(1, r.failedCount)
    }
}
