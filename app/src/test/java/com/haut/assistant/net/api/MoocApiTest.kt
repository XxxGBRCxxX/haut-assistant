package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoocApiTest {
    @Test fun studySessionFindsNtesCookie() {
        val c = MoocApi.studySession(listOf("EDUWEBDEVICE=abc; Path=/", "NTESSTUDYSI=deadbeef; Domain=.icourse163.org; Path=/"))
        assertEquals("deadbeef", c)
    }

    @Test fun studySessionMissingIsNull() {
        assertEquals(null, MoocApi.studySession(listOf("OTHER=1")))
    }

    @Test fun parseKeepsRealFieldsAndSkipsBrokenRows() {
        val body = """{"code":0,"result":[{"id":1465564162,"name":"高等数学","schoolName":"南阳师范学院","currentTermId":1475497494,"categoryChannel":"109001"},{"id":0,"name":"无效"},{"id":1,"name":""}]}"""
        val list = MoocApi.parse(body)
        assertEquals(1, list.size)
        assertEquals("高等数学", list[0].name)
        assertEquals("南阳师范学院", list[0].school)
        assertEquals(1475497494L, list[0].termId)
    }

    @Test fun parseRejectsApiError() {
        val e = runCatching { MoocApi.parse("""{"code":-1002,"result":null,"message":"非法跨域请求"}""") }.exceptionOrNull()
        assertTrue(e is IllegalStateException)
        assertTrue(e?.message?.contains("非法跨域请求") == true)
    }

    @Test fun searchUrlEncodesKeyword() {
        val u = MoocApi.searchUrl("高等数学")
        assertTrue(u.startsWith(MoocApi.SEARCH_PAGE))
        assertTrue(!u.contains("高等数学"))
    }
}
