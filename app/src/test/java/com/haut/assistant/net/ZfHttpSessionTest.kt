package com.haut.assistant.net

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「这次请求算不算登录失效」这一条判断。
 *
 * ## 为什么要有这个测试类
 *
 * 2026-10-13 拿真账号在模拟器上走查时，校历页上写着**「教务系统返回 HTTP 901」** ——
 * 这句话是给开发看的，不是给用户看的。查下来根因在 [ZfHttp.classify]：
 * 河工大的正方对「带 X-Requested-With 的 AJAX 请求」在会话失效时回的是
 * **901 + 空响应体**（实测：同两个业务地址，带这个头回 901、不带回 200 + 登录页），
 * 而当时只按「响应体像不像登录页」判，901 就掉进了最后那条兜底分支，被原样念给用户了。
 *
 * 这里用 OKHttp 的 [Response] 直接造响应（不需要起服务器），把四种情形钉住。
 */
class ZfHttpSessionTest {

    private val zf = ZfHttp(SessionStore().open(1L, "202300000000", "jwglxt.haut.edu.cn"))

    private companion object {
        const val BUSINESS = "https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html"

        /** 真登录页上的一小段（节选，够 trigger 「这是登录页」的判据） */
        const val LOGIN_PAGE = "<html><head><title>教学管理信息服务平台</title></head>" +
            "<body><form id=\"loginForm\" action=\"/jwglxt/xtgl/login_slogin.html\">" +
            "<input type=\"password\" name=\"mm\"/></form></body></html>"
    }

    private fun response(code: Int, body: String, url: String = BUSINESS): Response =
        Response.Builder()
            .request(Request.Builder().url(url).build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .body(body.toResponseBody("text/html; charset=utf-8".toMediaTypeOrNull()))
            .build()

    /** **本类最要紧的一条**：901 就是「会话过期」，必须判成要重新登录 */
    @Test
    fun sessionExpiredCodeMeansNeedLogin() {
        val r = zf.classify(response(ZfHttp.SESSION_EXPIRED_CODE, ""))
        assertTrue(r is NetResult.NeedLogin)
    }

    /** 而且给用户的话里不许出现状态码 —— 「HTTP 901」这种词只有开发看得懂 */
    @Test
    fun sessionExpiredHintIsHumanText() {
        val r = zf.classify(response(ZfHttp.SESSION_EXPIRED_CODE, ""))
        assertEquals(ZfHttp.SESSION_EXPIRED_HINT, r.message())
        assertFalse(r.message().contains("901"))
        assertFalse(r.message().contains("HTTP"))
        assertTrue(r.message().contains("重新登录"))
    }

    /** 另一种会话失效的长相：200 + 一整页登录 HTML（浏览器的文档请求被踢回去时是这样） */
    @Test
    fun loginPageBodyMeansNeedLogin() {
        val r = zf.classify(response(200, LOGIN_PAGE))
        assertTrue(r is NetResult.NeedLogin)
    }

    /**
     * 但登录流程自己「就是来取登录页」的那两次请求不能被这条判据误伤 ——
     * 否则取表单/提交登录会被判成「登录已过期」，登录永远做不成，
     * 错误信息还是「登录入口返回了登录页」这种自我循环的鬼话。
     */
    @Test
    fun loginFlowIsNotHurtByThatJudgement() {
        val r = zf.classify(response(200, LOGIN_PAGE), expectLoginPage = true)
        assertTrue(r is NetResult.Ok)
    }

    /** 401 / 403 是「对面明确拒绝」，与「登录过期」不是一件事 */
    @Test
    fun forbiddenIsRejectedNotNeedLogin() {
        assertTrue(zf.classify(response(403, "")) is NetResult.Rejected)
        assertTrue(zf.classify(response(401, "")) is NetResult.Rejected)
    }

    /** 其它没见过的状态码要**带着码**如实报出来（但 901 不许掉进这一支） */
    @Test
    fun unknownCodeKeepsItsNumber() {
        val r = zf.classify(response(500, "boom"))
        assertTrue(r is NetResult.Rejected)
        assertEquals(500, (r as NetResult.Rejected).code)
        assertTrue(r.message.contains("500"))
    }

    /**
     * **911 不是登录失效，也不是「奇怪的状态码」**。
     *
     * 真账号实测：POST 个人信息页回 911 + `{"userModel":{"roleCount":0,"usable":false}}`，
     * 同一时刻课表/成绩都是 200 —— 它的意思是「这一页当前身份打不开」。
     * 用户看到「教务系统返回 HTTP 911」只会以为软件坏了，所以这一支必须说人话。
     */
    @Test
    fun roleRejectedIsHumanTextNotLoginProblem() {
        val r = zf.classify(response(ZfHttp.ROLE_REJECTED_CODE, """{"userModel":{"roleCount":0}}"""))
        assertTrue(r is NetResult.Rejected)
        assertEquals(ZfHttp.ROLE_REJECTED_HINT, r.message())
        assertFalse(r.message().contains("911"))
        assertTrue(r.message().contains("身份打不开"))
        // 这条最容易写错：身份不够**不是**「会话过期」，不能把人引去重新登录
        assertFalse(r is NetResult.NeedLogin)
    }

    /** 正常的一次回答就是 Ok，别把正文吃掉 */
    @Test
    fun normalBodyIsOk() {
        val r = zf.classify(response(200, """{"kbList":[]}"""))
        assertTrue(r is NetResult.Ok)
        assertEquals("""{"kbList":[]}""", r.valueOrNull())
    }
}
