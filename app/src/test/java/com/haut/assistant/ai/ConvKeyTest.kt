package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **会话 key 的判定与上文块**（2026-12-04）。
 *
 * 这两件事是一条链：key 判错 ⇒ 服务端认不出会话 ⇒ 上下文丢；所以「本机 key 不发出去」
 * 与「本机 key 时补一段上文」必须同时成立，这里各钉几条。
 */
class ConvKeyTest {

    @Test
    fun `服务端给的uuid认成真id`() {
        // 学校 Dify 的 conversation_id 就是不带横线的 32 位十六进制
        assertTrue(ConvKey.isServerId("2ab9e4d3f5c1476b8e0a1d2c3b4e5f60"))
        assertTrue(ConvKey.isServerId("2ab9e4d3-f5c1-476b-8e0a-1d2c3b4e5f60"))
    }

    @Test
    fun `本机编的key不许当会话id`() {
        assertEquals("", ConvKey.serverIdFor(""))
        assertEquals("", ConvKey.serverIdFor("fork-1733300000000"))
        // 大小写混着的也能认出是十六进制
        assertEquals("2AB9E4D3F5C1476B", ConvKey.serverIdFor(" 2AB9E4D3F5C1476B "))
    }

    @Test
    fun `太短或带别的字符一律当本机key`() {
        assertFalse(ConvKey.isServerId("abc123"))
        assertFalse(ConvKey.isServerId("2ab9e4d3f5c1476b8e0a1d2c3b4e5f60z"))
        assertFalse(ConvKey.isServerId("fork-2ab9e4d3f5c1476b"))
        assertTrue(ConvKey.isLocal("fork-1"))
    }

    @Test
    fun `分叉key撞了就换后缀`() {
        val now = 1733300000000L
        assertEquals("fork-1733300000000", ConvKey.fork(now))
        assertEquals("fork-1733300000000-2", ConvKey.fork(now, setOf("fork-1733300000000")))
        assertEquals(
            "fork-1733300000000-3",
            ConvKey.fork(now, setOf("fork-1733300000000", "fork-1733300000000-2"))
        )
    }

    @Test
    fun `上文块把前几轮压成一段并截短`() {
        val turns = listOf(
            "你" to "帮我看看今天有啥课",
            "AI" to "今天（周四）一共 1 节：高等数学B（一）08:30 到 10:05，莲4-136。"
        )
        val block = AiText.contextBlock(turns)
        assertTrue(block.startsWith("【上文（本机记录，供你接着聊）】"))
        assertTrue(block.contains("用户：帮我看看今天有啥课"))
        assertTrue(block.contains("助手：今天（周四）一共 1 节"))
        assertTrue(block.endsWith("【上文到此；下面这句是用户现在问的】"))
    }

    @Test
    fun `只有一条消息时不带上文`() {
        // 新会话第一句：没有「前文」可带，带了只会白烧 token
        assertEquals("", AiText.contextBlock(listOf("你" to "你好")))
        assertEquals("", AiText.contextBlock(emptyList()))
    }

    @Test
    fun `太长的旧消息被截到两百字`() {
        val long = "啊".repeat(500)
        val block = AiText.contextBlock(listOf("你" to long, "AI" to "好的"), maxChars = 100_000)
        assertTrue(block.contains("…"))
        assertFalse(block.contains("啊".repeat(201)))
    }

    @Test
    fun `上文块有字符上限`() {
        val turns = (1..20).map { "你" to "第" + it + "条：" + "内容".repeat(80) }
        val block = AiText.contextBlock(turns, maxChars = 300)
        assertTrue("实际长度=" + block.length, block.length < 800)
    }
}
