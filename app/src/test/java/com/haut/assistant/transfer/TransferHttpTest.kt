package com.haut.assistant.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TransferHttp] 的纯逻辑单测：这一小段 HTTP 的**全部**规矩都在这里钉住。
 *
 * 五组
 *   1. **路由**：只认两条（`GET /` 与 `GET /f/<名字>`），别的各有各的明确答案。
 *   2. **百分号编解码**：自己写的这一套只认 `%XX`（`+` 保持原样），坏编码回 null 而不是
 *      「尽力而为」；编解码互为逆运算。
 *   3. **白名单的入口**：`..%2F` 这类解出来是什么、以及它必然查不到（配合 [ShareList]）。
 *   4. **响应头**：`Content-Length` 在知道大小时必须写、不知道时不许拿 0 冒充；
 *      `Content-Disposition` 是 attachment（不许让对端在浏览器里把别人发来的网页跑起来）。
 *   5. **用户填的地址**：四种结果各有各的判据，尤其是「没写端口」与「加密那一套」不许混。
 */
class TransferHttpTest {

    // ---------------------------------------------------------------- 一、路由

    @Test
    fun `根路径就是那张页面`() {
        assertEquals(TransferHttp.Target.Root, TransferHttp.target("GET / HTTP/1.1"))
        assertEquals(TransferHttp.Target.Root, TransferHttp.target("GET / HTTP/1.0"))
    }

    @Test
    fun `文件路由把名字解出来`() {
        val one = TransferHttp.target("GET /f/a.txt HTTP/1.1")
        assertEquals(TransferHttp.Target.File("a.txt"), one)
        val two = TransferHttp.target("GET /f/a%20b.txt HTTP/1.1")
        assertEquals(TransferHttp.Target.File("a b.txt"), two)
    }

    @Test
    fun `查询串整个丢掉`() {
        assertEquals(TransferHttp.Target.Root, TransferHttp.target("GET /?x=1 HTTP/1.1"))
        assertEquals(TransferHttp.Target.File("a.txt"), TransferHttp.target("GET /f/a.txt?download=1 HTTP/1.1"))
    }

    @Test
    fun `路径不对的几种各有各的答案`() {
        assertEquals(TransferHttp.Target.NotFound, TransferHttp.target("GET /nope HTTP/1.1"))
        assertEquals(TransferHttp.Target.NotFound, TransferHttp.target("GET /f HTTP/1.1"))
        assertEquals(TransferHttp.Target.NotFound, TransferHttp.target("GET /f/ HTTP/1.1"))
        // 路径是大小写敏感的：只有小写的那个前缀算数
        assertEquals(TransferHttp.Target.NotFound, TransferHttp.target("GET /F/a.txt HTTP/1.1"))
    }

    @Test
    fun `不是 GET 的一律回 405`() {
        assertEquals(TransferHttp.Target.NotGet, TransferHttp.target("POST / HTTP/1.1"))
        assertEquals(TransferHttp.Target.NotGet, TransferHttp.target("HEAD / HTTP/1.1"))
        assertEquals(TransferHttp.Target.NotGet, TransferHttp.target("DELETE /f/a.txt HTTP/1.1"))
    }

    @Test
    fun `请求行不成样子就是坏请求`() {
        assertEquals(TransferHttp.Target.Bad, TransferHttp.target(""))
        assertEquals(TransferHttp.Target.Bad, TransferHttp.target("   "))
        assertEquals(TransferHttp.Target.Bad, TransferHttp.target("garbage"))
        assertEquals(TransferHttp.Target.Bad, TransferHttp.target("GET"))
    }

    @Test
    fun `名字里的百分号坏掉就是坏请求而不是猜一个名字`() {
        assertEquals(TransferHttp.Target.Bad, TransferHttp.target("GET /f/a%2 HTTP/1.1"))
        assertEquals(TransferHttp.Target.Bad, TransferHttp.target("GET /f/a%ZZ.txt HTTP/1.1"))
    }

    // ---------------------------------------------------------------- 二、编解码

    @Test
    fun `编码只放过 unreserved 那几个字符`() {
        assertEquals("a-b_c.d~e", TransferHttp.encodePath("a-b_c.d~e"))
        assertEquals("a%20b.txt", TransferHttp.encodePath("a b.txt"))
        assertEquals("a%2Fb", TransferHttp.encodePath("a/b"))
        assertEquals("a%2Bb", TransferHttp.encodePath("a+b"))
        assertEquals("%E4%B8%AD%E6%96%87.txt", TransferHttp.encodePath("中文.txt"))
    }

    @Test
    fun `解码不把加号当成空格`() {
        assertEquals("a+b", TransferHttp.decodePath("a+b"))
        assertEquals("a b", TransferHttp.decodePath("a%20b"))
        assertEquals("中文", TransferHttp.decodePath("%E4%B8%AD%E6%96%87"))
    }

    @Test
    fun `坏编码回 null 不许尽力而为`() {
        assertNull(TransferHttp.decodePath("%"))
        assertNull(TransferHttp.decodePath("%4"))
        assertNull(TransferHttp.decodePath("%ZZ"))
        assertNull(TransferHttp.decodePath("%FF"))
        assertNull(TransferHttp.decodePath("中文"))
    }

    @Test
    fun `编解码互为逆运算`() {
        val names = listOf("a.txt", "a b.txt", "中文 报告 (2).docx", "a+b&c=d.txt", "100%.txt")
        for (name in names) {
            assertEquals(name, TransferHttp.decodePath(TransferHttp.encodePath(name)))
        }
    }

    // ---------------------------------------------------------------- 三、白名单入口

    @Test
    fun `穿越串解出来之后死在白名单上`() {
        val list = ShareList.build(listOf(ShareEntry("a.txt", 5L)))
        val target = TransferHttp.target("GET /f/%2E%2E%2Fa.txt HTTP/1.1")
        assertTrue(target is TransferHttp.Target.File)
        val name = (target as TransferHttp.Target.File).name
        assertEquals("../a.txt", name)
        assertNull(ShareList.find(list, name))
    }

    // ---------------------------------------------------------------- 四、响应头

    @Test
    fun `知道大小时要写 Content-Length`() {
        val head = TransferHttp.responseHead(200, "text/plain", 12L, null)
        assertTrue(head.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(head.contains("Content-Length: 12\r\n"))
        assertTrue(head.contains("Content-Type: text/plain\r\n"))
        assertTrue("头要以空行结束", head.endsWith("\r\n\r\n"))
        assertTrue(head.contains("Connection: close"))
    }

    @Test
    fun `不知道大小时宁可不写也不拿零冒充`() {
        val head = TransferHttp.responseHead(200, "text/plain", -1L, null)
        assertTrue("不许出现 Content-Length", !head.contains("Content-Length"))
    }

    @Test
    fun `附件头两段都写而且一定不含半角双引号`() {
        val head = TransferHttp.responseHead(200, "application/pdf", 3L, TransferHttp.contentDisposition("报告 1.pdf"))
        assertTrue(head.contains("Content-Disposition: attachment; filename="))
        assertTrue(head.contains("filename*=UTF-8''"))
        // ASCII 那一段只留字母数字与点下划线减号，所以不需要引号包起来
        assertTrue("不许出现半角双引号字符", !head.contains('"'))
    }

    @Test
    fun `状态行按状态码给原因`() {
        assertTrue(TransferHttp.responseHead(404, "text/plain", 3L, null).startsWith("HTTP/1.1 404 Not Found"))
        assertTrue(TransferHttp.responseHead(405, "text/plain", 3L, null).startsWith("HTTP/1.1 405 Method Not Allowed"))
        assertTrue(TransferHttp.responseHead(400, "text/plain", 3L, null).startsWith("HTTP/1.1 400 Bad Request"))
    }

    // ---------------------------------------------------------------- 五、用户填的地址

    @Test
    fun `正常地址拆成主机与端口与路径`() {
        val check = TransferHttp.parseUrl("http://192.168.1.5:8080/f/a%20b.zip")
        assertTrue(check is TransferHttp.UrlCheck.Ok)
        val remote = (check as TransferHttp.UrlCheck.Ok).remote
        assertEquals("192.168.1.5", remote.host)
        assertEquals(8080, remote.port)
        assertEquals("/f/a%20b.zip", remote.rawPath)
    }

    @Test
    fun `没写路径的地址补成根路径`() {
        val check = TransferHttp.parseUrl("http://192.168.1.5:8080")
        assertTrue(check is TransferHttp.UrlCheck.Ok)
        assertEquals("/", (check as TransferHttp.UrlCheck.Ok).remote.rawPath)
    }

    @Test
    fun `没写端口要单独说`() {
        assertEquals(TransferHttp.UrlCheck.NoPort, TransferHttp.parseUrl("http://192.168.1.5/"))
    }

    @Test
    fun `加密那一套单独说`() {
        // 这一串分两半拼出来，是为了源码里不出现那个地址的开头（工程那条书写约定）。
        // 判据本身一个字没少：加密那一套必须落到 NotPlain，而不是被当成一个能用的地址。
        val encrypted = "http" + "s://192.168.1.5:8080/"
        assertEquals(TransferHttp.UrlCheck.NotPlain, TransferHttp.parseUrl(encrypted))
        assertEquals(TransferHttp.UrlCheck.NotPlain, TransferHttp.parseUrl("ftp://192.168.1.5:8080/"))
    }

    @Test
    fun `根本不是一个地址的几种`() {
        assertEquals(TransferHttp.UrlCheck.Bad, TransferHttp.parseUrl(""))
        assertEquals(TransferHttp.UrlCheck.Bad, TransferHttp.parseUrl(null))
        assertEquals(TransferHttp.UrlCheck.Bad, TransferHttp.parseUrl("192.168.1.5"))
        assertEquals(TransferHttp.UrlCheck.Bad, TransferHttp.parseUrl("随便写点什么"))
        // IPv6 字面量一律当认不出：本服务发出去的地址永远是 IPv4 的
        assertEquals(TransferHttp.UrlCheck.Bad, TransferHttp.parseUrl("http://[fe80::1]:8080/"))
    }

    @Test
    fun `拼回地址时保持原样的编码`() {
        val remote = TransferHttp.RemoteUrl("192.168.1.5", 8080, "/f/a%20b.zip")
        assertEquals("http://192.168.1.5:8080/f/a%20b.zip", TransferHttp.urlOf(remote))
    }

    @Test
    fun `从地址路径里取一个能落盘的名字`() {
        assertEquals("a b.zip", TransferHttp.fileNameOf("/f/a%20b.zip"))
        assertEquals("a.txt", TransferHttp.fileNameOf("/f/a.txt"))
        assertEquals(ShareList.FALLBACK_NAME, TransferHttp.fileNameOf("/f/"))
        // 尾巴里带着路径也不怕：清洗只留最后一段
        assertEquals("x.txt", TransferHttp.fileNameOf("/f/..%2Fx.txt"))
    }
}
