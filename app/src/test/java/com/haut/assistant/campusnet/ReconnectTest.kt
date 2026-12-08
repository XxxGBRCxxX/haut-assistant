package com.haut.assistant.campusnet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校园网掉线判据（2026-12-08）。
 *
 * 这里只钉**纯逻辑**：退避节奏与文案。探针要发真网络请求，只能在模拟器/真机上验。
 */
class ReconnectTest {

    @Test
    fun `第一次失败之后 15 秒再探`() {
        assertEquals(15_000L, Reconnect.gapMs(1))
    }

    @Test
    fun `失败次数越多间隔越长`() {
        assertEquals(30_000L, Reconnect.gapMs(2))
        assertEquals(60_000L, Reconnect.gapMs(3))
        assertEquals(120_000L, Reconnect.gapMs(4))
        assertEquals(240_000L, Reconnect.gapMs(5))
        assertEquals(300_000L, Reconnect.gapMs(6))
    }

    @Test
    fun `间隔有上限 不会无限翻倍`() {
        assertEquals(Reconnect.MAX_GAP_MS, Reconnect.gapMs(30))
        assertEquals(Reconnect.MAX_GAP_MS, Reconnect.gapMs(999))
    }

    @Test
    fun `次数非法时也不炸`() {
        // 0 / 负数都不该抛异常，按第一次处理
        assertEquals(15_000L, Reconnect.gapMs(0))
        assertEquals(15_000L, Reconnect.gapMs(-3))
    }

    @Test
    fun `断线文案不说已自动重连`() {
        val t = Reconnect.downText(2)
        assertTrue(t.contains("认证页"))
        assertTrue("不许声称自动重连成功", !t.contains("已自动重连"))
    }

    @Test
    fun `恢复文案带上断了多久`() {
        assertTrue(Reconnect.upText(125).contains("2 分 5 秒"))
        assertTrue(Reconnect.upText(9).contains("9 秒"))
        assertEquals("网又通了。", Reconnect.upText(0))
    }
}
