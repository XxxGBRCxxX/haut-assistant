package com.haut.assistant.express

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 五家的签名、请求拼装与回包解析（2026-12-08）。
 *
 * 这里钉住的是**最容易写反的三样**：签名里「原文在前、密钥在后」、`param` 用原文不用编码串、
 * 以及各家回包里字段名不同但都要落到同一个 [ExpressResult]。
 */
class ExpressProtocolTest {

    // ---------- 签名 ----------

    @Test
    fun 快递100签名是大写MD5且原文在前() {
        // MD5("param" + "key" + "customer") 的大写；写反顺序会得到另一串，这条就是防它
        val sign = ExpressPlatform.kd100Sign("{\"com\":\"sf\"}", "K", "C")
        assertEquals(32, sign.length)
        assertEquals(sign.uppercase(), sign)
        assertTrue(sign != ExpressPlatform.kd100Sign("{\"com\":\"sf\"}", "C", "K"))
    }

    @Test
    fun 快递鸟签名是Base64且长度随输入变() {
        val a = ExpressPlatform.kdniaoSign("{\"a\":1}", "key1")
        val b = ExpressPlatform.kdniaoSign("{\"a\":1}", "key2")
        assertTrue(a != b)
        // Base64 的 MD5 是 16 字节 → 24 个字符（含两个 =）
        assertEquals(24, a.length)
        assertTrue(a.endsWith("=="))
    }

    @Test
    fun 顺丰签名含时间戳所以同一份数据两次不同() {
        val a = ExpressPlatform.sfSign("{\"x\":1}", "1000", "cw")
        val b = ExpressPlatform.sfSign("{\"x\":1}", "1001", "cw")
        assertTrue(a != b)
        assertEquals(24, a.length)
    }

    @Test
    fun base64实现与标准一致() {
        // "abc" → YWJj；"ab" → YWI=；"a" → YQ==
        assertEquals("YWJj", ExpressPlatform.base64("abc".toByteArray()))
        assertEquals("YWI=", ExpressPlatform.base64("ab".toByteArray()))
        assertEquals("YQ==", ExpressPlatform.base64("a".toByteArray()))
    }

    // ---------- 请求拼装 ----------

    @Test
    fun 快递100请求带四个字段且param是原文() {
        val req = ExpressProtocol.kd100Request("SF123", Carrier.SF, "KEY", "CUST")
        assertEquals("https://poll.kuaidi100.com/poll/query.do", req.url)
        assertEquals("CUST", req.form["customer"])
        val param = req.form.getValue("param")
        assertTrue(param.startsWith("{"))
        // 签名必须是对原文 param 算的：自己再算一遍对得上
        assertEquals(ExpressPlatform.kd100Sign(param, "KEY", "CUST"), req.form["sign"])
    }

    @Test
    fun 快递鸟请求类型是8001() {
        val req = ExpressProtocol.kdniaoRequest("123", Carrier.ZTO, "EB", "AK")
        assertEquals("8001", req.form["RequestType"])
        assertEquals("EB", req.form["EBusinessID"])
        assertEquals("2", req.form["DataType"])
    }

    @Test
    fun 顺丰请求带服务码与msgData() {
        val req = ExpressProtocol.sfRequest("SF123", "PID", "CW", "1700000000")
        assertEquals("EXP_RECE_SEARCH_ROUTES", req.form["serviceCode"])
        assertEquals("1700000000", req.form["timestamp"])
        assertTrue(req.form["msgDigest"]!!.isNotEmpty())
    }

    @Test
    fun 阿里云带APPCODE头() {
        val req = ExpressProtocol.aliyunRequest("123", Carrier.SF, "h.example.com", "CODE")
        assertEquals("APPCODE CODE", req.headers["Authorization"])
        assertTrue(req.url.contains("no=123"))
    }

    @Test
    fun 极速数据把appkey放查询串() {
        val req = ExpressProtocol.jisuRequest("123", Carrier.SF, "AK")
        assertTrue(req.url.contains("appkey=AK"))
        assertTrue(req.url.contains("number=123"))
    }

    // ---------- 回包解析 ----------

    @Test
    fun 快递100成功回包() {
        val body = """
            {"message":"ok","state":"5","data":[
              {"time":"2026-12-07 18:00:00","context":"已揽收"},
              {"time":"2026-12-08 09:00:00","context":"派送中"}
            ]}
        """.trimIndent()
        val r = ExpressProtocol.parseKd100(body, "SF1", Carrier.SF)
        assertEquals(Stage.DELIVERING, r.stage)
        assertEquals(2, r.tracks.size)
        assertEquals("派送中", r.tracks.first().text)
        assertEquals("快递100", r.platform)
    }

    @Test
    fun 快递100失败回包把原因带出来() {
        val body = """{"result":false,"returnCode":"503","message":"查询量超限"}"""
        val e = runCatching { ExpressProtocol.parseKd100(body, "SF1", Carrier.SF) }.exceptionOrNull()
        assertTrue(e is ExpressParseException)
        assertTrue(e!!.message!!.contains("次数用完"))
    }

    @Test
    fun 快递鸟成功回包() {
        val body = """
            {"Success":true,"State":"3","Traces":[
              {"AcceptTime":"2026-12-08 10:00:00","AcceptStation":"已签收"}
            ]}
        """.trimIndent()
        val r = ExpressProtocol.parseKdniao(body, "123", Carrier.ZTO)
        assertEquals(Stage.DELIVERED, r.stage)
        assertEquals(1, r.tracks.size)
    }

    @Test
    fun 快递鸟失败回包() {
        val body = """{"Success":false,"Reason":"没有该运单"}"""
        val e = runCatching { ExpressProtocol.parseKdniao(body, "1", Carrier.ZTO) }.exceptionOrNull()
        assertEquals("没有该运单", e?.message)
    }

    @Test
    fun 顺丰要解两层JSON() {
        val inner = JSONObject()
            .put("routeResps", org.json.JSONArray().put(
                JSONObject().put("routes", org.json.JSONArray().put(
                    JSONObject().put("acceptTime", "2026-12-08 09:30").put("remark", "派送中")
                ))
            ))
        val body = JSONObject()
            .put("apiResultCode", "A1000")
            .put("msgData", inner.toString())
            .toString()
        val r = ExpressProtocol.parseSf(body, "SF1")
        assertEquals(Carrier.SF, r.carrier)
        assertEquals(Stage.DELIVERING, r.stage)
        assertEquals("派送中", r.tracks.first().text)
    }

    @Test
    fun 顺丰空msgData当失败() {
        val e = runCatching { ExpressProtocol.parseSf("""{"apiResultCode":"A1000","msgData":""}""", "1") }
            .exceptionOrNull()
        assertTrue(e is ExpressParseException)
    }

    @Test
    fun 阿里云两种回包都认() {
        val a = ExpressProtocol.parseAliyun(
            """{"status":"0","data":[{"time":"2026-12-08 09:00","desc":"派送中"}]}""", "1", Carrier.SF
        )
        assertEquals(Stage.DELIVERING, a.stage)
        val b = ExpressProtocol.parseAliyun(
            """{"result":{"list":[{"time":"2026-12-08 09:00","context":"已签收"}]}}""", "1", Carrier.SF
        )
        assertEquals(Stage.DELIVERED, b.stage)
        val e = runCatching { ExpressProtocol.parseAliyun("""{"foo":1}""", "1", Carrier.SF) }.exceptionOrNull()
        assertTrue(e is ExpressParseException)
    }

    @Test
    fun 极速数据成功与失败() {
        val ok = ExpressProtocol.parseJisu(
            """{"status":"0","result":{"list":[{"time":"2026-12-08 09:00","status":"已揽收"}]}}""", "1", Carrier.SF
        )
        assertEquals(Stage.PICKED, ok.stage)
        val bad = runCatching { ExpressProtocol.parseJisu("""{"status":"1","msg":"key错误"}""", "1", Carrier.SF) }
            .exceptionOrNull()
        assertEquals("key错误", bad?.message)
    }

    @Test
    fun build按平台分派且缺字段会抛() {
        val req = ExpressProtocol.build(
            ExpressPlatform.KD100, "SF1", Carrier.SF, mapOf("key" to "K", "customer" to "C")
        )
        assertTrue(req.form.containsKey("sign"))
        val e = runCatching {
            ExpressProtocol.build(ExpressPlatform.KD100, "SF1", Carrier.SF, mapOf("key" to "K"))
        }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        assertTrue(e!!.message!!.contains("customer"))
    }
}
