package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * `SelfieStore` 的纯逻辑：元数据的读写与那一行文案。
 *
 * 落盘那一半要真文件系统，这里有单测也测不到「写不进去」——所以在实现里
 * 写失败一律回 null，让界面如实提示，而不是假装存上了。
 */
class SelfieStoreTest {

    private fun shot(uname: String, at: Long, file: String) = SelfieStore.Shot(uname, at, file)

    @Test
    fun `编码再解析能原样回来`() {
        val list = listOf(shot("13800000000", 1733000000000L, "13800000000_1733000000000.jpg"))
        assertEquals(list, SelfieStore.parseMeta(SelfieStore.encodeMeta(list)))
    }

    @Test
    fun `坏行只丢那一行`() {
        val text = "13800000000\t1733\ta.jpg\n只有一段\n13800000001\t不是数字\tb.jpg\n13800000002\t1734\tc.jpg"
        val list = SelfieStore.parseMeta(text)
        assertEquals(2, list.size)
        assertEquals("a.jpg", list[0].file)
        assertEquals("c.jpg", list[1].file)
    }

    @Test
    fun `带斜杠或上跳的文件名一律不要`() {
        val text = "u\t1\t../etc/passwd\nu\t1\ta/b.jpg\nu\t1\tok.jpg"
        val list = SelfieStore.parseMeta(text)
        assertEquals(1, list.size)
        assertEquals("ok.jpg", list[0].file)
    }

    @Test
    fun `空文本不算坏数据`() {
        assertTrue(SelfieStore.parseMeta("").isEmpty())
        assertTrue(SelfieStore.parseMeta("\n\n").isEmpty())
    }

    @Test
    fun `账号名里的制表符不会把行拆坏`() {
        // 制表符是分隔符，写进去前换成空格；关键是不能把一行拆成两行、也不能丢这一条
        val text = SelfieStore.encodeMeta(listOf(shot("u\tv", 1L, "f.jpg")))
        val list = SelfieStore.parseMeta(text)
        assertEquals(1, list.size)
        assertEquals("u v", list[0].uname)
        assertEquals("f.jpg", list[0].file)
    }

    @Test
    fun `没自拍时那一行说还没拍`() {
        assertEquals("自拍：还没拍", SelfieStore.label(null))
    }

    @Test
    fun `有自拍时那一行是月日与时刻`() {
        val at = 1733000000000L
        val want = SimpleDateFormat("MM月dd日 HH:mm", Locale.ROOT).format(Date(at))
        assertEquals("自拍：" + want, SelfieStore.label(shot("u", at, "f.jpg")))
        assertNull(null)
    }
}
