package com.haut.assistant.ai

import android.hardware.Sensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.76.0：传感器名字/单位映射（纯逻辑）与极速模式文案。 */
class SensorThinkTest {

    @Test
    fun `中文与英文都能认`() {
        assertEquals(Sensor.TYPE_ACCELEROMETER, SensorTools.typeOf("accel"))
        assertEquals(Sensor.TYPE_ACCELEROMETER, SensorTools.typeOf("加速度"))
        assertEquals(Sensor.TYPE_GYROSCOPE, SensorTools.typeOf("陀螺仪"))
        assertEquals(Sensor.TYPE_LIGHT, SensorTools.typeOf("light"))
        assertEquals(Sensor.TYPE_STEP_COUNTER, SensorTools.typeOf("计步"))
        assertEquals(-1, SensorTools.typeOf("温度"))
    }

    @Test
    fun `单位与标签`() {
        assertEquals("m/s²", SensorTools.unitOf(Sensor.TYPE_ACCELEROMETER))
        assertEquals("lx", SensorTools.unitOf(Sensor.TYPE_LIGHT))
        assertEquals("重力", SensorTools.labelOf(Sensor.TYPE_GRAVITY))
    }

    @Test
    fun `极速模式提示词与上限`() {
        assertTrue(ThinkMode.suffix(false).isEmpty())
        assertTrue(ThinkMode.suffix(true).contains("极速模式"))
        assertTrue(ThinkMode.suffix(true).contains("先给结论"))
        assertTrue(ThinkMode.maxRounds(true) < AgentLoop.MAX_ROUNDS)
        assertEquals(AgentLoop.MAX_ROUNDS, ThinkMode.maxRounds(false))
        assertTrue(ThinkMode.skipPlanCard(true))
        assertEquals(false, ThinkMode.skipPlanCard(false))
    }
}
