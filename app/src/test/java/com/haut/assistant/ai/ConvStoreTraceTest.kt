package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 对话记录的第 4 段（执行轨迹）编解码（2026-12-01：思考记录要跟着消息一起存）。
 *
 * 两条硬要求：**老数据（只有 3 段）照旧能读**；轨迹里的换行/分隔符不许把记录切坏。
 */
class ConvStoreTraceTest {

    @Test
    fun `带轨迹的往返`() {
        val list = listOf(
            ConvStore.Msg("c1", "你", "把 mp3 移进 音频/", ""),
            ConvStore.Msg("c1", "AI", "已移动 3 个", "TOOL|file.mkdir|音频文件夹\u0003RESULT|已新建")
        )
        val back = ConvStore.decode(ConvStore.encode(list))
        assertEquals(2, back.size)
        assertEquals("", back[0].trace)
        assertEquals("TOOL|file.mkdir|音频文件夹\u0003RESULT|已新建", back[1].trace)
        assertEquals("已移动 3 个", back[1].text)
    }

    @Test
    fun `老数据只有三段也能读`() {
        val old = "c0\u0001你\u0001你好"
        val back = ConvStore.decode(old)
        assertEquals(1, back.size)
        assertEquals("你好", back[0].text)
        assertEquals("", back[0].trace)
    }

    @Test
    fun `正文里的换行会被转义，不会把一条消息切成两条`() {
        val list = listOf(ConvStore.Msg("c", "AI", "第一行\n第二行"))
        val back = ConvStore.decode(ConvStore.encode(list))
        assertEquals(1, back.size)
        assertTrue(back[0].text.contains("第一行"))
        assertTrue(back[0].text.contains("第二行"))
    }
}
