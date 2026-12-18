package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按学期分组的口径（[GpaStat.terms] / [GpaStat.termLine]）。
 *
 * 钉住三件事：
 *   1. 分组各算一次，与「只喂这一学期」的累计值**完全相同**（同一份 compute）；
 *   2. 排序按学年、学期倒序，学年学期没给的记录排在最后；
 *   3. 只有一个学期时不写「最近学期 vs 累计」那句（两个数必然相同）。
 */
class GpaTermTest {

    private fun g(
        name: String,
        cj: String,
        jd: String,
        xnm: String,
        xqm: String,
        xf: String = "2",
        kch: String = name
    ) = Grade(kch = kch, kcmc = name, xf = xf, cj = cj, jd = jd, xnm = xnm, xqm = xqm)

    // xqm 用正方的真值：3 = 第一学期、12 = 第二学期（写成 "1" 会被显示成「学期(1)」）
    private val a = g("高数", "90", "4.0", "2024-2025", "3", "4")
    private val b = g("英语", "80", "3.0", "2024-2025", "3", "2")
    private val c = g("线代", "70", "2.0", "2024-2025", "12", "3")
    private val d = g("大物", "60", "1.0", "2025-2026", "3", "3")

    @Test
    fun `最近学期排最前`() {
        val rows = GpaStat.terms(listOf(a, b, c, d))
        assertEquals(3, rows.size)
        assertEquals("2025-2026", rows[0].xnm)
        assertEquals("3", rows[0].xqm)
        assertEquals("2024-2025", rows[1].xnm)
        assertEquals("12", rows[1].xqm)
        assertEquals("3", rows[2].xqm)
    }

    @Test
    fun `同学年内按学期倒序`() {
        val rows = GpaStat.terms(listOf(a, c))
        // 同一学年里 12（第二学期）比 3（第一学期）新
        assertEquals(listOf("12", "3"), rows.map { it.xqm })
    }

    @Test
    fun `分组结果与单独喂这一学期完全一致`() {
        val rows = GpaStat.terms(listOf(a, b, c, d))
        val first = rows.first { it.xnm == "2024-2025" && it.xqm == "3" }
        val alone = GpaStat.compute(listOf(a, b))
        assertEquals(alone.gpa, first.stat.gpa)
        assertEquals(alone.count, first.stat.count)
        assertEquals(alone.totalCredit, first.stat.totalCredit, 0.0001)
    }

    @Test
    fun `一个学期的情况与该学期加权一致`() {
        // 绩点加权：(4.0×4 + 3.0×2) / 6 = 3.666…
        val rows = GpaStat.terms(listOf(a, b))
        val gpa = rows.first().stat.gpa ?: 0.0
        assertEquals(22.0 / 6.0, gpa, 0.0001)
    }

    @Test
    fun `学年学期没给的记录单独成组并排最后`() {
        val noTerm = g("军训", "85", "3.5", "", "")
        val rows = GpaStat.terms(listOf(noTerm, a, d))
        assertEquals(3, rows.size)
        assertEquals("", rows.last().xnm)
        assertEquals("", rows.last().xqm)
        assertEquals(1, rows.last().stat.count)
    }

    @Test
    fun `重组后的学期标签是人话`() {
        val rows = GpaStat.terms(listOf(d))
        assertTrue(rows.first().label.contains("2025-2026"))
        assertTrue(rows.first().label.contains("第一学期"))
    }

    @Test
    fun `只有一学期时不写最近学期那句`() {
        val rows = GpaStat.terms(listOf(a, b))
        assertEquals("", GpaStat.termLine(GpaStat.compute(listOf(a, b)), rows))
    }

    @Test
    fun `多学期时同时给最近学期与累计`() {
        val all = listOf(a, b, c, d)
        val rows = GpaStat.terms(all)
        val overall = GpaStat.compute(all)
        val line = GpaStat.termLine(overall, rows)
        assertTrue(line, line.startsWith("最近学期 2025-2026"))
        assertTrue(line, line.contains("（1 门）"))
        assertTrue(line, line.contains("累计"))
        assertTrue(line, line.contains("（4 门）"))
        // 累计值必须真的出现在这句里，不是另算一个
        val two = String.format(java.util.Locale.ROOT, "%.2f", overall.gpa)
        assertTrue(line, line.contains(two))
    }

    @Test
    fun `没有成绩时不崩也不编话`() {
        val rows = GpaStat.terms(emptyList())
        assertTrue(rows.isEmpty())
        assertEquals("", GpaStat.termLine(GpaStat.compute(emptyList()), rows))
    }

    @Test
    fun `同一学期里的重修只算一次`() {
        val retake = g("高数", "95", "4.5", "2024-2025", "3", "4")
        val rows = GpaStat.terms(listOf(a, retake))
        assertEquals(1, rows.size)
        assertEquals(1, rows.first().stat.count)
    }

    @Test
    fun `缓考不进任何学期的绩点`() {
        val deferred = g("体育", "缓考", "", "2025-2026", "3", "1")
        val rows = GpaStat.terms(listOf(d, deferred))
        val latest = rows.first()
        assertEquals(2, latest.stat.count)
        assertEquals("1.0", String.format(java.util.Locale.ROOT, "%.1f", latest.stat.gpa))
    }
}
