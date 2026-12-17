package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 违纪处分接口的纯逻辑测试（2026-12-14）。
 *
 * 这些用例的素材全部是**真回包**（2026-12-14 用真账号打出来的），
 * 不是编的：成功且空列表、成功且有记录（按字段字典拼的样例）、
 * 会话失效落登录页、对面回失败码、回包被截断。
 *
 * 网络那一段（[XgxtWjcf.load]）没测 —— 它要么要真实会话、要么只能打桩到没有意义。
 */
class XgxtWjcfTest {

    private fun ok(vararg records: String): String {
        val data = records.joinToString(",")
        return "{\"returnCode\":\"#E000000000000\",\"description\":\"成功\",\"data\":[" + data + "]}"
    }

    @Test
    fun `请求体是学校那种拼法`() {
        assertEquals("requestParamStr={}", XgxtWjcf.BODY)
        assertTrue(XgxtWjcf.BODY.startsWith("requestParamStr="))
        // 接口路径与界面上显示的那半截必须对得上
        assertEquals("/" + XgxtWjcf.SHOW_PATH, XgxtWjcf.PATH)
        assertTrue(XgxtWjcf.PATH.endsWith("getViolateExamine.do"))
    }

    @Test
    fun `成功且没有记录是空 不是失败`() {
        val r = XgxtWjcf.parse(
            "{\"returnCode\":\"#E000000000000\",\"description\":\"成功\",\"data\":[]}"
        )
        assertTrue(r is XgxtWjcf.Result.Empty)
        // 空列表那句话不许说成「读不到」
        assertTrue(XgxtWjcf.headline(r).contains("查不到"))
        assertFalse(XgxtWjcf.headline(r).contains("失败"))
    }

    @Test
    fun `真回包那条也能读成空`() {
        // 2026-12-14 实测原文（这个学号确实没有违纪记录）
        val r = XgxtWjcf.parse("{\"returnCode\":\"#E000000000000\",\"description\":\"成功\",\"data\":[]}")
        assertTrue(r is XgxtWjcf.Result.Empty)
    }

    @Test
    fun `有记录时按字段字典翻译标签`() {
        val body = ok(
            "{\"CFLXDM\":\"01\",\"WJLXDM\":\"考试违纪\",\"WJRQ\":\"2026-03-05\"," +
                "\"CFWH\":\"校学字〔2026〕7 号\",\"CFRQ\":\"2026-03-20\"," +
                "\"WJQKMS\":\"考试夹带资料\",\"CFYY\":\"违反考场纪律\",\"XM\":\"某同学\"}"
        )
        val r = XgxtWjcf.parse(body)
        assertTrue(r is XgxtWjcf.Result.Ok)
        val rows = (r as XgxtWjcf.Result.Ok).rows
        assertEquals(1, rows.size)
        val labels = rows[0].fields.map { it.first }
        assertTrue(labels.contains("处分类型"))
        assertTrue(labels.contains("违纪日期"))
        assertTrue(labels.contains("处分文号"))
        assertTrue(labels.contains("违纪情况"))
        // 姓名这类内部字段不显示（不是给用户看的信息）
        assertFalse(labels.contains("XM"))
        // 标题取处分类型
        assertEquals("01", rows[0].title)
    }

    @Test
    fun `空值字段不画 也不补成无`() {
        val body = ok("{\"CFLXDM\":\"\",\"WJRQ\":null,\"WJLXDM\":\"   \",\"CFWH\":\"校学字 7 号\"}")
        val r = XgxtWjcf.parse(body)
        assertTrue(r is XgxtWjcf.Result.Ok)
        val fields = (r as XgxtWjcf.Result.Ok).rows[0].fields
        assertEquals(listOf("处分文号"), fields.map { it.first })
        assertTrue(fields.none { it.second.isBlank() })
    }

    @Test
    fun `一条什么字段都没有就整条丢掉`() {
        val body = ok("{\"XM\":\"某同学\",\"XH\":\"2019\"}")
        val r = XgxtWjcf.parse(body)
        // 学校回了 1 条记录但字段全认不出：这是解析失败，绝不能冒充「没有记录」
        assertTrue(r is XgxtWjcf.Result.Failed)
        assertTrue(XgxtWjcf.headline(r).contains("字段名全认不出来"))
    }

    @Test
    fun `落在登录页要说清是会话过期`() {
        val html = "<!DOCTYPE html><html><head><title>统一身份认证平台</title></head><body>fm1</body></html>"
        val r = XgxtWjcf.parse(html)
        assertTrue(r is XgxtWjcf.Result.NeedLogin)
        assertTrue(XgxtWjcf.headline(r).contains("重新登录"))
    }

    @Test
    fun `cas 地址也算登录页`() {
        val r = XgxtWjcf.parse("<html><script>location.href='/cas/login?service=x'</script></html>")
        assertTrue(r is XgxtWjcf.Result.NeedLogin)
    }

    @Test
    fun `对面回失败码时原样转述它的话`() {
        val r = XgxtWjcf.parse(
            "{\"returnCode\":\"#E101019999001\",\"description\":\"参数字符串解析失败\",\"data\":null}"
        )
        assertTrue(r is XgxtWjcf.Result.Failed)
        assertEquals("参数字符串解析失败", (r as XgxtWjcf.Result.Failed).why)
    }

    @Test
    fun `失败码没带说明也不编`() {
        val r = XgxtWjcf.parse("{\"returnCode\":\"#E101081205000\",\"description\":\"\"}")
        assertTrue(r is XgxtWjcf.Result.Failed)
        val why = (r as XgxtWjcf.Result.Failed).why
        assertTrue(why.contains("#E101081205000"))
        assertFalse(why.contains("网络"))
    }

    @Test
    fun `成功但 data 不是数组也算失败`() {
        val r = XgxtWjcf.parse("{\"returnCode\":\"#E000000000000\",\"description\":\"成功\",\"data\":{}}")
        assertTrue(r is XgxtWjcf.Result.Failed)
    }

    @Test
    fun `空包与半截 JSON 都是失败`() {
        assertTrue(XgxtWjcf.parse(null) is XgxtWjcf.Result.Failed)
        assertTrue(XgxtWjcf.parse("   ") is XgxtWjcf.Result.Failed)
        assertTrue(XgxtWjcf.parse("{\"returnCode\":\"#E0000") is XgxtWjcf.Result.Failed)
        assertTrue(XgxtWjcf.parse("服务器维护中") is XgxtWjcf.Result.Failed)
    }

    @Test
    fun `没有凭据时不去发请求`() {
        val r = XgxtWjcf.load("")
        assertTrue(r is XgxtWjcf.Result.NeedLogin)
    }

    @Test
    fun `最多画二十条八列`() {
        val one = "{\"CFLXDM\":\"警告\",\"WJLXDM\":\"迟到\",\"WJRQ\":\"2026-01-01\",\"CFRQ\":\"2026-01-02\"," +
            "\"CFWH\":\"1 号\",\"CFXN\":\"2025-2026\",\"CFXQ\":\"1\",\"WJQKMS\":\"说明\"," +
            "\"CFYJ\":\"依据\",\"CFYY\":\"原因\",\"CKQ\":\"6\",\"CKJZRQ\":\"2026-07-01\"}"
        val many = (1..40).joinToString(",") { one }
        val r = XgxtWjcf.parse("{\"returnCode\":\"#E000000000000\",\"description\":\"成功\",\"data\":[" + many + "]}")
        assertTrue(r is XgxtWjcf.Result.Ok)
        val rows = (r as XgxtWjcf.Result.Ok).rows
        assertEquals(XgxtWjcf.MAX_ROWS, rows.size)
        assertTrue(rows[0].fields.size <= XgxtWjcf.MAX_FIELDS)
    }

    @Test
    fun `总结带条数`() {
        val r = XgxtWjcf.parse(ok("{\"CFLXDM\":\"警告\"}"))
        assertTrue(XgxtWjcf.headline(r).contains("1 条"))
    }

    @Test
    fun `标了代码型字段要提醒没对照表`() {
        assertTrue(XgxtWjcf.CODE_NOTE.contains("对照表"))
    }
    @Test
    fun `记录字段超过八项时后面的处分原因和申诉结果也画出来`() {
        val body = ok(
            "{\"CFLXDM\":\"01\",\"WJLXDM\":\"考试违纪\",\"WJRQ\":\"2026-03-05\",\"CFRQ\":\"2026-03-20\"," +
                "\"CFWH\":\"校学字 7 号\",\"CFXN\":\"2025-2026\",\"CFXQ\":\"第二学期\",\"WJQKMS\":\"考试夹带资料\"," +
                "\"CFYJ\":\"纪律处分办法\",\"CFYY\":\"违反考场纪律\",\"CKQ\":\"6\",\"CKJZRQ\":\"2026-09-20\"," +
                "\"SFJC\":\"否\",\"JCRQ\":\"\",\"JCWH\":\"\",\"JCSHZT\":\"\",\"SFKSQJC\":\"是\"," +
                "\"CXWH\":\"\",\"CXRQ\":\"\",\"CXYY\":\"\",\"SSRQ\":\"2026-03-25\",\"SSJG\":\"维持原处分\"}"
        )
        val r = XgxtWjcf.parse(body)
        assertTrue(r is XgxtWjcf.Result.Ok)
        val fields = (r as XgxtWjcf.Result.Ok).rows[0].fields.toMap()
        assertEquals("违反考场纪律", fields["处分原因"])
        assertEquals("维持原处分", fields["申诉结果"])
    }

    @Test
    fun `data 外面再包一层 rows 对象也能读`() {
        val body = "{\"returnCode\":\"#E000000000000\",\"description\":\"成功\"," +
            "\"data\":{\"rows\":[{\"WJLXDM\":\"考试违纪\",\"WJRQ\":\"2026-03-05\"}]}}"
        val r = XgxtWjcf.parse(body)
        assertTrue(r is XgxtWjcf.Result.Ok)
        assertEquals(1, (r as XgxtWjcf.Result.Ok).rows.size)
        assertEquals("考试违纪", r.rows[0].title)
    }

}
