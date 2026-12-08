package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **「取消」这件事的状态机**（2026-12-01 用户要求：浮窗上的 × 代表取消）。
 *
 * 只测不碰 Android 的那部分：`beginRun` 清标记、`markCancelled` 置标记并把浮窗切到停下。
 * 窗口本身（`AgentHudService`）与工具循环里的 break 靠这两条保证 ——
 * 标记一旦漏清，下一轮任务会在第一步就自己停下，那种 bug 很难从界面上看出来。
 */
class AgentHudCancelTest {

    @Test
    fun `新任务开始会清掉上一次的取消标记`() {
        AgentHud.beginRun()
        assertFalse(AgentHud.isCancelled())
        // 用户点了停止
        AgentHud.markCancelled()
        assertTrue(AgentHud.isCancelled())
        // 下一次任务开始：标记必须被清掉，否则一开跑就停
        AgentHud.beginRun()
        assertFalse(AgentHud.isCancelled())
    }

    @Test
    fun `取消之后浮窗说的是停下，不说做完`() {
        AgentHud.beginRun()
        AgentHud.startState("打开微信扫一扫")
        AgentHud.markCancelled()
        val s = AgentHud.state()
        assertEquals(AgentHudText.Phase.FAILED, s.phase)
        assertTrue("该说停在哪一步", AgentHudText.action(s).contains("停"))
        assertTrue("要说明是用户叫停的", AgentHudText.note(s).contains("停止"))
    }

}
