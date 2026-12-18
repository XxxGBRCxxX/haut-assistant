package com.haut.assistant.fitness

import com.haut.assistant.net.NetResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TiceApiTest {
    @Test fun tokenIsParsedOnlyOnSuccess() {
        assertEquals("abc123", TiceParser.token("""{"status":1,"code":"abc123"}"""))
        assertNull(TiceParser.token("""{"status":0,"info":"网络异常"}"""))
        assertNull(TiceParser.token("not json"))
    }

    @Test fun loginStatusMapsToSuccessAndRejection() {
        assertTrue(TiceParser.parseLogin("""{"status":1,"info":"登录成功"}""") is NetResult.Ok)
        val bad = TiceParser.parseLogin("""{"status":0,"info":"密码错误"}""")
        assertTrue(bad is NetResult.Rejected)
        assertEquals("密码错误", (bad as NetResult.Rejected).message)
        val expired = TiceParser.parseLogin("""{"status":-1}""")
        assertTrue(expired is NetResult.NeedLogin)
    }

    @Test fun scoreKeepsRawScoreGradeAndTotal() {
        val body = """{"status":1,"data":{"student_name":"测试同学","student_num":"2026001","studentYear":"2026年","total_score":"51.9","total_grade":"不及格","report_type":"正常","report_desc":"暂无","lack_show_score_msg":0,"free_show_score_msg":0,"bmi_score":"165.3/85.4","bmi_score2":"60","bmi_grade":"肥胖","vc_score":"3735","vc_score2":"70","vc_grade":"及格","50m_score":"7.2","50m_score2":"78","50m_grade":"及格","run_score":"4分41秒","run_score2":"50","run_grade":"不及格"}}"""
        val r = TiceParser.parseScore(body)
        assertTrue(r is NetResult.Ok)
        val s = (r as NetResult.Ok).data
        assertEquals("测试同学", s.name)
        assertEquals("51.9", s.totalScore)
        assertEquals("不及格", s.totalGrade)
        assertEquals(4, s.items.size)
        val bmi = s.items.first { it.title.startsWith("身高体重") }
        assertEquals("165.3/85.4", bmi.raw)
        assertEquals("60", bmi.score)
        assertEquals("肥胖", bmi.grade)
    }

    @Test fun numericTotalScoreIsRoundedToOneDecimal() {
        val body = """{"status":1,"data":{"total_score":51.899999999999999,"total_grade":"不及格"}}"""
        val s = (TiceParser.parseScore(body) as NetResult.Ok).data
        assertEquals("51.9", s.totalScore)
        val whole = (TiceParser.parseScore("""{"status":1,"data":{"total_score":60.0}}""") as NetResult.Ok).data
        assertEquals("60", whole.totalScore)
    }

    @Test fun emptyYearAndExpiredSessionAreDifferent() {
        assertTrue(TiceParser.parseScore("""{"status":1,"data":[]}""") is NetResult.Rejected)
        assertTrue(TiceParser.parseScore("""{"status":-1,"info":"请登录"}""") is NetResult.NeedLogin)
        val rejected = TiceParser.parseScore("""{"status":0,"info":"系统维护"}""")
        assertTrue(rejected is NetResult.Rejected)
        assertEquals("系统维护", (rejected as NetResult.Rejected).message)
    }
}
