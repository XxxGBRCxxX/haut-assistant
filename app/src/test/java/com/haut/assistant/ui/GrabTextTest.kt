package com.haut.assistant.ui

import com.haut.assistant.grab.GrabDecision
import com.haut.assistant.net.api.GrabApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `GrabText` 的单测：**纯 JVM，不碰 Android、不连网**。
 *
 * 这里钉住的是三件最容易写错、而且一错就骗到用户的事：
 *   1. 转不出数字时**不许回 0**（0 是教务那边的真人数），要回 `—` 或者「教务没给」；
 *   2. 探针原因与教务原文**一个字都不许改**（不许翻译成「冲突了」）；
 *   3. **失败说失败**：拿不到动态 ID、请求没走通、被教务拒绝，三句话不许互相冒充，
 *      更不许出现「暂无数据」。
 */
class GrabTextTest {

    /** 六个字段全部显式传：少一个就是拿默认值假装拿到了动态 ID。 */
    private fun prepared(
        jxbId: String = "JXB-2025-0001",
        doJxbId: String = "DO-abc123",
        xkkzId: String = "XK-001",
        kchId: String = "KCH-1001",
        allowed: Boolean = true,
        probeReason: String = ""
    ): GrabApi.Prepared = GrabApi.Prepared(
        jxbId = jxbId,
        doJxbId = doJxbId,
        xkkzId = xkkzId,
        kchId = kchId,
        allowed = allowed,
        probeReason = probeReason
    )

    private fun course(
        name: String = "高等数学",
        teacher: String = "张老师",
        credit: String = "4",
        selected: String = "30",
        capacity: String = "50",
        time: String = "周一 1-2 节",
        place: String = "教学楼 A101",
        stateText: String = ""
    ): GrabApi.GrabClass = GrabApi.GrabClass(
        jxbId = "JXB-2025-0001",
        kchId = "KCH-1001",
        name = name,
        teacher = teacher,
        credit = credit,
        selected = selected,
        capacity = capacity,
        time = time,
        place = place,
        stateText = stateText
    )

    // ------------------------------------------------------------------ capacityText

    @Test
    fun capacityText_bothNumbers() {
        assertEquals("已选 30 / 容量 50", GrabText.capacityText("30", "50"))
    }

    @Test
    fun capacityText_capacityMissingSaysNotGiven() {
        assertEquals("已选 30 / 容量教务没给", GrabText.capacityText("30", ""))
    }

    @Test
    fun capacityText_capacityUnparsableAlsoSaysNotGiven() {
        assertEquals("已选 30 / 容量教务没给", GrabText.capacityText("30", "满"))
    }

    @Test
    fun capacityText_selectedMissingKeepsCapacity() {
        assertEquals("已选人数教务没给 / 容量 50", GrabText.capacityText("", "50"))
    }

    @Test
    fun capacityText_bothMissingSaysBothNotGiven() {
        assertEquals("已选人数和容量教务都没给", GrabText.capacityText("", ""))
    }

    @Test
    fun capacityText_unparsableNeverBecomesZero() {
        val t = GrabText.capacityText("-", "已满")
        assertEquals(GrabText.DASH, t)
        assertFalse(t.contains("0"))
    }

    @Test
    fun capacityText_realZeroIsStillShown() {
        // 教务真的给了 0 就要照说 0：这与「转不出数字」是两件事。
        assertEquals("已选 0 / 容量 50", GrabText.capacityText("0", "50"))
    }

    @Test
    fun capacityText_trimsSpacesAroundNumbers() {
        assertEquals("已选 30 / 容量 50", GrabText.capacityText(" 30 ", " 50 "))
    }

    // ------------------------------------------------------------------ stateOf

    @Test
    fun stateOf_prefersServerText() {
        assertEquals("限本专业", GrabText.stateOf(false, "限本专业"))
    }

    @Test
    fun stateOf_fullWhenServerSilent() {
        assertEquals("已满", GrabText.stateOf(true, ""))
    }

    @Test
    fun stateOf_plainWhenServerSilent() {
        assertEquals("可以试", GrabText.stateOf(false, ""))
    }

    @Test
    fun stateOf_blankServerTextFallsBack() {
        assertEquals("已满", GrabText.stateOf(true, "   "))
    }

    /**
     * 这一条钉的是一个**真 bug 的修法**：人数那一格说的是教学班有多少人选了，
     * 不是「我选上了没」。曾经把它当布尔量用，界面上会同时出现
     * 「已选上」和「已选 30 / 容量 50」，还替教务下了结论。
     */
    @Test
    fun stateOf_neverClaimsIAlreadyPickedIt() {
        assertFalse(GrabText.stateOf(false, "").contains("已选上"))
        assertFalse(GrabText.stateOf(true, "").contains("已选上"))
        // 只有教务自己写成「已选上」时才照说
        assertEquals("已选上", GrabText.stateOf(false, "已选上"))
    }

    // ------------------------------------------------------------------ 单行文案

    @Test
    fun nameText_blankSaysNotGiven() {
        assertEquals("教务没给课程名", GrabText.nameText(""))
    }

    @Test
    fun nameText_keepsServerName() {
        assertEquals("高等数学", GrabText.nameText("高等数学"))
    }

    @Test
    fun teacherText_blankSaysNotGiven() {
        assertEquals("教务没给教师", GrabText.teacherText(" "))
    }

    @Test
    fun timeText_blankSaysNotGiven() {
        assertEquals("教务没给上课时间", GrabText.timeText(""))
    }

    @Test
    fun placeText_blankSaysNotGiven() {
        assertEquals("教务没给地点", GrabText.placeText(""))
    }

    @Test
    fun rowLines_hasFourLinesWithServerState() {
        val lines = GrabText.rowLines(course(stateText = "预选"))
        assertEquals(4, lines.size)
        assertTrue(lines[0].contains("教师 张老师"))
        assertTrue(lines[1].contains("预选"))
        assertTrue(lines[1].contains("已选 30 / 容量 50"))
        assertTrue(lines[2].contains("周一 1-2 节"))
        assertTrue(lines[3].contains("教学楼 A101"))
    }

    // ------------------------------------------------------------------ preparedText

    @Test
    fun preparedText_allGood() {
        val t = GrabText.preparedText(prepared())
        assertTrue(t.contains("拿到了"))
        assertTrue(t.contains("教务放行"))
        assertFalse(t.contains("教务的原话"))
    }

    @Test
    fun preparedText_probeDeniedKeepsOriginalReason() {
        val t = GrabText.preparedText(prepared(allowed = false, probeReason = "已选人数已满"))
        assertTrue(t.contains("教务不允许选"))
        assertTrue(t.contains("已选人数已满"))
    }

    @Test
    fun preparedText_probeDeniedWithoutReasonAdmitsIt() {
        val t = GrabText.preparedText(prepared(allowed = false, probeReason = ""))
        assertTrue(t.contains("教务没给不允许选的原因原文"))
    }

    @Test
    fun preparedText_missingDynamicIdSaysNotObtained() {
        val t = GrabText.preparedText(prepared(doJxbId = ""))
        assertTrue(t.contains("没拿到"))
    }

    @Test
    fun preparedText_missingXkkzSaysNotGiven() {
        val t = GrabText.preparedText(prepared(xkkzId = ""))
        assertTrue(t.contains("xkkz_id"))
        assertTrue(t.contains("教务没给"))
    }

    @Test
    fun preparedText_allowedWithNoteKeepsNote() {
        val t = GrabText.preparedText(prepared(allowed = true, probeReason = "这门课你还差先修课"))
        assertTrue(t.contains("这门课你还差先修课"))
    }

    // ------------------------------------------------------------------ notSubmittableText

    @Test
    fun notSubmittableText_emptyWhenSubmittable() {
        assertEquals("", GrabText.notSubmittableText(prepared()))
    }

    @Test
    fun notSubmittableText_missingDynamicId() {
        val t = GrabText.notSubmittableText(prepared(doJxbId = ""))
        assertTrue(t.contains("do_jxb_id"))
        assertTrue(t.contains("不能提交"))
    }

    @Test
    fun notSubmittableText_probeDeniedKeepsReason() {
        val t = GrabText.notSubmittableText(prepared(allowed = false, probeReason = "不在你的选课范围"))
        assertTrue(t.contains("前置校验不放行"))
        assertTrue(t.contains("不在你的选课范围"))
    }

    @Test
    fun notSubmittableText_twoReasonsAreBothSaid() {
        val t = GrabText.notSubmittableText(prepared(doJxbId = "", allowed = false, probeReason = "已满"))
        assertTrue(t.contains("do_jxb_id"))
        assertTrue(t.contains("前置校验不放行"))
        assertTrue(t.contains("已满"))
    }

    // ------------------------------------------------------------------ submitText / submitTitle

    @Test
    fun submitText_okKeepsServerWords() {
        val t = GrabText.submitText(GrabApi.SubmitOutcome.Ok("选课成功"))
        assertTrue(t.contains("教务的原话：选课成功"))
    }

    @Test
    fun submitText_rejectedKeepsServerReasonVerbatim() {
        val reason = "上课时间与已选课程冲突"
        val t = GrabText.submitText(GrabApi.SubmitOutcome.Rejected(reason))
        assertTrue(t.contains(reason))
        assertFalse(t.contains("暂无数据"))
        assertFalse(t.contains("抢课失败"))
    }

    @Test
    fun submitText_rejectedWithoutReasonAdmitsNoReason() {
        val t = GrabText.submitText(GrabApi.SubmitOutcome.Rejected(""))
        assertTrue(t.contains("教务没给原因原文"))
    }

    @Test
    fun submitText_failedIsNotACourseConflict() {
        val t = GrabText.submitText(GrabApi.SubmitOutcome.Failed("连不上教务"))
        assertTrue(t.contains("不是教务拒绝"))
        assertTrue(t.contains("连不上教务"))
        assertFalse(t.contains("冲突"))
    }

    @Test
    fun submitText_needLoginTellsToRedoEveryStep() {
        val t = GrabText.submitText(GrabApi.SubmitOutcome.NeedLogin)
        assertTrue(t.contains("重新登录"))
        assertTrue(t.contains("现取"))
    }

    @Test
    fun submitTitle_fourBranchesAreDistinct() {
        val titles = listOf(
            GrabText.submitTitle(GrabApi.SubmitOutcome.Ok("选课成功")),
            GrabText.submitTitle(GrabApi.SubmitOutcome.Rejected("已满")),
            GrabText.submitTitle(GrabApi.SubmitOutcome.Failed("连不上")),
            GrabText.submitTitle(GrabApi.SubmitOutcome.NeedLogin)
        )
        assertEquals(4, titles.toSet().size)
        assertEquals(GrabText.NEED_LOGIN_TITLE, titles[3])
    }

    @Test
    fun submitHint_rejectedAdmitsWeDoNotJudgeConflicts() {
        val t = GrabText.submitHint(GrabApi.SubmitOutcome.Rejected("冲突"))
        assertTrue(t.contains("不做冲突预判"))
    }

    // ------------------------------------------------------------------ semesterText

    @Test
    fun semesterText_emptySaysNoSemester() {
        assertEquals("没指定学期", GrabText.semesterText(""))
    }

    @Test
    fun semesterText_blankSaysNoSemester() {
        assertEquals("没指定学期", GrabText.semesterText("   "))
    }

    @Test
    fun semesterText_keepsRawKeyUntouched() {
        assertEquals("2025-2026-3", GrabText.semesterText("2025-2026-3"))
    }

    // ------------------------------------------------------------------ secondsText

    @Test
    fun secondsText_wholeSeconds() {
        assertEquals("3 秒", GrabText.secondsText(3000L))
    }

    @Test
    fun secondsText_oneSecond() {
        assertEquals("1 秒", GrabText.secondsText(1000L))
    }

    @Test
    fun secondsText_oneAndHalfSeconds() {
        assertEquals("1.5 秒", GrabText.secondsText(1500L))
    }

    @Test
    fun secondsText_halfSecond() {
        assertEquals("0.5 秒", GrabText.secondsText(500L))
    }

    @Test
    fun secondsText_zero() {
        assertEquals("0 秒", GrabText.secondsText(0L))
    }

    // ------------------------------------------------------------------ taskConfirmText

    @Test
    fun taskConfirmText_plain() {
        assertEquals("每隔 3 秒试一次，最多 100 次", GrabText.taskConfirmText(3000L, 100))
    }

    @Test
    fun taskConfirmText_tooFastWarns() {
        val t = GrabText.taskConfirmText(500L, 10)
        assertTrue(t.contains(GrabText.TOO_FAST))
    }

    @Test
    fun taskConfirmText_atLimitDoesNotWarn() {
        val t = GrabText.taskConfirmText(1000L, 10)
        assertFalse(t.contains("太快"))
    }

    @Test
    fun taskConfirmText_unlimitedWhenNoAttemptLimit() {
        val t = GrabText.taskConfirmText(3000L, 0)
        assertTrue(t.contains("不限次数"))
    }

    // ------------------------------------------------------------------ autoTaskNoticeText

    @Test
    fun autoTaskNoticeText_namesTaskIdAndTheHonestSwitch() {
        val t = GrabText.autoTaskNoticeText(7L, 3000L, 100)
        assertTrue(t.contains("任务已经建立"))
        assertTrue(t.contains("7"))
        assertTrue(t.contains("抢课任务"))
        // 不许让用户以为这一页已经把它跑起来了。
        assertTrue(t.contains("假装"))
    }

    @Test
    fun autoTaskNoticeText_carriesTheNumbersUserSaw() {
        val t = GrabText.autoTaskNoticeText(1L, 1500L, 20)
        assertTrue(t.contains("1.5 秒"))
        assertTrue(t.contains("最多 20 次"))
    }

    // ------------------------------------------------------------------ 随机延迟（jitteredInterval）

    /**
     * 固定随机源：不管问它多少次，都回同一个数。
     *
     * 用它是因为「真随机」与「边界算得对不对」是两件事：边界不对的话，
     * 界面上写的「3 到 3.8 秒之间」就是一句假话，而这句假话平时看不出来。
     */
    private fun fixed(value: Long): (Long) -> Long = { value }

    /** 每抽一次就换一个数，用来验「每一轮都重抽」而不是把第一轮的值一直用下去。 */
    private fun drawFrom(vararg values: Long): (Long) -> Long {
        var i = 0
        return {
            val v = values[i % values.size]
            i++
            v
        }
    }

    @Test
    fun jitteredInterval_zeroJitterWaitsExactlyTheInterval() {
        val r = GrabText.jitteredInterval(3000L, 0L, fixed(9999L))
        assertEquals(3000L, r.waitMs)
        assertEquals(0L, r.jitterMs)
    }

    @Test
    fun jitteredInterval_negativeJitterIsTheSameAsOff() {
        val r = GrabText.jitteredInterval(3000L, -500L, fixed(9999L))
        assertEquals(3000L, r.waitMs)
        assertEquals(0L, r.jitterMs)
    }

    @Test
    fun jitteredInterval_staysInsideIntervalPlusJitter() {
        // 抽到 0 与抽到上限：两端都必须取得到，且都落在 [间隔, 间隔+抖动] 里
        val low = GrabText.jitteredInterval(3000L, 800L, fixed(0L))
        assertEquals(3000L, low.waitMs)
        assertEquals(0L, low.jitterMs)

        val high = GrabText.jitteredInterval(3000L, 800L, fixed(800L))
        assertEquals(3800L, high.waitMs)
        assertEquals(800L, high.jitterMs)

        for (v in 0L..800L step 50L) {
            val r = GrabText.jitteredInterval(3000L, 800L, fixed(v))
            assertTrue(r.waitMs in 3000L..3800L)
            assertEquals(r.waitMs - 3000L, r.jitterMs)
        }
    }

    @Test
    fun jitteredInterval_randomSourceOutOfRangeIsClamped() {
        // 随机源自己越界（写错公式、或以后换了实现）不许把等待拉出承诺的区间
        val over = GrabText.jitteredInterval(3000L, 800L, fixed(5000L))
        assertEquals(3800L, over.waitMs)
        val under = GrabText.jitteredInterval(3000L, 800L, fixed(-7L))
        assertEquals(3000L, under.waitMs)
    }

    @Test
    fun jitteredInterval_intervalIsFlooredAtOneSecond() {
        // 0 或负数不许被当成「立刻重试」：那是拿用户的 IP 去赌
        val zero = GrabText.jitteredInterval(0L, 500L, fixed(0L))
        assertEquals(com.haut.assistant.data.prefs.Prefs.MIN_GRAB_INTERVAL_MS, zero.waitMs)
        val negative = GrabText.jitteredInterval(-1000L, 0L, fixed(0L))
        assertEquals(com.haut.assistant.data.prefs.Prefs.MIN_GRAB_INTERVAL_MS, negative.waitMs)
    }

    @Test
    fun jitteredInterval_jitterIsCappedAtTheSliderTop() {
        // 偏好里被写进一个很大的值（旧版本、或别处直接写偏好）也不许让等待无限长
        val r = GrabText.jitteredInterval(3000L, 999_999L, fixed(999_999L))
        assertEquals(3000L + GrabText.JITTER_MAX_MS, r.waitMs)
    }

    @Test
    fun jitteredInterval_eachRoundDrawsAgain() {
        // 同一个任务连着两轮：**不许**两轮抽到同一个值（那正是「固定间隔」的毛病）
        val src = drawFrom(0L, 800L, 400L)
        val a = GrabText.jitteredInterval(3000L, 800L, src)
        val b = GrabText.jitteredInterval(3000L, 800L, src)
        val c = GrabText.jitteredInterval(3000L, 800L, src)
        assertEquals(3000L, a.waitMs)
        assertEquals(3800L, b.waitMs)
        assertEquals(3400L, c.waitMs)
    }

    @Test
    fun jitterText_saysOffWhenThereIsNoJitter() {
        assertEquals("关着（不加抖动）", GrabText.jitterText(0L))
        assertEquals("关着（不加抖动）", GrabText.jitterText(-1L))
        assertEquals("最多再等 800 毫秒", GrabText.jitterText(800L))
    }

    // ------------------------------------------------------------------ 抖动那句话说的意思

    @Test
    fun jitterWhy_explainsItIsAboutNotLookingLikeAMachine() {
        // 需求点名要写清的那个意思：抖动是「不让自己看起来像机器」，
        // 而不是「偷偷多试几次」。这两句都得在。
        assertTrue(GrabText.JITTER_WHY.contains("看起来像机器"))
        assertTrue(GrabText.JITTER_WHY.contains("随机"))
        // 不许让用户以为抖动会多提交几次
        assertFalse(GrabText.JITTER_WHY.contains("再多试"))
    }

    @Test
    fun offNote_saysFixedIntervalIsEasierToSpot() {
        assertTrue(GrabText.JITTER_OFF_NOTE.contains("固定间隔"))
        assertTrue(GrabText.JITTER_OFF_NOTE.contains("风控"))
    }

    @Test
    fun minIntervalNote_givesTheRealReasonForTheOneSecondFloor() {
        // 「下限 1 秒」的理由要如实写：不是「慢了更稳」，是更快会被教务当成机器请求把 IP 封了。
        // 只钉「说清了真实后果」，不钉用词 —— 原文那句「再快不是更努力，是更容易被…封掉」
        // 恰恰是把「更努力」当反例否掉，按词面禁「更努力」会把说对话的文案一起否掉。
        assertTrue(GrabText.MIN_INTERVAL_NOTE.contains("1 秒"))
        assertTrue(GrabText.MIN_INTERVAL_NOTE.contains("封"))
        assertTrue(GrabText.MIN_INTERVAL_NOTE.contains("IP") || GrabText.MIN_INTERVAL_NOTE.contains("机器请求"))
    }

    @Test
    fun jitteredWaitText_showsTheActualWaitAndBothParts() {
        val t = GrabText.jitteredWaitText(3400L, 3000L, 400L)
        assertTrue(t.contains("实际等"))
        assertTrue(t.contains("间隔"))
        assertTrue(t.contains("抖动 400 毫秒"))
        // 关着抖动时只说间隔，不许编一个「抖动 0 毫秒」出来
        val off = GrabText.jitteredWaitText(3000L, 3000L, 0L)
        assertFalse(off.contains("抖动"))
    }

    @Test
    fun waitLogText_saysTwoDifferentThingsForFixedAndRandom() {
        val fixedText = GrabText.waitLogText(3000L, 0L, 100)
        assertTrue(fixedText.contains("每一轮等的时间都一样"))
        val randomText = GrabText.waitLogText(3000L, 800L, 100)
        assertTrue(randomText.contains("0 到 800 毫秒"))
        assertFalse(randomText.contains("每一轮等的时间都一样"))
    }

    // ------------------------------------------------------------------ 自动接抢的几句话

    private fun queued(name: String, teacher: String = "") =
        GrabDecision.QueueCourse(name = name, teacher = teacher, time = "")

    @Test
    fun autoNextSummaryText_namesTheNextCourseAndHowManyLeft() {
        val t = GrabText.autoNextSummaryText(listOf(queued("线性代数"), queued("概率论")), 3)
        assertTrue(t.contains("线性代数"))
        assertTrue(t.contains("1 门"))
        assertTrue(t.contains("3 门"))
        // 队列里没有下一门时**不许编一个计划出来**
        assertEquals("", GrabText.autoNextSummaryText(emptyList(), 3))
    }

    @Test
    fun autoNextNoneText_saysItIsOffInsteadOfPretending() {
        val t = GrabText.autoNextNoneText(3)
        assertTrue(t.contains("关着"))
        assertTrue(t.contains("停在这里"))
    }

    @Test
    fun autoQueueNoticeText_spellsOutTheOrderAndThatManyTasksWereCreated() {
        val t = GrabText.autoQueueNoticeText("高等数学", listOf(queued("线性代数"), queued("概率论")), 3000L, 100)
        assertTrue(t.contains("先抢「高等数学」"))
        assertTrue(t.contains("线性代数"))
        assertTrue(t.contains("概率论"))
        // 顺序要编号，用户才知道第几个是第几个
        assertTrue(t.contains("2. 线性代数"))
        assertTrue(t.contains("3. 概率论"))
        // 每门各占一行这件事必须说清，否则任务列表里多出来的行是惊吓
        assertTrue(t.contains("各占一行"))
    }
}
