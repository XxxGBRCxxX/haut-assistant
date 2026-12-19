package com.haut.assistant.utilities

import com.haut.assistant.net.NetResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WanxiaoH5Test {

    @Test
    fun deriveKeyUsesTimestampParityAndRandomSuffix() {
        assertEquals("123456ABCDEFGHIJ", WanxiaoH5.deriveKey("1234567890123", "ABCDEFGHIJ"))
        assertEquals("000000ABCDEFGHIJ", WanxiaoH5.deriveKey("2000000000000", "ABCDEFGHIJ"))
    }

    @Test
    fun encryptDecryptRoundTripWithDerivedKey() {
        val key = WanxiaoH5.deriveKey("1797650000000", "R5ND0M9XYZ")
        val plain = """{"cmd":"placeorder","txamt":5000,"subject":"51101"}"""
        val cipher = WanxiaoH5.encrypt(plain, key)
        assertTrue(cipher.isNotBlank())
        assertEquals(plain, WanxiaoH5.decrypt(cipher, key))
    }

    @Test
    fun parseReplyUnwrapsBodyAndChecksResult() {
        val outer = JSONObject()
            .put("result_", true)
            .put("body", """{"orderid":"A1","payurl":"https://pay.example/x"}""")
        val r = WanxiaoH5.parseReply(outer)
        assertTrue(r is NetResult.Ok)
        val ok = r as NetResult.Ok
        assertEquals("A1", ok.data.optString("orderid"))
    }

    @Test
    fun parseReplyReportsServerMessage() {
        val outer = JSONObject()
            .put("result_", false)
            .put("message_", "综合平台预下单签名校验失败")
        val r = WanxiaoH5.parseReply(outer)
        assertTrue(r is NetResult.Rejected)
        assertEquals("综合平台预下单签名校验失败", (r as NetResult.Rejected).message)
    }

    @Test
    fun parseReplyDecryptsJmData() {
        val ts = "1797650000123"
        val rnd = "0123456789"
        val key = WanxiaoH5.deriveKey(ts, rnd)
        val inner = """{"result_":true,"body":"{\"code_\":\"0\",\"body\":\"{\\\"payurl\\\":\\\"https://pay.example/q\\\"}\"}"}"""
        val outer = JSONObject()
            .put("jmData", WanxiaoH5.encrypt(inner, key))
            .put("timestamp", ts)
            .put("randomStr", rnd)
        val r = WanxiaoH5.parseReply(outer)
        assertTrue(r is NetResult.Ok)
        val ok = r as NetResult.Ok
        assertEquals("https://pay.example/q", ok.data.optString("payurl"))
    }

    @Test
    fun orderOfFindsNestedLinks() {
        val root = JSONObject()
            .put("data", JSONObject()
                .put("payUrl", "https://pay.example/page")
                .put("qrCode", "weixin://wxpay/bizpayurl?pr=abc")
                .put("sdkurl", "https://pay.example/sdk.js"))
        val o = WanxiaoH5.orderOf(root)
        assertEquals("https://pay.example/page", o.payUrl)
        assertEquals("weixin://wxpay/bizpayurl?pr=abc", o.qrUrl)
        assertEquals("https://pay.example/sdk.js", o.sdkUrl)
        assertFalse(o.empty)
    }

    @Test
    fun placeOrderValidatesRequiredFieldsWithoutNetwork() {
        val a = WanxiaoH5.placeOrder("", "", "", "", 100, "WeChat", "")
        assertTrue(a is NetResult.Rejected)
        val b = WanxiaoH5.placeOrder("261070100612", "", "51101", "102-19--85-1325", 100, "WeChat", "")
        assertTrue(b is NetResult.Rejected)
        assertTrue((b as NetResult.Rejected).message.contains("outid"))
        val c = WanxiaoH5.placeOrder("261070100612", "o1", "", "102-19--85-1325", 100, "WeChat", "")
        assertTrue(c is NetResult.Rejected)
        assertTrue((c as NetResult.Rejected).message.contains("accode"))
    }
}
