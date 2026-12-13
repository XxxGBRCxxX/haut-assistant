package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SchoolCookieStore] 的两条纯逻辑：合并与域名判定。
 *
 * 存储那半边要 Context，不在这里测；这两条最容易写错，也最容易悄悄出错
 * （同名 Cookie 并存 = 「刚登录完还是没权限」）。
 */
class SchoolCookieStoreTest {

    @Test
    fun mergeKeepsOrderAndLaterValueWins() {
        val out = SchoolCookieStore.merge("a=1; b=2", "b=3; c=4")
        assertEquals("a=1; b=3; c=4", out)
    }

    @Test
    fun mergeHandlesEmptySides() {
        assertEquals("a=1", SchoolCookieStore.merge("", "a=1"))
        assertEquals("a=1", SchoolCookieStore.merge("a=1", ""))
        assertEquals("", SchoolCookieStore.merge("", ""))
    }

    @Test
    fun mergeDropsGarbageParts() {
        // 没有等号的片段、空片段、`=x` 这种没名字的，都不该进结果
        assertEquals("a=1", SchoolCookieStore.merge("; junk; a=1; =x; b", ""))
    }

    @Test
    fun mergeTrimsSpaces() {
        assertEquals("a=1; b=2", SchoolCookieStore.merge(" a = 1 ", " b = 2 "))
    }

    @Test
    fun oursMatchesAtDotBoundaryOnly() {
        assertTrue(SchoolCookieStore.ours("xgxt.haut.edu.cn"))
        assertTrue(SchoolCookieStore.ours("haut.edu.cn"))
        assertFalse(SchoolCookieStore.ours("evil-haut.edu.cn"))
        assertFalse(SchoolCookieStore.ours("chaoxing.com"))
        assertFalse(SchoolCookieStore.ours(""))
    }
}
