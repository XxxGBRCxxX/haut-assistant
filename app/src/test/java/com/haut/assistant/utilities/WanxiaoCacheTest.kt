package com.haut.assistant.utilities

import com.haut.assistant.net.api.WanxiaoApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WanxiaoCacheTest {
    @Test
    fun waterRoundTripPreservesNullableAndHistory() {
        val water = WanxiaoApi.Water(
            room = "E02-1325",
            verify = "v-1",
            device = "DDS1351电控",
            remainKwh = 12.5,
            todayKwh = null,
            price = "0.56",
            boughtKwh = 300.0,
            week = listOf("10-15" to "4.3"),
            month = listOf("2026-09" to "31.2"),
            accode = "51101",
            ecardAcc = "216"
        )
        assertEquals(water, WanxiaoCache.decodeWater(WanxiaoCache.encodeWater(water)))
    }

    @Test
    fun roomsSkipMissingVerifyAndFallbackName() {
        val text = """[{"name":"房间一","verify":"","odd":"1","use":"2"},""" +
            """{"name":"","verify":"v-2","odd":"3","use":"4"}]"""
        val rooms = WanxiaoCache.decodeRooms(text)
        assertEquals(1, rooms?.size)
        assertEquals("v-2", rooms?.get(0)?.name)
        assertEquals("3", rooms?.get(0)?.odd)
    }

    @Test
    fun invalidJsonReturnsNull() {
        assertNull(WanxiaoCache.decodeRooms("not-json"))
        assertNull(WanxiaoCache.decodeWater("{"))
    }
}
