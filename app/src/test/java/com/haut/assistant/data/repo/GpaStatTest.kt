package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GpaStat] 的纯逻辑单测。
 *
 * 这里**不碰 Room / SharedPreferences / Keystore**，只喂 `List<Grade>`。
 * 之所以把 GPA 抽成纯函数，就是因为「教务的口径」这件事说错了没法在设备上验证 ——
 * 只能靠一张张表把它钉住。
 *
 * 关于口径本身：河南工业大学（本工程对接的教务）实际怎么算、缓考/免修算不算，
 * **以学校规定为准**；本测试钉的是「我们实现了文档里写的那种口径」，
 * 不是「学校就是这么算的」。
 */
class GpaStatTest {

    // ------------------------------------------------------------ 构造助手

    /**
     * 造一门成绩。只填与统计有关的字段，其余留空。
     *
     * `score` 用字符串给，是为了能表达教务真实回的那几种形态：
     * 数字、「优秀」、「合格」、空串、带空格。
     */
    private fun g(
        name: String,
        credit: String,
        score: String = "",
        jd: String = "",
        xfjd: String = "",
        kslx: String = "",
        kcxz: String = ""
    ): Grade = Grade(
        kch = name,
        kcmc = name,
        xf = credit,
        cj = score,
        jd = jd,
        xfjd = xfjd,
        kcxz = kcxz,
        kclb = "",
        xnm = "2024",
        xqm = "3",
        kslx = kslx,
        details = emptyMap()
    )

    // ------------------------------------------------------------ 1. 空表

    @Test
    fun emptyListYieldsZeroEverythingAndNullGpa() {
        val r = GpaStat.compute(emptyList())
        assertEquals(0.0, r.totalCredit, 0.0)
        assertEquals(0.0, r.earnedCredit, 0.0)
        assertEquals(0, r.count)
        assertEquals(0, r.failedCount)
        // 关键：算不出来必须是 null，不能是 0.0 —— 0.0 会被界面念成「绩点零点零」
        assertNull("空表不该给出绩点", r.gpa)
        assertNull("空表不该给出加权分", r.weighted)
        assertTrue(r.formula.isNotEmpty())
    }

    // ------------------------------------------------------------ 2. 挂科

    @Test
    fun failedCourseCountsCreditButNotGpa() {
        val list = listOf(
            g("高等数学", "5.0", "92"),
            g("大学物理", "4.0", "55")
        )
        val r = GpaStat.compute(list)
        assertEquals(1, r.failedCount)
        assertEquals(2, r.count)
        assertEquals(9.0, r.totalCredit, 0.0001)
        // 及格的那门的学分才算「已获得」
        assertEquals(5.0, r.earnedCredit, 0.0001)
        // 挂科不参与绩点：只有高数一门按 (92-50)/10 = 4.2
        assertNotNull(r.gpa)
        assertEquals(4.2, r.gpa!!, 0.0001)
    }

    @Test
    fun allFailedStillGivesNullGpa() {
        val list = listOf(g("英语", "3.0", "40"), g("体育", "1.0", "0"))
        val r = GpaStat.compute(list)
        assertEquals(2, r.failedCount)
        assertEquals(4.0, r.totalCredit, 0.0001)
        assertEquals(0.0, r.earnedCredit, 0.0001)
        assertNull("全挂时不能编一个绩点出来", r.gpa)
    }

    @Test
    fun nonNumericTextButNotFailedScoresNoGpaAndNoFail() {
        // 既不是数字、也不像「不及格」的成绩：计学分、不算挂、不算绩点
        val list = listOf(g("军事理论", "2.0", "合格"))
        val r = GpaStat.compute(list)
        assertEquals(0, r.failedCount)
        assertEquals(2.0, r.totalCredit, 0.0001)
        assertNull(r.gpa)
    }

    // ------------------------------------------------------------ 3. 教务给了绩点

    @Test
    fun officialJdIsUsedWhenPresent() {
        val list = listOf(
            g("高等数学", "5.0", "92", jd = "4.5"),
            g("大学英语", "3.0", "85", jd = "3.5")
        )
        val r = GpaStat.compute(list)
        assertEquals(2, r.count)
        // (4.5*5 + 3.5*3) / 8 = (22.5 + 10.5) / 8 = 4.125
        assertEquals(4.125, r.gpa!!, 0.0001)
        // weighted 是同一分子除以学分
        assertEquals(r.gpa!!, r.weighted!!, 0.0001)
        assertTrue("口径里应写明用了教务绩点，实际是 " + r.formula, r.formula.contains("教务"))
    }

    @Test
    fun officialJdCoversNonNumericScore() {
        // 等级制成绩没有分数，但教务给了绩点 —— 这种情况必须算得出来
        val list = listOf(g("体育", "1.0", "优秀", jd = "5.0"))
        val r = GpaStat.compute(list)
        assertEquals(1, r.count)
        assertEquals(5.0, r.gpa!!, 0.0001)
    }

    @Test
    fun jdOfZeroGivesZeroNotFallback() {
        // jd 真的是 0（有些学校把及格线打成 0 绩点）：必须采信，不能回落到换算公式
        val list = listOf(g("形势与政策", "1.0", "60", jd = "0"))
        val r = GpaStat.compute(list)
        assertEquals(0.0, r.gpa!!, 0.0001)
        assertTrue("采信教务的 0，不该走换算口径", r.formula.contains("教务"))
    }

    // ------------------------------------------------------------ 4. 没给绩点

    @Test
    fun fallsBackToFivePointFormula() {
        val list = listOf(
            g("线性代数", "3.0", "90"),
            g("概率论", "2.0", "70")
        )
        val r = GpaStat.compute(list)
        // (90-50)/10 = 4.0，(70-50)/10 = 2.0 → (12 + 4) / 5 = 3.2
        assertEquals(3.2, r.gpa!!, 0.0001)
        assertTrue("口径里应写明用了换算公式，实际是 " + r.formula, r.formula.contains("换算"))
    }

    @Test
    fun formulaIsClampedToZeroAndFive() {
        // 满分 100 → (100-50)/10 = 5.0，不超 5
        assertEquals(5.0, GpaStat.compute(listOf(g("A", "1.0", "100"))).gpa!!, 0.0001)
        // 及格线 60 → 1.0（夹下界 0 在挂科分支之外，这里只在 >=60 的课上生效）
        assertEquals(1.0, GpaStat.compute(listOf(g("B", "1.0", "60"))).gpa!!, 0.0001)
    }

    @Test
    fun jdOfDashIsTreatedAsMissingAndFallsBack() {
        // 教务偶尔回「-」「--」「无」表示没有绩点，这些都不能当数字用
        val list = listOf(g("数据结构", "4.0", "80", jd = "-"))
        val r = GpaStat.compute(list)
        assertEquals(3.0, r.gpa!!, 0.0001)
        assertTrue(r.formula.contains("换算"))
    }

    @Test
    fun officialXfjdIsUsedWhenJdAndScoreAreUseless() {
        // 常见形态：教务给了「学分绩点」4.0（= 绩点 × 学分），学期学分 2.5 → 绩点 1.6
        val list = listOf(g("文献检索", "2.5", "", jd = "", xfjd = "4.0"))
        val r = GpaStat.compute(list)
        assertEquals(1.6, r.gpa!!, 0.0001)
        assertTrue("口径里应写明是反推的，实际是 " + r.formula, r.formula.contains("学分绩点"))
    }

    // ------------------------------------------------------------ 5. 缓考 / 免修

    @Test
    fun deferredExamIsExcludedFromGpa() {
        val list = listOf(
            g("高等数学", "5.0", "88"),
            g("大学物理", "4.0", "缓考", kslx = "缓考")
        )
        val r = GpaStat.compute(list)
        // 学分照算进总量，但不计绩点
        assertEquals(9.0, r.totalCredit, 0.0001)
        assertEquals(5.0, r.earnedCredit, 0.0001)
        // 只剩高数一门，它的绩点来自换算：88 分 → (88-50)/10 = 3.8。
        // 这里原来写的是 4.0 —— 那是错的（本文件 287 行的例子钉着同一套换算式：
        // 85 分 → 3.5）。写 4.0 会让这条用例变成「按四舍五入到整数」的假口径。
        assertEquals(3.8, r.gpa!!, 0.0001)
    }

    @Test
    fun exemptionIsExcludedFromGpaEvenWithHighScore() {
        // 免修可能有分（有的学校记 90），但一律不参与绩点。
        // 两门免修课分别把「免修」记在成绩列与课程性质列 —— 教务两种写法都出现过，
        // 只认成绩列的实现在这条用例上会把 军事理论 的 92 分算进绩点（4.05 而不是 4.0）。
        val list = listOf(
            g("大学英语", "3.0", "90"),
            g("计算机基础", "2.0", "免修", kslx = "免修"),
            g("军事理论", "1.0", "92", kcxz = "免修")
        )
        val r = GpaStat.compute(list)
        assertEquals(6.0, r.totalCredit, 0.0001)
        assertEquals(4.0, r.gpa!!, 0.0001)
    }

    // ------------------------------------------------------------ 6. 等级制成绩

    @Test
    fun gradedExcellentIsNotAFailure() {
        val r = GpaStat.compute(listOf(g("体育", "1.0", "优秀")))
        assertEquals(0, r.failedCount)
        assertEquals(1.0, r.earnedCredit, 0.0001)
        assertNull("等级制且教务没给绩点时算不出，如实回 null", r.gpa)
    }

    @Test
    fun gradedFailIsCountedAsFailed() {
        val r = GpaStat.compute(listOf(g("体育", "1.0", "不及格")))
        assertEquals(1, r.failedCount)
        assertEquals(0.0, r.earnedCredit, 0.0001)
    }

    // ------------------------------------------------------------ 7. 学分是空串

    @Test
    fun blankCreditContributesZeroCreditButStillCountsAsCourse() {
        val list = listOf(
            g("高等数学", "5.0", "90"),
            g("认识实习", "", "优秀")
        )
        val r = GpaStat.compute(list)
        // 认不出学分的课：学分按 0 计，但课数要算上（用户要看到「2 门」）
        assertEquals(2, r.count)
        assertEquals(5.0, r.totalCredit, 0.0001)
        assertEquals(4.0, r.gpa!!, 0.0001)
    }

    @Test
    fun creditOfTextExtractsNumbersOrReportsNoCredit() {
        assertEquals(5.0, GpaStat.creditOfText("5"), 0.0001)
        assertEquals(2.5, GpaStat.creditOfText("2.5"), 0.0001)
        assertEquals(0.5, GpaStat.creditOfText("0.5"), 0.0001)
        assertEquals(5.0, GpaStat.creditOfText(" 5.0分"), 0.0001)
        // 认不出的回负数哨兵，绝不回 0（0 会让它假装成一门没学分的课）
        assertTrue(GpaStat.creditOfText("") < 0)
        assertTrue(GpaStat.creditOfText("无") < 0)
        assertTrue(GpaStat.creditOfText("-") < 0)
    }

    @Test
    fun emptyStringScoreIsNeitherFailedNorGpaed() {
        val r = GpaStat.compute(listOf(g("毕业设计", "8.0", "")))
        assertEquals(0, r.failedCount)
        assertEquals(8.0, r.totalCredit, 0.0001)
        assertNull(r.gpa)
    }

    // ------------------------------------------------------------ 8. 「优秀」

    @Test
    fun excellentAsTextGivesNullGpaButNoFail() {
        val r = GpaStat.compute(listOf(g("素质拓展", "2.0", "优秀")))
        assertEquals(0, r.failedCount)
        assertEquals(2.0, r.earnedCredit, 0.0001)
        assertNull(r.gpa)
        assertTrue(r.formula.isNotEmpty())
    }

    @Test
    fun excellentWithOfficialJdStillCounts() {
        // 「优秀」+ 教务给了绩点：等级制不该把绩点一起丢掉
        val r = GpaStat.compute(listOf(g("素质拓展", "2.0", "优秀", jd = "4.5")))
        assertEquals(4.5, r.gpa!!, 0.0001)
    }

    // ------------------------------------------------------------ 混合总账

    @Test
    fun mixedTermGivesExplainableFormulaAndNumbers() {
        val list = listOf(
            g("高等数学", "5.0", "92", jd = "4.5"),   // 教务绩点
            g("大学英语", "3.0", "85"),                // 换算 (85-50)/10 = 3.5
            g("体育", "1.0", "优秀", jd = "5.0"),      // 教务绩点
            g("大学物理", "4.0", "55"),                // 挂科
            g("军事理论", "2.0", "免修", kslx = "免修"), // 不计绩点
            g("认识实习", "", "合格")                   // 学分认不出、等级制
        )
        val r = GpaStat.compute(list)
        assertEquals(6, r.count)
        assertEquals(1, r.failedCount)
        assertEquals(15.0, r.totalCredit, 0.0001)
        assertEquals(9.0, r.earnedCredit, 0.0001)
        // 参与绩点的学分：5 + 3 + 1 = 9
        // 分子：4.5*5 + 3.5*3 + 5.0*1 = 22.5 + 10.5 + 5 = 38
        assertEquals(38.0 / 9.0, r.gpa!!, 0.0001)
        // 口径必须同时提到「教务」和「换算」两半，否则用户会以为只有一种
        assertTrue("口径漏了一种算法：" + r.formula, r.formula.contains("教务"))
        assertTrue("口径漏了一种算法：" + r.formula, r.formula.contains("换算"))
    }

    @Test
    fun computeIsPureAndDoesNotMutateInput() {
        val list = listOf(g("高等数学", "5.0", "92"))
        val before = list.toString()
        GpaStat.compute(list)
        GpaStat.compute(list)
        assertEquals("compute 不该改输入", before, list.toString())
        // 同样输入两次结果一致
        assertEquals(GpaStat.compute(list).gpa, GpaStat.compute(list).gpa)
    }
}
