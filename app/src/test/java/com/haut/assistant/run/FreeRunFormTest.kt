package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自由跑参数解析（`run/FreeRunForm.kt`）—— 「自由跑支持和阳光跑一样的设置」的核心。
 *
 * 这批参数的规矩与阳光跑逐条一致；错了要给人话（谁填的谁看得懂），不能默默用默认值。
 */
class FreeRunFormTest {

    private fun ok(
        dist: Double = 2005.0,
        pace: String = "335-349",
        cad: String = "140-152",
        stride: String = "1.18-1.28",
        at: String = "",
        sec: String = ""
    ): RunTrack.Config {
        val p = FreeRunForm.build(dist, pace, cad, stride, at, sec, seed = 1L)
        assertNull("不该报错：" + p.note, p.note)
        return p.cfg!!
    }

    @Test
    fun `正常参数一次通过`() {
        val cfg = ok()
        assertEquals(2005.0, cfg.targetDistanceM, 1e-9)
        assertEquals(335, cfg.paceMinSec)
        assertEquals(349, cfg.paceMaxSec)
        assertEquals(140, cfg.cadenceMin)
        assertEquals(152, cfg.cadenceMax)
        assertEquals(0, cfg.pauseSec)
    }

    @Test
    fun `区间支持三种写法：空格减号波浪线`() {
        assertEquals(335 to 349, FreeRunForm.parseIntRange("335-349"))
        assertEquals(335 to 349, FreeRunForm.parseIntRange("335 ~ 349"))
        assertEquals(146 to 146, FreeRunForm.parseIntRange("146"))
        assertNull(FreeRunForm.parseIntRange(""))
        assertNull(FreeRunForm.parseIntRange("abc"))
    }

    @Test
    fun `区间写反了自动纠正（取小的当慢、大的当快）`() {
        val cfg = ok(pace = "349-335")
        assertEquals(335, cfg.paceMinSec)
        assertEquals(349, cfg.paceMaxSec)
    }

    @Test
    fun `配速越界报人话`() {
        val p = FreeRunForm.build(2005.0, "60-349", "140-152", "", "", "")
        assertNotNull(p.note)
        assertTrue("话术里要有范围：" + p.note, p.note!!.contains("180"))
        assertNull(p.cfg)
    }

    @Test
    fun `步频越界报人话`() {
        val p = FreeRunForm.build(2005.0, "335-349", "10-20", "", "", "")
        assertNotNull(p.note)
        assertTrue(p.note!!.contains("步频"))
    }

    @Test
    fun `步幅留空表示自动推`() {
        val cfg = ok(stride = "")
        assertEquals(0.0, cfg.strideMinM, 1e-9)
        assertEquals(0.0, cfg.strideMaxM, 1e-9)
    }

    @Test
    fun `距离越界报人话`() {
        assertNotNull(FreeRunForm.build(50.0, "335-349", "140-152", "", "", "").note)
        assertNotNull(FreeRunForm.build(50000.0, "335-349", "140-152", "", "", "").note)
    }

    @Test
    fun `暂停：填了就生效，超 120 秒被夹住`() {
        val cfg = ok(at = "800", sec = "60")
        assertEquals(800.0, cfg.pauseAtM, 1e-9)
        assertEquals(60, cfg.pauseSec)
        val capped = ok(at = "800", sec = "600")
        assertEquals(RunTrack.MAX_PAUSE_SEC, capped.pauseSec)
    }

    @Test
    fun `暂停点超过目标距离直接报错`() {
        val p = FreeRunForm.build(1000.0, "335-349", "140-152", "", "2000", "60")
        assertNotNull("暂停点超过距离应当拦住", p.note)
        assertTrue(p.note!!.contains("1000"))
    }

    @Test
    fun `只填了暂停点没填秒数也要报错`() {
        val p = FreeRunForm.build(2005.0, "335-349", "140-152", "", "800", "")
        assertNotNull(p.note)
    }

    @Test
    fun `两个暂停框都留空就是不暂停`() {
        assertEquals(0, ok(at = "", sec = "").pauseSec)
        assertEquals(0.0, ok(at = "", sec = "").pauseAtM, 1e-9)
    }

    @Test
    fun `抖动幅度原样带进 Config`() {
        val p = FreeRunForm.build(2005.0, "335-349", "140-152", "", "", "", cadenceJitter = 4.2)
        assertEquals(4.2, p.cfg!!.cadenceJitter, 1e-9)
    }
}
