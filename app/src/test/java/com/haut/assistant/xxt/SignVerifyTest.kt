package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `SignVerify`：回包与列表两路对照（2026-12-11）。 */
class SignVerifyTest {

    private val V = SignVerify.Verdict::class

    @Test
    fun replyOkAndListSigned_confirmed() {
        assertEquals(
            SignVerify.Verdict.CONFIRMED,
            SignVerify.verdict(true, "success", "待签到", "已签到")
        )
    }

    @Test
    fun replyOkButListUnchanged_isNotSuccess() {
        // 这正是老代码会误报「签上了」的那种：回包 success，列表还是待签到
        assertEquals(
            SignVerify.Verdict.UNCONFIRMED,
            SignVerify.verdict(true, "success", "待签到", "待签到")
        )
    }

    @Test
    fun replyOkButNoListRow_isUnconfirmed() {
        assertEquals(SignVerify.Verdict.UNCONFIRMED, SignVerify.verdict(true, "success", "", ""))
    }

    @Test
    fun replyFailedButListSigned_already() {
        assertEquals(SignVerify.Verdict.ALREADY, SignVerify.verdict(false, "您已签到过了", "", "已签到"))
    }

    @Test
    fun replySaysAlreadySigned_countsAsAlready() {
        assertEquals(SignVerify.Verdict.ALREADY, SignVerify.verdict(false, "已签到", "待签到", "待签到"))
    }

    @Test
    fun neitherSide_meansFailed() {
        assertEquals(SignVerify.Verdict.FAILED, SignVerify.verdict(false, "请先登录", "待签到", "待签到"))
    }

    @Test
    fun isSignedOnlyAcceptsYiQian() {
        assertTrue(SignVerify.isSigned("已签到"))
        assertTrue(SignVerify.isSigned("学生已签到 08:01"))
        // 「未签到」「待签到」都含「签到」，但不能算已签
        assertFalse(SignVerify.isSigned("未签到"))
        assertFalse(SignVerify.isSigned("待签到"))
        assertFalse(SignVerify.isSigned(""))
    }

    @Test
    fun countsOnlyConfirmedAndAlready() {
        assertTrue(SignVerify.counts(SignVerify.Verdict.CONFIRMED))
        assertTrue(SignVerify.counts(SignVerify.Verdict.ALREADY))
        assertFalse(SignVerify.counts(SignVerify.Verdict.UNCONFIRMED))
        assertFalse(SignVerify.counts(SignVerify.Verdict.FAILED))
    }

    @Test
    fun unconfirmedLineDoesNotClaimSuccess() {
        val line = SignVerify.line(SignVerify.Verdict.UNCONFIRMED, "普通签到")
        assertFalse(line.contains("已确认"))
        assertTrue(line.contains("不算签上"))
    }

    @Test
    fun confirmedLineSaysConfirmed() {
        assertTrue(SignVerify.line(SignVerify.Verdict.CONFIRMED, "普通签到").contains("已确认签上"))
    }
}
