package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.40.0：分屏 / 后台时浮窗要「直接显示」，而它显示的第一句话不能是假的。
 *
 * 还没调工具（round=0）时，以前标题写「AI 操作中 · 第 1 步」—— 一次都没动手却说第 1 步，
 * 用户看着像是卡住了。现在这类状态叫「正在思考」。
 */
class AgentHudThinkingTest {

    private fun s(phase: AgentHudText.Phase, round: Int, action: String = "") =
        AgentHudText.State(task = "明天有啥课", round = round, phase = phase, action = action)

    @Test
    fun `还没动手时标题是正在思考`() {
        val t = AgentHudText.title(s(AgentHudText.Phase.RUNNING, 0))
        assertTrue(t.contains("思考"))
        assertTrue(!t.contains("第 1 步"))
    }

    @Test
    fun `第一步工具之后才报第几步`() {
        assertTrue(AgentHudText.title(s(AgentHudText.Phase.RUNNING, 1)).contains("第 1 步"))
        assertTrue(AgentHudText.title(s(AgentHudText.Phase.RUNNING, 3)).contains("第 3 步"))
    }

    @Test
    fun `思考时的动作不空白也不冒充上一步`() {
        val a = AgentHudText.action(s(AgentHudText.Phase.RUNNING, 0))
        assertTrue(a.contains("分析") || a.contains("思考"))
        assertEquals("正在点「扫一扫」", AgentHudText.action(s(AgentHudText.Phase.RUNNING, 1, "正在点「扫一扫」")))
    }

    @Test
    fun `等确认但在第0步时不写步骤号`() {
        val t = AgentHudText.title(s(AgentHudText.Phase.WAITING, 0))
        assertTrue(t.contains("等你确认"))
        assertTrue(!t.contains("第 0 步"))
    }
}
