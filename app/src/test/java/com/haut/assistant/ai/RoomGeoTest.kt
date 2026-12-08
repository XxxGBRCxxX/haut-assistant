package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.41.0：教室 → 经纬度的小表（`xxt.signByRoom` 靠它签到）。
 *
 * 关键立场：**认不出就回 null，绝不编坐标** —— 编一个坐标签上去只会「不在签到范围」。
 */
class RoomGeoTest {

    @Test
    fun `存取往返`() {
        val list = listOf(
            RoomGeo.Spot("4136", 34.83012, 113.55031, "四号楼3层"),
            RoomGeo.Spot("B203", 34.82990, 113.54980)
        )
        val back = RoomGeo.decode(RoomGeo.encode(list))
        assertEquals(2, back.size)
        assertEquals("4136", back[0].room)
        assertEquals(34.83012, back[0].lat, 1e-9)
        assertEquals("四号楼3层", back[0].note)
    }

    @Test
    fun `坏行直接丢`() {
        val raw = "4136\u000134.83\u0001113.55\u0001ok\n" +
            "坏行没有分隔符\n" +
            "x\u0001abc\u0001113.5\n" +
            "y\u000199.0\u0001200.0\n" +
            "z\u000134.8\u0001113.5"
        val list = RoomGeo.decode(raw)
        assertEquals(2, list.size)
        assertTrue(list.any { it.room == "4136" })
        assertTrue(list.any { it.room == "z" })
    }

    @Test
    fun `同一间教室覆盖，不冒第二条`() {
        var list = emptyList<RoomGeo.Spot>()
        list = RoomGeo.upsert(list, RoomGeo.Spot("4136", 1.0, 2.0))
        list = RoomGeo.upsert(list, RoomGeo.Spot("4136", 3.0, 4.0))
        assertEquals(1, list.size)
        assertEquals(3.0, list[0].lat, 1e-9)
    }

    @Test
    fun `按教室号找：精确优先，其次包含`() {
        val list = listOf(
            RoomGeo.Spot("四号楼4136", 1.0, 1.0),
            RoomGeo.Spot("4136", 2.0, 2.0),
            RoomGeo.Spot("4101", 3.0, 3.0)
        )
        assertEquals(2.0, RoomGeo.find(list, "4136")!!.lat, 1e-9)
        assertEquals(1.0, RoomGeo.find(list, "四号楼")!!.lat, 1e-9)
        assertNull(RoomGeo.find(list, "9999"))
        assertNull(RoomGeo.find(list, ""))
    }

    @Test
    fun `空表回空，不抛`() {
        assertTrue(RoomGeo.decode("").isEmpty())
        assertNull(RoomGeo.find(emptyList(), "4136"))
    }

    @Test
    fun `一句话里带教室名也能命中`() {
        val list = listOf(RoomGeo.Spot("4136", 34.83, 113.55))
        // 用户可能说「4136教室」「高数4136」，find 按包含匹配
        assertEquals("4136", RoomGeo.find(list, "4136教室")!!.room)
    }

    @Test
    fun `最多记 60 间`() {
        var list = emptyList<RoomGeo.Spot>()
        for (i in 1..80) list = RoomGeo.upsert(list, RoomGeo.Spot("R" + i, 34.0, 113.0))
        assertEquals(RoomGeo.MAX, list.size)
        // 保留的是最近的 60 间
        assertTrue(list.last().room == "R80")
        assertTrue(list.none { it.room == "R1" })
    }

    @Test
    fun `给人看的一行含教室与坐标`() {
        val line = RoomGeo.Spot("4136", 34.83012, 113.55031, "四号楼").line
        assertTrue(line.contains("4136"))
        assertTrue(line.contains("34.83012"))
        assertTrue(line.contains("四号楼"))
    }
}
