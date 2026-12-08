package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GradeText] 的纯逻辑单测。
 *
 * 这里钉的是「教务可能回的那几种形态最终显示成什么」。几条被反复踩到的：
 *   1. 空串必须显示「—」，**不许**变成 0；
 *   2. `85.0` 要去掉尾零显示成 `85`，但 `3.50分` 不是数字，尾零是原文的一部分，不许动；
 *   3. `0` 与 `没给` 是两回事（绩点 0 合法、学分 -1.0 是「不知道」）；
 *   4. 平均绩点 null 时那句话写「绩点暂无」，绝不能出现「绩点 0」。
 */
class GradeTextTest {

    // ------------------------------------------------------------ scoreText

    @Test
    fun emptyScoreShowsDash() {
        assertEquals("—", GradeText.scoreText(""))
    }

    @Test
    fun blankScoreShowsDash() {
        assertEquals("—", GradeText.scoreText("   "))
    }

    @Test
    fun integerScoreStaysAsIs() {
        assertEquals("85", GradeText.scoreText("85"))
    }

    @Test
    fun trailingZerosAreTrimmed() {
        assertEquals("85", GradeText.scoreText("85.0"))
        assertEquals("85.5", GradeText.scoreText("85.50"))
        assertEquals("85", GradeText.scoreText("85.000"))
    }

    @Test
    fun zeroScoreShowsZeroNotDash() {
        assertEquals("0", GradeText.scoreText("0.0"))
    }

    @Test
    fun textScoreIsKeptVerbatim() {
        assertEquals("优秀", GradeText.scoreText("优秀"))
        assertEquals("合格", GradeText.scoreText("合格"))
        assertEquals("缓考", GradeText.scoreText("缓考"))
        assertEquals("不及格", GradeText.scoreText("不及格"))
    }

    @Test
    fun textWithDigitsIsNotTreatedAsNumber() {
        // 「3.50分」整体不是数字，尾零就不该被削掉
        assertEquals("3.50分", GradeText.scoreText("3.50分"))
    }

    @Test
    fun negativeScoreKeepsItsSign() {
        assertEquals("-5", GradeText.scoreText("-5.0"))
        assertEquals("-12.5", GradeText.scoreText("-12.50"))
    }

    @Test
    fun hugeScoreDoesNotOverflow() {
        // 走 Int 就会溢出（2147483647 之外），所以只能按原文削尾零
        assertEquals("1234567890123", GradeText.scoreText("1234567890123.0"))
    }

    @Test
    fun scoreIsTrimmedBeforeShowing() {
        assertEquals("92", GradeText.scoreText(" 92.00 "))
    }

    @Test
    fun leadingDotScoreIsNormalised() {
        // 省略整数部分的写法要补 0：`.500` 是**零点五**。
        // 这里原来写的是 assertEquals("5", …) —— 那是错的，会把 0.5 分显示成 5 分，
        // 属于实打实的成绩错报，不是排版偏好。
        assertEquals("0", GradeText.scoreText(".0"))
        assertEquals("0.5", GradeText.scoreText(".500"))
        assertEquals("-0.5", GradeText.scoreText("-.50"))
    }

    // ------------------------------------------------------------ pointText

    @Test
    fun pointTextFollowsTheSameRules() {
        assertEquals("—", GradeText.pointText(""))
        assertEquals("4", GradeText.pointText("4.0"))
        assertEquals("3.3", GradeText.pointText("3.30"))
    }

    @Test
    fun zeroPointIsARealValueNotDash() {
        // 有的学校及格线就是 0 绩点，所以「0」与「没给」必须分开
        assertEquals("0", GradeText.pointText("0"))
        assertEquals("0", GradeText.pointText("0.0"))
    }

    // ------------------------------------------------------------ gpaText

    @Test
    fun nullGpaShowsDashAndNeverZero() {
        assertEquals("—", GradeText.gpaText(null))
    }

    @Test
    fun gpaKeepsTwoDecimals() {
        assertEquals("3.52", GradeText.gpaText(3.52))
        assertEquals("4.00", GradeText.gpaText(4.0))
        assertEquals("3.46", GradeText.gpaText(3.456))
    }

    @Test
    fun realZeroGpaIsShown() {
        assertEquals("0.00", GradeText.gpaText(0.0))
    }

    // ------------------------------------------------------------ creditText

    @Test
    fun creditTrimsTrailingZeros() {
        assertEquals("3", GradeText.creditText(3.0))
        assertEquals("2.5", GradeText.creditText(2.5))
        assertEquals("2.5", GradeText.creditText(2.50))
    }

    @Test
    fun zeroCreditIsShown() {
        assertEquals("0", GradeText.creditText(0.0))
    }

    @Test
    fun unknownCreditShowsDash() {
        // GpaStat 认不出学分时回的哨兵值是 -1.0，那不是一门「-1 学分的课」
        assertEquals("—", GradeText.creditText(-1.0))
        assertEquals("—", GradeText.creditText(Double.NaN))
    }

    // ------------------------------------------------------------ termSummary

    @Test
    fun termSummaryListsFourParts() {
        assertEquals(
            "共 12 门 / 学分 30 / 绩点 3.52 / 挂科 0 门",
            GradeText.termSummary(12, 30.0, 3.52, 0)
        )
    }

    @Test
    fun termSummarySaysNoPointInsteadOfZero() {
        val s = GradeText.termSummary(3, 6.0, null, 0)
        assertEquals("共 3 门 / 学分 6 / 绩点暂无 / 挂科 0 门", s)
        assertTrue(s.contains("绩点暂无"))
        assertFalse(s.contains("绩点 0"))
    }

    @Test
    fun termSummaryCountsFailedCourses() {
        assertEquals(
            "共 5 门 / 学分 12.5 / 绩点 1.20 / 挂科 3 门",
            GradeText.termSummary(5, 12.5, 1.2, 3)
        )
    }

    @Test
    fun termSummaryWithUnknownCreditShowsDash() {
        assertEquals(
            "共 0 门 / 学分 — / 绩点暂无 / 挂科 0 门",
            GradeText.termSummary(0, -1.0, null, 0)
        )
    }
}
