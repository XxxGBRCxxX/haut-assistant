package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 绩点目标反推（2026-11-30）。
 *
 * 算式：需要平均绩点 = (目标 × 总学分 − 已得学分绩点) ÷ 剩余学分。
 * 三条边界必须守住：**不可能**（>5.0）、**已经够了**（≤0）、**剩余学分没填**（不猜）。
 */
class GpaTargetTest {

    private fun g(xf: String, jd: String, cj: String = "80") =
        Grade(kch = "k", kcmc = "课", xf = xf, cj = cj, jd = jd)

    @Test
    fun `常规反推`() {
        // 已修 10 学分、绩点各 3.0 → 已得 30 学分绩点；剩 10 学分；目标 3.5
        // 需要 = (3.5*20 - 30)/10 = 4.0
        val grades = listOf(g("5", "3.0"), g("5", "3.0"))
        val need = GpaTarget.compute(3.5, grades, remainCredit = 10.0)
        assertEquals(10.0, need.doneCredit, 1e-6)
        assertEquals(30.0, need.earnedPoints, 1e-6)
        assertEquals(4.0, need.neededGpa!!, 1e-6)
        assertFalse(need.impossible)
        assertFalse(need.alreadyEnough)
        assertTrue(need.text.contains("4"))
    }

    @Test
    fun `需要超过五分制上限就是不可能`() {
        // 已修 10 学分绩点 2.0；剩 2 学分；目标 4.5 → (4.5*12-20)/2 = 17
        val grades = listOf(g("10", "2.0"))
        val need = GpaTarget.compute(4.5, grades, remainCredit = 2.0)
        assertTrue(need.impossible)
        assertTrue(need.text.contains("不可能"))
        // 顺带给出「降到多少才现实」
        assertTrue(need.text.contains("以下"))
    }

    @Test
    fun `已经够了就说够了`() {
        // 已修 10 学分绩点 4.9；剩 1 学分；目标 3.0 → (3.0*11-49)/1 = -16
        val grades = listOf(g("10", "4.9"))
        val need = GpaTarget.compute(3.0, grades, remainCredit = 1.0)
        assertTrue(need.alreadyEnough)
        assertEquals(0.0, need.neededGpa!!, 1e-6)
        assertTrue(need.text.contains("已经够了"))
    }

    @Test
    fun `没填剩余学分不硬算`() {
        val grades = listOf(g("10", "3.0"))
        val need = GpaTarget.compute(3.5, grades, remainCredit = null)
        assertNull(need.neededGpa)
        assertTrue(need.text.contains("剩下还有多少学分"))
        // 但已修信息要如实报
        assertTrue(need.text.contains("10"))
    }

    @Test
    fun `剩余学分为零也不硬算`() {
        assertNull(GpaTarget.compute(3.5, listOf(g("10", "3.0")), 0.0).neededGpa)
    }

    @Test
    fun `没有能算绩点的成绩时不编`() {
        val need = GpaTarget.compute(3.5, emptyList(), 10.0)
        assertNull(need.neededGpa)
        assertTrue(need.text.contains("反推不了"))
    }

    @Test
    fun `缓考免修的课不参与`() {
        val grades = listOf(
            g("5", "3.0"),
            g("5", "5.0", cj = "缓考")
        )
        val need = GpaTarget.compute(3.0, grades, remainCredit = 5.0)
        // 只有第一门参与：已修 5、已得 15
        assertEquals(5.0, need.doneCredit, 1e-6)
        assertEquals(15.0, need.earnedPoints, 1e-6)
    }

    @Test
    fun `没有 jd 时用学分绩点反推`() {
        val grades = listOf(Grade(kch = "k", kcmc = "课", xf = "4", cj = "90", jd = "", xfjd = "14.0"))
        val need = GpaTarget.compute(3.5, grades, remainCredit = 4.0)
        assertEquals(4.0, need.doneCredit, 1e-6)
        assertEquals(14.0, need.earnedPoints, 1e-6)   // 14.0/4 = 3.5
    }

    @Test
    fun `学分认不出就跳过`() {
        val grades = listOf(g("abc", "3.0"), g("5", "3.0"))
        val need = GpaTarget.compute(3.5, grades, remainCredit = 5.0)
        assertEquals(5.0, need.doneCredit, 1e-6)
    }

    @Test
    fun `目标越高需要的绩点越高`() {
        val grades = listOf(g("10", "3.0"))
        val a = GpaTarget.compute(3.2, grades, 10.0).neededGpa!!
        val b = GpaTarget.compute(4.0, grades, 10.0).neededGpa!!
        assertTrue(b > a)
    }

    @Test
    fun `剩余学分越多越容易`() {
        val grades = listOf(g("10", "3.0"))
        val less = GpaTarget.compute(3.5, grades, 2.0).neededGpa!!
        val more = GpaTarget.compute(3.5, grades, 20.0).neededGpa!!
        assertTrue(more < less)
    }
}
