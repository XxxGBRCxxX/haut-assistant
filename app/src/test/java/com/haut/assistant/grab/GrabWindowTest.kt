package com.haut.assistant.grab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「现在到底在不在选课时间段」的判据与话术（[GrabWindow]）。
 *
 * ## 这一组钉的是两种都会让用户白等一场的错
 *   · 把「人数已满」「网络断了」认成「不在选课时间」⇒ 用户放下手机干等，
 *     而这段时间本来是可以接着抢的；
 *   · 把「不在选课时间」说成别的（或者干脆说成「教务没有可选课程」）⇒
 *     用户以为教务真的没排课，去教务网站一看明明是时间段没开，从此不信这个 App。
 *
 * ## 三条写测试时的约定
 *   · 给用户看的说明句里**不许出现冒号**（工程硬约定第 13 条），
 *     时间串 `08:30` 里的冒号不算，所以断言前先把时间串抠掉；
 *   · 全角冒号（U+FF1A）**在源码里一个字都不写**，用码点拼（65306）——
 *     谁在源码里搜冒号都不会被这里误导（与 `BookingKindTest` 同一个做法）；
 *   · 测试名用反引号写中文，不带斜杠（JVM 会拒绝）。
 */
class GrabWindowTest {

    /** 全角冒号（U+FF1A）。见类头第 2 条约定：源码里不写这个字。 */
    private val fullColon = 65306.toChar()

    /** 时间串（`08:30` 这种）里的冒号是值的组成部分，判说明句之前先抠掉。 */
    private fun withoutTime(text: String): String = text.replace(Regex("\\d{1,2}:\\d{2}"), "")

    /** 说明句里不许出现冒号（半角与全角都不许），时间串先抠掉。 */
    private fun assertNoColon(text: String) {
        val rest = withoutTime(text)
        assertFalse("这句话里有半角冒号 —— 「$text」", rest.contains(':'))
        assertFalse("这句话里有全角冒号 —— 「$text」", rest.contains(fullColon))
    }

    /** 五种「像没开放」的话，各说一个意思（不在/没到/没开始/结束/不是）。 */
    private val closedSamples = listOf(
        "当前不在选课时间内，不能选课",
        "未到选课时间，请稍后再试",
        "选课时间未开始",
        "选课已结束",
        "不是选课时间"
    )

    @Test
    fun `五种像没开放的原话都判成没开放`() {
        for (s in closedSamples) {
            assertTrue("这一句该判成没开放 —— 「$s」", GrabWindow.looksClosed(s))
        }
    }

    @Test
    fun `不相干的失败一律判成没开放以外`() {
        val others = listOf(
            "网络断了",
            "登录已过期，请重新登录",
            "人数已满",
            "与已选课程冲突",
            "该教学班未开放",
            "选课时间已开放，请进入选课"
        )
        for (s in others) {
            assertFalse("这一句不该判成没开放 —— 「$s」", GrabWindow.looksClosed(s))
        }
    }

    @Test
    fun `资格问题不算不在选课时间`() {
        // GrabDecision.retryable 会把这些也当成「别再试了」，但它们是资格问题不是时间段问题：
        // 用户看到它们该去查自己的选课资格，不是干等教务开放。两边故意不共用词表。
        for (s in listOf("禁选", "不允许选课", "没有选课权限", "超出选课学分", "已达到选课学分上限")) {
            assertFalse("这一句是资格问题，不是时间段问题 —— 「$s」", GrabWindow.looksClosed(s))
        }
    }

    @Test
    fun `空串与只有空白的串不乱认`() {
        assertFalse(GrabWindow.looksClosed(""))
        assertFalse(GrabWindow.looksClosed("   "))
        // 全角空格（U+3000）也是空白，同样不许认成一句话
        assertFalse(GrabWindow.looksClosed(0x3000.toChar().toString()))
    }

    @Test
    fun `原话里夹着空格或换行也照样认得出`() {
        assertTrue(GrabWindow.looksClosed("当前不在选课时间\n内，不能选课"))
        assertTrue(GrabWindow.looksClosed("不在 选课 时间"))
    }

    @Test
    fun `关键词表里每一条都真能被认出来`() {
        assertTrue("词表不该是空的", GrabWindow.CLOSED_WORDS.isNotEmpty())
        for (w in GrabWindow.CLOSED_WORDS) {
            assertTrue("词表里有认不出的一条 —— 「$w」", GrabWindow.looksClosed(w))
        }
    }

    @Test
    fun `honestLine 对没开放说实话并照抄教务原话`() {
        val line = GrabWindow.honestLine("当前不在选课时间内，不能选课")
        assertTrue(line, line.contains("不在选课时间段"))
        assertTrue(line, line.contains("当前不在选课时间内，不能选课"))
        assertNoColon(line)
    }

    @Test
    fun `honestLine 对别的失败不冒充时间问题`() {
        val line = GrabWindow.honestLine("网络断了")
        assertFalse(line, line.contains("不在选课时间段"))
        assertTrue(line, line.contains("网络断了"))
        assertTrue(line, line.contains("说明不了"))
        assertNoColon(line)
    }

    @Test
    fun `honestLine 遇到空串也不编原话`() {
        val line = GrabWindow.honestLine("")
        assertFalse(line, line.contains("不在选课时间段"))
        assertFalse("不许出现一对空引号", line.contains("「」"))
        assertNoColon(line)
    }

    @Test
    fun `honestLine 两个分支各是一句且都不含冒号`() {
        for (raw in closedSamples + listOf("网络断了", "")) {
            assertNoColon(GrabWindow.honestLine(raw))
        }
        // 「没开放」与「别的失败」两句话必须长得不一样，混成一句就等于没判
        assertTrue(
            GrabWindow.honestLine("不在选课时间") != GrabWindow.honestLine("网络断了")
        )
    }

    @Test
    fun `时间表到底知不知道 现在如实回不知道`() {
        assertFalse(GrabWindow.isSelectionOpenKnown())
    }

    @Test
    fun `时间表那句实话指向学校通知且不含冒号`() {
        val line = GrabWindow.scheduleLine()
        assertTrue(line, line.contains("不知道"))
        assertTrue(line, line.contains("教务"))
        assertTrue(line, line.contains("读不到"))
        assertNoColon(line)
    }

    @Test
    fun `任务那句不承诺等开放了自己抢`() {
        val line = GrabWindow.taskLine()
        assertTrue(line, line.contains("抢课任务"))
        assertTrue(line, line.contains("抢不到"))
        // 「等开放了它会自己抢」做不到（不开放的时候一轮也抢不到）；
        // 「任务一定会停下」我们也没把握 —— 教务那句话在展开教学班那一步会被丢掉，
        // 那时引擎会重试到次数上限。两头都不写，只说确定的三件事。
        assertFalse(line, line.contains("自己抢"))
        assertFalse(line, line.contains("停下"))
        assertNoColon(line)
    }

    @Test
    fun `closedNotice 四件事一起给 一句都不许少`() {
        val text = GrabWindow.closedNotice("不在选课时间")
        assertTrue(text, text.contains(GrabWindow.honestLine("不在选课时间")))
        assertTrue(text, text.contains(GrabWindow.scheduleLine()))
        assertTrue(text, text.contains(GrabWindow.taskLine()))
        assertNoColon(text)
    }

    @Test
    fun `这一层任何一句话里都没有编出来的时间段`() {
        val all = listOf(
            GrabWindow.honestLine("不在选课时间"),
            GrabWindow.honestLine("网络断了"),
            GrabWindow.scheduleLine(),
            GrabWindow.taskLine(),
            GrabWindow.closedNotice("未到选课时间")
        )
        for (t in all) {
            assertFalse("不许凭空写一个几点几分的选课时间段 —— 「$t」", Regex("\\d{1,2}:\\d{2}").containsMatchIn(t))
        }
    }

    @Test
    fun `逐字回报界面上要用的那几句话`() {
        // 这几句是界面上逐字显示的，改动时这一条会红，提醒把 README 与截图一起更新
        assertEquals(
            "教务说现在不在选课时间段，它给的原话是「不在选课时间」。",
            GrabWindow.honestLine("不在选课时间")
        )
        assertEquals(
            "这次没走通，拿到的原文是「网络断了」，它说明不了选课时间段开没开。",
            GrabWindow.honestLine("网络断了")
        )
        assertEquals(
            "本应用不知道教务的选课时间表，要看你学校教务的通知，这里读不到。",
            GrabWindow.scheduleLine()
        )
    }
}
