package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 距离输入（`run/RunDistance.kt`）。
 *
 * 用户 2026-10-28：阳光跑「修改跑步距离失效」，并要求距离也能填区间。
 * 失效的真因是 `RunScreen` 构造 Config 时漏传 `targetDistanceM`（永远用默认 2005），
 * 这批把解析与取值收到这里，并用 `FencePickWiringTest` 那类源码断言钉住「必须传进去」。
 */
class RunDistanceTest {

    @Test
    fun `单个数字就是固定距离`() {
        val r = RunDistance.parse("2005").range!!
        assertTrue(r.isFixed)
        assertEquals(2005.0, r.lo, 1e-9)
        assertEquals("2005 米", r.text())
    }

    @Test
    fun `区间三种写法都认`() {
        for (s in listOf("2000-2100", "2000 ~ 2100", "2000至2100", "2000 － 2100")) {
            val r = RunDistance.parse(s).range
            assertNotNull("没认出：" + s, r)
            assertEquals(s, 2000.0, r!!.lo, 1e-9)
            assertEquals(s, 2100.0, r.hi, 1e-9)
        }
    }

    @Test
    fun `区间写反了自动摆正`() {
        val r = RunDistance.parse("2100-2000").range!!
        assertEquals(2000.0, r.lo, 1e-9)
        assertEquals(2100.0, r.hi, 1e-9)
    }

    @Test
    fun `太小太大都要报人话`() {
        val small = RunDistance.parse("100")
        assertNull(small.range)
        assertTrue(small.note!!.contains("200"))
        val big = RunDistance.parse("30000")
        assertNull(big.range)
        assertTrue(big.note!!.contains("20000"))
    }

    @Test
    fun `区间太宽要拦住`() {
        val p = RunDistance.parse("200-9000")
        assertNull(p.range)
        assertNotNull(p.note)
    }

    @Test
    fun `空串与非数字都报人话`() {
        assertNotNull(RunDistance.parse("").note)
        assertNotNull(RunDistance.parse("abc").note)
        assertNotNull(RunDistance.parse("2000-abc").note)
        assertNotNull(RunDistance.parse("2000-2100-2200").note)
    }

    @Test
    fun `区间取值落在区间内、且是 5 的倍数`() {
        val r = RunDistance.parse("2000-2100").range!!
        for (seed in 1L..20L) {
            val v = RunDistance.pick(r, seed)
            assertTrue("取到区间外：" + v, v >= 2000.0 && v <= 2100.0)
            assertEquals("不是 5 的倍数：" + v, 0.0, v % 5.0, 1e-9)
        }
    }

    @Test
    fun `同一个 seed 取值稳定（可复现）`() {
        val r = RunDistance.parse("2000-2100").range!!
        assertEquals(RunDistance.pick(r, 42L), RunDistance.pick(r, 42L), 1e-9)
    }

    @Test
    fun `固定距离取值就是它自己`() {
        val r = RunDistance.parse("3000").range!!
        assertEquals(3000.0, RunDistance.pick(r, 12345L), 1e-9)
    }

    @Test
    fun `区间不是 5 的整数倍也不会超出上界`() {
        val r = RunDistance.parse("2001-2007").range!!
        for (seed in 0L..10L) {
            val v = RunDistance.pick(r, seed)
            assertTrue("超出上界：" + v, v <= 2007.0)
            assertTrue("低于下界：" + v, v >= 2001.0)
        }
    }
}
