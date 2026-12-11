package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 二维码 enc 的短期缓存：全班同一张码，别让每个人各扫一遍。
 *
 * 这组用例钉住三件事：**有效期、空值不缓存、过期即当没有**。
 */
class EncCacheTest {

    @Test
    fun `存了就能取回来`() {
        EncCache.clear()
        EncCache.put("a1", "enc-123", now = 1_000L)
        assertEquals("enc-123", EncCache.get("a1", now = 1_500L))
    }

    @Test
    fun `超过两分钟就取不到了`() {
        EncCache.clear()
        EncCache.put("a1", "enc-123", now = 1_000L)
        assertEquals("", EncCache.get("a1", now = 1_000L + EncCache.TTL_MS + 1))
        assertEquals(0, EncCache.size())
    }

    @Test
    fun `刚好两分钟还算有效`() {
        EncCache.clear()
        EncCache.put("a1", "enc-123", now = 1_000L)
        assertEquals("enc-123", EncCache.get("a1", now = 1_000L + EncCache.TTL_MS))
    }

    @Test
    fun `空 enc 不缓存`() {
        EncCache.clear()
        EncCache.put("a1", "   ", now = 1_000L)
        assertEquals(0, EncCache.size())
        assertEquals("", EncCache.get("a1", now = 1_000L))
    }

    @Test
    fun `不同活动各存各的`() {
        EncCache.clear()
        EncCache.put("a1", "e1", now = 0L)
        EncCache.put("a2", "e2", now = 0L)
        assertEquals("e1", EncCache.get("a1", now = 10L))
        assertEquals("e2", EncCache.get("a2", now = 10L))
    }

    @Test
    fun `剩余有效期算得对`() {
        EncCache.clear()
        EncCache.put("a1", "e1", now = 1_000L)
        assertEquals(EncCache.TTL_MS - 500L, EncCache.ttlOf("a1", now = 1_500L))
        assertTrue(EncCache.ttlOf("nope", now = 1_500L) == 0L)
    }
}
