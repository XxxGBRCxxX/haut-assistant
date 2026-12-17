package com.haut.assistant.utilities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WanxiaoPayTest {

    @Test
    fun parseAmountAcceptsRangeAndTwoDecimals() {
        assertEquals(1.0, WanxiaoPay.parseAmount("1")!!, 0.0)
        assertEquals(100.5, WanxiaoPay.parseAmount("100.5")!!, 0.0)
        assertEquals(1000.0, WanxiaoPay.parseAmount("1000")!!, 0.0)
        assertEquals(12.34, WanxiaoPay.parseAmount(" 12.34 ")!!, 0.0)
    }

    @Test
    fun parseAmountRejectsInvalidInput() {
        assertNull(WanxiaoPay.parseAmount(""))
        assertNull(WanxiaoPay.parseAmount("0"))
        assertNull(WanxiaoPay.parseAmount("0.99"))
        assertNull(WanxiaoPay.parseAmount("1000.01"))
        assertNull(WanxiaoPay.parseAmount("12.345"))
        assertNull(WanxiaoPay.parseAmount("-5"))
        assertNull(WanxiaoPay.parseAmount("abc"))
        assertNull(WanxiaoPay.parseAmount("1e3"))
    }

    @Test
    fun summaryContainsRoomAmountAndChannel() {
        val s = WanxiaoPay.summary("E02公寓电控-1325", 120.5, WanxiaoPay.Channel.ALIPAY)
        assertTrue(s.contains("E02公寓电控-1325"))
        assertTrue(s.contains("120.50 元"))
        assertTrue(s.contains("支付宝"))
        assertTrue(s.contains("完美校园"))
    }

    @Test
    fun amountTextAlwaysTwoDecimals() {
        assertEquals("100.00", WanxiaoPay.amountText(100.0))
        assertEquals("1.20", WanxiaoPay.amountText(1.2))
    }

    @Test
    fun presetsAreWithinRange() {
        for (p in WanxiaoPay.PRESETS) {
            assertNotNull(WanxiaoPay.parseAmount(p.toInt().toString()))
        }
        assertEquals(2, WanxiaoPay.Channel.entries.size)
    }
}
