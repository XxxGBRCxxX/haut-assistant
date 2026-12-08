package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「教务里的页面」那一页的说明文字纯逻辑单测。
 *
 * 钉的是：**五句说明各说各的事**（没登录 / 正在拉 / 还在等 / 没拿到 / 拿到了），
 * 以及**没拉过菜单时不许写「刚刚拉的」**。
 */
class JwMenuTextTest {

    @Test
    fun `五句说明各说各的事`() {
        val page = JwMenuText.pageNote()
        val noLogin = JwMenuText.emptyLoginNote()
        val loading = JwMenuText.loadingNote()
        val waiting = JwMenuText.waitingNote()
        val nothing = JwMenuText.emptyNote()
        assertTrue(page.isNotEmpty())
        assertTrue(noLogin.isNotEmpty())
        assertTrue(loading.isNotEmpty())
        assertTrue(waiting.isNotEmpty())
        assertTrue(nothing.isNotEmpty())
        assertTrue(page != noLogin && noLogin != loading && loading != waiting)
        assertTrue(waiting != nothing && nothing != page)
        assertTrue(page.contains("教务"))
        assertTrue(noLogin.contains("登录"))
    }

    @Test
    fun `没拉过菜单就不写拉取时间`() {
        assertEquals("", JwMenuText.fetchedNote(0L, 1_000L))
        assertEquals("", JwMenuText.fetchedNote(-1L, 1_000L))
    }

    @Test
    fun `拉过菜单就说清是什么时候拉的`() {
        val note = JwMenuText.fetchedNote(1_000_000L, 1_060_000L)
        assertTrue(note.contains("教务"))
        assertTrue(note.contains("拉的"))
    }
}
