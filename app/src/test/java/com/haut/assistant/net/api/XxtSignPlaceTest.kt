package com.haut.assistant.net.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学习通签到详情里「位置」那一段的解析用例。
 *
 * 用户要的是「先取签到需要的位置，再拿它签回去」—— 所以这一步认不认得出坐标，
 * 直接决定后面能不能签在范围里。这里把两种层级、几组同义字段名都钉住；
 * 认不出时必须回 null（**不编一个坐标**，编出来的点签上去就是「不在签到范围」）。
 */
class XxtSignPlaceTest {

    @Test
    fun `data signInfo 这一层`() {
        val root = JSONObject(
            """{"result":1,"data":{"signInfo":{
                "latitude":"34.8060","longitude":"113.5640",
                "location":"河南工业大学教学楼","range":50}}}"""
        )
        val p = XxtApi.parsePlace(root)!!
        assertEquals("34.8060", p.lat)
        assertEquals("113.5640", p.lon)
        assertEquals("河南工业大学教学楼", p.location)
        assertEquals(50, p.range)
    }

    @Test
    fun `平铺在 data 上也要认`() {
        val root = JSONObject(
            """{"data":{"latitude":"34.8","longitude":"113.5","location":"某处"}}"""
        )
        val p = XxtApi.parsePlace(root)!!
        assertEquals("34.8", p.lat)
        assertEquals("113.5", p.lon)
    }

    @Test
    fun `没有 data 这层 直接在顶层`() {
        val root = JSONObject("""{"latitude":"34.1","longitude":"113.1"}""")
        val p = XxtApi.parsePlace(root)!!
        assertEquals("34.1", p.lat)
    }

    @Test
    fun `字段名同义兜底 lat lon lng address`() {
        val a = XxtApi.parsePlace(JSONObject("""{"data":{"lat":"1.1","lon":"2.2"}}"""))!!
        assertEquals("1.1", a.lat)
        assertEquals("2.2", a.lon)

        val b = XxtApi.parsePlace(JSONObject("""{"data":{"lat":"1.1","lng":"2.2"}}"""))!!
        assertEquals("2.2", b.lon)

        val c = XxtApi.parsePlace(JSONObject("""{"data":{"lat":"1.1","lon":"2.2","address":"某地址"}}"""))!!
        assertEquals("某地址", c.location)
    }

    @Test
    fun `只有地址没有坐标也算拿到了位置`() {
        // 老师可能只在地图上点了个名字，坐标那两项是空串
        val p = XxtApi.parsePlace(JSONObject("""{"data":{"location":"图书馆三楼"}}"""))!!
        assertEquals("图书馆三楼", p.location)
        assertTrue(p.lat.isBlank())
    }

    @Test
    fun `什么都没有就回 null 不编坐标`() {
        assertNull(XxtApi.parsePlace(JSONObject("""{"data":{"foo":1}}""")))
        assertNull(XxtApi.parsePlace(JSONObject("""{}""")))
    }

    @Test
    fun `字面量 null 不算拿到`() {
        // JSONObject.optString 对 JSON null 会给 "null" 这四个字母
        val p = XxtApi.parsePlace(JSONObject("""{"data":{"latitude":null,"longitude":null,"location":null}}"""))
        assertNull(p)
    }

    @Test
    fun `range 缺省是 0`() {
        val p = XxtApi.parsePlace(JSONObject("""{"data":{"latitude":"1","longitude":"2"}}"""))!!
        assertEquals(0, p.range)
    }

    @Test
    fun `从一段分享文本里认出 activeId`() {
        assertEquals("123456789", XxtApi.activeIdOf("https://mobilelearn.chaoxing.com/signDetail?activeId=123456789&x=1"))
        assertEquals("998877", XxtApi.activeIdOf("随便一段 activeId=998877 的文字"))
        assertEquals("", XxtApi.activeIdOf("没有活动号的一段话"))
    }

    @Test
    fun `签到回包里 result 为 1 才算成功`() {
        assertTrue(XxtApi.parseSign("""{"result":1,"msg":"签到成功"}""").ok)
        assertEquals("您已签到", XxtApi.parseSign("""{"result":0,"msg":"您已签到"}""").message)
        // 不是 JSON 时也要说清楚，不能当成功
        assertTrue(!XxtApi.parseSign("<html>portal</html>").ok)
    }
}
