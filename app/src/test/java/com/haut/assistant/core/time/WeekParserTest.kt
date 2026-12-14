package com.haut.assistant.core.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 周次解析的用例。
 *
 * 每条断言都对着**真实教务回包**写过一遍的形态：夹具取自
 * `_work/zf/kb_2026_3.json`（2026-2027 第一学期，真账号 202600000000）。
 *
 * 最要紧的是 `混合形态` 这一组：用户 2026-10-22 报「第九周晚上应有一门英语课，
 * 软件里没有」，根因就是这一串被解析成了 {15,17}，9 与 12 整段丢失。
 */
class WeekParserTest {

    private fun weeksOf(raw: String): Set<Int> = WeekParser.parse(raw).weeks

    // ---------- 老形态（改解析器之前就必须认的那些） ----------

    @Test
    fun `连续周`() {
        assertEquals((1..16).toSet(), weeksOf("1-16"))
    }

    @Test
    fun `带周后缀`() {
        assertEquals((1..16).toSet(), weeksOf("1-16周"))
    }

    @Test
    fun `带第字`() {
        assertEquals((1..16).toSet(), weeksOf("第1-16周"))
    }

    @Test
    fun `分段`() {
        val w = weeksOf("1-8,10-16")
        assertEquals((1..8).toSet() + (10..16).toSet(), w)
        assertFalse(9 in w)
    }

    @Test
    fun `单周`() {
        val w = weeksOf("1-16周(单)")
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), w)
    }

    @Test
    fun `双周`() {
        val w = weeksOf("1-16(双)")
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14, 16), w)
    }

    @Test
    fun `逐个列出`() {
        assertEquals(setOf(1, 3, 5, 7), weeksOf("1,3,5,7"))
    }

    @Test
    fun `只有一周`() {
        assertEquals(setOf(3), weeksOf("3"))
    }

    @Test
    fun `单周两个字写在前头`() {
        val w = weeksOf("单周1-16")
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), w)
    }

    // ---------- 真账号回包里的混合形态（本次修的 bug） ----------

    /**
     * 大学英语（一），周二第 9-10 节，`zcd` 原样就是这样。
     * 旧实现解析成 {15,17}，第 9 周与第 12 周整段丢失 —— 这就是用户报的那门课。
     */
    @Test
    fun `混合形态 单周号与区间带单双 一个都不能丢`() {
        val r = WeekParser.parse("9周,12周,15-17周(单)")
        assertTrue(r.ok)
        assertEquals(setOf(9, 12, 15, 17), r.weeks)
    }

    @Test
    fun `混合形态里第9周必须在`() {
        // 单独钉一次：用户看到的症状就是「第 9 周晚上没有这门课」
        assertTrue(9 in weeksOf("9周,12周,15-17周(单)"))
    }

    @Test
    fun `混合形态的单双不许污染前面的单周号`() {
        // 12 是偶数，但它在自己那一段（没有单双标记）里，必须留下
        val w = weeksOf("9周,12周,15-17周(单)")
        assertTrue("12 周在自己那一段没有单双标记，不该被右半边的 (单) 吃掉", 12 in w)
    }

    @Test
    fun `全角逗号也要认`() {
        assertEquals(setOf(9, 12, 15, 17), weeksOf("9周，12周，15-17周(单)"))
    }

    @Test
    fun `多段各自带单双`() {
        // 左段双周、右段单周，各管各的
        val w = weeksOf("2-8周(双),11-15周(单)")
        assertEquals(setOf(2, 4, 6, 8, 11, 13, 15), w)
    }

    @Test
    fun `区间与单周号混在同一个带逗号的串里`() {
        assertEquals(setOf(1, 2, 3, 5, 7), weeksOf("1-3,5,7"))
    }

    // ---------- 防御与失败路径 ----------

    @Test
    fun `空串不算认出来`() {
        assertFalse(WeekParser.parse("").ok)
    }

    @Test
    fun `未安排不算认出来`() {
        val r = WeekParser.parse("未安排")
        assertFalse(r.ok)
        assertTrue(r.reason.isNotBlank())
    }

    @Test
    fun `看不懂的写法不算认出来 也绝不回空集当每周`() {
        val r = WeekParser.parse("见通知")
        assertFalse(r.ok)
        assertEquals(emptySet<Int>(), r.weeks)
    }

    @Test
    fun `脏数据 1-60 截到学期上限`() {
        val w = weeksOf("1-60")
        assertEquals(30, w.max())
        assertEquals((1..30).toSet(), w)
    }

    @Test
    fun `第0周与第99周都不收`() {
        val w = weeksOf("0,5,99")
        assertEquals(setOf(5), w)
    }

    // ---------- format / normalize ----------

    @Test
    fun `format 会把连续段压成区间`() {
        assertEquals("1-8,10-16", WeekParser.format((1..8).toSet() + (10..16).toSet()))
    }

    @Test
    fun `format 单个周号不写区间`() {
        assertEquals("3", WeekParser.format(setOf(3)))
    }

    @Test
    fun `normalize 认得出来的串会被收成紧凑写法`() {
        assertEquals("9,12,15,17", WeekParser.normalize("9周,12周,15-17周(单)"))
    }

    @Test
    fun `normalize 认不出来时原样返回 绝不回空串`() {
        // 回空串的语义是「每周都上」，那会让这门课突然变成天天有
        assertEquals("见通知", WeekParser.normalize("见通知"))
    }

    @Test
    fun `normalize 空串还是空串`() {
        assertEquals("", WeekParser.normalize(""))
    }

    @Test
    fun `parse 与 normalize 的结果可以互相喂`() {
        val once = WeekParser.normalize("2-8周(双),11-15周(单)")
        val twice = WeekParser.normalize(once)
        assertEquals(once, twice)
    }

    // ---------- 三态判定（2026-12-14：认不出 ≠ 不上） ----------

    @Test
    fun `fit 空周次就是每周`() {
        assertEquals(WeekParser.Fit.YES, WeekParser.fit("", 5))
        assertEquals(WeekParser.Fit.YES, WeekParser.fit("   ", 1))
    }

    @Test
    fun `fit 解析得出来就按集合判`() {
        assertEquals(WeekParser.Fit.YES, WeekParser.fit("1-16", 9))
        assertEquals(WeekParser.Fit.NO, WeekParser.fit("1-8", 9))
        assertEquals(WeekParser.Fit.YES, WeekParser.fit("9周,12周,15-17周(单)", 9))
        assertEquals(WeekParser.Fit.NO, WeekParser.fit("9周,12周,15-17周(单)", 10))
    }

    @Test
    fun `fit 认不出周次时不敢说不上`() {
        // 「见通知」「未安排」这类写法：解析器给空集合，但这一节并不是「这周不上」
        assertEquals(WeekParser.Fit.UNKNOWN, WeekParser.fit("见通知", 5))
        assertEquals(WeekParser.Fit.UNKNOWN, WeekParser.fit("未安排", 5))
        // 认不出时必须与「确实不上」分得开 —— 这正是旧写法埋掉的差别
        assertFalse(WeekParser.fit("见通知", 5) == WeekParser.fit("1-8", 12))
    }

    @Test
    fun `fit 传 0 或负数表示不按周次筛`() {
        assertEquals(WeekParser.Fit.YES, WeekParser.fit("1-8", 0))
        assertEquals(WeekParser.Fit.YES, WeekParser.fit("见通知", -1))
    }
}
