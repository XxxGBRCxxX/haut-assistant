package com.haut.assistant.express

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressCoreTest {
    private val body = """
        {"message":"ok","nu":"773123456789012","ischeck":"1","condition":"F00","com":"yuantong","status":"200","state":"3",
        "data":[
          {"time":"2026-12-11 09:00:00","ftime":"2026-12-11 09:00:00","context":"\u5feb\u4ef6\u5df2\u7b7e\u6536"},
          {"time":"2026-12-10 08:00:00","ftime":"2026-12-10 08:00:00","context":"\u5feb\u4ef6\u5230\u8fbe\u7996\u5dde\u5206\u62e3\u4e2d\u5fc3","location":"郑州"}
        ]}
    """.trimIndent()

    @Test fun parsesTrackingAndState() {
        val s = ExpressCore.parse(body, "773123456789012", "yuantong")
        assertNotNull(s)
        assertEquals("圆通速递", s!!.comName)
        assertEquals(3, s.state)
        assertEquals("已签收", s.stateText)
        assertEquals(2, s.traces.size)
        assertEquals("快件已签收", s.latest!!.detail)
        assertEquals("2026-12-11 09:00:00", s.latest!!.time)
        assertTrue(s.signature.contains("已签收"))
    }

    @Test fun emptyDataIsNotSuccess() {
        assertNull(ExpressCore.parse("""{"status":"200","com":"yuantong","data":[]}""", "1", "yuantong"))
        assertNull(ExpressCore.parse("""{"status":"400","message":"参数错误","data":[]}""", "1", "yuantong"))
        assertNull(ExpressCore.parse("", "1", "yuantong"))
    }

    @Test fun phoneVsNumber() {
        assertTrue(ExpressCore.isPhone("13800138000"))
        assertFalse(ExpressCore.isPhone("773123456789012"))
        assertTrue(ExpressCore.validNumber("SF1234567890123"))
        assertFalse(ExpressCore.validNumber("123"))
        assertFalse(ExpressCore.validNumber("7731#2345"))
    }

    @Test fun prefixCandidatesPutLikelyCompanyFirst() {
        assertEquals("shunfeng", ExpressCore.candidates("SF1234567890123").first().code)
        assertEquals("yuantong", ExpressCore.candidates("YT1234567890123").first().code)
        assertEquals("jd", ExpressCore.candidates("JDV12345678901").first().code)
        assertEquals("jtexpress", ExpressCore.candidates("JT1234567890123").first().code)
        assertEquals(8, ExpressCore.candidates("773123456789012").size)
    }

    @Test fun failureMessageExplainsParameterError() {
        assertTrue(ExpressCore.failureMessage("""{"message":"参数错误","status":"400"}""").contains("格式不对"))
        assertTrue(ExpressCore.failureMessage("""{"status":"400"}""").contains("没查到"))
    }

    @Test fun historyRoundTripAndDedup() {
        val list = listOf(
            ExpressHistory("SF123", "shunfeng", "顺丰速运", 1000L, "派件中", "sig"),
            ExpressHistory("YT123", "yuantong", "圆通速递", 900L, "运输中", "sig2")
        )
        val decoded = ExpressStore.decode(ExpressStore.encode(list))
        assertEquals(list, decoded)
        val next = ExpressStore.add(decoded, ExpressHistory("SF123", "shunfeng", "顺丰速运", 2000L, "已签收", "sig3"))
        assertEquals(2, next.size)
        assertEquals(2000L, next.first().at)
        assertEquals(1, next.count { it.number == "SF123" })
    }
}
