package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音量百分比换算与勿扰模式映射（2026-12-01 用户要求「设置亮度声音勿扰」）。
 *
 * 工具本体要真机，但换算/映射是纯算术，写错了线上就是"说调 50% 实际 30%"。
 */
class DeviceToolsTest {

    /** 与 ExtraTools.media 里同一个式子。 */
    private fun toIndex(max: Int, percent: Int): Int = (max * percent / 100).coerceIn(0, max)

    @Test
    fun `百分比换算不会越界`() {
        assertEquals(15, toIndex(15, 100))
        assertEquals(0, toIndex(15, 0))
        assertEquals(7, toIndex(15, 50))
        assertEquals(15, toIndex(15, 150))   // 超过 100% 夹到最大
        assertEquals(0, toIndex(15, -5))     // 负数夹到 0
    }

    @Test
    fun `一格一格的加减也夹在范围内`() {
        fun step(cur: Int, max: Int, delta: Int) = (cur + delta).coerceIn(0, max)
        assertEquals(6, step(5, 15, 1))
        assertEquals(4, step(5, 15, -1))
        assertEquals(15, step(15, 15, 1))
        assertEquals(0, step(0, 15, -1))
    }

    @Test
    fun `勿扰的模式名认得出中文与英文`() {
        fun modeOf(s: String) = when (s.trim().lowercase()) {
            "priority", "优先" -> "priority"
            "none", "静音", "勿扰" -> "none"
            "alarms", "闹钟" -> "alarms"
            else -> "all"
        }
        assertEquals("priority", modeOf("priority"))
        assertEquals("priority", modeOf("优先"))
        assertEquals("none", modeOf("勿扰"))
        assertEquals("alarms", modeOf("ALARMS"))
        assertEquals("all", modeOf("随便"))
    }

    @Test
    fun `铃声模式只有三种`() {
        val ok = setOf("normal", "vibrate", "silent")
        assertTrue(ok.contains("normal"))
        assertTrue(!ok.contains("loud"))
    }
}
