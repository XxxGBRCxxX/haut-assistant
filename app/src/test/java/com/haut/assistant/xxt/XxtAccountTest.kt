package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学习通多账号的模型与派生规则（`xxt/XxtAccount.kt`）——2026-11-19。
 *
 * 核心要求：
 * 1. **同一账号的设备号必须每次都一样**（天天换手机比共用一台更可疑）；
 * 2. **不同账号的设备号必须不同**（共用一个会被看出「一台机器登了五个号」）。
 */
class XxtAccountTest {

    private fun e(uname: String, name: String = "", uid: String = "", at: Long = 0L) =
        XxtAccount.Entry(uname = uname, name = name, uid = uid, loginAt = at, deviceId = XxtAccount.deviceIdOf(uname))

    // ────────────────────────── 设备号 ──────────────────────────

    @Test
    fun `同一账号的设备号是稳定的`() {
        // 这条最要紧：每次登录都换设备，服务端会当成「不同手机」
        assertEquals(XxtAccount.deviceIdOf("13800000001"), XxtAccount.deviceIdOf("13800000001"))
    }

    @Test
    fun `不同账号的设备号不同`() {
        assertNotEquals(XxtAccount.deviceIdOf("13800000001"), XxtAccount.deviceIdOf("13800000002"))
    }

    @Test
    fun `设备号是 32 位小写十六进制`() {
        val d = XxtAccount.deviceIdOf("13800000001")
        assertEquals(32, d.length)
        assertTrue(d, d.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `首尾空格不影响设备号`() {
        assertEquals(XxtAccount.deviceIdOf("13800000001"), XxtAccount.deviceIdOf("  13800000001  "))
    }

    // ────────────────────────── 增删改 ──────────────────────────

    @Test
    fun `添加同名账号是覆盖不是重复`() {
        var list = listOf(e("13800000001", name = "张三"))
        list = XxtAccount.upsert(list, e("13800000001", name = "张三改"))
        assertEquals(1, list.size)
        assertEquals("张三改", list[0].name)
    }

    @Test
    fun `添加两个账号都在`() {
        var list = emptyList<XxtAccount.Entry>()
        list = XxtAccount.upsert(list, e("13800000001", name = "张三"))
        list = XxtAccount.upsert(list, e("13800000002", name = "李四"))
        assertEquals(2, list.size)
    }

    @Test
    fun `删除只删那一个`() {
        var list = emptyList<XxtAccount.Entry>()
        list = XxtAccount.upsert(list, e("13800000001", name = "张三"))
        list = XxtAccount.upsert(list, e("13800000002", name = "李四"))
        list = XxtAccount.remove(list, "13800000001")
        assertEquals(1, list.size)
        assertEquals("李四", list[0].name)
    }

    // ────────────────────────── 编解码 ──────────────────────────

    @Test
    fun `列表能原样读回来`() {
        val list = listOf(e("13800000001", name = "张三", uid = "u1", at = 100L), e("13800000002", name = "李四"))
        val back = XxtAccount.parseList(XxtAccount.encodeList(list))
        assertEquals(2, back.size)
        assertEquals("张三", back[0].name)
        assertEquals("u1", back[0].uid)
        assertEquals(100L, back[0].loginAt)
    }

    @Test
    fun `老数据没有设备号时现算一个`() {
        // 手写的/旧版本存的没有 "d" 字段 —— 要现算，而且与登录时算的一致
        val back = XxtAccount.parseList("""[{"u":"13800000001","n":"张三"}]""")
        assertEquals(1, back.size)
        assertEquals(XxtAccount.deviceIdOf("13800000001"), back[0].deviceId)
    }

    @Test
    fun `坏条目跳过，不影响其它条目`() {
        val back = XxtAccount.parseList("""[{"u":""},{"u":"13800000001"},{"n":"没登录名"}]""")
        assertEquals(1, back.size)
        assertEquals("13800000001", back[0].uname)
    }

    @Test
    fun `空文本回空表`() {
        assertEquals(0, XxtAccount.parseList("").size)
        assertEquals(0, XxtAccount.parseList("不是 JSON").size)
    }

    // ────────────────────────── 显示 ──────────────────────────

    @Test
    fun `手机号打码`() {
        assertEquals("138****0001", XxtAccount.maskPhone("13800000001"))
        assertEquals("123", XxtAccount.maskPhone("123"))
    }

    @Test
    fun `登录状态看 uid 与时间`() {
        assertTrue(e("13800000001", uid = "u1", at = 100L).loggedIn)
        assertTrue(!e("13800000001").loggedIn)
        assertTrue(!e("13800000001", uid = "u1", at = 0L).loggedIn)
    }

    @Test
    fun `结果那一句分成功与失败`() {
        assertEquals("张三 成功", XxtAccount.resultLine("张三", true))
        assertEquals("李四 没有这门课", XxtAccount.resultLine("李四", false, "没有这门课"))
        assertTrue(XxtAccount.resultLine("王五", false).contains("失败"))
    }

    // ────────────────────────── 哈希模样的人名 ──────────────────────────

    @Test
    fun `三十二位十六进制被认成哈希而不是人名`() {
        // 2026-11-19 截图里整屏都是这种：登录接口回的 name 是个内部标识
        assertTrue(looksLikeHash("da0883eb5260151ec69cf7d4dbe20d7aa884d31f775967b0bbb91b2c2250f423"))
    }

    @Test
    fun `正常姓名不是哈希`() {
        assertTrue(!looksLikeHash("张三"))
        assertTrue(!looksLikeHash("Zhang San"))
        assertTrue(!looksLikeHash("李四光"))
    }

    @Test
    fun `短十六进制串不当哈希`() {
        // 长度不足 24 一律不认 —— 免得把「abc123」这种正常用户名误判掉
        assertTrue(!looksLikeHash("abc123"))
        assertTrue(!looksLikeHash("deadbeef"))
    }

    @Test
    fun `哈希模样的名字在标签里显示成未命名`() {
        val e = XxtAccount.Entry(
            uname = "13800138001", name = "da0883eb5260151ec69cf7d4dbe20d7aa884d31f", loginAt = 1L
        )
        assertTrue(e.label, e.label.startsWith("未命名"))
        assertTrue(e.label, e.label.contains("5824"))
    }
}
