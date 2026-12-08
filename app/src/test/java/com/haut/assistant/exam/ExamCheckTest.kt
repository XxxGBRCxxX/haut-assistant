package com.haut.assistant.exam

import com.haut.assistant.net.NetResult
import com.haut.assistant.net.ZfHttp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ExamCheck.isSessionGone] 的纯逻辑单测。
 *
 * 这一个判据决定「要不要拿保险柜里的密码再登一次」。放宽了会拿用户的密码去白登
 * （最坏是一条每天一次的无用登录请求），收窄了则表现为「在手机上放几天之后，
 * 新考试再也不通知了」—— 两种错都不会崩，所以只能靠这几条用例钉住。
 */
class ExamCheckTest {

    private fun needLogin(): NetResult<Unit> = NetResult.needLogin("登录状态已失效，请重新登录一次")

    @Test
    fun `打到登录页算会话不行了`() {
        assertTrue(ExamCheck.isSessionGone(needLogin()))
    }

    @Test
    fun `正方自己报的过期码 901 也算会话不行了`() {
        assertTrue(ExamCheck.isSessionGone(NetResult.reject<Unit>(ZfHttp.SESSION_EXPIRED_CODE, "登录已过期")))
    }

    @Test
    fun `911 身份打不开不算会话不行了`() {
        // 911 时同一会话打课表、成绩都是 200 —— 重登一次照样打不开，只会让用户白等一次登录
        assertFalse(ExamCheck.isSessionGone(NetResult.reject<Unit>(ZfHttp.ROLE_REJECTED_CODE, ZfHttp.ROLE_REJECTED_HINT)))
    }

    @Test
    fun `网络抖了不算会话不行了`() {
        assertFalse(ExamCheck.isSessionGone(NetResult.Failed("连不上教务系统", null)))
    }

    @Test
    fun `拿到页面当然不算会话不行了`() {
        assertFalse(ExamCheck.isSessionGone(NetResult.ok(1)))
    }

    @Test
    fun `别的拒绝码不重登`() {
        assertFalse(ExamCheck.isSessionGone(NetResult.reject<Unit>(500, "教务系统返回 HTTP 500")))
    }
}
