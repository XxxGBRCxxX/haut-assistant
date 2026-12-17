package com.haut.assistant.express

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressProtocolTest {
    @Test fun requestUrlCarriesNormalizedNumberAndCompany() {
        val url = ExpressProtocol.requestUrl(" sf123456789 ", "shunfeng", "0.123456")
        assertEquals("www.kuaidi100.com", url.host)
        assertEquals("/query", url.encodedPath)
        assertEquals("shunfeng", url.queryParameter("type"))
        assertEquals("SF123456789", url.queryParameter("postid"))
        assertEquals("0.123456", url.queryParameter("temp"))
        assertEquals("", url.queryParameter("phone"))
    }

    @Test fun tempIsAlwaysSixDecimals() {
        assertEquals("0.000000", ExpressProtocol.tempParam(-1.0))
        assertEquals("0.999999", ExpressProtocol.tempParam(2.0))
        assertTrue(Regex("^0\\.\\d{6}$").matches(ExpressProtocol.tempParam(0.5)))
    }

    @Test fun parsedReplyHasNoFailure() {
        assertNull(ExpressProtocol.failure(200, "{}", true))
    }

    @Test fun httpFailuresAreNotBlamedOnNetwork() {
        assertTrue(ExpressProtocol.failure(403, "", false)!!.contains("拒绝"))
        assertTrue(ExpressProtocol.failure(502, "", false)!!.contains("平台自己出错"))
    }

    @Test fun messageInBodyIsUsedWhenPresent() {
        assertTrue(ExpressProtocol.failure(200, "{\"message\":\"参数错误\"}", false)!!.contains("格式不对"))
    }
}
