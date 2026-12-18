package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「新成绩提醒」的比对判据。
 *
 * 这件事做错的代价很直接：漏报会让学生错过补考/查卷的时间窗口，
 * 误报会让他半夜被一条「出新成绩了」叫醒、打开一看什么都没有。
 * 所以这里钉的是四类边界：**第一次**、**没变化**、**新出一门**、**分数被改了**，
 * 外加「重修」这种同一门课两条记录的情形 —— 它必须算「新出一条」，不能算「分数变了」。
 */
class GradeFreshTest {

    private fun g(
        kch: String,
        cj: String,
        jd: String = "",
        xnm: String = "2025-2026",
        xqm: String = "1",
        kcmc: String = kch
    ) = Grade(kch = kch, kcmc = kcmc, xf = "3", cj = cj, jd = jd, xnm = xnm, xqm = xqm)

    // ── 比对 ────────────────────────────────────────────────────────────────

    @Test
    fun `没有存过指纹时全部算新增`() {
        val list = listOf(g("A", "90"), g("B", "80"))
        val fresh = GradeFresh.diff("", list)
        assertEquals(2, fresh.added.size)
        assertTrue(fresh.changed.isEmpty())
        assertEquals(2, fresh.count)
        assertFalse(fresh.empty)
    }

    @Test
    fun `指纹相同则没有任何更新`() {
        val list = listOf(g("A", "90"), g("B", "80"))
        val fresh = GradeFresh.diff(GradeFresh.fingerprint(list), list)
        assertTrue(fresh.empty)
        assertEquals(0, fresh.count)
    }

    @Test
    fun `新出一门只报那一门`() {
        val old = listOf(g("A", "90"))
        val now = listOf(g("A", "90"), g("B", "80"))
        val fresh = GradeFresh.diff(GradeFresh.fingerprint(old), now)
        assertEquals(1, fresh.added.size)
        assertEquals("B", fresh.added[0].kch)
        assertTrue(fresh.changed.isEmpty())
    }

    @Test
    fun `分数被改了算变动且留着旧值`() {
        val old = listOf(g("A", "59"))
        val now = listOf(g("A", "60"))
        val fresh = GradeFresh.diff(GradeFresh.fingerprint(old), now)
        assertTrue(fresh.added.isEmpty())
        assertEquals(1, fresh.changed.size)
        assertEquals("59", fresh.changed[0].oldCj)
        assertEquals("60", fresh.changed[0].grade.cj)
    }

    @Test
    fun `只有绩点变化也算变动`() {
        val old = listOf(g("A", "85", jd = "3.5"))
        val now = listOf(g("A", "85", jd = "3.7"))
        val fresh = GradeFresh.diff(GradeFresh.fingerprint(old), now)
        assertEquals(1, fresh.changed.size)
        assertEquals("3.5", fresh.changed[0].oldJd)
    }

    @Test
    fun `只是顺序变了不算更新`() {
        val a = g("A", "90")
        val b = g("B", "80")
        val fresh = GradeFresh.diff(GradeFresh.fingerprint(listOf(a, b)), listOf(b, a))
        assertTrue(fresh.empty)
    }

    @Test
    fun `重修是同代码不同学期 算新出一条而不是分数变了`() {
        val first = g("A", "55", xnm = "2024-2025", xqm = "2")
        val again = g("A", "78", xnm = "2025-2026", xqm = "1")
        val fresh = GradeFresh.diff(GradeFresh.fingerprint(listOf(first)), listOf(first, again))
        assertEquals(1, fresh.added.size)
        assertTrue(fresh.changed.isEmpty())
        assertEquals("78", fresh.added[0].cj)
    }

    @Test
    fun `坏行丢掉不猜`() {
        val map = GradeFresh.parse("A|2025-2026|1|90|3.5\n坏行\nB|2025-2026|1")
        assertEquals(1, map.size)
        assertEquals("90|3.5", map["A|2025-2026|1"])
    }

    @Test
    fun `指纹只看内容不看顺序`() {
        val a = g("A", "90", "3.5")
        val b = g("B", "优秀")
        assertEquals(GradeFresh.fingerprint(listOf(a, b)), GradeFresh.fingerprint(listOf(b, a)))
    }

    // ── 识别符 ──────────────────────────────────────────────────────────────

    @Test
    fun `课程代码为空时退回课程名`() {
        val a = g("", "90", kcmc = "高等数学")
        val b = g("", "80", kcmc = "大学物理")
        assertTrue(GradeFresh.keyOf(a) != GradeFresh.keyOf(b))
        assertTrue(GradeFresh.keyOf(a).startsWith("高等数学"))
    }

    @Test
    fun `代码与名称都空时不会互相踩成同一条`() {
        val a = g("", "90", kcmc = "")
        val b = g("", "80", kcmc = "")
        assertTrue(GradeFresh.keyOf(a) != GradeFresh.keyOf(b))
    }

    // ── 文案 ────────────────────────────────────────────────────────────────

    @Test
    fun `有新增时标题说新增了几门`() {
        val fresh = GradeFresh.diff(
            GradeFresh.fingerprint(emptyList()),
            listOf(g("A", "90", kcmc = "高等数学"), g("B", "80", kcmc = "大学物理"))
        )
        assertEquals("出了 2 门新成绩", GradeFresh.titleText(fresh))
        assertTrue(GradeFresh.bodyText(fresh).contains("高等数学（90）"))
    }

    @Test
    fun `只有变动时标题说成绩被改了`() {
        val fresh = GradeFresh.diff(
            GradeFresh.fingerprint(listOf(g("A", "59", kcmc = "高等数学"))),
            listOf(g("A", "60", kcmc = "高等数学"))
        )
        assertEquals("有成绩被改了", GradeFresh.titleText(fresh))
        assertTrue(GradeFresh.bodyText(fresh).contains("59 → 60"))
    }

    @Test
    fun `正文超过上限折成等几条`() {
        val many = (1..GradeFresh.MAX_LINES + 2).map { g("K$it", "8$it", kcmc = "课$it") }
        val fresh = GradeFresh.diff("", many)
        val body = GradeFresh.bodyText(fresh)
        assertTrue(body.contains("等 " + many.size + " 门新课"))
        assertEquals(GradeFresh.MAX_LINES + 1, body.split(GradeFresh.SEP).size)
    }

    @Test
    fun `课程名缺失时兜底成某门课 不留空白行`() {
        val fresh = GradeFresh.diff("", listOf(g("A", "90", kcmc = "")))
        assertTrue(GradeFresh.bodyText(fresh).contains("某门课（90）"))
    }

    @Test
    fun `设置页那一行分得清没查成 没有更新 与有更新`() {
        assertEquals("这次没查成", GradeFresh.noteText(false, 0, 0, ""))
        assertEquals("登录过期了", GradeFresh.noteText(false, 0, 0, "登录过期了"))
        assertTrue(GradeFresh.noteText(true, 0, 12, "").contains("没有新成绩"))
        assertTrue(GradeFresh.noteText(true, 3, 12, "").contains("3 条"))
        assertTrue(GradeFresh.noteText(true, 0, 12, "第一次检查：已经记下来了").startsWith("第一次检查"))
    }
}
