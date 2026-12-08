package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 常用电话（2026-11-30）。
 *
 * 最要紧的一条：**校内号码不许内置**。这三条测试就是守着这条 ——
 * 编一个打不通的号比没有更糟（半夜找校医院会害人）。
 */
class CampusPhoneTest {

    @Test
    fun `只内置全国通用号`() {
        val presets = CampusPhone.all().filter { it.preset.isNotBlank() }
        // 只有 110 / 119 / 120 可以预置
        assertEquals(3, presets.size)
        assertTrue(presets.all { CampusPhone.dialable(it.preset).length == 3 })
    }

    @Test
    fun `校内号码全部留空`() {
        val school = CampusPhone.SCHOOL.items
        assertTrue(school.isNotEmpty())
        assertTrue("校内槽不许预置号码：" + school.filter { it.preset.isNotBlank() }, school.all { it.preset.isBlank() })
    }

    @Test
    fun `没填时拨号号为空`() {
        assertEquals("", CampusPhone.numberFor("jwc", emptyMap()))
        assertFalse(CampusPhone.filled("jwc", emptyMap()))
    }

    @Test
    fun `填了就能拨`() {
        val saved = mapOf("jwc" to "0371-12345678")
        assertEquals("0371-12345678", CampusPhone.numberFor("jwc", saved))
        assertTrue(CampusPhone.filled("jwc", saved))
    }

    @Test
    fun `预置号直接可用`() {
        assertTrue(CampusPhone.filled("fire", emptyMap()))
        assertEquals("119", CampusPhone.numberFor("fire", emptyMap()))
    }

    @Test
    fun `填的号优先于预置`() {
        // 极端情况：给火警槽填了别的号（用户自己的选择），要按他填的来
        val saved = mapOf("fire" to "12345")
        assertEquals("12345", CampusPhone.numberFor("fire", saved))
    }

    @Test
    fun `拨号串只留能拨的字符`() {
        assertEquals("0371-1234", CampusPhone.dialable("0371-1234"))
        assertEquals("119", CampusPhone.dialable(" 119 "))
        assertEquals("", CampusPhone.dialable("打这个"))
    }

    @Test
    fun `号码合法性判定`() {
        assertTrue(CampusPhone.looksValid("119"))
        assertTrue(CampusPhone.looksValid("0371-67756110"))
        assertFalse(CampusPhone.looksValid("12"))
        assertFalse(CampusPhone.looksValid("打学校"))
        assertFalse(CampusPhone.looksValid(""))
    }

    @Test
    fun `存与取往返`() {
        val map = mapOf("jwc" to "0371-1111", "dorm" to "0371-2222")
        val text = CampusPhone.encode(map)
        val back = CampusPhone.decode(text)
        assertEquals(2, back.size)
        assertEquals("0371-2222", back["dorm"])
    }

    @Test
    fun `坏段跳过`() {
        val back = CampusPhone.decode("bad;=x;jwc=0371-1")
        assertEquals(1, back.size)
    }

    @Test
    fun `两条紧急号在最前面`() {
        assertEquals("紧急（全国通用）", CampusPhone.GROUPS[0].title)
    }

    @Test
    fun `搜索能按用途找`() {
        assertTrue(CampusPhone.search("宿舍").any { it.key == "dorm" })
        assertTrue(CampusPhone.search("").isEmpty())
    }

    @Test
    fun `说明里点明不内置校内号码`() {
        assertTrue(CampusPhone.NOTE.contains("不内置"))
    }
}
