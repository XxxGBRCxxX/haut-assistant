package com.haut.assistant.net

import com.haut.assistant.data.db.AccountEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一身份认证（CAS）这条**主**登录路径的解析点。
 *
 * 样本来自 2026-10-13 的真页面（抓取件在 `_work/zf/cas_form_dump.txt`）：
 *   · 认证页 `https://mapp.haut.edu.cn/cas/login?service=…`（由教务 `/sso/jhlogin` 302 过去）
 *   · form 的 action 是**相对地址**且带 `;jsessionid=…?service=…`
 *   · 表单里只有 username / password / remberPsd / lt —— **没有 execution**
 * 学校换一版认证页这些用例会红，红了就重新抓一次页面再改，别把判据放宽到「认不出也行」。
 */
class CasLoginTest {

    private val session = SessionStore().open(1L, "202300000000", AccountEntity.DEFAULT_HOST)
    private val api = LoginApi(session)

    private val casPageUrl =
        "https://mapp.haut.edu.cn/cas/login?service=http%3A%2F%2Fjwglxt.haut.edu.cn%2Fsso%2Fjhlogin"

    /** 真页面片段：action 带 `;jsessionid`，且**没有** execution */
    private val realCasPage = """
        <html><body>
        <form id="fm1" class="layui-form myui-login-form"
              action="/cas/login;jsessionid=16B22C7E9A1F?service=http%3A%2F%2Fjwglxt.haut.edu.cn%2Fsso%2Fjhlogin"
              method="post">
          <input id="username" name="username" type="text" placeholder="请输入学号"/>
          <input id="password" name="password" type="password" placeholder="请输入密码"/>
          <input type="checkbox" name="checkbox1" id="remberPsd" value="1"/>
          <input type="hidden" name="lt" value="LT-576807-UG6GWb5Ii71eay47Y7obcGsEDeUeVl-jinghua"/>
          <input id="login_button" type="button" onclick="loginIdsAndCas1()" value="登录"/>
        </form>
        </body></html>
    """.trimIndent()

    /** 教务自带那张表单：字段叫 yhm / mm，**不能**被当成认证页 */
    private val zfPage = """
        <html><body>
        <form id="loginForm" action="/jwglxt/xtgl/login_slogin.html" method="post">
          <input type="hidden" name="csrftoken" value="aaaa-1,aaaa1"/>
          <input type="hidden" name="language" value="zh_CN"/>
          <input name="yhm" type="text"/>
          <input id="mm" name="mm" type="password"/>
          <input id="hidMm" name="mm" type="hidden"/>
        </form>
        </body></html>
    """.trimIndent()

    @Test
    fun casFieldsReadRealPageWithoutExecution() {
        val f = api.casFields(realCasPage, casPageUrl)
        assertNotNull("真认证页必须认得出来（它没有 execution 字段）", f)
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login;jsessionid=16B22C7E9A1F" +
                "?service=http%3A%2F%2Fjwglxt.haut.edu.cn%2Fsso%2Fjhlogin",
            f!!.action
        )
        assertEquals("LT-576807-UG6GWb5Ii71eay47Y7obcGsEDeUeVl-jinghua", f.lt)
        assertEquals("submit", f.eventId)
        // 真页面没有 execution，但服务端要：缺省必须落到 e1s1（实测不带这个字段会被认证页挡住）
        assertEquals(LoginApi.CAS_DEFAULT_EXECUTION, f.execution)
    }

    /** action 里没有 `;jsessionid` 的那种写法（桌面版页面就是这条） */
    @Test
    fun casFieldsAlsoAcceptActionWithoutJsessionid() {
        val html = realCasPage.replace(";jsessionid=16B22C7E9A1F", "")
        val f = api.casFields(html, casPageUrl)
        assertNotNull(f)
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login?service=http%3A%2F%2Fjwglxt.haut.edu.cn%2Fsso%2Fjhlogin",
            f!!.action
        )
    }

    /** 回归闸门：教务自带登录页**绝对不能**被当成认证页，否则会走错提交分支 */
    @Test
    fun casFieldsAreNullOnZfLoginPage() {
        assertNull(api.casFields(zfPage, "https://jwglxt.haut.edu.cn/jwglxt/xtgl/login_slogin.html"))
    }

    @Test
    fun looksLikeCasPageRecognisesRealAuthPage() {
        assertTrue(api.looksLikeCasPage(realCasPage))
        assertTrue(api.looksLikeCasPage("<html><title>统一身份认证平台</title></html>"))
        assertFalse(api.looksLikeCasPage(zfPage))
        assertFalse(api.looksLikeCasPage(""))
    }

    /** 认证页自己写的报错原文要原样拿出来 */
    @Test
    fun casErrorTextPicksErrorBox() {
        val html = """
            <html><body>
            <div class="errors">用户名或密码不正确，请重新输入！</div>
            </body></html>
        """.trimIndent()
        assertEquals("用户名或密码不正确，请重新输入！", api.casErrorText(html))
    }

    /** 教务那张登录页的 `#tips` 也要认（兜底路径落回它时，报错文案就在那儿） */
    @Test
    fun casErrorTextFallsBackToTipsText() {
        val html = """
            <html><body>
            <p id="tips" class="bg_danger sl_danger">
              <span class="glyphicon glyphicon-minus-sign"></span>用户名或密码不正确，请重新输入！
            </p>
            </body></html>
        """.trimIndent()
        assertEquals("用户名或密码不正确，请重新输入！", api.casErrorText(html))
    }

    /** 页面上什么都没说就回 null：界面退回保守文案，绝不编一句教务没说过的话 */
    @Test
    fun casErrorTextIsNullWhenPageSaysNothing() {
        val html = "<html><body><ul><li>选课</li><li>信息查询</li></ul></body></html>"
        assertNull(api.casErrorText(html))
    }

    // ------------------------------------------------------------ 跳转与协议升级

    @Test
    fun httpIsUpgradedToHttpsOnlyForCampusHosts() {
        assertEquals(
            "https://jwglxt.haut.edu.cn/sso/jhlogin?ticket=ST-1",
            ZfHttp.upgradedToHttps("http://jwglxt.haut.edu.cn/sso/jhlogin?ticket=ST-1")
        )
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login?service=x",
            ZfHttp.upgradedToHttps("http://mapp.haut.edu.cn/cas/login?service=x")
        )
        assertEquals("http://example.com/a", ZfHttp.upgradedToHttps("http://example.com/a"))
        assertEquals(
            "https://jwglxt.haut.edu.cn/x",
            ZfHttp.upgradedToHttps("https://jwglxt.haut.edu.cn/x")
        )
    }

    @Test
    fun relativeLocationResolvesAgainstCurrentUrl() {
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login;jsessionid=AB",
            ZfHttp.resolveUrl(casPageUrl, "/cas/login;jsessionid=AB")
        )
        assertEquals(
            "https://jwglxt.haut.edu.cn/sso/jhlogin?ticket=ST-9",
            ZfHttp.resolveUrl(casPageUrl, "https://jwglxt.haut.edu.cn/sso/jhlogin?ticket=ST-9")
        )
    }

    /** 入口地址：`/sso/jhlogin` 是教务那边的入口，最终会 302 到认证域 */
    @Test
    fun ssoEntryPathIsTheJwglxtSsoPath() {
        assertEquals("/sso/jhlogin", ZfHttp.SSO_ENTRY_PATH)
        assertEquals(
            "https://jwglxt.haut.edu.cn/sso/jhlogin",
            "${session.baseUrl}${ZfHttp.SSO_ENTRY_PATH}"
        )
    }
}
