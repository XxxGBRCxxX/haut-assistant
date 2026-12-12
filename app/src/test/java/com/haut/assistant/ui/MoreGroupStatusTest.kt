package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「校园」页分组头那枚状态字（2026-12-10 用户 m07802 第 4 条）。 */
class MoreGroupStatusTest {

    private val empty = MoreGroupStatus.Snapshot()

    @Test
    fun 脱敏只留前三位与后四位() {
        assertEquals("138****5801", MoreGroupStatus.maskTail("13800138005"))
        assertEquals("261****0612", MoreGroupStatus.maskTail("261070100612"))
    }

    @Test
    fun 短号只留后四位() {
        assertEquals("****", MoreGroupStatus.maskTail("1234"))
        assertEquals("123****5678", MoreGroupStatus.maskTail("12345678"))
        assertEquals("", MoreGroupStatus.maskTail("   "))
    }

    @Test
    fun 狐友是免登录不是未登录() {
        val b = MoreGroupStatus.badge(MoreGroupStatus.G_HUYOU, empty)!!
        assertEquals("免登录", b.text)
        assertTrue(b.ok)
        // 点了不该跳任何登录页：它本来就是匿名上报
        assertEquals(MoreGroupStatus.Action.NONE, b.action)
    }

    @Test
    fun 没账号时写未登录且能点去登录() {
        val xxt = MoreGroupStatus.badge(MoreGroupStatus.G_XXT, empty)!!
        assertEquals("未登录", xxt.text)
        assertFalse(xxt.ok)
        assertEquals(MoreGroupStatus.Action.XXT, xxt.action)

        val jw = MoreGroupStatus.badge(MoreGroupStatus.G_JW, empty)!!
        assertEquals("未登录", jw.text)
        assertEquals(MoreGroupStatus.Action.UNIFIED_LOGIN, jw.action)
    }

    @Test
    fun 有账号时写已登录加脱敏号() {
        val s = MoreGroupStatus.Snapshot(
            loggedIn = true,
            xxt = "13800138005",
            sd = "13800138006",
            wanxiao = "261070100612",
            pang = true
        )
        assertEquals("已登录 138****5801", MoreGroupStatus.badge(MoreGroupStatus.G_XXT, s)!!.text)
        assertEquals("已登录 139****9000", MoreGroupStatus.badge(MoreGroupStatus.G_SD, s)!!.text)
        assertEquals("已登录 261****0612", MoreGroupStatus.badge(MoreGroupStatus.G_WANXIAO, s)!!.text)
        assertEquals("已登录", MoreGroupStatus.badge(MoreGroupStatus.G_PANG, s)!!.text)
        assertEquals("已登录", MoreGroupStatus.badge(MoreGroupStatus.G_JW, s)!!.text)
        assertTrue(MoreGroupStatus.badge(MoreGroupStatus.G_PANG, s)!!.ok)
    }

    @Test
    fun 胖乖只看保险柜里有没有票() {
        assertFalse(MoreGroupStatus.badge(MoreGroupStatus.G_PANG, empty)!!.ok)
        assertTrue(MoreGroupStatus.badge(MoreGroupStatus.G_PANG, MoreGroupStatus.Snapshot(pang = true))!!.ok)
    }

    @Test
    fun 资讯与通用两组不画状态() {
        assertNull(MoreGroupStatus.badge(MoreGroupStatus.G_INFO, empty))
        assertNull(MoreGroupStatus.badge(MoreGroupStatus.G_COMMON, empty))
        assertNull(MoreGroupStatus.badge("没有这一组", empty))
    }

    @Test
    fun 账号两侧的空白不算账号() {
        val b = MoreGroupStatus.badge(MoreGroupStatus.G_XXT, MoreGroupStatus.Snapshot(xxt = "  "))
        assertEquals("未登录", b!!.text)
    }
}
