package com.haut.assistant.utilities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 电费低余额提醒的判定（2026-11-30）。
 *
 * 最要紧的一条：**余额读不到时不许提醒，也不许当成 0**。
 * 把「这次没读到」说成「没钱了」，用户会白跑一趟充值点。
 */
class UtilityAlertTest {

    @Test
    fun `低于阈值要提醒`() {
        assertTrue(UtilityAlert.shouldWarn(3.2, 10.0))
        assertTrue(UtilityAlert.shouldWarn(0.0, 10.0))
    }

    @Test
    fun `高于或等于阈值不提醒`() {
        assertFalse(UtilityAlert.shouldWarn(10.0, 10.0))
        assertFalse(UtilityAlert.shouldWarn(88.0, 10.0))
    }

    @Test
    fun `读不到余额不提醒`() {
        assertFalse("null 是「没读到」，不是「没钱了」", UtilityAlert.shouldWarn(null, 10.0))
    }

    @Test
    fun `阈值为零就是不提醒`() {
        assertFalse(UtilityAlert.shouldWarn(1.0, 0.0))
        assertFalse(UtilityAlert.shouldWarn(1.0, -5.0))
    }

    @Test
    fun `通知正文写清房间余额与阈值`() {
        val line = UtilityAlert.lineOf("6 号楼 305", 3.2, 10.0)
        assertTrue(line, line.contains("6 号楼 305"))
        assertTrue(line, line.contains("3.20 元"))
        assertTrue(line, line.contains("10 元"))
    }

    @Test
    fun `房间为空时不说胡话`() {
        val line = UtilityAlert.lineOf("  ", 1.0, 5.0)
        assertTrue(line, line.startsWith("宿舍"))
    }

    @Test
    fun `阈值文本整数不带小数点`() {
        assertEquals("10", UtilityAlert.trimNum(10.0))
        assertEquals("7.5", UtilityAlert.trimNum(7.5))
    }
}
