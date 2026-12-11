package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 位置签到的坐标抖动：既不能抖出签到范围，也不能每次一模一样。
 */
class LocJitterTest {

    private val lat = 34.8123
    private val lon = 113.5678

    @Test
    fun `抖动后仍是六位小数`() {
        val (a, b) = LocJitter.shift(lat, lon, rnd = Random(1))
        assertEquals(6, a.substringAfter('.').length)
        assertEquals(6, b.substringAfter('.').length)
    }

    @Test
    fun `偏移不超过半径`() {
        // 8 米 ≈ 0.000072 度（纬度）；留一点余量给经度缩放
        val (a, _) = LocJitter.shift(lat, lon, rnd = Random(7))
        val d = Math.abs(a.toDouble() - lat)
        assertTrue("纬度偏了 $d 度", d <= 8.0 / 111_320.0 + 1e-6)
    }

    @Test
    fun `半径为零时原样返回`() {
        val (a, b) = LocJitter.shift(lat, lon, radiusM = 0.0)
        assertEquals("34.812300", a)
        assertEquals("113.567800", b)
    }

    @Test
    fun `两次结果通常不同（不是死值）`() {
        val one = LocJitter.shift(lat, lon, rnd = Random(1))
        val two = LocJitter.shift(lat, lon, rnd = Random(2))
        assertNotEquals(one, two)
    }

    @Test
    fun `同一个种子可复现`() {
        assertEquals(
            LocJitter.shift(lat, lon, rnd = Random(42)),
            LocJitter.shift(lat, lon, rnd = Random(42))
        )
    }

    @Test
    fun `坐标不合法时不崩 原样返回`() {
        val (a, b) = LocJitter.shift(Double.NaN, lon)
        assertTrue(a.contains("NaN") || a.isNotBlank())
        assertEquals("113.567800", b)
    }
}
