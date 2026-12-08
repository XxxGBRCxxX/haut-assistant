package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.57.0：深链速查（D15）。 */
class DeepLinkPlanTest {

    @Test
    fun `常用应用能翻成深链`() {
        assertEquals("weixin://scanqrcode", DeepLinkPlan.resolve("微信扫一扫")!!.url)
        assertEquals("alipays://", DeepLinkPlan.resolve("支付宝")!!.url)
        assertTrue(DeepLinkPlan.resolve("哔哩哔哩")!!.url.startsWith("bilibili://"))
    }

    @Test
    fun `名字部分匹配也认`() {
        assertEquals("com.tencent.mm", DeepLinkPlan.resolve("微信")!!.pkg)
        assertEquals("com.taobao.taobao", DeepLinkPlan.resolve("淘宝").let { it!!.pkg })
    }

    @Test
    fun `认不出就回 null，不猜`() {
        assertNull(DeepLinkPlan.resolve(""))
        assertNull(DeepLinkPlan.resolve("某个不存在的应用"))
    }

    @Test
    fun `每个条目都有 scheme 与包名`() {
        for (l in DeepLinkPlan.all()) {
            assertTrue(l.app + " 缺 scheme", l.url.contains("://"))
            assertTrue(l.app + " 缺包名", l.pkg.isNotBlank())
        }
    }
}
