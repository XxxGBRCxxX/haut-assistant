package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置页那一行「到底查没查」的文案。
 *
 * 盯住的核心只有一件事：**「没查」不许被说成「没有新考试」**。
 * 三种没查的原因（关着 / 没登录 / 还没跑过）各自要说各自的实话，也不能互相冒充。
 */
class SettingsTextTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `关掉时说的是关着的`() {
        assertEquals(
            SettingsText.OFF,
            SettingsText.examCheckNote(notify = false, checkedAt = now - 60_000L, loggedIn = true, now = now)
        )
    }

    @Test
    fun `还没登录时说还没登录`() {
        assertEquals(
            SettingsText.NO_ACCOUNT,
            SettingsText.examCheckNote(notify = true, checkedAt = 0L, loggedIn = false, now = now)
        )
    }

    @Test
    fun `登录了但没跑过第一轮时说还没检查过`() {
        assertEquals(
            SettingsText.NEVER,
            SettingsText.examCheckNote(notify = true, checkedAt = 0L, loggedIn = true, now = now)
        )
    }

    @Test
    fun `查过之后说清最近一次是什么时候`() {
        val text = SettingsText.examCheckNote(
            notify = true,
            checkedAt = now - 90L * 60_000L,
            loggedIn = true,
            now = now
        )
        assertTrue("查过之后要说「最近一次检查」：$text", text.startsWith("最近一次检查："))
        assertTrue("90 分钟前要说成小时：$text", text.contains("1 小时前"))
    }

    @Test
    fun `关着 开着但没登录 与 登录了没跑过 各有各的说法`() {
        val off = SettingsText.examCheckNote(false, 0L, false, now)
        val noAccount = SettingsText.examCheckNote(true, 0L, false, now)
        val never = SettingsText.examCheckNote(true, 0L, true, now)
        assertNotEquals(off, noAccount)
        assertNotEquals(off, never)
        assertNotEquals(noAccount, never)
    }

    @Test
    fun `不许把没查说成没有新考试`() {
        val texts = listOf(
            SettingsText.OFF,
            SettingsText.NO_ACCOUNT,
            SettingsText.NEVER,
            SettingsText.examCheckNote(true, now - 60_000L, true, now)
        )
        for (t in texts) {
            assertTrue("这一行只说自己查没查，不许下「没有新考试」的结论：$t", !t.contains("没有新"))
            assertTrue("这一行不该出现半角双引号：$t", !t.contains('"'))
        }
    }
}
