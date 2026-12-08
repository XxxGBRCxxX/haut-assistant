package com.haut.assistant.ui

import com.haut.assistant.net.LoginApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 登录进度那几句中文的口径。
 *
 * 这几条看着琐碎，钉的是两件真会出错的事：
 *   · 四步不能有哪一步漏了文案（漏了界面上就是一片空白，用户以为卡住了）；
 *   · 进度里不许出现百分比 —— 每一步要多久完全看学校服务器，编出来的百分比是谎话。
 */
class LoginStepTextTest {

    @Test
    fun `四步都有非空文案`() {
        LoginApi.Stage.values().forEach { stage ->
            val text = loginStepText(stage)
            assertTrue("这一步没有文案：" + stage.name, text.isNotBlank())
        }
    }

    @Test
    fun `四步的文案互不相同`() {
        val all = LoginApi.Stage.values().map { loginStepText(it) }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun `进度文案里没有百分号`() {
        LoginApi.Stage.values().forEach { stage ->
            val text = loginStepText(stage)
            assertTrue(text, !text.contains("%"))
            assertTrue(text, !text.contains("％"))
        }
    }

    @Test
    fun `每一步都说了在做什么`() {
        assertEquals("正在打开学校统一身份认证…", loginStepText(LoginApi.Stage.PAGE))
        assertEquals("正在取教务的加密公钥…", loginStepText(LoginApi.Stage.KEY))
        assertEquals("正在提交账号密码…", loginStepText(LoginApi.Stage.SUBMIT))
        assertEquals("正在确认登录状态…", loginStepText(LoginApi.Stage.VERIFY))
    }

    @Test
    fun `收尾与保存那两句`() {
        assertEquals("正在保存登录状态…", LOGIN_STEP_SAVING)
        // 结束必须是空串：留着上一句的话，界面在登录结束之后还挂着一句看起来还在跑的话
        assertEquals("", LOGIN_STEP_DONE)
    }
}
