package com.haut.assistant.ui

import com.haut.assistant.net.NetLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [NetLogFilter] 的口径（2026-12-10）。 */
class NetLogFilterTest {

    private fun e(
        seq: Int = 1,
        via: String = "教务",
        method: String = "GET",
        url: String = "https://jwglxt.haut.edu.cn/x",
        status: Int = 200,
        ms: Long = 120,
        error: String = ""
    ) = NetLog.Entry(
        seq = seq, at = 1_700_000_000_000L, via = via, method = method, url = url,
        status = status, ms = ms, reqHeaders = emptyMap(), reqBody = "",
        respBody = "", error = error
    )

    @Test
    fun `没有状态码算出错`() {
        assertTrue(NetLogFilter.failed(e(status = 0)))
    }

    @Test
    fun `带 error 文本算出错`() {
        assertTrue(NetLogFilter.failed(e(error = "timeout")))
    }

    @Test
    fun `四开头的状态码算出错 三开头不算`() {
        assertTrue(NetLogFilter.failed(e(status = 403)))
        assertFalse(NetLogFilter.failed(e(status = 302)))
    }

    @Test
    fun `慢的门槛是一秒`() {
        assertFalse(NetLogFilter.matches(e(ms = 999), NetLogFilter.Kind.SLOW))
        assertTrue(NetLogFilter.matches(e(ms = 1000), NetLogFilter.Kind.SLOW))
    }

    @Test
    fun `搜索忽略大小写且能搜 via`() {
        val x = e(via = "胖乖", url = "https://APP/Path")
        assertTrue(NetLogFilter.match(x, NetLogFilter.Kind.ALL, "path"))
        assertTrue(NetLogFilter.match(x, NetLogFilter.Kind.ALL, "胖乖"))
        assertFalse(NetLogFilter.match(x, NetLogFilter.Kind.ALL, "学习通"))
    }

    @Test
    fun `类别与搜索是且的关系`() {
        val ok = e(status = 200)
        assertFalse(NetLogFilter.match(ok, NetLogFilter.Kind.ERROR, "jwglxt"))
    }

    @Test
    fun `过滤保持新到旧的顺序`() {
        val list = listOf(e(seq = 3, status = 500), e(seq = 2), e(seq = 1, status = 404))
        val hit = NetLogFilter.apply(list, NetLogFilter.Kind.ERROR, "")
        assertEquals(listOf(3, 1), hit.map { it.seq })
    }

    @Test
    fun `limit 只截前面几条`() {
        val list = (1..10).map { e(seq = it) }
        assertEquals(3, NetLogFilter.apply(list, NetLogFilter.Kind.ALL, "", limit = 3).size)
        assertEquals(10, NetLogFilter.apply(list, NetLogFilter.Kind.ALL, "", limit = 0).size)
    }

    @Test
    fun `空状态分三种说法`() {
        assertEquals(
            "还没有记录。去用一下要联网的功能，再回来看。",
            NetLogFilter.emptyText(NetLogFilter.Kind.ALL, "", total = 0)
        )
        assertTrue(NetLogFilter.emptyText(NetLogFilter.Kind.ALL, "abc", total = 12).contains("abc"))
        assertTrue(NetLogFilter.emptyText(NetLogFilter.Kind.ERROR, "", total = 12).contains("没有出错"))
        assertTrue(NetLogFilter.emptyText(NetLogFilter.Kind.SLOW, "", total = 12).contains("1 秒"))
    }

    @Test
    fun `计数文本`() {
        assertEquals("命中 3 条，共 120 条。", NetLogFilter.countText(3, 120))
    }
}
