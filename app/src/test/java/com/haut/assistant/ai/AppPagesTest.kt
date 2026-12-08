package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「帮我打开 XX 页面」的对照表（2026-12-01 用户要求）。
 *
 * 钉住：校园跑/图书馆这些真能命中；最长关键词优先（`图书馆借阅` → 图书馆，不是借阅）；
 * 认不出的**不猜**。
 */
class AppPagesTest {

    @Test
    fun `校园跑与图书馆都能命中`() {
        assertEquals("schoolapps", AppPages.resolve("帮我打开自动校园跑页面")?.key)
        assertEquals("lib", AppPages.resolve("打开图书馆系统页面")?.key)
        assertEquals("lib", AppPages.resolve("我要借阅图书")?.key)
        assertEquals("timetable", AppPages.resolve("看一下课表")?.key)
        assertEquals("grades", AppPages.resolve("查成绩")?.key)
    }

    @Test
    fun `最长关键词优先`() {
        // 「图书馆借阅」里同时含「图书馆」与「借阅」，两个都在 lib 上，仍是 lib
        assertEquals("lib", AppPages.resolve("图书馆借阅")?.key)
        // 「抢课任务」要比「抢课」更长，但两者都在 grab 上 —— 换一组真正分属不同页的：
        assertEquals("grabtasks", AppPages.resolve("我的抢课任务")?.key)
    }

    @Test
    fun `认不出就回 null，不猜`() {
        assertNull(AppPages.resolve("今天过得怎么样"))
        // 「天气」命中新闻天气页 —— 这是有意的（问天气时也常顺带看新闻页），不是误判
        assertEquals("news", AppPages.resolve("今天天气不错")?.key)
        assertNull(AppPages.resolve(""))
        assertTrue(AppPages.catalog().contains("校园跑"))
    }
}
