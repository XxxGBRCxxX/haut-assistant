package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自由跑的「时长 / 热量」自定义（2026-11-19 用户要求）。
 *
 * 四者互相约束，所以每条规则都要钉住：
 * - 距离、配速、步频、步幅、时长、热量
 * - **时长优先于配速**（填了时长就按时长反算，并在 warn 里说明）
 * - 时长与距离对不上（折出的配速越界）要拦住，不许发出去
 */
class FreeRunDurationTest {

    private fun build(
        distM: Double = 2005.0,
        pace: String = "",
        cadence: String = "",
        stride: String = "",
        duration: String = "",
        kcal: String = ""
    ) = FreeRunForm.build(
        distM = distM,
        paceText = pace,
        cadenceText = cadence,
        strideText = stride,
        pauseAt = "",
        pauseSec = "",
        durationText = duration,
        kcalText = kcal
    )

    // ────────────────────────── 时长 ──────────────────────────

    @Test
    fun `时长按秒写`() {
        val p = build(duration = "670")
        assertNull(p.note)
        assertNotNull(p.cfg)
        assertEquals(670, p.cfg!!.durationSecOverride)
        // 670 秒 / 2.005 公里 = 334 秒/公里（正好与真实记录同档）
        assertEquals(334, p.cfg!!.paceMinSec)
        assertEquals(334, p.cfg!!.paceMaxSec)
    }

    @Test
    fun `时长按分秒写`() {
        val p = build(duration = "11:10")
        assertNull(p.note)
        assertEquals(670, p.cfg!!.durationSecOverride)
    }

    @Test
    fun `时长与配速冲突时以时长为最高优先`() {
        // 配速写 400，时长写 670（折出 334）—— 这次要按时长走，并明确提醒
        val p = build(pace = "400", duration = "670")
        assertNull(p.note)
        assertEquals(334, p.cfg!!.paceMinSec)
        assertNotNull(p.warn)
        assertTrue(p.warn!!, p.warn.contains("按时长"))
    }

    @Test
    fun `配速与时长一致时不啰嗦`() {
        val p = build(pace = "334", duration = "670")
        assertNull(p.note)
        assertNull("一致就别说教", p.warn)
    }

    @Test
    fun `时长折出的配速越界要拦住`() {
        // 2005 米用 600 秒 → 299 秒/公里，低于下限 180，属于填错
        val p = build(distM = 2005.0, duration = "200")
        assertNotNull(p.note)
        assertNull(p.cfg)
        assertTrue(p.note!!, p.note.contains("超出"))
    }

    @Test
    fun `时长写错要报错`() {
        assertNotNull(build(duration = "abc").note)
        assertNotNull(build(duration = "30").note)       // 少于 1 分钟
        assertNotNull(build(duration = "11:99").note)    // 秒数越界
    }

    // ────────────────────────── 热量 ──────────────────────────

    @Test
    fun `热量可以自定义`() {
        val p = build(kcal = "136")
        assertNull(p.note)
        assertEquals(136, p.cfg!!.kcalOverride)
    }

    @Test
    fun `热量留空就用默认估算`() {
        val p = build()
        assertNull(p.cfg!!.kcalOverride)
    }

    @Test
    fun `热量明显填错要报错`() {
        assertNotNull(build(kcal = "5").note)      // 太小
        assertNotNull(build(kcal = "99999").note)  // 太大
        assertNotNull(build(kcal = "abc").note)
    }

    // ────────────────────────── 与已有参数共存 ──────────────────────────

    @Test
    fun `步频步幅时长热量四样一起填都能过`() {
        val p = build(cadence = "146", stride = "1.23", duration = "670", kcal = "136")
        assertNull(p.note)
        val c = p.cfg!!
        assertEquals(146, c.cadenceMin)
        assertEquals(1.23, c.strideMinM, 1e-9)
        assertEquals(670, c.durationSecOverride)
        assertEquals(136, c.kcalOverride)
        // 时长锁死配速
        assertEquals(334, c.paceMinSec)
        assertEquals(334, c.paceMaxSec)
    }

    @Test
    fun `只填距离时全部走默认`() {
        val p = build()
        assertNull(p.note)
        assertNull(p.cfg!!.durationSecOverride)
        assertNull(p.cfg!!.kcalOverride)
        assertEquals(2005.0, p.cfg!!.targetDistanceM, 1e-9)
    }
}
