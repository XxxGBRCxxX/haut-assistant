package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.76.0：传感器别名与读数文案。 */
class SensorTextTest {

    @Test
    fun `中文与英文别名都认`() {
        assertEquals("accel", SensorText.canonical("重力"))
        assertEquals("accel", SensorText.canonical("加速度传感器"))
        assertEquals("gyro", SensorText.canonical("陀螺仪"))
        assertEquals("magnetic", SensorText.canonical("指南针"))
        assertEquals("light", SensorText.canonical("照度"))
        assertEquals("step", SensorText.canonical("计步"))
        assertNull(SensorText.canonical("随便什么"))
        assertNull(SensorText.canonical(""))
    }

    @Test
    fun `三轴统计带均值与范围`() {
        val s = SensorText.axisStats(
            listOf(
                floatArrayOf(1f, 2f, 3f),
                floatArrayOf(3f, 4f, 5f)
            )
        )
        assertTrue(s.contains("x 2.00"))
        assertTrue(s.contains("1.00~3.00"))
        assertTrue(s.contains("z"))
    }

    @Test
    fun `单值统计`() {
        val s = SensorText.scalarStats(listOf(10f, 20f, 30f))
        assertTrue(s.contains("平均 20.0"))
        assertTrue(s.contains("最小 10.0"))
        assertTrue(s.contains("最大 30.0"))
        assertEquals("没有采样", SensorText.scalarStats(emptyList()))
    }

    @Test
    fun `姿态判断：平放与竖握`() {
        assertTrue(SensorText.postureOf(floatArrayOf(0f, 0f, 9.8f)).contains("平放"))
        assertTrue(SensorText.postureOf(floatArrayOf(0f, 9.8f, 0f)).contains("竖着"))
        assertTrue(SensorText.postureOf(floatArrayOf(0f, 0f, 1f)).contains("几乎没重力"))
    }
}
