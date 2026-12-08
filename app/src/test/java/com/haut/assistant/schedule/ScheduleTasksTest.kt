package com.haut.assistant.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 定时任务的纯逻辑（2026-12-01 用户要求「定时任务 + 管理器」）。
 *
 * 钉三件事：编解码往返、下次触发时刻算得对、非法时间**不猜**。
 */
class ScheduleTasksTest {

    @Test
    fun `编解码往返`() {
        val list = listOf(
            ScheduleTasks.Task(1, "07:50", listOf(1, 3, 5), "该上课了", ScheduleTasks.KIND_REMIND),
            ScheduleTasks.Task(2, "21:00", emptyList(), "明天有什么课", ScheduleTasks.KIND_ASK, enabled = false)
        )
        val back = ScheduleTasks.decode(ScheduleTasks.encode(list))
        assertEquals(2, back.size)
        assertEquals("07:50", back[0].at)
        assertEquals(listOf(1, 3, 5), back[0].days)
        assertEquals(ScheduleTasks.KIND_REMIND, back[0].kind)
        assertEquals(ScheduleTasks.KIND_ASK, back[1].kind)
        assertTrue(!back[1].enabled)
        assertEquals("明天有什么课", back[1].text)
    }

    @Test
    fun `下次触发时刻在同一天的晚些时候`() {
        val from = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 30, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val task = ScheduleTasks.Task(1, "07:50", emptyList(), "x")
        val next = ScheduleTasks.nextRunOf(task, from)
        assertNotNull(next)
        val c = Calendar.getInstance().apply { timeInMillis = next!! }
        assertEquals(7, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(50, c.get(Calendar.MINUTE))
    }

    @Test
    fun `只排周二时周一出发要跳到周二`() {
        val from = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 30, 20, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val task = ScheduleTasks.Task(1, "07:50", listOf(2), "x")
        val next = ScheduleTasks.nextRunOf(task, from)!!
        val c = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(Calendar.TUESDAY, c.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun `非法时间不猜`() {
        assertNull(ScheduleTasks.parseAt("25:00"))
        assertNull(ScheduleTasks.parseAt("7点50"))
        assertNull(ScheduleTasks.nextRunOf(ScheduleTasks.Task(1, "99:99", emptyList(), "x")))
        assertEquals(7 to 5, ScheduleTasks.parseAt("07:05"))
    }

    @Test
    fun `描述写成人话`() {
        val t = ScheduleTasks.Task(1, "07:50", listOf(1, 3), "该上课了")
        val d = ScheduleTasks.describe(t)
        assertTrue(d.contains("周一"))
        assertTrue(d.contains("周三"))
        assertTrue(d.contains("07:50"))
        assertTrue(d.contains("该上课了"))
        assertTrue(ScheduleTasks.describe(t.copy(enabled = false)).contains("已暂停"))
    }

    @Test
    fun `定时跑工具的任务能往返`() {
        val t = ScheduleTasks.Task(
            id = 9, at = "07:30", days = listOf(1, 2), text = "查电费",
            kind = ScheduleTasks.KIND_AGENT, tool = "wanxiao.power", args = "{\"room\":\"A101\"}"
        )
        val back = ScheduleTasks.decode(ScheduleTasks.encode(listOf(t))).single()
        assertEquals(ScheduleTasks.KIND_AGENT, back.kind)
        assertEquals("wanxiao.power", back.tool)
        assertTrue(back.args.contains("A101"))
    }

    @Test
    fun `老格式没有 tool 字段也能读`() {
        val old = "5\u000107:00\u0001\u0001remind\u00011\u00010\u0001起床"
        val t = ScheduleTasks.decode(old).single()
        assertEquals("起床", t.text)
        assertEquals("", t.tool)
        assertEquals("{}", t.args)
    }
}
