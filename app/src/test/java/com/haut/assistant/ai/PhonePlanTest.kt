package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「操作手机」的判定层（2026-11-30 第三批）。
 *
 * 这里钉的都是**不许瞎猜**的规矩：没给目标不许点、名字对不上不许挑一个像的、
 * 屏幕文字太长得说清截断 —— 点错一个按钮的代价比答错一句话大。
 */
class PhonePlanTest {

    // ------------------------------------------------------------ 点哪里

    @Test
    fun `文字优先于 id 与坐标`() {
        val s = PhonePlan.parseTap(text = "登录", id = "com.x:id/a", point = "10,20")
        assertTrue(s.ok)
        assertEquals(PhonePlan.Target.ByText("登录"), s.target)
    }

    @Test
    fun `没给文字就用 id`() {
        assertEquals(
            PhonePlan.Target.ById("com.tencent.mm:id/btn"),
            PhonePlan.parseTap(id = "com.tencent.mm:id/btn").target
        )
    }

    @Test
    fun `只有坐标时才按坐标点`() {
        assertEquals(PhonePlan.Target.ByPoint(540, 1200), PhonePlan.parseTap(point = "540,1200").target)
        assertEquals(PhonePlan.Target.ByPoint(540, 1200), PhonePlan.parseTap(point = " 540 ， 1200 ").target)
    }

    @Test
    fun `什么都没给就说不清要点哪`() {
        val s = PhonePlan.parseTap()
        assertFalse(s.ok)
        assertEquals(null, s.target)
        assertTrue("要说清要给什么", s.why.contains("text"))
    }

    @Test
    fun `坐标写错不猜`() {
        assertEquals(null, PhonePlan.parsePoint("540"))
        assertEquals(null, PhonePlan.parsePoint("a,b"))
        assertEquals(null, PhonePlan.parsePoint("-1,20"))
        assertEquals(null, PhonePlan.parsePoint(""))
        assertEquals(540 to 1200, PhonePlan.parsePoint("540, 1200"))
    }

    // ------------------------------------------------------------ 打开哪个应用

    private val apps = listOf("微信", "微信读书", "支付宝", "QQ", "学习通")

    @Test
    fun `完全同名的应用直接命中`() {
        val m = PhonePlan.matchApp("微信", apps)
        assertTrue(m.hit)
        assertEquals(0, m.index)
    }

    @Test
    fun `以它开头的只有一个也算命中`() {
        val m = PhonePlan.matchApp("学习", apps)
        assertTrue(m.hit)
        assertEquals(4, m.index)
    }

    @Test
    fun `名字像两个就一个都不选`() {
        // 「微」既像微信也像微信读书 —— 说清楚比猜一个强
        val m = PhonePlan.matchApp("微", apps)
        assertFalse(m.hit)
        assertTrue(m.why.contains("微信"))
        assertTrue(m.why.contains("微信读书"))
    }

    @Test
    fun `找不到就说找不到`() {
        val m = PhonePlan.matchApp("钉钉", apps)
        assertFalse(m.hit)
        assertTrue(m.why.contains("没找到"))
    }

    @Test
    fun `名字里的空格与大小写不影响匹配`() {
        val m = PhonePlan.matchApp(" q q ", listOf("QQ音乐", "QQ"))
        // 归一化之后 "qq" 既是前缀也是完全匹配：完全匹配优先
        assertTrue(m.hit)
        assertEquals(1, m.index)
    }

    @Test
    fun `空问题不猜`() {
        val m = PhonePlan.matchApp("   ", apps)
        assertFalse(m.hit)
        assertTrue(m.why.contains("哪个应用"))
    }

    // ------------------------------------------------------------ 屏幕上有什么

    @Test
    fun `相邻重复只留一个并压掉空白`() {
        val text = PhonePlan.screenText(listOf("登录", "登录", "  登录  ", "忘记密码"))
        assertEquals("登录\n忘记密码", text)
    }

    @Test
    fun `太长要说清截断了多少`() {
        val nodes = (1..200).map { "第" + it + "项内容比较长一点点" }
        val text = PhonePlan.screenText(nodes, maxChars = 100)
        assertTrue("要说明还有多少没读", text.contains("后面还有"))
        assertTrue("长度不能超过上限太多", text.length < 200)
    }

    @Test
    fun `屏幕上一个字都没有也说实话`() {
        val text = PhonePlan.screenText(listOf("   ", ""))
        assertTrue(text.contains("没读到文字"))
    }

    // ------------------------------------------------------------ 报告文案

    @Test
    fun `点成没点成三种说法各不相同`() {
        val t = PhonePlan.Target.ByText("签到")
        assertTrue(PhonePlan.tapReport(t, found = false, clicked = false).contains("没找到"))
        assertTrue(PhonePlan.tapReport(t, found = true, clicked = false).contains("点不动"))
        assertTrue(PhonePlan.tapReport(t, found = true, clicked = true).contains("已点"))
    }

    @Test
    fun `无障碍没开时说的是去哪开`() {
        assertTrue(PhonePlan.NO_A11Y.contains("无障碍"))
        assertTrue(PhonePlan.NO_A11Y.contains("设置"))
        // 不许把「没开」说成「做不到这件事本身」
        assertFalse(PhonePlan.NO_A11Y.contains("暂不支持"))
    }
}
