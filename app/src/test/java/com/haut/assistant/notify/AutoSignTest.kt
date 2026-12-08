package com.haut.assistant.notify

import com.haut.assistant.net.api.XxtSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动签到的判定逻辑（`notify/AutoSign.kt`）与会话存档（`net/api/XxtSession.kt`）。
 *
 * 全部用固定输入钉住：不联网、不碰真机会话、不依赖当前时间。
 */
class AutoSignTest {

    private val now = 1_800_000_000_000L

    private fun session(savedAt: Long = now - 1000L) =
        XxtSession.Saved(header = "_uid=1; fid=42; uf=abc; _d=xyz", uid = "202026010129", fid = "42", savedAt = savedAt)

    // ────────────────────────── 判定 ──────────────────────────

    @Test
    fun `开关关着就不跑`() {
        assertEquals(
            AutoSign.Decision.SKIP_OFF,
            AutoSign.decide(enabled = false, session = session(), lastRunAt = 0, nowMs = now, hourOfDay = 10)
        )
    }

    @Test
    fun `没存过会话与会话过期是两种不同的跳过`() {
        assertEquals(
            AutoSign.Decision.SKIP_NO_SESSION,
            AutoSign.decide(true, null, 0, now, 10)
        )
        assertEquals(
            AutoSign.Decision.SKIP_SESSION_STALE,
            AutoSign.decide(true, session(savedAt = now - XxtSession.MAX_AGE_MS - 1), 0, now, 10)
        )
        // 两种的提示语必须不一样：一个让人去登录，一个是「超过七天」
        assertTrue(AutoSign.explain(AutoSign.Decision.SKIP_NO_SESSION).contains("登录"))
        assertTrue(AutoSign.explain(AutoSign.Decision.SKIP_SESSION_STALE).contains("七天"))
    }

    @Test
    fun `离上次不到一分钟就跳过`() {
        assertEquals(
            AutoSign.Decision.SKIP_TOO_SOON,
            AutoSign.decide(true, session(), lastRunAt = now - 30_000L, nowMs = now, hourOfDay = 10)
        )
    }

    @Test
    fun `不打扰时段不跑`() {
        assertEquals(
            AutoSign.Decision.SKIP_QUIET_HOURS,
            AutoSign.decide(true, session(), 0, now, hourOfDay = 2)
        )
        assertEquals(
            AutoSign.Decision.SKIP_QUIET_HOURS,
            AutoSign.decide(true, session(), 0, now, hourOfDay = 23)
        )
    }

    @Test
    fun `各方面都满足就跑`() {
        assertEquals(AutoSign.Decision.RUN, AutoSign.decide(true, session(), 0, now, hourOfDay = 10))
        assertEquals(AutoSign.Decision.RUN, AutoSign.decide(true, session(), now - 120_000L, now, 7))
        assertEquals(AutoSign.Decision.RUN, AutoSign.decide(true, session(), 0, now, 22))
    }

    @Test
    fun `不打扰时段支持跨零点`() {
        assertTrue(AutoSign.inQuietHours(23))
        assertTrue(AutoSign.inQuietHours(0))
        assertTrue(AutoSign.inQuietHours(6))
        assertTrue(!AutoSign.inQuietHours(7))
        assertTrue(!AutoSign.inQuietHours(12))
        assertTrue(!AutoSign.inQuietHours(22))
    }

    // ────────────────────────── 结果文案 ──────────────────────────

    @Test
    fun `结果文案分四种`() {
        assertTrue(AutoSign.resultLine(0, 0).contains("没有新的签到"))
        assertTrue(AutoSign.resultLine(2, 3).contains("成功 2 条"))
        assertTrue(AutoSign.resultLine(0, 2).contains("一条也没签上"))
        assertTrue(AutoSign.resultLine(0, 0, "会话过期").contains("没成功"))
    }

    // ────────────────────────── 会话存档 ──────────────────────────

    @Test
    fun `存档能原样读回来`() {
        val s = session()
        val back = XxtSession.parse(XxtSession.encode(s.header, s.uid, s.fid, s.savedAt))
        assertEquals(s.header, back?.header)
        assertEquals(s.uid, back?.uid)
        assertEquals(s.fid, back?.fid)
        assertEquals(s.savedAt, back?.savedAt)
    }

    @Test
    fun `缺关键字段就当没登录`() {
        assertNull(XxtSession.parse(""))
        assertNull(XxtSession.parse("{}"))
        assertNull(XxtSession.parse("""{"header":"","uid":""}"""))
        assertNull(XxtSession.parse("""{"header":"_uid=1","uid":""}"""))
    }

    @Test
    fun `七天内可用，超过就作废`() {
        val s = session(savedAt = now)
        assertTrue(XxtSession.usable(s, now))
        assertTrue(XxtSession.usable(s, now + XxtSession.MAX_AGE_MS))
        assertTrue(!XxtSession.usable(s, now + XxtSession.MAX_AGE_MS + 1))
        assertTrue(!XxtSession.usable(null, now))
        assertTrue(!XxtSession.usable(s.copy(savedAt = 0L), now))
    }

    @Test
    fun `状态描述分三种`() {
        assertTrue(XxtSession.describe(null, now).contains("登录"))
        assertTrue(XxtSession.describe(session(savedAt = now - XxtSession.MAX_AGE_MS - 1), now).contains("过期"))
        assertTrue(XxtSession.describe(session(savedAt = now), now).contains("202026010129"))
    }
}
