package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 多会话（2026-11-30）：标题生成、往返、去重、上限、改名与删除。 */
class ConversationsTest {

    private fun item(id: String, t: String, at: Long) = Conversations.Item(id, t, at)

    @Test
    fun `标题取第一行前十六字`() {
        assertEquals("帮我看看这周有什么课", Conversations.titleOf("帮我看看这周有什么课"))
        assertEquals("多行只取第一行", Conversations.titleOf("多行只取第一行\n第二行"))
        assertTrue(Conversations.titleOf("一二三四五六七八九十一二三四五六七八").endsWith("…"))
    }

    @Test
    fun `空白标题显示未命名`() {
        assertEquals("未命名", item("c1", "  ", 1L).display)
    }

    @Test
    fun `编解码往返`() {
        val list = listOf(item("c1", "课表", 200L), item("c2", "成绩", 100L))
        val back = Conversations.parse(Conversations.encode(list))
        assertEquals(2, back.size)
        assertEquals("c1", back[0].id)      // 按时间倒序
        assertEquals("成绩", back[1].title)
    }

    @Test
    fun `坏行进不去`() {
        assertTrue(Conversations.parse("bad\n\n").isEmpty())
        assertTrue(Conversations.parse("c1\u0001标题\u0001不是数字").isEmpty())
    }

    @Test
    fun `同 id 更新并提到最前`() {
        var list = listOf(item("c1", "旧", 100L), item("c2", "别的", 50L))
        list = Conversations.upsert(list, item("c1", "新", 300L))
        assertEquals(2, list.size)
        assertEquals("新", list[0].title)
        assertEquals(300L, list[0].atMs)
    }

    @Test
    fun `超过上限丢最旧`() {
        var list = emptyList<Conversations.Item>()
        for (i in 1..5) list = Conversations.upsert(list, item("c$i", "t$i", i.toLong()), max = 3)
        assertEquals(3, list.size)
        assertEquals("c5", list[0].id)
        assertTrue(list.none { it.id == "c1" })
    }

    @Test
    fun `改名与删除`() {
        val a = item("c1", "旧名", 100L)
        val b = item("c2", "别的", 50L)
        var list = listOf(a, b)
        list = Conversations.rename(list, a, "新名")
        assertEquals("新名", list.first { it.id == "c1" }.title)
        list = Conversations.remove(list, a)
        assertEquals(1, list.size)
        assertEquals("c2", list[0].id)
    }

    @Test
    fun `删掉不存在的会话不炸`() {
        val list = listOf(item("c1", "a", 1L))
        assertEquals(1, Conversations.remove(list, item("cX", "x", 9L)).size)
    }
}
