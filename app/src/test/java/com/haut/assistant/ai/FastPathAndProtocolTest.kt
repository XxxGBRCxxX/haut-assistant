package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-03 这批的三块纯逻辑：
 * - HTML 实体先解码再删标签（图 1/2 里 `&lt;div` 又冒出来的根因）；
 * - 「今天/明天有啥课」走本地快答；
 * - `parent_message_id` 按抓包带上一轮的 message_id。
 */
class FastPathAndProtocolTest {

    @Test
    fun `实体编码的标签也要清掉`() {
        val raw = "正文一段&lt;div style=&quot;color:red&quot;&gt;后面"
        val out = HtmlClean.clean(raw)
        assertFalse(out, out.contains("<div"))
        assertFalse(out, out.contains("&lt;"))
        assertFalse(out, out.contains("style"))
        assertTrue(out, out.contains("正文一段"))
    }

    @Test
    fun `实体解码后剩下的纯文字保留`() {
        assertEquals("a & b", HtmlClean.clean("a &amp; b"))
    }

    @Test
    fun `今天有啥课命中本地快答`() {
        val s = Skills.match("今天有啥课")
        assertEquals("dayplan_today", s?.key)
        assertEquals("app.dayplan", s?.tool)
        assertTrue(s!!.args.contains("today"))
    }

    @Test
    fun `明天有啥课走明天那一支`() {
        val s = Skills.match("明天有啥课")
        assertEquals("dayplan_tomorrow", s?.key)
        assertTrue(s!!.args.contains("tomorrow"))
    }

    @Test
    fun `具体问法优先于笼统的课表`() {
        // 「今天有什么课」里有「什么课」，但更具体的 dayplan 必须赢
        assertEquals("dayplan_today", Skills.match("今天有什么课")?.key)
        assertEquals("timetable", Skills.match("这学期课表")?.key)
    }

    @Test
    fun `parent_message_id 带上上一轮`() {
        val withParent = AiText.chatBody("你好", "c1", parentMessageId = "m-1")
        assertTrue(withParent, withParent.contains("\"parent_message_id\":\"m-1\""))
        val newConv = AiText.chatBody("你好", "")
        assertTrue(newConv, newConv.contains("\"parent_message_id\":null"))
    }

    @Test
    fun `空的 parent 不写成空字符串`() {
        val b = AiText.chatBody("hi", "c1", parentMessageId = "  ")
        assertTrue(b, b.contains("\"parent_message_id\":null"))
        assertFalse(b, b.contains("\"parent_message_id\":\"\""))
    }
}
