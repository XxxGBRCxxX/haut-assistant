package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 请假记录接口的纯逻辑测试（2026-12-14）。
 *
 * 素材按 2026-12-14 真回包的形状拼的（字段名、成功码、`datas.wdqjbg.rows` 嵌套
 * 都是真回包里抄的），值全部换成假数据；真回包样例在 `_work` 里，不进仓库。
 */
class XgxtLeaveTest {

    private fun ok(vararg rows: String): String =
        "{\"code\":\"0\",\"datas\":{\"wdqjbg\":{\"totalSize\":" + rows.size +
            ",\"pageNumber\":1,\"pageSize\":10,\"rows\":[" + rows.joinToString(",") + "]}}}"

    @Test
    fun `请求体与路径照实证回放`() {
        assertEquals("pageSize=10&pageNumber=1&querySetting=[]", XgxtLeave.BODY)
        assertEquals("/" + XgxtLeave.SHOW_PATH, XgxtLeave.PATH)
        assertTrue(XgxtLeave.PATH.endsWith("wdqjbg.do"))
        assertTrue(XgxtLeave.PAGE.contains("xsqjapp"))
        assertEquals("0", XgxtLeave.OK_CODE)
    }

    @Test
    fun `成功且没有记录是空 不是失败`() {
        val r = XgxtLeave.parse(ok())
        assertTrue(r is XgxtLeave.Result.Empty)
        assertTrue(XgxtLeave.headline(r).contains("查不到"))
        assertFalse(XgxtLeave.headline(r).contains("失败"))
    }

    @Test
    fun `有记录时按中文字段显示`() {
        val body = ok(
            "{\"QJLX_DISPLAY\":\"事假\",\"SHZT_DISPLAY\":\"已通过\",\"XJZT_DISPLAY\":\"未销假\"," +
                "\"QJKSRQ\":\"2026-11-13 17:00\",\"QJJSRQ\":\"2026-11-15 19:00\"," +
                "\"QJTS\":2.08,\"SQRQ\":\"2026-11-09 14:09:18\"," +
                "\"XN_DISPLAY\":\"2026-2027学年\",\"XQ_DISPLAY\":\"第一学期\"}"
        )
        val r = XgxtLeave.parse(body)
        assertTrue(r is XgxtLeave.Result.Ok)
        val rows = (r as XgxtLeave.Result.Ok).rows
        assertEquals(1, rows.size)
        val fields = rows[0].fields.toMap()
        assertEquals("事假", fields["请假类型"])
        assertEquals("已通过", fields["审批状态"])
        assertEquals("未销假", fields["销假状态"])
        assertEquals("2026-11-13 17:00", fields["开始时间"])
        assertEquals("2026-11-15 19:00", fields["结束时间"])
        assertEquals("2.08 天", fields["请假天数"])
        assertEquals("2026-11-09 14:09:18", fields["申请时间"])
        assertEquals("2026-2027学年", fields["学年"])
        assertEquals("第一学期", fields["学期"])
        assertEquals("事假", rows[0].title)
    }

    @Test
    fun `学号姓名手机号住址这类敏感字段一个都不显示`() {
        val body = ok(
            "{\"QJLX_DISPLAY\":\"病假\",\"XH\":\"000000000000\",\"XSBH\":\"000000000000\"," +
                "\"XM\":\"某同学\",\"SJH\":\"13000000000\",\"XXDZ\":\"某省某市某路\"," +
                "\"JJLXR\":\"某某\",\"LXDH\":\"13000000001\",\"QJXLH\":\"fake-uuid\",\"SQBH\":\"fake-sqbh\"}"
        )
        val r = XgxtLeave.parse(body)
        assertTrue(r is XgxtLeave.Result.Ok)
        val row = (r as XgxtLeave.Result.Ok).rows[0]
        val labels = row.fields.map { it.first }
        assertEquals(listOf("请假类型"), labels)
        val all = row.fields.joinToString(" ") { it.first + "=" + it.second }
        assertFalse(all.contains("000000000000"))
        assertFalse(all.contains("某同学"))
        assertFalse(all.contains("13000000000"))
        assertFalse(all.contains("fake-uuid"))
        assertFalse(all.contains("fake-sqbh"))
    }

    @Test
    fun `空值字段不画 也不补成无`() {
        val body = ok("{\"QJLX_DISPLAY\":\"\",\"QJJSRQ\":null,\"XN_DISPLAY\":\"   \",\"QJKSRQ\":\"2026-11-13 17:00\"}")
        val r = XgxtLeave.parse(body)
        assertTrue(r is XgxtLeave.Result.Ok)
        val fields = (r as XgxtLeave.Result.Ok).rows[0].fields
        assertEquals(listOf("开始时间"), fields.map { it.first })
        assertTrue(fields.none { it.second.isBlank() })
        assertTrue(fields.none { it.second == "无" })
    }

    @Test
    fun `记录里有东西但字段一个都不认识 不冒充空`() {
        val r = XgxtLeave.parse(ok("{\"foo\":\"bar\",\"baz\":1}"))
        assertTrue(r is XgxtLeave.Result.Failed)
        assertTrue((r as XgxtLeave.Result.Failed).why.contains("字段名"))
    }

    @Test
    fun `失败码如实转述`() {
        val r1 = XgxtLeave.parse("{\"code\":\"1\",\"msg\":\"会话超时\"}")
        assertTrue(r1 is XgxtLeave.Result.Failed)
        assertEquals("会话超时", (r1 as XgxtLeave.Result.Failed).why)
        val r2 = XgxtLeave.parse("{\"code\":\"500\"}")
        assertTrue(r2 is XgxtLeave.Result.Failed)
        assertTrue((r2 as XgxtLeave.Result.Failed).why.contains("500"))
    }

    @Test
    fun `没有记录表或记录列表是失败`() {
        assertTrue(XgxtLeave.parse("{\"code\":\"0\"}") is XgxtLeave.Result.Failed)
        assertTrue(XgxtLeave.parse("{\"code\":\"0\",\"datas\":{}}") is XgxtLeave.Result.Failed)
        assertTrue(
            XgxtLeave.parse("{\"code\":\"0\",\"datas\":{\"wdqjbg\":{}}}") is XgxtLeave.Result.Failed
        )
    }

    @Test
    fun `空包 非 JSON 截断 都回失败`() {
        assertTrue(XgxtLeave.parse(null) is XgxtLeave.Result.Failed)
        assertTrue(XgxtLeave.parse("   ") is XgxtLeave.Result.Failed)
        assertTrue(XgxtLeave.parse("<html>403</html>") is XgxtLeave.Result.Failed)
        assertTrue(XgxtLeave.parse("{\"code\":\"0\",\"datas\":") is XgxtLeave.Result.Failed)
    }

    @Test
    fun `登录页回需要登录`() {
        val r = XgxtLeave.parse(
            "<html><form id=\"fm1\" action=\"/cas/login\">统一身份认证</form></html>"
        )
        assertTrue(r is XgxtLeave.Result.NeedLogin)
    }

    @Test
    fun `总结句说清条数`() {
        val r = XgxtLeave.parse(ok("{\"QJLX_DISPLAY\":\"事假\"}", "{\"QJLX_DISPLAY\":\"病假\"}"))
        assertTrue(XgxtLeave.headline(r).contains("2 条"))
    }
    @Test
    fun `分页请求按页码生成且总数照学校回包`() {
        assertEquals("pageSize=10&pageNumber=3&querySetting=[]", XgxtLeave.bodyFor(3))
        val body = "{\"code\":\"0\",\"datas\":{\"wdqjbg\":{\"totalSize\":23,\"pageNumber\":1,\"pageSize\":10," +
            "\"rows\":[{\"QJLX_DISPLAY\":\"事假\",\"QJKSRQ\":\"2026-11-13 17:00\"}]}}}"
        val r = XgxtLeave.parse(body)
        assertTrue(r is XgxtLeave.Result.Ok)
        val ok = r as XgxtLeave.Result.Ok
        assertEquals(23, ok.total)
        assertEquals(1, ok.rows.size)
        assertTrue(XgxtLeave.headline(ok).contains("23 条"))
    }

    @Test
    fun `审批状态键名拼成 DISPALY 时也认得`() {
        val body = ok("{\"QJLX_DISPLAY\":\"事假\",\"SHZT_DISPALY\":\"已通过\",\"XJZT_DISPLAY\":\"已销假\"}")
        val r = XgxtLeave.parse(body)
        assertTrue(r is XgxtLeave.Result.Ok)
        val fields = (r as XgxtLeave.Result.Ok).rows[0].fields.toMap()
        assertEquals("已通过", fields["审批状态"])
        assertEquals("已销假", fields["销假状态"])
    }

}
