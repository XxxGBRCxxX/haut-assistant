package com.haut.assistant.net

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `AccountCookieJar` 的回归测试。
 *
 * 头一条钉的是 2026-10-14 用真账号追出来的真 bug：OkHttp 的 `Cookie.matches` 按 RFC 6265 判 path
 * —— 「cookie path 是请求 path 的前缀**且**紧跟其后那个字符是 `/`」，而正方的跳转链会把会话号写进
 * 路径重写（`/sso/jhlogin;jsessionid=471BD505…`），服务端在那一跳下发的是 `Path=/sso/jhlogin`，
 * 后面跟的是 `;` 不是 `/`，于是 `matches` 回 false、那条会话 Cookie 被丢掉 —— 服务端每跳都当新
 * 会话，票都发了照样把用户弹回统一身份认证页（症状：密码是对的，登录就是不成）。
 */
class AccountCookieJarTest {

    private fun cookie(url: String, header: String): Cookie =
        Cookie.parse(url.toHttpUrl(), header) ?: error("Cookie 解析失败：$header")

    /** 这一跳会带上哪些 Cookie，写成 `path name` 便于断言顺序 */
    private fun picked(jar: AccountCookieJar, url: String): List<String> =
        jar.loadForRequest(url.toHttpUrl()).map { "${it.path} ${it.name}" }

    @Test
    fun `路径里带 jsessionid 的 URL 也要带上那条 Cookie`() {
        val jar = AccountCookieJar()
        val first = "https://jwglxt.haut.edu.cn/sso/jhlogin?ticket=ST-1"
        jar.saveFromResponse(first.toHttpUrl(), listOf(cookie(first, "JSESSIONID=sso1; Path=/sso/jhlogin")))
        val rewritten = "https://jwglxt.haut.edu.cn/sso/jhlogin;jsessionid=471BD505F39C590F38D206A53372C184"
        assertEquals(listOf("/sso/jhlogin JSESSIONID"), picked(jar, rewritten))
    }

    @Test
    fun `同域下两套 JSESSIONID 各走各的路径`() {
        val jar = AccountCookieJar()
        val sso = "https://jwglxt.haut.edu.cn/sso/jhlogin"
        val biz = "https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html"
        jar.saveFromResponse(sso.toHttpUrl(), listOf(cookie(sso, "JSESSIONID=sso1; Path=/sso")))
        jar.saveFromResponse(biz.toHttpUrl(), listOf(cookie(biz, "JSESSIONID=jw1; Path=/jwglxt")))
        assertEquals(listOf("/jwglxt JSESSIONID"), picked(jar, biz))
        assertEquals(listOf("/sso JSESSIONID"), picked(jar, sso))
    }

    @Test
    fun `path 长的排前面且 route 不丢`() {
        val jar = AccountCookieJar()
        val u = "https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html"
        jar.saveFromResponse(
            u.toHttpUrl(),
            listOf(cookie(u, "route=a1b2; Path=/"), cookie(u, "JSESSIONID=jw1; Path=/jwglxt")),
        )
        assertEquals(listOf("/jwglxt JSESSIONID", "/ route"), picked(jar, u))
    }

    @Test
    fun `同一个三元组后下发的覆盖先前的`() {
        val jar = AccountCookieJar()
        val u = "https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html"
        jar.saveFromResponse(u.toHttpUrl(), listOf(cookie(u, "JSESSIONID=old; Path=/jwglxt")))
        jar.saveFromResponse(u.toHttpUrl(), listOf(cookie(u, "JSESSIONID=new; Path=/jwglxt")))
        assertEquals(listOf("new"), jar.loadForRequest(u.toHttpUrl()).map { it.value })
    }

    @Test
    fun `Secure 的 Cookie 不走明文 http`() {
        val jar = AccountCookieJar()
        val https = "https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html"
        jar.saveFromResponse(https.toHttpUrl(), listOf(cookie(https, "JSESSIONID=sec; Path=/jwglxt; Secure")))
        assertTrue(picked(jar, https).isNotEmpty())
        assertTrue(picked(jar, "http://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html").isEmpty())
    }

    @Test
    fun `别的域一条都不带`() {
        val jar = AccountCookieJar()
        val u = "https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html"
        jar.saveFromResponse(u.toHttpUrl(), listOf(cookie(u, "JSESSIONID=jw1; Path=/jwglxt")))
        assertTrue(picked(jar, "https://mapp.haut.edu.cn/cas/login").isEmpty())
    }

    @Test
    fun `只有 sso 那份会话时不算登录上`() {
        val jar = AccountCookieJar()
        val sso = "https://jwglxt.haut.edu.cn/sso/jhlogin"
        jar.saveFromResponse(sso.toHttpUrl(), listOf(cookie(sso, "JSESSIONID=sso1; Path=/sso")))
        assertFalse(jar.hasJwglxtSession())
        val biz = "https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_initMenu.html"
        jar.saveFromResponse(biz.toHttpUrl(), listOf(cookie(biz, "JSESSIONID=jw1; Path=/jwglxt")))
        assertTrue(jar.hasJwglxtSession())
    }

    /**
     * 真账号那一轮登录失败的**根因**：`SessionStore.clientFor` 建客户端时从头到尾没挂
     * `.cookieJar(jar)` —— 于是 OkHttp 一个 Cookie 都不发，统一身份认证每跳都是新会话，
     * 票都发了还是被弹回认证页；业务请求也全是未登录。这条测试把「客户端必须挂这个账号的 jar」
     * 钉死，以后谁改成按 host 共享客户端都会红。
     */
    @Test
    fun `会话的客户端挂的是这个账号的 jar`() {
        val store = SessionStore()
        val jar = AccountCookieJar()
        val s = store.open(1L, "202300000000", "jwglxt.haut.edu.cn", jar)
        assertSame(jar, s.client.cookieJar)
        assertEquals("https://jwglxt.haut.edu.cn", s.baseUrl)
    }
}
