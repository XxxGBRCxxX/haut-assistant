package com.haut.assistant.net

import com.haut.assistant.data.db.AccountEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正方新版登录页的两个解析点：`csrftoken` 与「页面上有没有报错」。
 *
 * 这两件事都只能靠真页面的片段来钉住 —— 学校换一版教务，字段名与提示语会变，
 * 红了就说明要重新抓一次登录页（`ZfLoginCrypto` 的 KDoc 里记着抓取办法与实测样本）。
 */
class LoginPageParseTest {

    private val session = SessionStore().open(1L, "202300000000", AccountEntity.DEFAULT_HOST)
    private val api = LoginApi(session)

    @Test
    fun parseCsrfFromRealPageSnippet() {
        val html = """
            <html><body>
            <form id="loginForm" action="/jwglxt/xtgl/login_slogin.html" method="post">
              <input type="hidden" id="csrftoken" name="csrftoken"
                     value="d83e4493-7c08-405a-adea-0b8b3ded458d,d83e44937c08405aadea0b8b3ded458d"/>
              <input type="hidden" name="language" value="zh_CN"/>
            </form>
            </body></html>
        """.trimIndent()
        assertEquals(
            "d83e4493-7c08-405a-adea-0b8b3ded458d,d83e44937c08405aadea0b8b3ded458d",
            api.parseCsrf(html)
        )
    }

    /** 老版 CAS 登录页没有 csrftoken：要回 null（而不是猜一个空串提交上去） */
    @Test
    fun parseCsrfReturnsNullOnCasPage() {
        val html = """<form id="fm1" action="/cas/login"><input name="execution" value="e1s1"/></form>"""
        assertNull(api.parseCsrf(html))
    }

    @Test
    fun parseCsrfReturnsNullWhenValueEmpty() {
        assertNull(api.parseCsrf("""<input name="csrftoken" value="  "/>"""))
        assertNull(api.parseCsrf(""))
    }

    @Test
    fun failureTextIsReadFromTipsBox() {
        val html = """
            <html><body>
            <div class="container"><div id="tips" class="alert alert-danger">
              用户名或密码不正确
            </div></div></body></html>
        """.trimIndent()
        assertEquals("用户名或密码不正确", api.failureTextOf(html))
    }

    /**
     * **最重要的一条**：登录成功的教务首页菜单里也有「修改密码」，绝不能把整页文字当成报错。
     * 这个用例就是钉住「只在报错容器里找提示」。
     */
    @Test
    fun successPageIsNotMistakenForFailure() {
        val html = """
            <html><body>
            <div id="menu"><a href="/jwglxt/xtgl/mmgl_cxMmxx.html">修改密码</a>
            <a href="/jwglxt/kbcx/xskbcx_cxXsKb.html">信息查询</a></div>
            </body></html>
        """.trimIndent()
        assertNull(api.failureTextOf(html))
    }

    @Test
    fun emptyBodyHasNoFailureText() {
        assertNull(api.failureTextOf(""))
    }

    /**
     * 老版 CAS 统一身份认证的密码格式：`{gilight}_` + Base64(UTF-8 明文)。
     *
     * 这里用假密码：**真密码不许进仓库**（以前这个位置写的是真口令，2026-10-13 换掉了）。
     */
    @Test
    fun casPasswordFormat() {
        assertEquals("{gilight}_ZXhhbXBsZVBhc3MxMjM=", api.encodePassword("examplePass123"))
    }

    /**
     * 真登录页上的隐藏开关（2026-10-13 抓的真页面，字段原文照抄，**包括 `value= 1` 这种没加引号的写法**）。
     *
     * 注意它们**在 `<form>` 外面** —— 所以顺带钉住「是扫整页、不是只扫表单」：
     * 只扫表单的话这些开关一个都读不到，验证码与锁定提示就会全部失灵。
     */
    private val realPageSwitches = """
        <html><body style="background:#fafafa; display: none;">
        <input type="hidden" name="dlmmsfknt" id="dlmmsfknt" value= 1>
        <input type="hidden" name="ydappsfbldlzt" id="ydappsfbldlzt" value= 0>
        <input type="hidden" name="yzcskz" id="yzcskz" value= 3>
        <input type="hidden" name="mmsfjm" id="mmsfjm" value= 1>
        <input type="hidden" name="mmsrddcshkzfs" id="mmsrddcshkzfs" value= 0>
        <input type="hidden" name="dlsfbxyzm" id="dlsfbxyzm" value= 0>
        <input type="hidden" name="dlsbsdsj" id="dlsbsdsj" value= 3>
        <input type="hidden" name="xxdm" id="xxdm" value= 10463>
        <input type="hidden" name="userPolicyOn" id="userPolicyOn" value= 0>
        <div class="col-sm-4 sl_log_rt">
          <form class="form-horizontal" role="form" action="/jwglxt/xtgl/login_slogin.html" method="post">
            <input type="hidden" id="csrftoken" name="csrftoken"
                   value="6721e8b5-d739-4379-b49d-af11326a6032,6721e8b5d7394379b49daf11326a6032"/>
            <input type="hidden" id="language" name="language" value="zh_CN"/>
            <input type="hidden" name="ydType" id="ydType" value= >
            <input type="password" name="mm" id="hidMm" style="display:none" autocomplete="off">
            <input type="text" class="form-control" name="mm" id="mm" value="" placeholder="密码">
          </form>
        </div></body></html>
    """.trimIndent()

    @Test
    fun hiddenSwitchFieldsAreReadFromWholePage() {
        val f = api.hiddenFields(realPageSwitches)
        assertEquals("1", f["mmsfjm"])
        assertEquals("3", f["yzcskz"])
        assertEquals("3", f["dlsbsdsj"])
        assertEquals("0", f["dlsfbxyzm"])
        assertEquals("10463", f["xxdm"])
        assertEquals("zh_CN", f["language"])
        assertEquals(
            "6721e8b5-d739-4379-b49d-af11326a6032,6721e8b5d7394379b49daf11326a6032",
            f["csrftoken"]
        )
    }

    /** 明文密码框（`name=mm` 那两个）**不是**隐藏字段，绝不能被当成开关抄进表单 */
    @Test
    fun plainPasswordInputsAreNotSwitches() {
        assertNull(api.hiddenFields(realPageSwitches)["mm"])
    }

    /** 真页面现在**不要**验证码：认不出来时不许说「要验证码」 */
    @Test
    fun realPageDoesNotAskForCaptcha() {
        assertFalse(api.captchaRequired(realPageSwitches))
    }

    /** 学校把开关打开（`dlsfbxyzm=1`）时才算要验证码 */
    @Test
    fun captchaFlagTurnsItOn() {
        val html = realPageSwitches.replace("dlsfbxyzm\" id=\"dlsfbxyzm\" value= 0", "dlsfbxyzm\" id=\"dlsfbxyzm\" value= 1")
        assertTrue(api.captchaRequired(html))
    }

    /** 有的版本是直接摆一个验证码输入框：认得出来也算要验证码 */
    @Test
    fun captchaInputAlsoCounts() {
        assertTrue(api.captchaRequired("<form><input name=\"yzm\" id=\"yzm\"/></form>"))
        assertTrue(api.captchaRequired("<form><img src=\"/jwglxt/kaptcha?t=1\"/></form>"))
        assertFalse(api.captchaRequired("<form><input name=\"yhm\"/></form>"))
    }

    /**
     * 「密码连错几次会锁多久」这句话里的两个数字**必须来自页面**，页面没写就一个字都不许说。
     */
    @Test
    fun failureLimitHintUsesPageValues() {
        assertEquals("密码连错 3 次会锁 3 分钟", api.failureLimitHint(realPageSwitches))
        assertNull(api.failureLimitHint("""<input type="hidden" name="yzcskz" value="0"/>"""))
        assertNull(api.failureLimitHint("<html></html>"))
    }
}
