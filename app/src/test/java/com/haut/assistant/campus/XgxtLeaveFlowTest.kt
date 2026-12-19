package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 请假 / 节假日销假纯算法测试（2026-12-19）：不联网、不写学校系统。 */
class XgxtLeaveFlowTest {

    private fun leaveRow(approval: String, cancel: String = ""): XgxtLeave.Row =
        XgxtLeave.Row("请假记录", listOf(
            "请假类型" to "事假",
            "审批状态" to approval,
            "销假状态" to cancel
        ))

    private fun holidayRow(status: String, cancel: String = ""): XgxtHoliday.Row =
        XgxtHoliday.Row("国庆节", listOf(
            "节假日" to "国庆节",
            "审核状态" to status,
            "销假状态" to cancel
        ))

    @Test
    fun `按起止时间算天数并保留两位小数`() {
        val c = XgxtLeaveFlow.calculate("2026-11-13 17:00", "2026-11-15 19:00")
        assertTrue(c.valid)
        assertEquals("2.08", c.daysText)
        assertTrue(c.note.contains("2.08"))
    }

    @Test
    fun `结束早于开始与格式错误都返回明确原因`() {
        val wrongOrder = XgxtLeaveFlow.calculate("2026-11-15 19:00", "2026-11-13 17:00")
        assertFalse(wrongOrder.valid)
        assertTrue(wrongOrder.note.contains("结束时间要晚于开始时间"))

        val blank = XgxtLeaveFlow.calculate("", "2026-11-13 17:00")
        assertFalse(blank.valid)
        assertTrue(blank.note.contains("开始时间格式不对"))
    }

    @Test
    fun `精简流程只保留三步且不提交`() {
        val leave = XgxtLeaveFlow.steps(false)
        assertEquals(3, leave.size)
        assertTrue(leave.joinToString().contains("模拟"))
        assertEquals(3, XgxtLeaveFlow.steps(true).size)
        assertTrue(XgxtLeaveFlow.steps(true).first().contains("节假日"))
    }

    @Test
    fun `已通过的请假可以模拟销假且原名单不变`() {
        val row = leaveRow("已通过")
        val check = XgxtLeaveFlow.cancelCheck(row)
        assertTrue(check.allowed)

        val sim = XgxtLeaveFlow.simulateCancel(row, check)
        assertTrue(sim.success)
        assertTrue(sim.message.contains("学校里的记录不会变化"))
        assertEquals("已销假（仅模拟）", sim.simulatedFields.first { it.first == "销假状态" }.second)
        assertEquals("已通过", row.fields.first { it.first == "审批状态" }.second)
    }

    @Test
    fun `待审批与已销假的请假不能再次销假`() {
        assertFalse(XgxtLeaveFlow.cancelCheck(leaveRow("待审批")).allowed)
        val again = XgxtLeaveFlow.cancelCheck(leaveRow("已通过", "已销假"))
        assertFalse(again.allowed)
        assertTrue(again.why.contains("已经销假"))
    }

    @Test
    fun `没有审批状态时不猜成可销假`() {
        val row = XgxtLeave.Row("记录", listOf("请假类型" to "事假"))
        val check = XgxtLeaveFlow.cancelCheck(row)
        assertFalse(check.allowed)
        assertTrue(check.why.contains("没有给审批状态"))
    }

    @Test
    fun `节假日已通过可模拟销假而待审核不行`() {
        val ok = XgxtLeaveFlow.holidayCancelCheck(holidayRow("审核通过"))
        assertTrue(ok.allowed)
        val sim = XgxtLeaveFlow.simulateHolidayCancel(holidayRow("审核通过"), ok)
        assertTrue(sim.success)
        assertEquals("已销假（仅模拟）", sim.simulatedFields.first { it.first == "销假状态" }.second)

        val pending = XgxtLeaveFlow.holidayCancelCheck(holidayRow("待审核"))
        assertFalse(pending.allowed)
        assertTrue(pending.why.contains("不是已通过"))
    }
}
