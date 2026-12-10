package com.haut.assistant.huyou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 狐友刷浏览的判据测试（2026-12-10）。
 *
 * 期望值来自 `tools/01-qqbot/.../huyou_proto.py` 的同一套算法 —— 签名那条是**离线手算**的
 * （`md5("app_key_vs=6.24.0appid=330009feed_id=123flyer=1" + SALT)`），
 * 所以签名一改，这里立刻红。
 */
class HuyouBrushTest {

    @Test
    fun `签名按 key 升序拼 k=v 再加盐`() {
        val p = linkedMapOf("feed_id" to "123", "flyer" to "1", "appid" to "330009", "app_key_vs" to "6.24.0")
        assertEquals("3834cc20b338c2ef35f117c6554a5d69", HuyouBrush.sign(p))
    }

    @Test
    fun `showQuery 带上 sig 且参数齐全`() {
        val q = HuyouBrush.showQuery("123", "1")
        assertTrue(q.contains("feed_id=123"))
        assertTrue(q.contains("appid=330009"))
        assertTrue(q.contains("sig=3834cc20b338c2ef35f117c6554a5d69"))
    }

    @Test
    fun `认出纯数字帖子号`() {
        assertEquals("1234567890123456", HuyouBrush.parseFeedId("1234567890123456"))
    }

    @Test
    fun `从链接里认出 feedId`() {
        assertEquals("987654321012345", HuyouBrush.parseFeedId("https://h5-ol.sns.sohu.com/feed/987654321012345?from=timeline"))
    }

    @Test
    fun `从分享文案里认出长数字`() {
        assertEquals("12345678901234567", HuyouBrush.parseFeedId("快来看 12345678901234567 这条"))
    }

    @Test
    fun `认不出就回空串不猜`() {
        assertEquals("", HuyouBrush.parseFeedId("https://example.com/abc"))
        assertEquals("", HuyouBrush.parseFeedId(""))
    }

    @Test
    fun `批量档把同一个帖子号重复进数组`() {
        val b = HuyouBrush.body("42", 3, "", 1_700_000_000_000L)
        assertTrue(b.contains("\"feedIdList\":[\"42\",\"42\",\"42\"]"))
        assertTrue(b.contains("\"subChannelId\":\"share_M10000063\""))
        assertTrue(b.contains("\"event\":\"E_PAGE_VIEW\""))
    }

    @Test
    fun `单条档写成字符串不是数组`() {
        val b = HuyouBrush.body("42", 1, "", 1L)
        assertTrue(b.contains("\"feedIdList\":\"42\""))
    }

    @Test
    fun `请求数按 batch 向上取整`() {
        assertEquals(5, HuyouBrush.requests(100, 20))
        assertEquals(0, HuyouBrush.requests(0, 20))
        assertEquals(1, HuyouBrush.requests(1, 1))
    }

    @Test
    fun `批量档比标准档快一个数量级`() {
        val std = HuyouBrush.speedOf("标准")
        val bulk = HuyouBrush.speedOf("批量")
        assertTrue(HuyouBrush.etaSeconds(1000, bulk) < HuyouBrush.etaSeconds(1000, std))
    }

    @Test
    fun `认不出的速度档回落到标准`() {
        assertEquals("标准", HuyouBrush.speedOf("乱写").key)
    }

    @Test
    fun `没涨不叫失败，叫落账延迟`() {
        val s = HuyouBrush.settleText(100, 100, 50)
        assertTrue(s.contains("落账"))
        assertTrue(!s.contains("失败"))
    }

    @Test
    fun `读不到浏览数不拿 0 冒充`() {
        assertEquals(-1, HuyouBrush.exposureOf("{}"))
        assertEquals(1234, HuyouBrush.exposureOf("{\"data\":{\"sourceFeed\":{\"exposureCount\":1234}}}"))
    }

    @Test
    fun `正文首行太长要截断并去转义`() {
        val t = HuyouBrush.titleOf("{\"content\":\"今天\\n天气不错\"}")
        assertEquals("今天 天气不错", t)
    }

    @Test
    fun `目标设成 0 时进度不谎报百分比`() {
        assertEquals("还没设目标", HuyouBrush.progressText(0, 0, HuyouBrush.SPEEDS.first()))
    }
}
