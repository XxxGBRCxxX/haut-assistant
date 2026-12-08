package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 实时扫码的判定逻辑（`xxt/ScanLogic.kt`）。
 *
 * 这三个问题必须钉死，否则要么烧电池（不节流）、要么把名片当成签到码（判据太松）、
 * 要么扫到之后还在扫（不停）。
 */
class ScanLogicTest {

    // ────────────────────────── 帧节流 ──────────────────────────

    @Test
    fun `第一次一定解`() {
        assertTrue(ScanLogic.shouldDecode(1_000_000L, 0L))
    }

    @Test
    fun `间隔不够就不解`() {
        val t = 1_000_000L
        assertFalse(ScanLogic.shouldDecode(t + 100, t))
        assertFalse(ScanLogic.shouldDecode(t + 249, t))
    }

    @Test
    fun `满 250 毫秒才解`() {
        val t = 1_000_000L
        assertTrue(ScanLogic.shouldDecode(t + 250, t))
        assertTrue(ScanLogic.shouldDecode(t + 900, t))
    }

    // ────────────────────────── 什么算签到码 ──────────────────────────

    @Test
    fun `真实扫码地址算签到码`() {
        val real = "https://mobilelearn.chaoxing.com/widget/sign/e" +
            "?id=2000180021958&c=519814&enc=0E6DE1D130FED1A16FD2D1A41B2642F0" +
            "&DB_STRATEGY=PRIMARY_KEY&STRATEGY_PARA=id"
        assertTrue(ScanLogic.isSignQr(real))
    }

    @Test
    fun `公众号名片网址都不算`() {
        // 判据是「能不能提取出 enc」——没有 enc 的一律放过，不打断预览
        assertFalse(ScanLogic.isSignQr("https://mp.weixin.qq.com/s/abc123"))
        assertFalse(ScanLogic.isSignQr("BEGIN:VCARD\nFN:张三\nEND:VCARD"))
        assertFalse(ScanLogic.isSignQr(""))
        assertFalse(ScanLogic.isSignQr("随便一段字"))
    }

    @Test
    fun `解析出三件套`() {
        val real = "https://mobilelearn.chaoxing.com/widget/sign/e" +
            "?id=2000180021958&c=519814&enc=0E6DE1D130FED1A16FD2D1A41B2642F0"
        val s = ScanLogic.parse(real)
        assertNotNull(s)
        assertEquals("0E6DE1D130FED1A16FD2D1A41B2642F0", s!!.enc)
        assertEquals("2000180021958", s.activeId)
        assertEquals("519814", s.candidate)
        assertEquals(real, s.raw)
    }

    @Test
    fun `不是签到码时解析回 null`() {
        assertNull(ScanLogic.parse("https://mp.weixin.qq.com/s/abc"))
    }

    // ────────────────────────── 扫到就停 ──────────────────────────

    @Test
    fun `扫到就一定停`() {
        val s = ScanLogic.parse("?id=1234567&enc=ABCDEF0123456789")
        assertNotNull(s)
        assertTrue(ScanLogic.shouldStop(s))
    }

    @Test
    fun `没扫到不停`() {
        assertFalse(ScanLogic.shouldStop(null))
    }

    // ────────────────────────── 文案 ──────────────────────────

    @Test
    fun `扫到之后那句话带长度与活动号`() {
        val s = ScanLogic.parse("?id=2000180021958&enc=0E6DE1D130FED1A16FD2D1A41B2642F0")!!
        val txt = ScanLogic.hitText(s)
        assertTrue(txt, txt.contains("32 位"))
        assertTrue(txt, txt.contains("2000180021958"))
    }

    @Test
    fun `久扫不出换一句话，不假装在努力`() {
        assertTrue(ScanLogic.idleText(1000L).contains("对准"))
        assertTrue(ScanLogic.idleText(7000L).contains("放正"))
    }

    @Test
    fun `三种权限说法各说各的`() {
        assertTrue(ScanLogic.cameraDeniedText().contains("相机"))
        assertTrue(ScanLogic.overlayDeniedText().contains("悬浮窗"))
        assertTrue(ScanLogic.projectionDeniedText().contains("屏幕录制"))
    }
}
