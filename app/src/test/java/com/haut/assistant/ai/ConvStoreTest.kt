package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 对话存储与搜索（2026-11-30）。 */
class ConvStoreTest {

    private fun m(c: String, w: String, t: String) = ConvStore.Msg(c, w, t)

    @Test
    fun `编解码往返含换行`() {
        val list = listOf(m("c1", "你", "第一行\n第二行"), m("c1", "AI", "回答"))
        val back = ConvStore.decode(ConvStore.encode(list))
        assertEquals(2, back.size)
        assertTrue(back[0].text.contains("第二行"))
    }

    @Test
    fun `坏行跳过`() {
        assertEquals(1, ConvStore.decode("bad\nc1\u0001你\u0001ok").size)
    }

    @Test
    fun `超过上限丢最旧`() {
        var list = emptyList<ConvStore.Msg>()
        for (i in 1..5) list = ConvStore.add(list, m("c1", "你", "t$i"), max = 3)
        assertEquals(3, list.size)
        assertEquals("t5", list.last().text)
    }

    @Test
    fun `搜索不分大小写`() {
        val list = listOf(m("c1", "你", "我的 GPA 是多少"), m("c1", "AI", "3.42"))
        assertEquals(1, ConvStore.search(list, "gpa").size)
    }

    @Test
    fun `指定会话只搜那一个`() {
        val list = listOf(m("c1", "你", "课表"), m("c2", "你", "课表在哪"))
        assertEquals(1, ConvStore.search(list, "课表", "c2").size)
        assertEquals(2, ConvStore.search(list, "课表").size)
    }

    @Test
    fun `结果新的在前`() {
        val list = listOf(m("c1", "你", "a"), m("c1", "你", "b"), m("c1", "你", "ab"))
        val hits = ConvStore.search(list, "b")
        assertEquals(2, hits.size)
        assertEquals("ab", hits[0].text)
    }

    @Test
    fun `空查询不返回全部`() {
        val list = listOf(m("c1", "你", "x"))
        assertTrue(ConvStore.search(list, "  ").isEmpty())
    }

    @Test
    fun `摘要数清会话与条数`() {
        val list = listOf(m("c1", "你", "课表"), m("c2", "你", "课表"), m("c2", "你", "课表2"))
        val hits = ConvStore.search(list, "课表")
        val s = ConvStore.summary(hits)
        assertTrue(s, s.contains("2 个会话"))
        assertTrue(s, s.contains("3 条"))
    }
}
