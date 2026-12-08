package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提交快照（`run/SubmitSnapshot.kt`）—— 为了「用日志里真实的请求再模拟一次」。
 *
 * 网络日志页翻不动几百点的 pois，也复制不出来；没有完整 body 就没法在电脑上逐字节重放。
 * 这个类只负责攒 body 与渲染成可读文本，落盘由界面层做。
 */
class SubmitSnapshotTest {

    @Test
    fun `同一阶段只留第一条（pois 会分十几批）`() {
        val s = SubmitSnapshot()
        s.add("pois", "{\"a\":1}")
        s.add("pois", "{\"a\":2}")
        s.add("steps", "{\"b\":1}")
        assertEquals(2, s.steps().size)
        assertEquals("{\"a\":1}", s.steps().first { it.name == "pois" }.body)
    }

    @Test
    fun `渲染出来的文本包含记录号与每个阶段`() {
        val s = SubmitSnapshot()
        s.add("pois", "{\"lat\":34.8}")
        s.add("finish", "{\"distance\":\"2005\"}")
        val text = s.render("26102800000000001", "最后一步完赛失败")
        assertTrue(text.contains("runRecordCode=26102800000000001"))
        assertTrue(text.contains("note=最后一步完赛失败"))
        assertTrue(text.contains("--- pois ---"))
        assertTrue(text.contains("--- finish ---"))
        assertTrue(text.contains("{\"lat\":34.8}"))
    }

    @Test
    fun `超长 body 会被截断，不会把文件撑爆`() {
        val s = SubmitSnapshot()
        s.add("pois", "x".repeat(SubmitSnapshot.MAX_BODY_CHARS + 5000))
        assertEquals(SubmitSnapshot.MAX_BODY_CHARS, s.steps().first().body.length)
    }

    @Test
    fun `空快照渲染也安全`() {
        val s = SubmitSnapshot()
        assertTrue(s.isEmpty())
        val text = s.render("")
        assertFalse(text.contains("---"))
        assertTrue(text.startsWith("runRecordCode="))
    }

    @Test
    fun `阶段顺序按加入顺序（与提交顺序一致）`() {
        val s = SubmitSnapshot()
        for (n in listOf("pois", "steps", "pace", "stride", "passPoint", "finish")) s.add(n, "{}")
        assertEquals(
            listOf("pois", "steps", "pace", "stride", "passPoint", "finish"),
            s.steps().map { it.name }
        )
    }
}
