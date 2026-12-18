package com.haut.assistant.planner

import com.haut.assistant.fitness.Fitness
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageRules
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 统一批次新增纯逻辑的回归：DDL 排序编码、体测合成与消息规则。 */
class NewFeatureLogicTest {

    private fun item(id: String, title: String, due: Long? = null, done: Boolean = false) =
        Deadlines.Item(id = id, title = title, source = "手动", dueAt = due, done = done)

    @Test
    fun `DDL 编码解码保留字段与空截止时间`() {
        val list = listOf(
            item("a", "有\t换行\n的标题", 1_800_000_000_000L),
            item("b", "没有截止时间", null, true)
        )
        val back = Deadlines.decode(Deadlines.encode(list))
        assertEquals(list, back)
    }

    @Test
    fun `DDL 坏行跳过且重复 id 以先出现为准`() {
        val text = "x\t标题\t来源\t-1\t0\t\t\nbroken\n" +
            "x\t新标题\t来源\t1800000000000\t0\t\t\n"
        val back = Deadlines.decode(text)
        assertEquals(1, back.size)
        assertEquals("标题", back[0].title)
        assertNull(back[0].dueAt)
    }

    @Test
    fun `DDL 未完成在前 有时间的按升序 无时间靠后 已完成最后`() {
        val sorted = Deadlines.sort(
            listOf(
                item("done", "已完成", 100L, true),
                item("none", "无时间"),
                item("late", "晚", 300L),
                item("early", "早", 200L)
            )
        )
        assertEquals(listOf("early", "late", "none", "done"), sorted.map { it.id })
    }

    @Test
    fun `DDL 合并同 id 用新值 并保留旧条目`() {
        val merged = Deadlines.merge(
            listOf(item("a", "旧"), item("b", "保留", 9L)),
            listOf(item("a", "新", 1L))
        )
        assertEquals("新", merged.first { it.id == "a" }.title)
        assertEquals(1L, merged.first { it.id == "a" }.dueAt)
        assertNotNull(merged.firstOrNull { it.id == "b" })
    }

    @Test
    fun `DDL 时间解析对非法日期给空`() {
        assertNull(Deadlines.parseDueOrNull(""))
        assertNull(Deadlines.parseDueOrNull("明天下午"))
        assertNull(Deadlines.parseDueOrNull("13月40日 25:99"))
        assertNotNull(Deadlines.parseDueOrNull("2027-03-05 12:30"))
    }

    @Test
    fun `体测七项齐全才合成总分并按权重计算`() {
        val r = Fitness.Record(
            bmi = 100, lung = 100, sprint = 100, sitReach = 100,
            jump = 100, strength = 100, endurance = 100
        )
        assertEquals(100.0, Fitness.total(r) ?: -1.0, 0.0001)
        assertNull(Fitness.total(r.copy(lung = null)))
        val half = r.copy(bmi = 80, lung = 80, sprint = 80, sitReach = 80, jump = 80, strength = 80, endurance = 80)
        assertEquals(80.0, Fitness.total(half) ?: -1.0, 0.0001)
        assertEquals("良好", Fitness.grade(80.0))
        assertEquals("优秀", Fitness.grade(90.0))
        assertEquals("及格", Fitness.grade(60.0))
        assertEquals("不及格", Fitness.grade(59.9))
    }

    @Test
    fun `体测参考线不冒充学校认定`() {
        assertTrue(Fitness.graduationHint(50.0).contains("达到"))
        assertTrue(Fitness.graduationHint(49.9).contains("低于"))
        assertTrue(Fitness.line(Fitness.Record()).contains("填全"))
    }

    @Test
    fun `体测原始数据算BMI且录入总分优先`() {
        val r = Fitness.Record(
            bmi = 60, lung = 70, sprint = 78, sitReach = 0, jump = 68, strength = 0, endurance = 50,
            totalScore = 51.9, heightCm = 165.3, weightKg = 85.4
        )
        assertEquals(31.254, r.bmiValue ?: 0.0, 0.002)
        assertEquals("31.3", Fitness.bmiText(r))
        assertEquals(51.9, Fitness.overall(r) ?: 0.0, 0.0001)
        assertTrue(Fitness.line(r).contains("51.9"))
        assertNull(Fitness.validTotal(101.0))
        assertNull(Fitness.validTotal(-0.1))
        assertNull(Fitness.Record(heightCm = 165.3, weightKg = 0.0).bmiValue)
    }

    @Test
    fun `消息优先级高 普通与低`() {
        assertEquals(MessageRules.Priority.HIGH, MessageRules.priority(MessageFeed.Kind.EXPRESS, "取件码 A1-5", ""))
        assertEquals(MessageRules.Priority.LOW, MessageRules.priority(MessageFeed.Kind.SYSTEM, "更新提醒", ""))
        assertEquals(MessageRules.Priority.NORMAL, MessageRules.priority(MessageFeed.Kind.XXT, "作业通知", ""))
    }

    @Test
    fun `免打扰跨午夜区间边界正确`() {
        assertTrue(MessageRules.inQuiet(23 * 60, 23 * 60, 7 * 60))
        assertTrue(MessageRules.inQuiet(6 * 60 + 59, 23 * 60, 7 * 60))
        assertFalse(MessageRules.inQuiet(7 * 60, 23 * 60, 7 * 60))
        assertFalse(MessageRules.inQuiet(12 * 60, 23 * 60, 7 * 60))
        assertFalse(MessageRules.inQuiet(12 * 60, 12 * 60, 12 * 60))
    }

    @Test
    fun `免打扰只拦普通与低优先级 高优先级照常提醒`() {
        val zone = ZoneOffset.UTC
        val night = LocalDateTime.of(2026, 12, 17, 23, 30).toInstant(zone).toEpochMilli()
        val day = LocalDateTime.of(2026, 12, 17, 12, 0).toInstant(zone).toEpochMilli()
        val cfg = MessageRules.Config(true, 23 * 60, 7 * 60)
        val normal = MessageFeed.Item(1, MessageFeed.Kind.XXT, night, "作业通知")
        val high = MessageFeed.Item(2, MessageFeed.Kind.EXPRESS, night, "取件码 A1-5")
        assertFalse(MessageRules.decide(normal, night, cfg, zone).push)
        assertTrue(MessageRules.decide(high, night, cfg, zone).push)
        assertTrue(MessageRules.decide(normal, day, cfg, zone).push)
        val off = MessageRules.Config(false, 23 * 60, 7 * 60)
        assertTrue(MessageRules.decide(normal, night, off, zone).push)
        assertEquals("07:05", MessageRules.clock(7 * 60 + 5))
        assertEquals("23:30", MessageRules.clock(23 * 60 + 30))
    }
}
