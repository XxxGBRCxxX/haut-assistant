package com.haut.assistant.express

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PickupCoreTest {
    @Test fun codeNormalizedForDisplayAndStorage() {
        assertEquals("3-2-1004", PickupCore.normalizeCode(" 3-2-1004 "))
        assertEquals("A-12", PickupCore.normalizeCode("a－12"))
        assertTrue(PickupCore.validCode("3-2-1004"))
        assertFalse(PickupCore.validCode("   "))
        assertFalse(PickupCore.validCode("a".repeat(41)))
    }

    @Test fun providerFallsBackToOther() {
        assertEquals("其他", PickupCore.providerOf("  "))
        assertEquals("菜鸟驿站", PickupCore.providerOf("菜鸟驿站"))
    }

    @Test fun invalidInputExplainsWhy() {
        assertTrue(PickupCore.problem("", "3-2-1004").isNotBlank())
        assertTrue(PickupCore.problem("菜鸟驿站", "").isNotBlank())
        assertEquals("", PickupCore.problem("菜鸟驿站", "3-2-1004"))
    }

    @Test fun createKeepsCodeAndTrimsText() {
        val c = PickupCore.create(" 中通 ", " 77-1-2 ", " 东门驿站 ", " 大件 ", 1000L, 9L)
        assertEquals(9L, c.id)
        assertEquals("中通", c.provider)
        assertEquals("77-1-2", c.code)
        assertEquals("东门驿站", c.location)
        assertEquals("大件", c.note)
        assertEquals(1000L, c.at)
    }

    @Test fun addDeduplicatesSameProviderAndCode() {
        val a = PickupCore.create("菜鸟驿站", "3-2-1004", "", "", 100L, 1L)
        val b = PickupCore.create("菜鸟驿站", "3-2-1004", "东门", "", 200L, 2L)
        val list = PickupCore.add(PickupCore.add(emptyList(), a), b)
        assertEquals(1, list.size)
        assertEquals("东门", list.first().location)
    }

    @Test fun nextIdNeverCollidesWithinSameMillis() {
        val a = PickupCore.create("中通", "1-1-1", "", "", 100L, 100L)
        assertEquals(101L, PickupCore.nextId(listOf(a), 100L))
        assertEquals(200L, PickupCore.nextId(listOf(a), 200L))
    }

    @Test fun removeAndLimits() {
        val list = (1..45).map { PickupCore.create("中通", "A-$it", "", "", it.toLong(), it.toLong()) }
        val trimmed = list.take(PickupCore.MAX)
        assertEquals(40, PickupCore.add(trimmed, PickupCore.create("顺丰", "B-1", "", "", 99L, 99L)).size)
        assertEquals(39, PickupCore.remove(trimmed, 1L).size)
    }

    @Test fun encodeDecodeRoundTripEscapesSpecialChars() {
        val list = listOf(
            PickupCore.create("菜鸟驿站", "3-2-1004", "东门\t50%", "大件\n生鲜", 1000L, 7L),
            PickupCore.create("妈妈驿站", "A-1", "西门", "两件", 2000L, 8L)
        )
        val text = PickupStore.encode(list)
        assertEquals(list, PickupStore.decode(text))
    }

    @Test fun decodeSkipsBrokenRecords() {
        val good = PickupStore.encode(listOf(PickupCore.create("中通", "A-1", "", "", 1L, 1L)))
        val text = good + "\nbroken\n1\t中通\t\t\t\t2\n2\t中通\tA-2\t\t\tx"
        val out = PickupStore.decode(text)
        assertEquals(1, out.size)
        assertEquals("A-1", out.first().code)
        assertNotEquals(2L, out.first().id)
    }
}
