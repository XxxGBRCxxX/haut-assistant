package com.haut.assistant.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 消息中心的纯逻辑（`notify/MessageFeed.kt`）。 */
class MessageFeedTest {

    private fun item(
        id: Long,
        title: String,
        at: Long = 1_000L,
        kind: MessageFeed.Kind = MessageFeed.Kind.RUN,
        target: String = "Run",
        body: String = ""
    ) = MessageFeed.Item(id, kind, at, title, body, false, target)

    @Test
    fun `新的在前`() {
        val a = item(1, "第一条")
        val b = item(2, "第二条")
        val list = MessageFeed.add(MessageFeed.add(emptyList(), a), b)
        assertEquals(listOf(2L, 1L), list.map { it.id })
    }

    @Test
    fun `十分钟内同类型同标题不新增_只刷新正文并保留已读`() {
        val old = item(1, "下载完成", at = 1_000L, body = "进度 40%").copy(read = true)
        val list = MessageFeed.add(listOf(old), old)
        val fresh = MessageFeed.add(list, item(2, "下载完成", at = 1_000L + 60_000L, body = "进度 90%"))
        assertEquals(1, fresh.size)
        assertEquals(1L, fresh[0].id)
        assertEquals("进度 90%", fresh[0].body)
        // 已经读过的，再来一条同样标题不该又变成未读
        assertTrue(fresh[0].read)
        // 时间也要刷新，否则界面上一直显示半小时前
        assertEquals(1_000L + 60_000L, fresh[0].at)
    }

    @Test
    fun `超过十分钟就是新的一条`() {
        val old = item(1, "电费快用完了", at = 0L)
        val late = item(2, "电费快用完了", at = MessageFeed.DEDUP_MS + 1)
        assertEquals(2, MessageFeed.add(listOf(old), late).size)
    }

    @Test
    fun `不同类型或不同目标不去重`() {
        val old = item(1, "已完成", kind = MessageFeed.Kind.RUN)
        val otherKind = item(2, "已完成", kind = MessageFeed.Kind.DOWNLOAD)
        val otherTarget = item(3, "已完成", kind = MessageFeed.Kind.RUN, target = "Xxt")
        assertEquals(2, MessageFeed.add(listOf(old), otherKind).size)
        assertEquals(2, MessageFeed.add(listOf(old), otherTarget).size)
    }

    @Test
    fun `最多留一百二十条_最旧的被挤掉`() {
        var list = emptyList<MessageFeed.Item>()
        for (i in 1..(MessageFeed.MAX + 5)) {
            list = MessageFeed.add(list, item(i.toLong(), "第 " + i + " 条", at = i.toLong() * 1_000_000L))
        }
        assertEquals(MessageFeed.MAX, list.size)
        assertEquals((MessageFeed.MAX + 5).toLong(), list.first().id)
    }

    @Test
    fun `编码解码往返不丢制表符与换行`() {
        val odd = item(
            7, "标题\t带制表符", at = 123L,
            target = "Run",
            body = "第一行\n第二行\\反斜杠\t结尾"
        )
        val back = MessageFeed.decode(MessageFeed.encode(listOf(odd)))
        assertEquals(1, back.size)
        assertEquals(odd.title, back[0].title)
        assertEquals(odd.body, back[0].body)
        assertEquals(odd, back[0])
    }

    @Test
    fun `坏行只丢那一行`() {
        val good = MessageFeed.encode(listOf(item(1, "好的")))
        val text = good + "\n不是七段\n\n" + "x\tbad\tnot-a-number\t0\t\t\t"
        val list = MessageFeed.decode(text)
        assertEquals(1, list.size)
        assertEquals("好的", list[0].title)
    }

    @Test
    fun `未知类型回落成系统`() {
        val raw = "9\tnope\t100\t0\t\t标题\t正文"
        assertEquals(MessageFeed.Kind.SYSTEM, MessageFeed.decode(raw)[0].kind)
    }

    @Test
    fun `角标零不显示_超过九十九写99加`() {
        assertEquals("", MessageFeed.badge(0))
        assertEquals("", MessageFeed.badge(-3))
        assertEquals("5", MessageFeed.badge(5))
        assertEquals("99", MessageFeed.badge(99))
        assertEquals("99+", MessageFeed.badge(100))
    }

    @Test
    fun `按类型数未读`() {
        val list = listOf(
            item(1, "a", kind = MessageFeed.Kind.RUN),
            item(2, "b", kind = MessageFeed.Kind.RUN).copy(read = true),
            item(3, "c", kind = MessageFeed.Kind.XXT)
        )
        assertEquals(2, MessageFeed.unread(list))
        assertEquals(1, MessageFeed.unreadOf(list, MessageFeed.Kind.RUN))
        assertEquals(1, MessageFeed.unreadOf(list, MessageFeed.Kind.XXT))
        assertEquals(2, MessageFeed.unreadOf(list, null))
        assertEquals(2, MessageFeed.filter(list, MessageFeed.Kind.RUN).size)
        assertEquals(3, MessageFeed.filter(list, null).size)
    }

    @Test
    fun `全部已读与删除单条`() {
        val list = listOf(item(1, "a"), item(2, "b"))
        assertEquals(0, MessageFeed.unread(MessageFeed.markAllRead(list)))
        assertEquals(listOf(2L), MessageFeed.remove(list, 1).map { it.id })
        assertEquals(1, MessageFeed.markRead(list, 1).count { it.read })
    }

    @Test
    fun `标题空时用正文首句_再不行用类型名`() {
        assertEquals("正文第一句", item(1, "", body = "正文第一句\n第二句").headline)
        assertEquals("系统", item(1, "", kind = MessageFeed.Kind.SYSTEM).headline)
    }

    @Test
    fun `系统通知那行不超过六十个字`() {
        val long = item(1, "标题".repeat(40), body = "正文".repeat(60))
        val line = MessageFeed.pushLine(long)
        assertTrue("太长：${line.length}", line.length <= 60)
        assertTrue(line.endsWith("…"))
        val short = MessageFeed.pushLine(item(1, "跑完了", body = "2.01 公里"))
        assertEquals("跑完了：2.01 公里", short)
    }

    @Test
    fun `每个筛选都有对应的空态话术`() {
        val texts = MessageFeed.Kind.entries.map { MessageFeed.emptyText(it) } + MessageFeed.emptyText(null)
        assertTrue(texts.all { it.isNotBlank() })
        assertEquals(texts.size, texts.toSet().size)
        assertFalse(MessageFeed.emptyText(null).contains("暂无"))
    }

    @Test
    fun `新 id 在同一毫秒内会避碰`() {
        val list = listOf(item(1_000L, "a"), item(1_001L, "b"))
        assertEquals(1_002L, MessageFeed.nextId(list, 1_000L))
        assertEquals(5_000L, MessageFeed.nextId(emptyList(), 5_000L))
    }
}
