package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学工系统协议层里那几段**纯逻辑**的测试（2026-12-08）。
 *
 * 只有能脱网验的部分在这里：认接口、认脚本、排序、把 JSON 读成表、拆 Cookie 头。
 * 网络那一段（[XgxtClient.load]）没测 —— 它要么要真实会话、要么只能打桩到没有意义。
 */
class XgxtClientTest {

    @Test
    fun `认接口时只留学工系统自己那一层`() {
        val js = """
            var a = "/xsxt/sys/xsqjapp/xsqjappController/getXsqjList.do";
            var b = '/xsxt/sys/wjcf/wjcfController/getWjList.do';
            var c = "https://xgxt.haut.edu.cn/xsxt/sys/xsqjapp/*default/index.do";
            var d = "/jwglxt/xtgl/index.do";
        """.trimIndent()
        val paths = XgxtClient.endpointPaths(js)
        assertTrue(paths.contains("xsxt/sys/xsqjapp/xsqjappController/getXsqjList.do"))
        assertTrue(paths.contains("xsxt/sys/wjcf/wjcfController/getWjList.do"))
        // 绝对地址被归一成相对路径（重复的那条只留一次）
        assertEquals(1, paths.count { it.endsWith("index.do") })
        // 教务的接口不算学工系统的
        assertTrue(paths.none { it.startsWith("jwglxt") })
    }

    @Test
    fun `认接口时去重且保序`() {
        val js = "\"/a/xsxt/sys/p/q.do\" \"/a/xsxt/sys/p/q.do\" \"/a/xsxt/sys/p/r.do\""
        assertEquals(
            listOf("xsxt/sys/p/q.do", "xsxt/sys/p/r.do"),
            XgxtClient.endpointPaths(js)
        )
    }

    @Test
    fun `脚本地址按页面地址还原成绝对地址`() {
        val html = """
            <script src="/xsxt/js/app.js?v=3"></script>
            <script src='js/chunk.js'></script>
            <script src="https://cdn.example.com/lib.js"></script>
            <script src="//xgxt.haut.edu.cn/xsxt/js/lazy.js"></script>
        """.trimIndent()
        val urls = XgxtClient.scriptUrls(html)
        assertTrue(urls.contains("https://xgxt.haut.edu.cn/xsxt/js/app.js"))
        assertTrue(urls.contains("https://xgxt.haut.edu.cn/js/chunk.js"))
        assertTrue(urls.contains("https://xgxt.haut.edu.cn/xsxt/js/lazy.js"))
        // 别的域一个都不留（这一层只跟着学工系统自己走）
        assertTrue(urls.none { it.contains("cdn.example.com") })
    }

    @Test
    fun `这一页该先试哪个接口`() {
        val paths = listOf(
            "xsxt/sys/common/saveOrUpdate.do",
            "xsxt/sys/xsqjapp/getXsqjList.do",
            "xsxt/sys/other/page.do",
            "xsxt/sys/other/querySomething.do"
        )
        val ranked = XgxtClient.rankPaths(paths, listOf("xsqj"))
        assertEquals("xsxt/sys/xsqjapp/getXsqjList.do", ranked.first())
        // 写接口排在最后：这一层只读，先试读的
        assertEquals("xsxt/sys/common/saveOrUpdate.do", ranked.last())
    }

    @Test
    fun `数组套对象的回包读成记录`() {
        val json = """
            {"code":0,"data":{"list":[
              {"sqrq":"2026-12-01","qjlx":"病假","zt":"已通过"},
              {"sqrq":"2026-11-20","qjlx":"事假","zt":"待审批"}
            ]}}
        """.trimIndent()
        val records = XgxtClient.records(json)
        assertEquals(2, records.size)
        assertEquals("2026-12-01", records[0].fields.first { it.first == "sqrq" }.second)
        // 标题优先用看起来像「事由/类型」的字段
        assertEquals("病假", records[0].title)
    }

    @Test
    fun `数组直接就是对象列表也认`() {
        val records = XgxtClient.records("""[{"bt":"一"},{"bt":"二"}]""")
        assertEquals(2, records.size)
        assertEquals("一", records[0].title)
    }

    @Test
    fun `坏 JSON 与空数组都回空表`() {
        assertTrue(XgxtClient.records("not json").isEmpty())
        assertTrue(XgxtClient.records("""{"code":0,"data":[]}""").isEmpty())
    }

    @Test
    fun `Cookie 头拆成 haut 域下的 cookie`() {
        val cookies = XgxtClient.cookiesOf("CASTGC=TGT-1; JSESSIONID=abc")
        assertEquals(2, cookies.size)
        assertEquals("CASTGC", cookies[0].name)
        assertEquals("TGT-1", cookies[0].value)
        assertTrue(cookies.all { it.domain == "haut.edu.cn" })
    }

    @Test
    fun `空 Cookie 头回空表`() {
        assertTrue(XgxtClient.cookiesOf("").isEmpty())
        assertTrue(XgxtClient.cookiesOf("   ").isEmpty())
    }
}
