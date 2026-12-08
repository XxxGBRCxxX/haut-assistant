package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **步骤浮窗的排版**（2026-12-01 用户要求：显示步骤 / 操作 / 进度 / 思考）。
 *
 * 这些断言守的是「别撒谎」那一条：
 * - 没有思考就留空（窗口据此藏起那一行），**不拿当前动作冒充思考**；
 * - 没开始就说「还没有开始」，不显示上一步的动作；
 * - 步数越界时进度要夹在 0..1，不能把进度条画到框外。
 */
class AgentHudTextTest {

    private fun state(
        phase: AgentHudText.Phase = AgentHudText.Phase.RUNNING,
        round: Int = 1,
        action: String = "",
        thought: String = "",
        lines: List<String> = emptyList(),
        note: String = ""
    ) = AgentHudText.State(
        task = "打开微信扫一扫", round = round, maxRound = 12, action = action,
        thought = thought, lines = lines, phase = phase, note = note
    )

    @Test
    fun `标题说清状态与第几步`() {
        // 不再写「第 3/12 步」（2026-12-01 用户提的「每次都是 1/12 步」）：
        // 12 是上限，不是这次任务的计划步数
        assertTrue(AgentHudText.title(state(round = 3)).contains("第 3 步"))
        assertFalse(AgentHudText.title(state(round = 3)).contains("/12"))
        assertTrue(AgentHudText.title(state(AgentHudText.Phase.WAITING, 3)).contains("等你确认"))
        assertTrue(AgentHudText.title(state(AgentHudText.Phase.DONE, 4)).contains("做完了"))
        assertTrue(AgentHudText.title(state(AgentHudText.Phase.FAILED, 4)).contains("停下了"))
        assertEquals("AI 待命", AgentHudText.title(state(AgentHudText.Phase.IDLE)))
    }

    @Test
    fun `没有动作时按状态说人话，不空白`() {
        assertTrue(AgentHudText.action(state()).contains("想下一步"))
        assertTrue(AgentHudText.action(state(AgentHudText.Phase.WAITING)).contains("允许"))
        assertEquals("正在点「扫一扫」", AgentHudText.action(state(action = "正在点「扫一扫」")))
    }

    @Test
    fun `没有思考就留空，不拿动作冒充`() {
        assertEquals("", AgentHudText.thought(state(action = "正在点「扫一扫」")))
        assertEquals("先看右上角有没有＋号", AgentHudText.thought(state(thought = "先看右上角有没有＋号")))
        // 太长要截断并加省略号（浮窗只有两行）
        val long = "一".repeat(200)
        assertTrue(AgentHudText.thought(state(thought = long)).endsWith("…"))
    }

    @Test
    fun `最近几步最多三条，且每条截断`() {
        // 长的那条放最后：截断要生效，并且只留最近三条（"a" 已经被挤掉）
        val lines = listOf("a", "b", "c", "d".repeat(50))
        val tail = AgentHudText.tail(state(lines = lines), max = 3)
        assertEquals(3, tail.size)
        assertEquals("b", tail[0])
        assertEquals("c", tail[1])
        assertTrue("最后一条该被截断", tail[2].endsWith("…"))
    }

    @Test
    fun `收工标题带用时，毫秒转人话`() {
        val done = state(AgentHudText.Phase.DONE, 3).copy(elapsedMs = 12_300)
        assertTrue(AgentHudText.title(done).contains("共 3 步"))
        assertTrue(AgentHudText.title(done).contains("用时 12.3 秒"))
        assertEquals("0 秒", AgentHudText.secondsText(0))
        assertEquals("5.0 秒", AgentHudText.secondsText(5_000))
        assertEquals("12.4 秒", AgentHudText.secondsText(12_400))
        assertEquals("1 分 05 秒", AgentHudText.secondsText(65_000))
    }

    @Test
    fun `进度夹在 0 到 1 之间`() {
        assertEquals(0f, AgentHudText.progress(state(round = 0)), 0.001f)
        assertEquals(0.5f, AgentHudText.progress(state(round = 6)), 0.001f)
        assertEquals(1f, AgentHudText.progress(state(round = 99)), 0.001f)
        // maxRound 是 0 也不许除爆
        val odd = AgentHudText.State(round = 3, maxRound = 0)
        assertEquals(1f, AgentHudText.progress(odd), 0.001f)
    }

    @Test
    fun `待命时不画浮窗，跑着与收工时画`() {
        assertFalse(AgentHudText.shouldShow(state(AgentHudText.Phase.IDLE)))
        assertTrue(AgentHudText.shouldShow(state(AgentHudText.Phase.RUNNING)))
        assertTrue(AgentHudText.shouldShow(state(AgentHudText.Phase.WAITING)))
        assertTrue(AgentHudText.shouldShow(state(AgentHudText.Phase.DONE)))
    }

    @Test
    fun `任务那句会截断`() {
        val s = AgentHudText.State(task = "帮我打开微信扫一扫然后扫一下桌上那张二维码，扫完告诉我扫到的是什么内容")
        val t = AgentHudText.taskLine(s)
        assertTrue(t.endsWith("…"))
        assertTrue(t.length <= 25)
    }
}
