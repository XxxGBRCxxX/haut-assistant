package com.haut.assistant.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 失败分类（Alpha 9.78.14）。
 *
 * 钉的是三件事：
 * 1. **登录态没了 ≠ 网络不行**（前者不许给「重试」）；
 * 2. 字段变了不许说成「0 条」；
 * 3. 平台名与「期望的东西叫什么」都由参数传进来，换平台不用改这段逻辑。
 */
class PlatformFailureTest {

    @Test
    fun `401 与 403 都要重登`() {
        val a = PlatformFailure.ofHttp("U校园", 401, "hint")
        val b = PlatformFailure.ofHttp("U校园", 403, "hint")
        assertEquals(PlatformFailure.Kind.NEED_LOGIN, a.kind)
        assertEquals(PlatformFailure.Kind.NEED_LOGIN, b.kind)
        assertTrue(a.text.startsWith("U校园"))
        assertTrue(a.text.contains("401"))
    }

    @Test
    fun `其它 4xx 是拒绝 话里带状态码与提示`() {
        val v = PlatformFailure.ofHttp("iTEST", 404, "接口地址变了")
        assertEquals(PlatformFailure.Kind.DENIED, v.kind)
        assertTrue(v.text.contains("404"))
        assertTrue(v.text.contains("接口地址变了"))
    }

    @Test
    fun `5xx 与空包都算对面这次没给东西`() {
        assertEquals(PlatformFailure.Kind.DENIED, PlatformFailure.ofHttp("A", 502, "h").kind)
        val blank = PlatformFailure.blank("学堂在线")
        assertEquals(PlatformFailure.Kind.SERVER, blank.kind)
        assertTrue(blank.text.contains("空包"))
    }

    @Test
    fun `不是 JSON 当成被踢回登录页`() {
        val v = PlatformFailure.notJson("U校园", "课程列表")
        assertEquals(PlatformFailure.Kind.NEED_LOGIN, v.kind)
        assertTrue(v.text.contains("重新登"))
    }

    @Test
    fun `字段变了不许说成 0 条`() {
        val v = PlatformFailure.shapeChanged("U校园", "课程列表")
        assertEquals(PlatformFailure.Kind.SHAPE, v.kind)
        assertTrue(v.text.contains("认不出来"))
        assertFalse(v.text.contains("没有课程"))
        assertFalse(v.text.contains("0 门课"))
    }

    @Test
    fun `网络三类各说各的`() {
        val t = PlatformFailure.ofThrow("U校园", "u.unipus.cn", "SocketTimeoutException", "timeout")
        val d = PlatformFailure.ofThrow("U校园", "u.unipus.cn", "UnknownHostException", "x")
        val s = PlatformFailure.ofThrow("U校园", "u.unipus.cn", "SSLHandshakeException", "certificate")
        assertEquals(PlatformFailure.Kind.NETWORK, t.kind)
        assertTrue(t.text.contains("超时"))
        assertTrue(d.text.contains("解析不到 u.unipus.cn"))
        assertTrue(s.text.contains("HTTPS"))
    }

    @Test
    fun `异常没有消息时退回类名 不留空白`() {
        val v = PlatformFailure.ofThrow("A", "h", "IllegalStateException", "")
        assertTrue(v.text.contains("IllegalStateException"))
        assertTrue(v.text.isNotBlank())
    }

    @Test
    fun `重试有没有意义`() {
        assertTrue(PlatformFailure.retryable(PlatformFailure.Kind.NETWORK))
        assertTrue(PlatformFailure.retryable(PlatformFailure.Kind.SERVER))
        assertFalse(PlatformFailure.retryable(PlatformFailure.Kind.NEED_LOGIN))
        assertFalse(PlatformFailure.retryable(PlatformFailure.Kind.DENIED))
        assertFalse(PlatformFailure.retryable(PlatformFailure.Kind.SHAPE))
    }

    @Test
    fun `平台名是参数 不是写死的`() {
        val a = PlatformFailure.blank("甲平台")
        val b = PlatformFailure.blank("乙平台")
        assertTrue(a.text.startsWith("甲平台"))
        assertTrue(b.text.startsWith("乙平台"))
    }
}
