package com.haut.assistant.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 刷跑倒计时的通知文案（`notify/RunProgress.kt`）。
 * 每一种边界都用固定输入钉住：没设目标、刚起跑、超额、配速算不出来。
 */
class RunProgressTest {

    private fun i(done: Double, target: Double = 2000.0, sec: Int = 0) =
        RunProgress.Input(doneM = done, targetM = target, elapsedSec = sec)

    // ────────────────────────── 正常跑 ──────────────────────────

    @Test
    fun `跑一半时报还剩多少与还要多久`() {
        // 1000 米用了 335 秒 → 配速 5'35"，还剩 1000 米约 335 秒
        val t = RunProgress.of(i(done = 1000.0, sec = 335))
        assertTrue(t.title, t.title.contains("1.00 / 2.00"))
        assertTrue(t.line1, t.line1.contains("还剩 1000 米"))
        assertTrue(t.line1, t.line1.contains("约 5 分"))
        assertTrue(t.line2, t.line2.contains("配速 5'35\""))
        assertTrue(t.line2, t.line2.contains("已跑 5 分 35 秒"))
    }

    @Test
    fun `刚好达标说达标，不写还剩零米`() {
        val t = RunProgress.of(i(done = 2000.0, sec = 670))
        assertTrue(t.line1, t.line1.contains("已达标"))
        assertTrue("不该出现负数", !t.line1.contains("-"))
    }

    @Test
    fun `超额也还是说达标`() {
        val t = RunProgress.of(i(done = 2300.0, sec = 770))
        assertTrue(t.line1, t.line1.contains("已达标"))
    }

    // ────────────────────────── 三种「算不出来」──────────────────────────

    @Test
    fun `没设目标就不提还剩`() {
        val t = RunProgress.of(i(done = 800.0, target = 0.0, sec = 270))
        assertTrue(t.title, t.title.contains("正在跑：0.80 公里"))
        assertTrue("没设目标不该说还剩", t.line1.isEmpty())
        assertTrue(t.line2, t.line2.contains("配速"))
    }

    @Test
    fun `刚起跑不给配速，但已跑时间照写`() {
        val t = RunProgress.of(i(done = 10.0, sec = 3))
        assertTrue("前 30 米不该给配速", !t.line2.contains("配速"))
        assertTrue("有秒数就该写已跑：" + t.line2, t.line2.contains("已跑 3 秒"))
        // 连秒数都没有（刚开始那一瞬）才写「刚开始」
        assertTrue(RunProgress.of(i(done = 0.0, sec = 0)).line2.contains("刚开始"))
    }

    @Test
    fun `有距离但没时间也不给配速`() {
        val t = RunProgress.of(i(done = 500.0, sec = 0))
        assertTrue(!t.line2.contains("配速"))
        assertTrue(t.line2, t.line2.contains("刚开始"))
    }

    // ────────────────────────── 小工具 ──────────────────────────

    @Test
    fun `配速算得对且夹在合理区间`() {
        assertEquals(335, RunProgress.paceOf(1000.0, 335))
        assertEquals(600, RunProgress.paceOf(500.0, 300))
        assertEquals(0, RunProgress.paceOf(10.0, 5))     // 太短不算
        assertEquals(0, RunProgress.paceOf(1000.0, 0))   // 没时间不算
    }

    @Test
    fun `配速文字是分秒两段`() {
        assertEquals("5'35\"", RunProgress.paceText(335))
        assertEquals("5'05\"", RunProgress.paceText(305))
        assertEquals("10'00\"", RunProgress.paceText(600))
    }

    @Test
    fun `公里数保留两位`() {
        assertEquals("1.24", RunProgress.km(1240.0))
        assertEquals("2.00", RunProgress.km(2000.0))
        assertEquals("0.00", RunProgress.km(0.0))
    }

    @Test
    fun `时长写法三种档`() {
        assertEquals("45 秒", RunProgress.durationText(45))
        assertEquals("7 分 05 秒", RunProgress.durationText(425))
        assertEquals("1 小时 02 分", RunProgress.durationText(3720))
    }

    @Test
    fun `整段正文把两行拼起来`() {
        val t = RunProgress.of(i(done = 1000.0, sec = 335))
        assertTrue(t.full.contains("\n"))
        assertTrue(t.full, t.full.contains("还剩"))
        assertTrue(t.full, t.full.contains("配速"))
    }
}
