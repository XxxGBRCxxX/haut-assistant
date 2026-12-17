package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 节假日离校（`jjrlfxapp`）的纯逻辑测试（2026-12-14）。
 *
 * 素材按学校前端脚本与真回包的形状拼成假数据：状态接口
 * `{"code":"0","data":{"PAGE":"WDJ"}}`，列表接口 `datas.xsdjlsjlbg.rows`。
 */
class XgxtHolidayTest {

    private fun index(param: String): String = "{\"code\":\"0\",\"data\":{\"PAGE\":\"$param\"}}"

    private fun list(vararg rows: String): String =
        "{\"code\":\"0\",\"datas\":{\"xsdjlsjlbg\":{\"totalSize\":" + rows.size +
            ",\"pageNumber\":1,\"pageSize\":10,\"rows\":[" + rows.joinToString(",") + "]}}}"

    @Test
    fun `请求地址与表单体照学校脚本`() {
        assertEquals("requestParamStr={}", XgxtHoliday.INDEX_BODY)
        assertEquals("pageSize=10&pageNumber=1&querySetting=[]", XgxtHoliday.LIST_BODY)
        assertEquals("/" + XgxtHoliday.INDEX_SHOW_PATH, XgxtHoliday.INDEX_PATH)
        assertEquals("/" + XgxtHoliday.LIST_SHOW_PATH, XgxtHoliday.LIST_PATH)
        assertTrue(XgxtHoliday.INDEX_PATH.endsWith("getStuIndexPage.do"))
        assertTrue(XgxtHoliday.LIST_PATH.endsWith("xsdjlsjlbg.do"))
        assertEquals("0", XgxtHoliday.OK_CODE)
        assertEquals(20, XgxtHoliday.MAX_ROWS)
        assertEquals(10, XgxtHoliday.MAX_FIELDS)
    }

    @Test
    fun `当前状态的三种代码说成人话`() {
        assertEquals("未登记（需要登记）", XgxtHoliday.statusText("WDJ"))
        assertEquals("已登记", XgxtHoliday.statusText("YDJ"))
        assertEquals("无需登记", XgxtHoliday.statusText("WXDJ"))
        assertEquals("已登记", XgxtHoliday.statusText(" ydj "))
    }

    @Test
    fun `认不出的状态不猜成无需登记 原样说出来`() {
        val s = XgxtHoliday.statusText("XYZ")
        assertTrue(s.contains("没认出来"))
        assertTrue(s.contains("XYZ"))
        assertFalse(s.contains("无需登记"))
    }

    @Test
    fun `状态接口成功读成三档`() {
        val w = XgxtHoliday.parseIndex(index("WDJ"))
        assertTrue(w is XgxtHoliday.IndexResult.Ok)
        assertEquals("WDJ", (w as XgxtHoliday.IndexResult.Ok).code)
        assertEquals("未登记（需要登记）", w.text)
        val y = XgxtHoliday.parseIndex(index("YDJ"))
        assertEquals("已登记", (y as XgxtHoliday.IndexResult.Ok).text)
    }

    @Test
    fun `状态接口缺 PAGE 或错码都算失败`() {
        val missing = XgxtHoliday.parseIndex("{\"code\":\"0\",\"data\":{}}")
        assertTrue(missing is XgxtHoliday.IndexResult.Failed)
        assertTrue((missing as XgxtHoliday.IndexResult.Failed).why.contains("当前登记状态"))
        val bad = XgxtHoliday.parseIndex("{\"code\":\"500\",\"msg\":\"学年学期参数错误\"}")
        assertTrue(bad is XgxtHoliday.IndexResult.Failed)
        assertEquals("学年学期参数错误", (bad as XgxtHoliday.IndexResult.Failed).why)
    }

    @Test
    fun `登录页与非 JSON 都是失败或需登录`() {
        val login = XgxtHoliday.parseIndex("<html>统一身份认证</html>")
        assertTrue(login is XgxtHoliday.IndexResult.NeedLogin)
        val login2 = XgxtHoliday.parseList("<html>统一身份认证 请登录</html>")
        assertTrue(login2 is XgxtHoliday.ListResult.NeedLogin)
        val half = XgxtHoliday.parseIndex("{\"code\":\"0\",\"data\":{")
        assertTrue(half is XgxtHoliday.IndexResult.Failed)
        val empty = XgxtHoliday.parseList("")
        assertTrue(empty is XgxtHoliday.ListResult.Failed)
    }

    @Test
    fun `登记历史为空是空不是失败`() {
        val r = XgxtHoliday.parseList(list())
        assertTrue(r is XgxtHoliday.ListResult.Empty)
        assertEquals(XgxtHoliday.EMPTY_NOTE, (r as XgxtHoliday.ListResult.Empty).note)
    }

    @Test
    fun `有记录时按中文字段显示 节假日当标题`() {
        val body = list(
            "{\"JJRDM_DISPLAY\":\"2026年国庆节\",\"SHZT_DISPLAY\":\"已通过\",\"DJRQ\":\"2026-09-28\"," +
                "\"YJFXRQ\":\"2026-10-07\",\"LXRQ\":\"2026-09-30\",\"LXYYDM_DISPLAY\":\"旅游\"," +
                "\"QXMDD\":\"某市\",\"QKSM\":\"回家\",\"BZ\":\"无\",\"DJXN_DISPLAY\":\"2026-2027学年\"}"
        )
        val r = XgxtHoliday.parseList(body)
        assertTrue(r is XgxtHoliday.ListResult.Ok)
        val rows = (r as XgxtHoliday.ListResult.Ok).rows
        assertEquals(1, rows.size)
        assertEquals("2026年国庆节", rows[0].title)
        val fields = rows[0].fields.toMap()
        assertEquals("已通过", fields["审核状态"])
        assertEquals("2026-09-28", fields["登记日期"])
        assertEquals("2026-10-07", fields["预计返校日期"])
        assertEquals("旅游", fields["离校原因"])
        assertEquals("某市", fields["去向目的地"])
        assertEquals("2026-2027学年", fields["登记学年"])
        assertFalse(fields.containsKey("节假日"))
    }

    @Test
    fun `学号手机号姓名这类敏感字段一个都不显示`() {
        val body = list(
            "{\"JJRDM_DISPLAY\":\"寒假\",\"SHZT_DISPLAY\":\"已通过\"," +
                "\"XH\":\"000000000000\",\"XM\":\"某同学\",\"SJH\":\"13000000000\"," +
                "\"JTDH\":\"13000000001\",\"JJLXR\":\"某某\",\"WID\":\"fake-wid\",\"ID\":\"fake-id\"}"
        )
        val r = XgxtHoliday.parseList(body)
        assertTrue(r is XgxtHoliday.ListResult.Ok)
        val row = (r as XgxtHoliday.ListResult.Ok).rows[0]
        assertEquals(listOf("审核状态"), row.fields.map { it.first })
        val all = row.fields.joinToString(" ") { it.first + "=" + it.second }
        assertFalse(all.contains("000000000000"))
        assertFalse(all.contains("某同学"))
        assertFalse(all.contains("13000000000"))
        assertFalse(all.contains("fake-wid"))
    }

    @Test
    fun `一条什么字段都没有就整条丢掉`() {
        val body = list("{\"XM\":\"某同学\"}", "{\"SHZT_DISPLAY\":\"已通过\"}")
        val r = XgxtHoliday.parseList(body)
        assertTrue(r is XgxtHoliday.ListResult.Ok)
        val rows = (r as XgxtHoliday.ListResult.Ok).rows
        assertEquals(1, rows.size)
        assertEquals("已通过", rows[0].title)
    }

    @Test
    fun `记录全是认不出的字段算失败 不装成空`() {
        val r = XgxtHoliday.parseList(list("{\"NOT_A_FIELD\":1}"))
        assertTrue(r is XgxtHoliday.ListResult.Failed)
        assertTrue((r as XgxtHoliday.ListResult.Failed).why.contains("字段名"))
    }

    @Test
    fun `成功但缺登记记录表算失败`() {
        val r = XgxtHoliday.parseList("{\"code\":\"0\",\"datas\":{}}")
        assertTrue(r is XgxtHoliday.ListResult.Failed)
        val noRows = XgxtHoliday.parseList("{\"code\":\"0\",\"datas\":{\"xsdjlsjlbg\":{}}}")
        assertTrue(noRows is XgxtHoliday.ListResult.Failed)
    }

    @Test
    fun `最多画二十条十条字段`() {
        val one = "{\"JJRDM_DISPLAY\":\"节\",\"SHZT_DISPLAY\":\"已通过\",\"DJRQ\":\"2026-09-28\"," +
            "\"YJFXRQ\":\"2026-10-07\",\"LXRQ\":\"2026-09-30\",\"LXYYDM_DISPLAY\":\"旅游\"," +
            "\"QXMDD\":\"某市\",\"QKSM\":\"回家\",\"BZ\":\"无\",\"DJXN_DISPLAY\":\"2026-2027学年\"}"
        val body = list(*Array(25) { one })
        val r = XgxtHoliday.parseList(body)
        assertTrue(r is XgxtHoliday.ListResult.Ok)
        val ok = r as XgxtHoliday.ListResult.Ok
        assertEquals(20, ok.rows.size)
        assertEquals(9, ok.rows[0].fields.size)
        assertTrue(ok.rows[0].fields.size <= XgxtHoliday.MAX_FIELDS)
    }

    @Test
    fun `总结带当前状态与条数`() {
        val body = list("{\"JJRDM_DISPLAY\":\"寒假\",\"SHZT_DISPLAY\":\"已通过\"}")
        val rows = (XgxtHoliday.parseList(body) as XgxtHoliday.ListResult.Ok)
        val r = XgxtHoliday.Result.Ok("YDJ", "已登记", rows.rows, 1)
        val s = XgxtHoliday.headline(r)
        assertTrue(s.contains("已登记"))
        assertTrue(s.contains("1"))
    }
}
