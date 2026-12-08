package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WebVpn] 的夹具**全部来自 2026-10-15 真打过的地址**（原始记录 `_work/lib/WEBVPN_NOTES.md`）。
 *
 * 这里**一个请求都不发**：编码是纯字符串变换，地址对着实测值逐字比。
 *
 * 正文夹具里的半角双引号一律用 [Q] 拼出来 —— 工程规矩是 Kotlin 字符串里不写半角双引号。
 */
class WebVpnTest {

    private val libspace = "libspace.haut.edu.cn"
    private val wslib = "wslib.haut.edu.cn"

    /** 半角双引号；用来拼 JSON 夹具，免得在字符串字面量里写它 */
    private val Q = 34.toChar()

    private fun json(body: String): String = "{" + body.replace('\'', Q) + "}"

    // ------------------------------------------------------------ 编码：对着实测值逐字比

    @Test
    fun `scheme 段 https 的实测值`() {
        assertEquals("LjE1Mi4yMTQuMTY1LjIxMS4yMTM=", WebVpn.encode("https"))
    }

    @Test
    fun `scheme 段 http 的实测值`() {
        assertEquals("LjE1Mi4yMTQuMTY1LjIxMQ==", WebVpn.encode("http"))
    }

    @Test
    fun `https 与 http 只差末尾那一位`() {
        // 因为 http 是 https 的前缀，多出来那个 s 按 KEY 的下一位加成 115+98=213
        assertEquals(".152.214.165.211", decode(WebVpn.encode("http")))
        assertEquals(".152.214.165.211.213", decode(WebVpn.encode("https")))
    }

    @Test
    fun `书目站 host 段的实测值`() {
        assertEquals(
            "LjE1Ni4yMDMuMTQ3LjIxNC4yMTAuMTQ4LjE0OC4xNTguOTYuMTYwLjE1MC4yMTkuMjE4LjE0OC4yMDAuMTUyLjIxNS4xNDQuMTUxLjE2NQ==",
            WebVpn.encode(libspace)
        )
    }

    @Test
    fun `智慧空间 host 段的实测值`() {
        assertEquals(
            "LjE2Ny4yMTMuMTU3LjIwNC4xOTYuOTcuMTUzLjE1NC4xNjcuMTcyLjk5LjIwMy4yMDIuMjE5LjE0NS4xNTEuMjA4",
            WebVpn.encode(wslib)
        )
    }

    @Test
    fun `带非默认端口的 host 段实测值`() {
        // 实测 connect 请求 a 点 cn 冒号 8443 时，解出来的明文正好是这九个字符
        assertEquals("a.cn:8443", WebVpn.hostSegment("a.cn", 8443))
        assertEquals("LjE0NS4xNDQuMTQ4LjIwOS4xNTYuMTA3LjEwMS4xMDkuMTAx", WebVpn.encode("a.cn:8443"))
    }

    @Test
    fun `默认端口不写端口`() {
        assertEquals(libspace, WebVpn.hostSegment(libspace, 443))
        assertEquals(libspace, WebVpn.hostSegment(libspace, 0))
    }

    // ------------------------------------------------------------ 拼地址：与真打过的那一条逐字相同

    @Test
    fun `书目检索那条代理地址逐字对上实测值`() {
        assertEquals(
            "https://webvpn.haut.edu.cn/webvpn/LjE1Mi4yMTQuMTY1LjIxMS4yMTM=" +
                "/LjE1Ni4yMDMuMTQ3LjIxNC4yMTAuMTQ4LjE0OC4xNTguOTYuMTYwLjE1MC4yMTkuMjE4LjE0OC4yMDAuMTUyLjIxNS4xNDQuMTUxLjE2NQ==" +
                "/meta-local/opac/search/",
            WebVpn.url(libspace, "/meta-local/opac/search/")
        )
    }

    @Test
    fun `智慧空间那条代理地址逐字对上实测值`() {
        // 实测里 connect 回的那一条带 :443，我们不带，两种都通（见 notes 第 3 节）
        assertEquals(
            "https://webvpn.haut.edu.cn/webvpn/LjE1Mi4yMTQuMTY1LjIxMS4yMTM=" +
                "/LjE2Ny4yMTMuMTU3LjIwNC4xOTYuOTcuMTUzLjE1NC4xNjcuMTcyLjk5LjIwMy4yMDIuMjE5LjE0NS4xNTEuMjA4" +
                "/stage-api/api/seatbook/user/mybooking?bookingstatus=0&limit=1&page=1",
            WebVpn.url(wslib, "/stage-api/api/seatbook/user/mybooking?bookingstatus=0&limit=1&page=1")
        )
    }

    @Test
    fun `代理路径以 webvpn 开头且用 https 段`() {
        val p = WebVpn.path(libspace, "/meta-local/opac/bibs/m1/trend")
        assertTrue(p.startsWith("/webvpn/LjE1Mi4yMTQuMTY1LjIxMS4yMTM=/"))
        assertTrue(p.endsWith("/meta-local/opac/bibs/m1/trend"))
    }

    @Test
    fun `结尾那个斜杠必须原样留着`() {
        val withSlash = WebVpn.url(libspace, "/meta-local/opac/search/")
        val without = WebVpn.url(libspace, "/meta-local/opac/search")
        assertTrue(withSlash.endsWith("/meta-local/opac/search/"))
        assertTrue(without.endsWith("/meta-local/opac/search"))
        assertFalse(without.endsWith("/meta-local/opac/search/"))
    }

    @Test
    fun `查询串里的 amp 与等号原样进外层地址`() {
        val u = WebVpn.url(libspace, "/meta-local/opac/search/_suggest?fieldName=all&query=abc&size=3")
        assertTrue(u.endsWith("/meta-local/opac/search/_suggest?fieldName=all&query=abc&size=3"))
        // 两段编码里不许混进 & 与 ?（它们属于外层 URL）；等号只会作为 base64 的补位出现在末尾
        val seg = WebVpn.encode(libspace)
        assertFalse(seg.contains("&"))
        assertFalse(seg.contains("?"))
        assertFalse(seg.dropLastWhile { it == '=' }.contains("="))
    }

    @Test
    fun `查询串里的中文由调用方编码后原样带上`() {
        val encoded = java.net.URLEncoder.encode("高等数学", "UTF-8")
        assertEquals("%E9%AB%98%E7%AD%89%E6%95%B0%E5%AD%A6", encoded)
        val u = WebVpn.url(libspace, "/meta-local/opac/search/_suggest?fieldName=all&query=$encoded&size=3")
        assertTrue(u.endsWith("query=$encoded&size=3"))
        // 中文只出现在 path 与 query 里，host 段永远是 ASCII
        assertFalse(WebVpn.encode(libspace).contains("高"))
    }

    @Test
    fun `不以斜杠开头的路径会自动补一个`() {
        assertEquals(WebVpn.path(libspace, "/x"), WebVpn.path(libspace, "x"))
    }

    @Test
    fun `空路径拼成站点根`() {
        assertTrue(WebVpn.url(libspace, "").endsWith("/"))
    }

    @Test
    fun `host 两边的空白会被去掉`() {
        assertEquals(WebVpn.url(libspace, "/x"), WebVpn.url("  $libspace  ", "  /x  "))
    }

    @Test
    fun `编码段里不会出现加号与斜杠`() {
        val hosts = listOf(libspace, wslib, "a.cn", "www.haut.edu.cn", "mapp.haut.edu.cn", "x1-2.y3.cn")
        for (h in hosts) {
            val seg = WebVpn.encode(h)
            assertFalse("$h 的段里出现了加号", seg.contains("+"))
            assertFalse("$h 的段里出现了斜杠", seg.contains("/"))
        }
    }

    @Test
    fun `密钥是全局常量且长度是三十二`() {
        assertEquals(32, WebVpn.KEY.length)
        assertEquals("0b1cb319285fffc4bb476a5a035af054", WebVpn.KEY)
    }

    @Test
    fun `两个站拼出来的地址互不相同`() {
        assertTrue(WebVpn.url(libspace, "/x") != WebVpn.url(wslib, "/x"))
    }

    // ------------------------------------------------------------ 判页

    @Test
    fun `认得出 WebVPN 自己的登录页`() {
        // 这一份照 2026-10-15 真抓下来的那一页写（原文见 `_work/lib/WEBVPN_NOTES.md` 第 1 点 2）
        val shell = "<html><head><script>navigator.serviceWorker.register('/frontend_static/webvpn/fpx.js')" +
            "</script></head><body onload=go()><a href=https://mapp.haut.edu.cn/cas/login" +
            "?service=https%3A%2F%2Fwebvpn.haut.edu.cn%2Frump_frontend%2FloginFromCas%2F>统一认证中心跳转中...</a></body></html>"
        assertTrue(WebVpn.looksLikeLoginBody(shell))
    }

    @Test
    fun `登录页的另一句硬特征也认得出`() {
        assertTrue(WebVpn.looksLikeLoginBody("<title>资源导航登录</title>"))
        assertTrue(WebVpn.looksLikeLoginBody("/rump_frontend/login/?next=abc"))
    }

    @Test
    fun `正常 JSON 不会被认成登录页`() {
        assertFalse(WebVpn.looksLikeLoginBody(json("'code':0,'msg':null,'data':{'total':2806}")))
        assertFalse(WebVpn.looksLikeLoginBody(""))
    }

    @Test
    fun `一页网页算网关外壳而 JSON 不算`() {
        assertTrue(WebVpn.looksLikeGatewayShell("<!DOCTYPE html><html><body>网络准入</body></html>"))
        assertTrue(WebVpn.looksLikeGatewayShell("   <html><head></head></html>"))
        assertFalse(WebVpn.looksLikeGatewayShell(json("'code':0,'data':{'total':2806}")))
        assertFalse(WebVpn.looksLikeGatewayShell(""))
        assertFalse(WebVpn.looksLikeGatewayShell("   "))
    }

    @Test
    fun `正文里带小于号的 JSON 不会被误判成网页`() {
        // 只有「去掉前导空白后第一个字符就是 <」才算，中间出现 < 不算
        assertFalse(WebVpn.looksLikeGatewayShell(json("'msg':'a<b'")))
    }

    @Test
    fun `登录地址指向 loginFromCas 那个 service`() {
        assertTrue(WebVpn.CAS_ENTRY.startsWith("https://mapp.haut.edu.cn/cas/login?service="))
        assertTrue(WebVpn.CAS_ENTRY.contains("loginFromCas"))
    }

    // ------------------------------------------------------------ 给用户看的话

    @Test
    fun `状态文案按开关与票据分四种`() {
        assertEquals("校外走 WebVPN 关着", WebVpn.statusText(false, false))
        // 关着的时候就算上次被弹回过登录页也只说「关着」（没开这条路，说什么都没用）
        assertEquals("校外走 WebVPN 关着", WebVpn.statusText(false, true, true))
        // 有票据那一档**不许再写「票据还在」**：票据约 59 分钟过期，到期时间落盘就没了，
        // 那句承诺在过期之后是假话（2026-10-16 真机截图里用户正是被它误导）。
        assertEquals(
            "校外走 WebVPN 开着，本机存着一张票据（过没过期要真用一次才知道）",
            WebVpn.statusText(true, true)
        )
        assertFalse("不许再说「票据还在」", WebVpn.statusText(true, true).contains("票据还在"))
        assertTrue(WebVpn.statusText(true, false).contains("还没登录过"))
    }

    @Test
    fun `上次被弹回登录页那一档要说清去重新登一次`() {
        val t = WebVpn.statusText(true, true, true)
        assertTrue("要说清是上次用的时候被弹回", t.contains("上次用的时候被弹回了登录页"))
        assertTrue("要指路去图书馆登录那一页", t.contains("图书馆登录"))
        assertTrue("要说出要重登一次", t.contains("重新登一次"))
        // 有票据 + 没被弹回时才是有票据那一档；被弹回这一档**优先**
        assertFalse(t == WebVpn.statusText(true, true))
        // 没票据时也照样能说（票据没了但上次那一趟被弹回过）
        assertTrue(WebVpn.statusText(true, false, true).contains("重新登一次"))
    }

    // ------------------------------------------------------------ 代理回来的东西算不算数据

    @Test
    fun `代理回来的登录页与网页都不算拿到数据`() {
        // 票据过期时 WebVPN 是 302 到它自己的登录页，OkHttp 跟完跳转是 200 + 这一页 HTML。
        // 早先只判「是不是 200」，于是这一页被当成「代理成功」（真机截图里那句
        // 「图书馆的接口只在校园网里开放」就是这么来的）。
        val vpnLogin = "<html><head><script>navigator.serviceWorker.register('/frontend_static/webvpn/fpx.js')" +
            "</script></head><body onload=go()><a href=https://mapp.haut.edu.cn/cas/login" +
            "?service=https%3A%2F%2Fwebvpn.haut.edu.cn%2Frump_frontend%2FloginFromCas%2F>统一认证中心跳转中...</a></body></html>"
        assertFalse("WebVPN 自己的登录页不算数据", WebVpn.proxyBodyUsable(vpnLogin))
        assertFalse("资源导航登录页不算数据", WebVpn.proxyBodyUsable("<title>资源导航登录</title>"))
        assertFalse("被弹回登录页的 302 地址也不算数据", WebVpn.proxyBodyUsable("/rump_frontend/login/?next=abc"))
        assertFalse("一页网关外壳不算数据", WebVpn.proxyBodyUsable("<!DOCTYPE html><html><body>网络准入</body></html>"))
        assertFalse("空正文不算数据", WebVpn.proxyBodyUsable(""))
        assertFalse("全是空白也不算数据", WebVpn.proxyBodyUsable("   \n  "))
    }

    @Test
    fun `代理回来的 JSON 与纯文本才算拿到数据`() {
        // 真打过的那一份（`_work/lib/WEBVPN_NOTES.md` 第 3 节，200 / total 2806）
        val real = json("'code':0,'msg':null,'data':{'tookTime':38.0,'total':2806,'dataList':[]}")
        assertTrue(WebVpn.proxyBodyUsable(real))
        // 智慧空间那套（RuoYi）也是 JSON，`code` 不是 0 也算「拿到了数据」——
        // 那是**业务上的失败**，由上层按回包说，轮不到这里把它算成「没到服务器」。
        assertTrue(WebVpn.proxyBodyUsable(json("'code':401,'msg':'认证失败'")))
        // 纯文本（将来可能有的非 JSON 接口）也算拿到了东西：判据不是「必须是 JSON」
        assertTrue(WebVpn.proxyBodyUsable("题名: 高等数学.上册"))
    }

    @Test
    fun `路线文案说得出这次是直连还是代理`() {
        assertTrue(WebVpn.routeText(true, true, true).contains("经学校的 WebVPN 转发"))
        assertTrue(WebVpn.routeText(false, true, true).contains("直连"))
        assertTrue(WebVpn.routeText(false, true, false).contains("还没登录"))
        assertEquals("现在是直连", WebVpn.routeText(false, false, false))
    }

    @Test
    fun `给用户看的话里不许有冒号与网址`() {
        val texts = listOf(
            WebVpn.statusText(true, true),
            WebVpn.statusText(true, true, true),
            WebVpn.statusText(true, false, true),
            WebVpn.statusText(true, false),
            WebVpn.statusText(false, false),
            WebVpn.routeText(true, true, true),
            WebVpn.routeText(false, true, true),
            WebVpn.routeText(false, true, false),
            WebVpn.routeText(false, false, false)
        )
        for (t in texts) {
            assertFalse("文案里有半角冒号 $t", t.contains(":"))
            assertFalse("文案里有全角冒号 $t", t.contains("："))
            assertFalse("文案里有网址 $t", t.contains("http"))
            assertFalse("文案里有加粗 $t", t.contains("**"))
        }
    }

    // ------------------------------------------------------------ 小工具

    /** 把一段编码还原成点分十进制明文（只给测试看规律用） */
    private fun decode(segment: String): String =
        String(java.util.Base64.getDecoder().decode(segment), Charsets.UTF_8)
}
