package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 荣誉称号（`rychapp`）的纯逻辑测试（2026-12-14）。
 *
 * 三个接口实测都是 0 条，所以「有记录」的素材是照字段名规则拼的假数据：
 * 表名、成功码都是真回包里抄的。
 */
class XgxtHonorTest {

    private fun ok(kind: XgxtHonor.Kind, vararg rows: String): String =
        "{\"code\":\"0\",\"datas\":{\"" + kind.table + "\":{\"totalSize\":" + rows.size +
            ",\"pageNumber\":1,\"pageSize\":10,\"rows\":[" + rows.joinToString(",") + "]}}}"

    @Test
    fun `三个列表的地址与表名照学校脚本`() {
        assertEquals("/xsxt/sys/rychapp/modules/apply/xsdcxysqrychxx.do", XgxtHonor.Kind.MY.path)
        assertEquals("xsdcxysqrychxx", XgxtHonor.Kind.MY.table)
        assertEquals("/xsxt/sys/rychapp/modules/apply/xsdcxgrrychjxxx.do", XgxtHonor.Kind.INDIVIDUAL.path)
        assertEquals("xsdcxgrrychjxxx", XgxtHonor.Kind.INDIVIDUAL.table)
        assertEquals("/xsxt/sys/rychapp/modules/apply/cxksqjtrych.do", XgxtHonor.Kind.COLLECTIVE.path)
        assertEquals("cxksqjtrych", XgxtHonor.Kind.COLLECTIVE.table)
        assertEquals("pageSize=10&pageNumber=1&querySetting=[]", XgxtHonor.TABLE_BODY)
        assertEquals("0", XgxtHonor.OK_CODE)
        assertEquals(30, XgxtHonor.MAX_ROWS)
        assertEquals(10, XgxtHonor.MAX_FIELDS)
    }

    @Test
    fun `个人荣誉三档筛选的表单体照前端拼法`() {
        assertEquals(
            "pageSize=10&pageNumber=1&querySetting=[]&TJ1=3&TJ2=3&TJ3=3&FHTJ=",
            XgxtHonor.individualBody(XgxtHonor.Filter.ALL)
        )
        assertEquals(
            "pageSize=10&pageNumber=1&querySetting=[]&TJ1=1&TJ2=1&TJ3=1&FHTJ=",
            XgxtHonor.individualBody(XgxtHonor.Filter.MEET)
        )
        assertEquals(
            "pageSize=10&pageNumber=1&querySetting=[]&TJ1=2&TJ2=2&TJ3=2&FHTJ=1",
            XgxtHonor.individualBody(XgxtHonor.Filter.UNMET)
        )
    }

    @Test
    fun `成功且没有记录是空 不是失败`() {
        for (kind in XgxtHonor.Kind.values()) {
            val r = XgxtHonor.parse(ok(kind), kind)
            assertTrue(r is XgxtHonor.Result.Empty)
            val e = r as XgxtHonor.Result.Empty
            assertEquals(kind, e.kind)
            assertEquals(kind.emptyNote, e.note)
            assertEquals(kind.emptyNote, XgxtHonor.headline(r))
        }
    }

    @Test
    fun `有记录时认识的键翻中文 标题取荣誉称号名`() {
        val body = ok(
            XgxtHonor.Kind.MY,
            "{\"RYCHMC_DISPLAY\":\"优秀学生干部\",\"SQZT_DISPLAY\":\"已通过\"," +
                "\"SQRQ\":\"2026-10-01\",\"XN_DISPLAY\":\"2025-2026学年\"," +
                "\"XQ_DISPLAY\":\"第二学期\",\"BZ\":\"校级\"}"
        )
        val r = XgxtHonor.parse(body, XgxtHonor.Kind.MY)
        assertTrue(r is XgxtHonor.Result.Ok)
        val ok = r as XgxtHonor.Result.Ok
        assertEquals(XgxtHonor.Kind.MY, ok.kind)
        assertEquals(1, ok.rows.size)
        assertEquals("优秀学生干部", ok.rows[0].title)
        val fields = ok.rows[0].fields.toMap()
        assertEquals("优秀学生干部", fields["荣誉称号"])
        assertEquals("已通过", fields["申请状态"])
        assertEquals("2026-10-01", fields["申请日期"])
        assertEquals("2025-2026学年", fields["学年"])
        assertEquals("校级", fields["备注"])
    }

    @Test
    fun `学号姓名手机号证件地址邮箱WID这类敏感字段一个都不显示`() {
        val body = ok(
            XgxtHonor.Kind.INDIVIDUAL,
            "{\"RYCHMC\":\"三好学生\",\"XM\":\"某同学\",\"XH\":\"000000000000\"," +
                "\"SJH\":\"13000000000\",\"LXDH\":\"13000000001\",\"SFZH\":\"000000000000000000\"," +
                "\"XXDZ\":\"某省某市某路\",\"EMAIL\":\"fake@example.com\",\"WID\":\"fake-wid\"," +
                "\"USERID\":\"fake-user\",\"UID\":\"fake-uid\",\"ID\":\"fake-id\"}"
        )
        val r = XgxtHonor.parse(body, XgxtHonor.Kind.INDIVIDUAL)
        assertTrue(r is XgxtHonor.Result.Ok)
        val row = (r as XgxtHonor.Result.Ok).rows[0]
        assertEquals("三好学生", row.title)
        assertEquals(listOf("荣誉称号" to "三好学生"), row.fields)
        val all = row.fields.joinToString(" ") { it.first + "=" + it.second }
        assertFalse(all.contains("某同学"))
        assertFalse(all.contains("000000000000"))
        assertFalse(all.contains("13000000000"))
        assertFalse(all.contains("fake@example.com"))
        assertFalse(all.contains("fake-wid"))
        assertFalse(all.contains("fake-user"))
    }

    @Test
    fun `敏感键的判据按分隔符整词比较`() {
        assertTrue(XgxtHonor.isSensitiveKey("XM"))
        assertTrue(XgxtHonor.isSensitiveKey("student_xh"))
        assertTrue(XgxtHonor.isSensitiveKey("SJH_MOBILE"))
        assertTrue(XgxtHonor.isSensitiveKey("SFZH"))
        assertFalse(XgxtHonor.isSensitiveKey("RYCHMC"))
        assertFalse(XgxtHonor.isSensitiveKey("SHZT_DISPLAY"))
        // 整词比较：不把「XMS」这种乱切成 XM
        assertFalse(XgxtHonor.isSensitiveKey("XMS"))
    }

    @Test
    fun `认不出的标量键原样当标签显示`() {
        val body = ok(
            XgxtHonor.Kind.COLLECTIVE,
            "{\"RYCHMC\":\"先进班集体\",\"CUSTOM_FIELD\":\"某值\",\"NUM\":3}"
        )
        val r = XgxtHonor.parse(body, XgxtHonor.Kind.COLLECTIVE)
        assertTrue(r is XgxtHonor.Result.Ok)
        val fields = (r as XgxtHonor.Result.Ok).rows[0].fields.toMap()
        assertEquals("某值", fields["CUSTOM_FIELD"])
        assertEquals("3", fields["NUM"])
        assertEquals("荣誉称号", XgxtHonor.labelOf("RYCHMC"))
    }

    @Test
    fun `嵌套对象与数组不显示 空值跳过`() {
        val body = ok(
            XgxtHonor.Kind.MY,
            "{\"RYCHMC\":\"优秀团员\",\"OBJ\":{\"a\":1},\"ARR\":[1,2],\"BZ\":\"\",\"NONE\":null}"
        )
        val r = XgxtHonor.parse(body, XgxtHonor.Kind.MY)
        assertTrue(r is XgxtHonor.Result.Ok)
        val row = (r as XgxtHonor.Result.Ok).rows[0]
        assertEquals(listOf("荣誉称号" to "优秀团员"), row.fields)
    }

    @Test
    fun `一条记录全是敏感字段就整条丢掉`() {
        val body = ok(
            XgxtHonor.Kind.MY,
            "{\"XM\":\"某同学\",\"XH\":\"000000000000\"}",
            "{\"RYCHMC\":\"优秀团员\",\"SQZT_DISPLAY\":\"待审核\"}"
        )
        val r = XgxtHonor.parse(body, XgxtHonor.Kind.MY)
        assertTrue(r is XgxtHonor.Result.Ok)
        val rows = (r as XgxtHonor.Result.Ok).rows
        assertEquals(1, rows.size)
        assertEquals("优秀团员", rows[0].title)
    }

    @Test
    fun `回包有记录但一条都解析不出算失败 不装成空`() {
        val body = ok(XgxtHonor.Kind.MY, "{\"XM\":\"某同学\"}")
        val r = XgxtHonor.parse(body, XgxtHonor.Kind.MY)
        assertTrue(r is XgxtHonor.Result.Failed)
        assertTrue((r as XgxtHonor.Result.Failed).why.contains("字段名"))
    }

    @Test
    fun `登录页与非 JSON 与半截 JSON 各有结果`() {
        val l1 = XgxtHonor.parse("<html>统一身份认证</html>", XgxtHonor.Kind.MY)
        assertTrue(l1 is XgxtHonor.Result.NeedLogin)
        assertTrue((l1 as XgxtHonor.Result.NeedLogin).why.contains("会话过期"))
        val l2 = XgxtHonor.parse("<html>https://cas/login</html>", XgxtHonor.Kind.MY)
        assertTrue(l2 is XgxtHonor.Result.NeedLogin)
        val l3 = XgxtHonor.parse("hello", XgxtHonor.Kind.MY)
        assertTrue(l3 is XgxtHonor.Result.Failed)
        val l4 = XgxtHonor.parse("{\"code\":\"0\",\"datas\":{", XgxtHonor.Kind.MY)
        assertTrue(l4 is XgxtHonor.Result.Failed)
        val l5 = XgxtHonor.parse("", XgxtHonor.Kind.MY)
        assertTrue(l5 is XgxtHonor.Result.Failed)
    }

    @Test
    fun `错码时原样转述学校的话 没有说明也不编`() {
        val a = XgxtHonor.parse("{\"code\":\"500\",\"msg\":\"学年学期参数错误\"}", XgxtHonor.Kind.MY)
        assertTrue(a is XgxtHonor.Result.Failed)
        assertEquals("学年学期参数错误", (a as XgxtHonor.Result.Failed).why)
        val b = XgxtHonor.parse("{\"code\":\"403\"}", XgxtHonor.Kind.MY)
        assertTrue(b is XgxtHonor.Result.Failed)
        assertTrue((b as XgxtHonor.Result.Failed).why.contains("403"))
    }

    @Test
    fun `成功但缺记录表或记录列表算失败`() {
        val a = XgxtHonor.parse("{\"code\":\"0\",\"datas\":{}}", XgxtHonor.Kind.MY)
        assertTrue(a is XgxtHonor.Result.Failed)
        val b = XgxtHonor.parse(
            "{\"code\":\"0\",\"datas\":{\"xsdcxgrrychjxxx\":{}}}",
            XgxtHonor.Kind.INDIVIDUAL
        )
        assertTrue(b is XgxtHonor.Result.Failed)
    }

    @Test
    fun `最多画三十条十条字段 总结带条数`() {
        val one = "{\"RYCHMC\":\"荣誉\",\"A\":\"1\",\"B\":\"2\",\"C\":\"3\",\"D\":\"4\",\"E\":\"5\"," +
            "\"F\":\"6\",\"G\":\"7\",\"H\":\"8\",\"I\":\"9\",\"J\":\"10\",\"K\":\"11\"}"
        val r = XgxtHonor.parse(ok(XgxtHonor.Kind.MY, *Array(35) { one }), XgxtHonor.Kind.MY)
        assertTrue(r is XgxtHonor.Result.Ok)
        val ok = r as XgxtHonor.Result.Ok
        assertEquals(30, ok.rows.size)
        assertTrue(ok.rows[0].fields.size <= XgxtHonor.MAX_FIELDS)
        assertTrue(XgxtHonor.headline(ok).contains("30"))
        assertTrue(XgxtHonor.headline(ok).contains("我的申请"))
    }

    @Test
    fun `标题按认识的键依次找 都没有才拿第一个字段或兜底`() {
        val o1 = org.json.JSONObject("{\"RYCH_NAME\":\"优秀毕业生\",\"BZ\":\"x\"}")
        val f1 = listOf("备注" to "x")
        assertEquals("优秀毕业生", XgxtHonor.titleOf(o1, f1))
        val o2 = org.json.JSONObject("{\"BZ\":\"x\"}")
        val f2 = listOf("备注" to "x")
        assertEquals("x", XgxtHonor.titleOf(o2, f2))
        val o3 = org.json.JSONObject("{}")
        assertEquals("荣誉称号", XgxtHonor.titleOf(o3, emptyList()))
    }
}
