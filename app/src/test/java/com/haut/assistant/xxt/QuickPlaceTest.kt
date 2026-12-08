package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快捷定位点（2026-11-08 用户要求：保存 / 记录当前 / 修改 / 备注）。
 * 纯逻辑，不碰真机 GPS。
 */
class QuickPlaceTest {

    private fun p(id: String, label: String, lat: String, lng: String, note: String = "", at: Long = 0L) =
        QuickPlace(id = id, label = label, lat = lat, lng = lng, note = note, createdAt = at)

    @Test
    fun `坐标按六位小数从定位结果生成`() {
        val q = QuickPlaces.fromLocation("a", "图书馆", 34.8300123456, 113.5499876543, "东门进去右转", 1000L)
        assertEquals("34.830012", q.lat)
        assertEquals("113.549988", q.lng)
        assertEquals("图书馆", q.label)
        assertEquals("东门进去右转", q.note)
        assertEquals(1000L, q.createdAt)
    }

    @Test
    fun `列表第二行是坐标加备注`() {
        val q = p("a", "图书馆", "34.8300", "113.5500", "东门")
        assertEquals("34.8300, 113.5500 · 东门", q.subtitle)
        val q2 = p("b", "教学楼", "34.8001", "113.5602")
        assertEquals("34.8001, 113.5602", q2.subtitle)
    }

    @Test
    fun `存下来再读回来一模一样`() {
        val list = listOf(
            p("a", "图书馆", "34.8300", "113.5500", "东门", 2L),
            p("b", "教学楼", "34.8001", "113.5602", "", 1L)
        )
        val back = QuickPlaces.parse(QuickPlaces.encode(list))
        assertEquals(2, back.size)
        assertEquals("图书馆", back[0].label)
        assertEquals("东门", back[0].note)
        assertEquals("34.8001", back[1].lat)
    }

    @Test
    fun `读回来按记录时刻倒序，最近的在最上面`() {
        val list = listOf(p("old", "旧的", "34.1", "113.1", at = 10L), p("new", "新的", "34.2", "113.2", at = 99L))
        val back = QuickPlaces.parse(QuickPlaces.encode(list))
        assertEquals("新的", back.first().label)
    }

    @Test
    fun `坐标不像坐标的条目整条丢掉`() {
        val bad = """[
            {"id":"a","label":"正常","lat":"34.83","lng":"113.55"},
            {"id":"b","label":"零坐标","lat":"0","lng":"0"},
            {"id":"c","label":"越界","lat":"95","lng":"113"},
            {"id":"d","label":"不是数字","lat":"abc","lng":"113"}
        ]"""
        val list = QuickPlaces.parse(bad)
        assertEquals(1, list.size)
        assertEquals("正常", list[0].label)
    }

    @Test
    fun `同名加序号，不产生两个一样的名字`() {
        val list = listOf(p("a", "图书馆", "34.1", "113.1"))
        assertEquals("图书馆 (2)", QuickPlaces.uniqueLabel(list, "图书馆"))
        assertEquals("教学楼", QuickPlaces.uniqueLabel(list, "教学楼"))
        assertEquals("未命名地点", QuickPlaces.uniqueLabel(emptyList(), "  "))
    }

    @Test
    fun `修改就是同 id 覆盖，不会多出一条`() {
        val list = listOf(p("a", "图书馆", "34.8300", "113.5500", "东门"))
        val next = QuickPlaces.upsert(list, p("a", "图书馆（新）", "34.8310", "113.5510", "改过的备注"))
        assertEquals(1, next.size)
        assertEquals("改过的备注", next[0].note)
        assertEquals("34.8310", next[0].lat)
    }

    @Test
    fun `删掉一条只删那一条`() {
        val list = listOf(p("a", "甲", "34.1", "113.1"), p("b", "乙", "34.2", "113.2"))
        val next = QuickPlaces.remove(list, "a")
        assertEquals(1, next.size)
        assertEquals("乙", next[0].label)
        assertNull(QuickPlaces.find(next, "a"))
    }

    @Test
    fun `最多存三十个，超出丢最旧的`() {
        var list = emptyList<QuickPlace>()
        for (i in 1..35) {
            list = QuickPlaces.upsert(list, p("p$i", "点$i", "34.1", "113.1", at = i.toLong()))
        }
        assertEquals(QuickPlaces.MAX, list.size)
        assertTrue("最旧的没被丢掉", list.none { it.label == "点1" })
        assertTrue("最新的被丢了", list.any { it.label == "点35" })
    }

    @Test
    fun `手输坐标的校验`() {
        assertTrue(QuickPlaces.valid("34.8300", "113.5500"))
        assertTrue(!QuickPlaces.valid("0", "0"))
        assertTrue(!QuickPlaces.valid("95", "113"))
        assertTrue(!QuickPlaces.valid("abc", "113"))
        assertEquals("经纬度都要填", QuickPlaces.problem("", "113.5"))
        assertEquals("0, 0 是「没定位到」的值，不能拿去签到", QuickPlaces.problem("0", "0"))
        assertTrue(QuickPlaces.problem("34.8300", "113.5500").isEmpty())
    }

    @Test
    fun `坏 json 不崩，回空表`() {
        assertEquals(0, QuickPlaces.parse("{不是数组").size)
        assertEquals(0, QuickPlaces.parse("").size)
    }
}
