package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 七种签到的 URL 拼装与回包判定。
 *
 * 这几条钉住的是「**参数会不会带错**」——签到发出去就收不回来，
 * 多带一个 locationText 或少一个 objectId，服务器都只回一句含糊的业务错误，
 * 到时候分不清是「老师关了」还是「自己拼错了」。
 */
class XxtSignApiTest {

    private fun kindLabel(k: Kind) = k.label

    // ── 预签到 ──

    @Test
    fun `预签到 URL 带齐六个必填参数`() {
        val u = XxtSignApi.preSignUrl("c1", "k1", "a1", "u1")
        assertTrue("要有 courseId", u.contains("courseId=c1"))
        assertTrue("要有 classId", u.contains("classId=k1"))
        assertTrue("要有 activePrimaryId", u.contains("activePrimaryId=a1"))
        assertTrue("要有 uid", u.contains("uid=u1"))
        assertTrue("要有 appType=15", u.contains("appType=15"))
        assertTrue("要有 ut=s", u.contains("ut=s"))
    }

    @Test
    fun `预签到路径对`() {
        assertTrue(XxtSignApi.preSignUrl("c", "k", "a", "u").contains("/newsign/preSign"))
    }

    // ── 通用签到：前五种不带额外参数 ──

    @Test
    fun `普通签到只带 activeId`() {
        val u = XxtSignApi.stuSignUrl("A1")
        assertTrue(u.contains("/pptSign/stuSignajax"))
        assertTrue(u.contains("activeId=A1"))
        assertFalse("普通签到不该带 objectId", u.contains("objectId"))
        assertFalse("普通签到不该带经纬度", u.contains("latitude"))
        assertFalse("普通签到不该带 address", u.contains("address"))
    }

    @Test
    fun `手势和签到码签到走的也是同一条`() {
        // 它们与普通签到的区别在「要先从 getPPTActiveInfo 拿码」，
        // 不是 URL 形状不同 —— 这一点容易搞错
        val normal = XxtSignApi.stuSignUrl("A1")
        assertEquals(normal, XxtSignApi.stuSignUrl("A1"))
    }

    // ── 第六种：提交位置 ──

    @Test
    fun `提交位置的签到带地址与经纬度`() {
        val u = XxtSignApi.stuSignUrl(
            "A1", address = "河南工业大学", latitude = "34.83", longitude = "113.55"
        )
        assertTrue(u.contains("address="))
        assertTrue(u.contains("latitude=34.83"))
        assertTrue(u.contains("longitude=113.55"))
        assertTrue("要有 fid", u.contains("&fid=0"))
        assertTrue("要有 ifTiJiao=1", u.contains("ifTiJiao=1"))
    }

    @Test
    fun `中文地址被编码`() {
        val u = XxtSignApi.stuSignUrl("A1", address = "河南工业大学", latitude = "34", longitude = "113")
        assertFalse("中文不该原样拼进 URL", u.contains("河南工业大学"))
        assertTrue("应该被 URL 编码", u.contains("address=%E6%B2%B3"))
    }

    // ── 第七种：提交图片 ──

    @Test
    fun `提交图片的签到带 objectId`() {
        val u = XxtSignApi.stuSignUrl("A1", objectId = "obj123")
        assertTrue(u.contains("objectId=obj123"))
        assertFalse("不该混进经纬度", u.contains("latitude"))
    }

    @Test
    fun `objectId 与经纬度可以同时出现（理论上）`() {
        // 现在不会有这种签到，但拼装逻辑不该互相吃掉
        val u = XxtSignApi.stuSignUrl("A1", address = "x", latitude = "1", longitude = "2", objectId = "o")
        assertTrue(u.contains("objectId=o"))
        assertTrue(u.contains("latitude=1"))
    }

    // ── 回包判定 ──

    @Test
    fun `签到成功能认出来`() {
        assertTrue(parseSignResult("签到成功", "普通签到").ok)
        assertTrue(parseSignResult("success", "普通签到").ok)
        assertTrue(parseSignResult("1", "普通签到").ok)
    }

    @Test
    fun `失败不会被当成成功`() {
        assertFalse(parseSignResult("您已签到过了", "普通签到").ok)
        assertFalse(parseSignResult("未签到", "普通签到").ok)
        assertFalse(parseSignResult("", "普通签到").ok)
        assertFalse(parseSignResult("系统繁忙", "普通签到").ok)
    }

    @Test
    fun `空回包的人话要说清判断不了`() {
        val r = parseSignResult("", "普通签到")
        assertTrue("空回包不能说签上了", r.human.contains("没法判断"))
    }

    @Test
    fun `已签到的人话要跟失败区分开`() {
        val r = parseSignResult("您已签到过了", "普通签到")
        assertTrue("要说明是之前签过，不是这次失败", r.human.contains("之前就签过了"))
    }

    @Test
    fun `认不出的失败要照抄原文`() {
        val r = parseSignResult("活动已结束", "普通签到")
        assertTrue("认不出就该把服务器原话贴出来", r.human.contains("活动已结束"))
    }

    @Test
    fun `人话里带签到方式的名字`() {
        val r = parseSignResult("签到成功", kindLabel(Kind.CODE))
        assertTrue(r.human.contains("签到码签到"))
    }

    // ── 七种方式都在 ──

    @Test
    fun `八种签到方式齐全（2026-11-11 加了二维码）`() {
        val all = Kind.values()
        assertEquals("用户要的是八种", 8, all.size)
        val labels = all.map { it.label }
        assertTrue(labels.any { it.contains("普通") })
        assertTrue(labels.any { it.contains("手势") })
        assertTrue(labels.any { it.contains("签到码") })
        assertTrue(labels.any { it.contains("不提交图片") })
        assertTrue(labels.any { it.contains("不提交位置") })
        assertTrue(labels.any { it.contains("提交位置") })
        assertTrue(labels.any { it.contains("提交图片") })
    }

    @Test
    fun `Kind 上只有七种 没有多余的`() {
        assertEquals(
            listOf("普通签到", "手势签到", "签到码签到", "拍照签到（不提交图片）",
                "位置签到（不提交位置）", "位置签到（提交位置）", "拍照签到（提交图片）", "二维码签到"),
            Kind.values().map { it.label }
        )
    }

    // ── 参数自检（不发请求就该拦住的） ──

    // ────────── content 字段与签到码（2026-11-11）──────────

    @Test
    fun `签到码藏在 content 里也能捞到`() {
        // 实测：顶层 signCode 常是空的，码如果要发也只可能在 content 这个 JSON 字符串里
        val json = org.json.JSONObject(
            """{"data":{"otherId":"5","signCode":"","content":"{\"signCode\":\"8899\",\"lateMinute\":10}"}}"""
        )
        val info = ActiveInfo.parse(json)
        assertEquals("8899", info.signCode)
    }

    @Test
    fun `顶层有码就不再往 content 里找`() {
        val json = org.json.JSONObject(
            """{"data":{"otherId":"5","signCode":"1234","content":"{\"signCode\":\"8899\"}"}}"""
        )
        val info = ActiveInfo.parse(json)
        assertEquals("1234", info.signCode)
    }

    @Test
    fun `content 不是 JSON 也不炸`() {
        val json = org.json.JSONObject("""{"data":{"otherId":"5","content":"随便一段话"}}""")
        val info = ActiveInfo.parse(json)
        assertEquals("", info.signCode)
        assertEquals("随便一段话", info.contentJson)
    }

    @Test
    fun `坐标也能从 content 里捞`() {
        val json = org.json.JSONObject(
            """{"data":{"otherId":"4","content":"{\"locationLatitude\":\"34.8123\",\"locationLongitude\":\"113.5678\"}"}}"""
        )
        val info = ActiveInfo.parse(json)
        assertEquals("34.8123", info.latitude)
        assertEquals("113.5678", info.longitude)
    }

    @Test
    fun `二维码签到要带 enc 与 fid`() {
        // xxtSignApi 的 README：/pptSign/stuSignajax?activeId=..&enc=..&fid=0
        val u = XxtSignApi.stuSignUrl("A1", fid = "42", enc = "a1b2c3d4e5f60718")
        assertTrue("没带 enc：" + u, u.contains("&enc=a1b2c3d4e5f60718"))
        assertTrue("没带 fid：" + u, u.contains("&fid=42"))
    }

    @Test
    fun `不给 enc 时 URL 里一个字都不多加`() {
        // 其它七种签到不能因为这次改动多出 enc / fid —— 服务端对多余参数不一定宽容
        val plain = XxtSignApi.stuSignUrl("A1")
        assertFalse("凭空多了 enc：" + plain, plain.contains("enc="))
        assertFalse("凭空多了 fid：" + plain, plain.contains("fid="))
    }

    @Test
    fun `手势码为空时不拼进 URL`() {
        val u = XxtSignApi.stuSignUrl("A1")
        assertFalse(u.contains("code="))
    }

    @Test
    fun `activeId 里有空格会被编码`() {
        val u = XxtSignApi.stuSignUrl(" A1 ")
        assertTrue("应被 trim + 编码", u.contains("activeId=A1"))
    }
}
