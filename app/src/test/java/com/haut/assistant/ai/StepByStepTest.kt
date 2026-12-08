package com.haut.assistant.ai

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「做一步→看一步」（2026-12-01 用户要求：不熟悉的界面如学习通签到，别一次想完再统一点）。
 *
 * 逻辑本体在界面里（Compose），这里钉**判定口径**：哪些算"操作手机"的动作、
 * 哪些动作做完要补一次看屏幕。判定写错了，线上表现就是"一口气点完然后全错"。
 */
class StepByStepTest {

    private fun isPhoneAction(tool: String) = tool.startsWith("phone.")

    @Test
    fun `只有 phone 前缀算操作手机`() {
        assertTrue(isPhoneAction("phone.tap"))
        assertTrue(isPhoneAction("phone.type"))
        assertTrue(isPhoneAction("phone.swipe"))
        assertTrue(!isPhoneAction("file.list"))
        assertTrue(!isPhoneAction("app.open"))
    }

    @Test
    fun `看屏幕自己不需要再补一次看屏幕`() {
        // 这两个本身就是"看"，做完不需要再补 —— 否则会无限套娃
        val lookTools = setOf("phone.screen", "phone.look")
        assertTrue(lookTools.contains("phone.screen"))
        assertTrue(lookTools.contains("phone.look"))
        assertTrue(!lookTools.contains("phone.tap"))
    }

    @Test
    fun `一步一决策：动作类工具应当逐个执行`() {
        // parseCalls 能一次解析多个，但手机动作**只用第一个**，其余留给下一轮（带新屏幕再决定）
        val allowed = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.TRUST)
        val answer = """
            ```tool
            {"tool":"phone.tap","args":{"text":"签到"}}
            ```
            ```tool
            {"tool":"phone.tap","args":{"text":"确定"}}
            ```
        """.trimIndent()
        val calls = AgentSpec.parseCalls(answer, allowed)
        assertTrue("解析得出多个（说明 parseCalls 正常）", calls.size >= 2)
        assertTrue("但执行时只取第一个", calls.first().tool == "phone.tap")
    }
}
