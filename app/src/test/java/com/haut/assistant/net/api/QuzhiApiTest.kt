package com.haut.assistant.net.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QuzhiApiTest {
    @Test
    fun `密码取 MD5 大写后十位`() {
        val v = QuzhiApi.passwordValue("123456")
        assertEquals(10, v.length)
        assertEquals(v.uppercase(), v)
        assertEquals("57F20F883E", v)
    }

    @Test
    fun `解析登录会话与 userAccount`() {
        val data = JSONObject(
            """{"loginCode":"LC1","userId":"U1","accountId":"A1","projectId":"P1","telephone":"13800000000","userAccount":{"name":"张三"}}"""
        )
        val s = QuzhiApi.parseSession(JSONObject().put("data", data))
        assertNotNull(s)
        assertEquals("LC1", s!!.loginCode)
        assertEquals("P1", s.projectId)
        assertEquals("张三", s.name)
    }

    @Test
    fun `缺鉴权字段的会话判无效`() {
        val s = QuzhiApi.parseSession(JSONObject("""{"data":{"userId":"U1"}}"""))
        assertNull(s)
        val s2 = QuzhiApi.parseSession(JSONObject("""{"loginCode":"L","userId":"U","accountId":"A","projectId":"P"}"""))
        assertNotNull(s2)
        assertEquals("", s2!!.telephone)
    }

    @Test
    fun `汇总字段合并并保留失败提示`() {
        val wallet = JSONObject("""{"money":"12.5","accountRealMoney":"10","accountGivenMoney":"2.5"}""")
        val info = JSONObject("""{"name":"张三","studentNumber":"261070100612"}""")
        val campus = JSONObject("""{"amount":"30","signStatus":"已签约","studentName":"张三","studentNumber":"261070100612"}""")
        val project = JSONObject("""{"projectName":"河南工业大学"}""")
        val o = QuzhiApi.parseOverview(wallet, info, campus, project, listOf("钱包：超时"))
        assertEquals("张三", o.name)
        assertEquals("261070100612", o.studentNumber)
        assertEquals("河南工业大学", o.projectName)
        assertEquals("12.5", o.walletMoney)
        assertEquals("30", o.campusAmount)
        assertEquals("已签约", o.campusSignStatus)
        assertEquals(1, o.notes.size)
    }

    @Test
    fun `没有字段时不拿零冒充`() {
        val o = QuzhiApi.parseOverview(null, null, null, null)
        assertEquals("", o.walletMoney)
        assertEquals("", o.campusAmount)
        assertEquals(true, o.empty)
    }
}
