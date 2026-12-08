package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-03 这一批的三处回归：
 * - 询问类问题不再被当成「操作手机」弹执行计划（图里的死循环）；
 * - 末尾断开的半个标签要剪掉；
 * - 同一个工具连续三次要能停下来。
 */
class PlanGatingTest {

    @Test
    fun `问有几个签到不算操作任务`() {
        assertFalse(AgentPlan.looksLikePhoneTask("学习通有几个签到没完成"))
        assertFalse(AgentPlan.looksLikePhoneTask("今天有几节课"))
        assertFalse(AgentPlan.looksLikePhoneTask("帮我查一下有哪些签到"))
        assertFalse(AgentPlan.looksLikePhoneTask("学习通签到是什么"))
    }

    @Test
    fun `真的要我签才算`() {
        assertTrue(AgentPlan.looksLikePhoneTask("帮我签到"))
        assertTrue(AgentPlan.looksLikePhoneTask("打开学习通把第一个签了"))
        assertTrue(AgentPlan.looksLikePhoneTask("给这条点个赞"))
    }

    @Test
    fun `末尾断开的半个标签要剪掉`() {
        val raw = "正文最后一句：请把要求写进一段很长的提</"
        val out = HtmlClean.clean(raw)
        assertFalse(out, out.contains("</"))
        assertFalse(out, out.contains("<"))
        assertTrue(out, out.contains("正文最后一句"))
    }

    @Test
    fun `正文里的小于号还留着`() {
        assertEquals("1 < 2", HtmlClean.clean("1 < 2"))
        assertEquals("a < b", HtmlClean.clean("a < b"))
    }

    // ── 只有模型显式写 plan 围栏才询问（2026-12-03） ──────────────

    private val writeTool = AgentSpec.Tool("phone.tap", "点一下", AgentSpec.Effect.WRITE, AgentSpec.Tier.NO_ROOT)
    private val readTool = AgentSpec.Tool("app.dayplan", "查课", AgentSpec.Effect.READ, AgentSpec.Tier.NO_ROOT)

    @Test
    fun `编号行不带围栏不算操作计划`() {
        val answer = "1. 调用工具 app.dayplan 获取课表。\n2. 统计课程数。"
        assertFalse(AgentPlan.isOperationPlan(answer, listOf(writeTool, readTool)))
    }

    @Test
    fun `围栏里提到写工具才算`() {
        val answer = "```plan\n1. 调用 phone.tap 点「签到」。\n2. 截图确认。\n```"
        assertTrue(AgentPlan.isOperationPlan(answer, listOf(writeTool, readTool)))
    }

    @Test
    fun `围栏里只有读工具仍然不算`() {
        val answer = "```plan\n1. 调用 app.dayplan 查今天的课。\n2. 汇总地点。\n```"
        assertFalse(AgentPlan.isOperationPlan(answer, listOf(writeTool, readTool)))
    }
}
