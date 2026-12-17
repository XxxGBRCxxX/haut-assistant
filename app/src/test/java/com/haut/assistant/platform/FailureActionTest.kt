package com.haut.assistant.platform

import com.haut.assistant.net.NetResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「失败 → 哪颗按钮」（Alpha 9.78.15）。
 *
 * 钉住两条产品判断：
 * 1. 登录态没了（401 / 回登录页）**不许给重试** —— 给了就是骗人点一万次；
 * 2. 字段变了（我们自己认不出）**不许给重试** —— 该让人去看协议账本。
 */
class FailureActionTest {

    @Test
    fun ok_has_no_button() {
        assertEquals(FailureAction.Action.NONE, FailureAction.of(NetResult.Ok(Unit)))
        assertNull(FailureAction.label(FailureAction.Action.NONE))
    }

    @Test
    fun need_login_gets_login_button() {
        val r = NetResult.NeedLogin("还没登录")
        assertEquals(FailureAction.Action.LOGIN, FailureAction.of(r))
        assertEquals("去登录", FailureAction.label(FailureAction.Action.LOGIN))
    }

    @Test
    fun server_error_is_retryable() {
        assertEquals(FailureAction.Action.RETRY, FailureAction.of(NetResult.Rejected(502, "bad gateway")))
        assertEquals(FailureAction.Action.RETRY, FailureAction.of(NetResult.Rejected(500, "x")))
    }

    @Test
    fun client_error_points_at_the_spec() {
        assertEquals(FailureAction.Action.CHECK_SPEC, FailureAction.of(NetResult.Rejected(404, "not found")))
        assertEquals(FailureAction.Action.CHECK_SPEC, FailureAction.of(NetResult.Rejected(403, "denied")))
    }

    @Test
    fun network_failure_is_retryable() {
        val r = NetResult.Failed("超时", java.net.SocketTimeoutException("timeout"))
        assertEquals(FailureAction.Action.RETRY, FailureAction.of(r))
    }

    @Test
    fun shape_failure_is_not_retryable() {
        // 没有异常 = 我们自己判出来的形状问题（字段变了 / 不是 JSON）
        assertEquals(FailureAction.Action.CHECK_SPEC, FailureAction.of(NetResult.Failed("字段变了")))
    }

    @Test
    fun every_non_none_action_has_a_label() {
        FailureAction.Action.values()
            .filter { it != FailureAction.Action.NONE }
            .forEach { a ->
                val label = FailureAction.label(a)
                assertEquals("$a 应该有按钮文字", true, !label.isNullOrBlank())
            }
    }
}
