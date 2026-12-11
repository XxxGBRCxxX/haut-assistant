package com.haut.assistant.net.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「存下来的会话齐不齐」（2026-12-11 用户报的第一个问题：自动登录后拉不到课程）。
 *
 * 课程列表接口只看 `_uid` 与 `fid`；老版本存过只有 `_d` 的头，
 * 恢复上去之后服务端回 `{"result":0,"msg":"请先登录"}`，
 * 界面就变成「登录好了但拉不到课程」。
 */
class XxtSessionCompleteTest {

    @Test
    fun fullHeaderIsComplete() {
        assertTrue(XxtSession.complete("_uid=123; fid=4567; uf=abc; _d=xyz"))
    }

    @Test
    fun missingUidIsIncomplete() {
        assertFalse(XxtSession.complete("fid=4567; _d=xyz"))
    }

    @Test
    fun missingFidIsIncomplete() {
        assertFalse(XxtSession.complete("_uid=123; _d=xyz"))
    }

    @Test
    fun emptyValueDoesNotCount() {
        assertFalse(XxtSession.complete("_uid=; fid=; _d=xyz"))
    }

    @Test
    fun blankHeaderIsIncomplete() {
        assertFalse(XxtSession.complete(""))
    }

    @Test
    fun spacesAroundPairsAreTolerated() {
        assertTrue(XxtSession.complete("  _uid = 123 ;fid=4567 "))
    }
}
