package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.99.0 起版本名改成希腊字母 `Alpha x.xx`（2026-12-03 用户要求）。 */
class VersionNameTest {

    @Test
    fun `解析希腊字母阶段`() {
        assertEquals(Triple("Alpha", 8, 99), VersionName.parse("Alpha 8.99"))
        assertEquals(Triple("Beta", 1, 0), VersionName.parse("beta 1.00"))
        assertEquals(Triple("Theta", 1, 0), VersionName.parse("Theta 1.00"))
        assertEquals(Triple("Omega", 10, 99), VersionName.parse("Omega 10.99"))
        assertEquals(Triple("Alpha", 9, 3), VersionName.parse("Alpha 9.3"))
    }

    @Test
    fun `认不出就是认不出`() {
        assertNull(VersionName.parse("8.99.0"))
        assertNull(VersionName.parse("Alpha 8"))
        assertNull(VersionName.parse("Alpha 8.100"))
        assertNull(VersionName.parse("Aaa 1.00"))
    }

    @Test
    fun `次版本加一`() {
        assertEquals("Alpha 8.99", VersionName.next("Alpha 8.98"))
        assertEquals("Alpha 9.00", VersionName.next("Alpha 8.99"))
        assertEquals("Alpha 9.10", VersionName.next("Alpha 9.09"))
    }

    @Test
    fun `10 99 换下一个希腊字母`() {
        assertEquals("Alpha 10.00", VersionName.next("Alpha 9.99"))
        assertEquals("Beta 1.00", VersionName.next("Alpha 10.99"))
        assertEquals("Gamma 1.00", VersionName.next("Beta 10.99"))
        assertEquals("Theta 1.00", VersionName.next("Eta 10.99"))
        assertEquals("Omega 11.00", VersionName.next("Omega 10.99"))
    }

    @Test
    fun `希腊字母顺序完整且不重复`() {
        assertEquals(24, VersionName.STAGES.size)
        assertEquals("Alpha", VersionName.STAGES.first())
        assertEquals("Theta", VersionName.STAGES[7])
        assertEquals("Omega", VersionName.STAGES.last())
        assertEquals(VersionName.STAGES.size, VersionName.STAGES.toSet().size)
        assertEquals("Beta", VersionName.nextStage("Alpha"))
        assertNull(VersionName.nextStage("Omega"))
    }

    @Test
    fun `两位小数补齐`() {
        assertEquals("Alpha 9.05", VersionName.label("Alpha", 9, 5))
        assertTrue(VersionName.isBeta("Beta 1.00"))
        assertTrue(!VersionName.isBeta("Theta 10.99"))
    }
}
