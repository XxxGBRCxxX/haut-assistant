package com.haut.assistant.lib

import com.haut.assistant.net.NetResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 「直连没走通 → 改走学校 WebVPN」这条回退路的**两条判据**（2026-10-16 那个真机 bug 的落点）。
 *
 * ## 为什么必须有这个文件
 * 那次 bug 的根因是把**两件事**混成了一件：
 * - 「能不能去试代理」（[LibHttp.neverReachedServer]）—— 这一条**是对的**，
 *   校外的直连被网关截住时回的是一页网页，它判得出来；
 * - 「试完了算不算拿到数据」（[WebVpn.proxyBodyUsable]）—— 这一条**原来不存在**，
 *   老代码只写了 `is NetResult.Ok`，于是票据过期时 WebVPN 那页登录页（200 + HTML）
 *   被当成了「代理成功」，用户看到的是一页网页里的字，补登的机会也被吞掉了。
 * 两条判据现在都是纯函数，这个文件把它们钉死。
 *
 * 夹具全部是 2026-10-15 真打过的正文与真见过的页（原始记录 `_work/lib/WEBVPN_NOTES.md`）。
 * 本文件**只有一处真的碰网络**：`开关关着或没有票据时不碰代理也不补那一句话` 那一条连的是
 * **127.0.0.1 的 1 号端口**（正常机器上必然被拒，只在环回上，不出网）；其余全是纯判据。
 *
 * 正文夹具里的半角双引号一律用 [Q] 拼出来 —— 工程规矩是 Kotlin 字符串里不写半角双引号。
 */
class LibHttpVpnTest {

    private val http = LibHttp(LibHttp.HOST_OPAC, OpacApi.REFERER)

    /** 半角双引号；用来拼 JSON 夹具，免得在字符串字面量里写它 */
    private val Q = 34.toChar()

    private fun json(body: String): String = "{" + body.replace('\'', Q) + "}"

    /**
     * 2026-10-15 真抓下来的那一页（838 字节，带 serviceWorker 的 CAS 中转壳）。
     *
     * 票据过期时 WebVPN 就是把你 302 到这一页，OkHttp 跟完跳转回来是 **200 + 这段 HTML**
     * ——真机截图里用户看到的那一段逐字就是它。
     */
    private val vpnLoginShell =
        "<html><head><script type=text/javascript> if ('serviceWorker' in navigator) {" +
            "navigator.serviceWorker.register('/frontend_static/webvpn/fpx.js')}</script></head>" +
            "<body onload=go()><a href=https://mapp.haut.edu.cn/cas/login" +
            "?service=https%3A%2F%2Fwebvpn.haut.edu.cn%2Frump_frontend%2FloginFromCas%2F" +
            " id=url>统一认证中心跳转中...</a></body></html>"

    /** 校外被学校网络准入页截住时的那种回包（HTTP 200，一页 HTML） */
    private val gatewayShell = "<!DOCTYPE html><html><body>网络准入认证</body></html>"

    /** 真打过的那一份检索回包（`total` 2806，见 notes 第 3 节） */
    private val searchJson = json("'code':0,'msg':null,'data':{'tookTime':38.0,'total':2806,'dataList':[]}")

    // ------------------------------------------------------------ 判据一：能不能去试代理

    @Test
    fun `直连回了一页网页算没走到服务器`() {
        // 校外直连被准入页/网关截住就是这一种，**HTTP 状态还是 200**。
        // 这些接口只回 JSON，回 HTML 就说明业务逻辑没跑 ⇒ 改走代理是安全的。
        assertTrue(LibHttp.neverReachedServer(NetResult.Ok(gatewayShell)))
        assertTrue(LibHttp.neverReachedServer(NetResult.Ok("   \n<html><body>x</body></html>")))
        // 正文里带小于号的 JSON 不算网页（只看**第一个**非空白字符）
        assertFalse(LibHttp.neverReachedServer(NetResult.Ok(json("'msg':'a<b'"))))
    }

    @Test
    fun `正常的 JSON 回包绝不算没走到服务器`() {
        assertFalse(LibHttp.neverReachedServer(NetResult.Ok(searchJson)))
        assertFalse(LibHttp.neverReachedServer(NetResult.Ok("题名: 高等数学.上册")))
        assertFalse(LibHttp.neverReachedServer(NetResult.Ok("")))
    }

    @Test
    fun `一个字节都没收到算而读超时不算`() {
        // 域名解析不出来（校外拿不到校内地址）与连接被拒：请求**没有**到达对面
        assertTrue(LibHttp.neverReachedServer(NetResult.Failed("连不上", UnknownHostException("libspace"))))
        assertTrue(LibHttp.neverReachedServer(NetResult.Failed("连不上", ConnectException("refused"))))
        // ⚠️ 读超时故意不算：分不清「连不上」还是「发出去了没等到回话」，
        // 那种时候对面可能已经把预约落库了，再发一次就是拿同一个动作提交两遍
        assertFalse(LibHttp.neverReachedServer(NetResult.Failed("没回话", SocketTimeoutException())))
        assertFalse(LibHttp.neverReachedServer(NetResult.Failed("断了", IOException("broken pipe"))))
        assertFalse(LibHttp.neverReachedServer(NetResult.Failed("说不清", null)))
    }

    @Test
    fun `服务器答了话的一律不算没走到服务器`() {
        // 这几支都证明「到了服务器」：再走代理毫无意义，对写接口还会提交两遍
        assertFalse(LibHttp.neverReachedServer(NetResult.NeedLogin("需要先登录图书馆")))
        assertFalse(LibHttp.neverReachedServer(NetResult.Rejected(502, "图书馆的服务器回了 502")))
        assertFalse(LibHttp.neverReachedServer(NetResult.Rejected(-1001, "格式看不懂")))
    }

    // ------------------------------------------------------------ 判据二：试完了算不算拿到了数据

    @Test
    fun `票据过期时那页登录页不算拿到数据`() {
        // 这一条就是那次 bug 的正身：200 + 这一页 HTML，老代码当成「代理成功」
        assertFalse(WebVpn.proxyBodyUsable(vpnLoginShell))
        assertFalse(WebVpn.proxyBodyUsable("<title>资源导航登录</title>"))
        assertFalse(WebVpn.proxyBodyUsable("/rump_frontend/login/?next=abc"))
        assertFalse(WebVpn.proxyBodyUsable(gatewayShell))
        assertFalse(WebVpn.proxyBodyUsable(""))
        assertFalse(WebVpn.proxyBodyUsable("  \n "))
    }

    @Test
    fun `代理回来的 JSON 与纯文本才算拿到数据`() {
        assertTrue(WebVpn.proxyBodyUsable(searchJson))
        // 智慧空间那套：`code` 不是 0 也是**拿到了数据**（业务失败由上层说）
        assertTrue(WebVpn.proxyBodyUsable(json("'code':401,'msg':'认证失败'")))
        assertTrue(WebVpn.proxyBodyUsable("题名: 高等数学.上册"))
    }

    // ------------------------------------------------------------ 给用户看的那一句实话

    @Test
    fun `代理也试过那一句逐字就是用户要的那一句`() {
        // 用户 2026-10-16 的截图里正是缺了它：开关开着、票据也有，检索还是回网页，
        // 于是他以为「根本没走代理」。这一句只陈述「试过」，不承诺代理通不通。
        assertEquals("（也试过经学校 WebVPN 转发一次）", LibHttp.PROXY_TRIED_NOTE)
        assertFalse("这句里不许有半角冒号", LibHttp.PROXY_TRIED_NOTE.contains(":"))
        assertFalse("这句里不许有全角冒号", LibHttp.PROXY_TRIED_NOTE.contains("："))
        assertFalse("这句里不许有半角双引号", LibHttp.PROXY_TRIED_NOTE.contains(Q))
        assertFalse("这句里不许有网址", LibHttp.PROXY_TRIED_NOTE.contains("http"))
    }

    @Test
    fun `没发过请求时那几句实话都是空与假`() {
        assertEquals("", http.lastProxyNote())
        assertFalse(http.lastWentViaProxy())
        assertFalse(http.lastWebVpnNeedsRelogin())
        assertFalse(http.isWebVpnAllowed())
        assertNull("没装钩子时这一段整个关着", http.webVpnRelogin)
        // 划一轮之后仍然是空的（轮首清空，谁也没走过代理）
        http.beginRequestRound()
        assertEquals("", http.lastProxyNote())
    }

    @Test
    fun `开关关着或没有票据时不碰代理也不补那一句话`() {
        // 只连 127.0.0.1 的 1 号端口（正常机器上必然被拒，只在环回上，**不出网**）。
        // 两种情况都不该去碰代理：① 开关关着；② 开关开着但**罐里没有票据**。
        // 断言不依赖于那一次到底成没成（有的环境会替你把连接拦掉），只看两件事实：
        //   · `lastWentViaProxy` 说明代理没被用过；
        //   · 失败文案后面**不许**接「也试过经学校 WebVPN 转发一次」（那是一句没根据的话）。
        val off = http.get("http://127.0.0.1:1/never")
        assertFalse("开关关着却去了代理", http.lastWentViaProxy())
        assertFalse("没走代理却说走过了 —— " + off.message(), off.message().contains("WebVPN"))
        assertEquals("", http.lastProxyNote())

        http.webVpn(true)
        val noTicket = http.get("http://127.0.0.1:1/never")
        assertFalse("没有票据却去了代理", http.lastWentViaProxy())
        assertFalse("没走代理却说走过了 —— " + noTicket.message(), noTicket.message().contains("WebVPN"))
        assertEquals("", http.lastProxyNote())
    }

    // ------------------------------------------------------------ 票据本身

    @Test
    fun `票据在不在认的是名字而不是域`() {
        assertFalse(http.hasWebVpnTicket())
        // CAS 那几步会往同一个罐里放 CASTGC：那种不许被当成「WebVPN 登上了」
        http.restoreWebVpn(listOf("haut.edu.cn\t/\tCASTGC\tTGT-x"))
        assertFalse(http.hasWebVpnTicket())
        // 真票据（域 haut.edu.cn、路径 /）才算 —— 代理请求打到 webvpn.haut.edu.cn 时带得上它
        http.restoreWebVpn(listOf("haut.edu.cn\t/\tmy_client_ticket\tJWT-x"))
        assertTrue(http.hasWebVpnTicket())
        // 认不出来的行一律丢掉不猜（工程惯例）
        http.clearWebVpnCookies()
        assertFalse(http.hasWebVpnTicket())
        http.restoreWebVpn(listOf("这一行不是 cookie", "haut.edu.cn\tnot-a-path\tmy_client_ticket\tx"))
        assertFalse(http.hasWebVpnTicket())
    }
}
