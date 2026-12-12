package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 账号 ↔ 设备 id 账本（`run/DeviceBook.kt`）。
 *
 * 2026-10-29 用户要求「每个账号配一台设备」：闪动按「账号 + 设备」记账，
 * `1532` 是账号一天能登录的手机台数上限，同一台设备在多个账号之间倒腾既容易撞它、也更容易被判脚本。
 * 这里只测纯逻辑（生成、编码、解析、优先顺序）；**不用真实账号、不联网**。
 */
class DeviceBookTest {

    @Test
    fun `同一账号永远算出同一个设备 id（可复现）`() {
        val a = DeviceBook.generate("13800138001")
        val b = DeviceBook.generate("13800138001")
        assertEquals(a, b)
        assertEquals(DeviceBook.LEN, a.length)
        assertTrue("不是小写十六进制：" + a, a.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `不同账号算出不同设备 id`() {
        val ids = listOf("13800138001", "13800138002", "13800138003", "13800138004")
            .map { DeviceBook.generate(it) }
        assertEquals("有重复的设备 id：" + ids, ids.size, ids.toSet().size)
    }

    @Test
    fun `空账号不生成（退回本机默认）`() {
        assertEquals("", DeviceBook.generate(""))
        assertEquals("", DeviceBook.generate("   "))
        assertEquals("", DeviceBook.deviceFor("", emptyMap()))
    }

    @Test
    fun `账号里的空格与横线不影响结果`() {
        val a = DeviceBook.generate("13800138001")
        assertEquals(a, DeviceBook.generate("150 3988 5824"))
        assertEquals(a, DeviceBook.generate("150-3988-5824"))
    }

    @Test
    fun `账本编解码往返一致`() {
        val book = DeviceBook.put(DeviceBook.put("", "13800138001", "aaaa1111aaaa1111aaaa1111aaaa1111"), "13800138002", "bbbb2222bbbb2222bbbb2222bbbb2222")
        val map = DeviceBook.parse(book)
        assertEquals(2, map.size)
        assertEquals("aaaa1111aaaa1111aaaa1111aaaa1111", map["13800138001"])
        assertEquals("bbbb2222bbbb2222bbbb2222bbbb2222", map["13800138002"])
    }

    @Test
    fun `解析会丢掉认不出的片段，不猜`() {
        val map = DeviceBook.parse("13800138001=aaaa;坏片段;=没有账号;13800138002=")
        assertEquals(1, map.size)
        assertEquals("aaaa", map["13800138001"])
    }

    @Test
    fun `手填的优先于自动生成`() {
        val custom = "cccc3333cccc3333cccc3333cccc3333"
        val book = DeviceBook.put("", "13800138001", custom)
        assertEquals(custom, DeviceBook.deviceFor("13800138001", DeviceBook.parse(book)))
        assertTrue(DeviceBook.isCustom(book, "13800138001"))
    }

    @Test
    fun `没填过的账号回落成自动生成，且不算自定义`() {
        val book = DeviceBook.put("", "13800138001", "aaaa1111aaaa1111aaaa1111aaaa1111")
        val other = DeviceBook.deviceFor("13800138002", DeviceBook.parse(book))
        assertEquals(DeviceBook.generate("13800138002"), other)
        assertFalse(DeviceBook.isCustom(book, "13800138002"))
    }

    @Test
    fun `清空某个账号的 id 会把它从账本里摘掉`() {
        val book = DeviceBook.put("", "13800138001", "aaaa1111aaaa1111aaaa1111aaaa1111")
        val cleared = DeviceBook.put(book, "13800138001", "")
        assertFalse(DeviceBook.isCustom(cleared, "13800138001"))
        assertEquals(DeviceBook.generate("13800138001"), DeviceBook.deviceFor("13800138001", DeviceBook.parse(cleared)))
    }

    @Test
    fun `编码输出稳定（同内容不同插入顺序，结果一样）`() {
        val m1 = linkedMapOf("13800138001" to "aaaa", "13800138002" to "bbbb")
        val m2 = linkedMapOf("13800138002" to "bbbb", "13800138001" to "aaaa")
        assertEquals(DeviceBook.encode(m1), DeviceBook.encode(m2))
    }

    @Test
    fun `looksValid 只认 32 位小写十六进制`() {
        assertTrue(DeviceBook.looksValid("0123456789abcdef0123456789abcdef"))
        assertFalse(DeviceBook.looksValid("0123456789ABCDEF0123456789ABCDEF"))
        assertFalse(DeviceBook.looksValid("0123456789abcdef"))
        assertFalse(DeviceBook.looksValid(""))
    }
}
