package com.haut.assistant.reserve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * 场地预约的纯逻辑（2026-12-08）。
 *
 * 时区一律显式传 `Asia/Shanghai`：`nextAt` 用的是默认时区，跑测试的机器可能不是东八区，
 * 不钉住时区就会出现「本地绿、CI 红」。
 */
class VenuePlanTest {

    private val tz: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        GregorianCalendar(tz).apply {
            set(y, mo - 1, d, h, mi, s)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `每天的计划在下一次放号前提前量准时`() {
        val now = at(2026, 12, 8, 10, 0) // 周二 10:00
        val p = VenuePlan.Plan(id = 1, title = "场地", hour = 12, minute = 0, leadSec = 30)
        assertEquals(at(2026, 12, 8, 11, 59, 30), VenuePlan.nextAt(p, now, tz))
    }

    @Test
    fun `过了今天这一场就顺延到明天`() {
        val now = at(2026, 12, 8, 13, 0)
        val p = VenuePlan.Plan(id = 1, title = "场地", hour = 12, minute = 0, leadSec = 30)
        assertEquals(at(2026, 12, 9, 11, 59, 30), VenuePlan.nextAt(p, now, tz))
    }

    @Test
    fun `只在周三生效时跳过其他天`() {
        val now = at(2026, 12, 8, 10, 0) // 周二
        val p = VenuePlan.Plan(id = 1, title = "场地", days = setOf(3), hour = 12, minute = 0, leadSec = 0)
        assertEquals(at(2026, 12, 9, 12, 0), VenuePlan.nextAt(p, now, tz))
    }

    @Test
    fun `当天已经过了提醒时刻不算下一次`() {
        val now = at(2026, 12, 8, 11, 59, 40)
        val p = VenuePlan.Plan(id = 1, title = "场地", hour = 12, minute = 0, leadSec = 30)
        // 11:59:30 已经过去 → 明天
        assertEquals(at(2026, 12, 9, 11, 59, 30), VenuePlan.nextAt(p, now, tz))
    }

    @Test
    fun `关掉的计划没有下一次`() {
        val now = at(2026, 12, 8, 10, 0)
        val p = VenuePlan.Plan(id = 1, title = "场地", enabled = false)
        assertNull(VenuePlan.nextAt(p, now, tz))
    }

    @Test
    fun `星期换算 周日是 7`() {
        val sunday = GregorianCalendar(tz).apply { set(2026, 11, 13, 10, 0) } // 2026-12-13 周日
        assertEquals(7, VenuePlan.isoDayOfWeek(sunday))
        val monday = GregorianCalendar(tz).apply { set(2026, 11, 14, 10, 0) }
        assertEquals(1, VenuePlan.isoDayOfWeek(monday))
    }

    @Test
    fun `编码解码一条不丢`() {
        val list = listOf(
            VenuePlan.Plan(1, "羽毛球", setOf(1, 3), 12, 0, 30, true, "sports"),
            VenuePlan.Plan(2, "乒乓球", emptySet(), 18, 30, 0, false, "sports")
        )
        val back = VenuePlan.decode(VenuePlan.encode(list))
        assertEquals(list, back)
    }

    @Test
    fun `坏行直接丢 不猜`() {
        val raw = "1\t场地\t\t12\t0\t30\t1\tsports\n坏行\n\n2\tx\n"
        val back = VenuePlan.decode(raw)
        assertEquals(1, back.size)
        assertEquals("场地", back[0].title)
    }

    @Test
    fun `标题里的 tab 被清掉`() {
        val p = VenuePlan.sane(VenuePlan.Plan(1, "羽\t毛球", hour = 12, minute = 0))
        assertTrue(!p.title.contains('\t'))
        val back = VenuePlan.decode(VenuePlan.encode(listOf(p)))
        assertEquals("羽 毛球", back[0].title)
    }

    @Test
    fun `时分越界被夹回合法区间`() {
        val p = VenuePlan.sane(VenuePlan.Plan(1, "x", hour = 99, minute = -5))
        assertEquals(23, p.hour)
        assertEquals(0, p.minute)
    }

    @Test
    fun `提前量取最接近的档位`() {
        assertEquals(30, VenuePlan.sane(VenuePlan.Plan(1, "x", leadSec = 27)).leadSec)
        assertEquals(60, VenuePlan.sane(VenuePlan.Plan(1, "x", leadSec = 55)).leadSec)
        assertEquals(0, VenuePlan.sane(VenuePlan.Plan(1, "x", leadSec = 3)).leadSec)
    }

    @Test
    fun `空表就是每天`() {
        assertEquals("每天", VenuePlan.daysLabel(emptySet()))
        assertEquals("每天", VenuePlan.daysLabel((1..7).toSet()))
        assertEquals("周一、周三", VenuePlan.daysLabel(setOf(1, 3)))
    }

    @Test
    fun `倒计时的几种说法`() {
        val now = 1_000_000L
        assertEquals("已过", VenuePlan.countdown(now - 1, now))
        assertEquals("没有下一次", VenuePlan.countdown(null, now))
        assertEquals("2 分钟", VenuePlan.countdown(now + 120_000, now))
        assertEquals("1 小时 0 分", VenuePlan.countdown(now + 3_600_000, now))
        assertEquals("2 天 1 小时", VenuePlan.countdown(now + 49L * 3_600_000, now))
    }

    @Test
    fun `提醒正文带标题与放号时刻`() {
        val p = VenuePlan.Plan(1, "羽毛球", hour = 12, minute = 0)
        val body = VenuePlan.fireBody(p)
        assertTrue(body.contains("羽毛球"))
        assertTrue(body.contains("12:00"))
    }

    @Test
    fun `新编号是最大加一`() {
        assertEquals(1L, VenuePlan.nextId(emptyList()))
        assertEquals(4L, VenuePlan.nextId(listOf(VenuePlan.Plan(3, "a"))))
    }
}
