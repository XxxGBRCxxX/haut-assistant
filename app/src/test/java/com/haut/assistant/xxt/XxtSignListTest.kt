package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「所有课程的签到」整理逻辑（`xxt/XxtSignList.kt`）——2026-11-11 用户要求的那张表。
 *
 * 判据来自真账号 28 条活动：签到 `activeType=2`；问卷 14 / 随堂练习 42 / 通知 45 / 讨论 5 / 分组 35。
 */
class XxtSignListTest {

    // ────────────────────────── 只留签到 ──────────────────────────

    @Test
    fun `类型是签到的留下`() {
        assertTrue(XxtSignList.isSign("签到", "56班签到11.11"))
        assertTrue(XxtSignList.isSign("签到", "随便什么名字"))
    }

    @Test
    fun `标题带签到的也留下`() {
        // 有些活动 activeType 没给对，但名字里有「签到」—— 宁可多留（用户点一下就知道）
        assertTrue(XxtSignList.isSign("类型 2", "56班签到11.11"))
        assertTrue(XxtSignList.isSign("", "签到码签到"))
    }

    @Test
    fun `问卷练习通知讨论分组全滤掉`() {
        assertFalse(XxtSignList.isSign("问卷", "你当初为什么选择材料专业？"))
        assertFalse(XxtSignList.isSign("随堂练习", "随堂练习"))
        assertFalse(XxtSignList.isSign("通知", "关于2026融媒体中心笔试说明"))
        assertFalse(XxtSignList.isSign("讨论", "主题讨论"))
        assertFalse(XxtSignList.isSign("分组", "思想道德与法治分组"))
    }

    @Test
    fun `空类型空标题不算签到`() {
        assertFalse(XxtSignList.isSign("", ""))
    }

    // ────────────────────────── 标注 ──────────────────────────

    @Test
    fun `标注是课程名加活动名`() {
        assertEquals(
            "高等数学B（一） - 20261029",
            XxtSignList.label("高等数学B（一）", "20261029")
        )
        assertEquals(
            "人工智能与大数据通识（材料2… - 56班签到11.11",
            XxtSignList.label("人工智能与大数据通识（材料26级）", "56班签到11.11")
        )
    }

    @Test
    fun `空的那一段不补分隔符`() {
        assertEquals("56班签到11.11", XxtSignList.label("", "56班签到11.11"))
        assertEquals("高等数学", XxtSignList.label("高等数学", ""))
        assertEquals("（没有名字）", XxtSignList.label("", ""))
    }

    @Test
    fun `长名字两端都截断`() {
        val l = XxtSignList.label("一二三四五六七八九十一二三四五六七", "甲乙丙丁戊己庚辛壬癸子丑寅卯辰")
        assertTrue(l, l.contains("…"))
        assertTrue(l, l.contains(XxtSignList.SEP))
    }

    // ────────────────────────── 排序 ──────────────────────────

    @Test
    fun `按开始时间降序（最新在前）`() {
        val items = listOf(
            "c" to 3000L,
            "a" to 1000L,
            "b" to 2000L,
        )
        val sorted = XxtSignList.sortedByTime(items) { it.second }
        // 2026-11-11 用户要求「从最新到最旧」\n        assertEquals(listOf("c", "b", "a"), sorted.map { it.first })
    }

    @Test
    fun `时间不明的排最后`() {
        // 排最前等于让它冒充「最早的一条」，而用户扫一眼是先看最上面那几条的
        val items = listOf(
            "unknown" to 0L,
            "late" to 3000L,
            "early" to 1000L,
        )
        val sorted = XxtSignList.sortedByTime(items) { it.second }
        assertEquals(listOf("late", "early", "unknown"), sorted.map { it.first })
    }

    @Test
    fun `空表不炸`() {
        assertEquals(emptyList<Pair<String, Long>>(), XxtSignList.sortedByTime(emptyList<Pair<String, Long>>()) { it.second })
    }

    // ────────────────────────── 文案 ──────────────────────────

    @Test
    fun `时间显示`() {
        val base = 1_763_000_000_000L   // 2025-11 附近
        assertTrue(XxtSignList.timeText(0L).isEmpty())
        val s = XxtSignList.timeText(base, base)
        assertTrue(s, s.length in 8..17)
    }

    @Test
    fun `进度文字带门数与课程名`() {
        val s = XxtSignList.progressText(3, 17, "高等数学B（一）")
        assertTrue(s, s.contains("3/17"))
        assertTrue(s, s.contains("高等数学"))
    }

    @Test
    fun `刷新完如实说看了几门找到几条`() {
        val s = XxtSignList.doneText(17, 8, 0)
        assertTrue(s, s.contains("17 门课"))
        assertTrue(s, s.contains("8 条签到"))
        assertFalse("没失败就不该提失败", s.contains("没拉到"))
    }

    @Test
    fun `有失败的要明说门数`() {
        val s = XxtSignList.doneText(16, 5, 1)
        assertTrue(s, s.contains("1 门没拉到"))
    }
}
