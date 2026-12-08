package com.haut.assistant.net.api

import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Semester
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.ZfHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表接口的解析与 URL 拼接。
 *
 * **只测纯逻辑，不打网络**：这一层最怕的不是「请求失败」（失败了界面上会说），
 * 而是「解析把课画错格子」——那是一个用户不会发现、但全程都错的 bug。
 *
 * 解析用的 api 只借它一个空会话（不起请求），所以这里不需要 mock 任何东西。
 */
class TimetableParseTest {

    private val api = TimetableApi(com.haut.assistant.net.SessionStore().open(1L, "2021", "jwglxt.haut.edu.cn"))

    private fun parse(body: String): NetResult<List<Course>> = api.parse(body, Semester("2023-2024", "3"))

    @Test
    fun periodRange_parsesRange() {
        assertEquals(3 to 4, api.periodRange("3-4"))
        assertEquals(3 to 3, api.periodRange("3"))
        assertEquals(1 to 2, api.periodRange(" 1~2 "))
        // 认不出必须是 0，绝不能默认成第 1 节
        assertEquals(0 to 0, api.periodRange(""))
        assertEquals(0 to 0, api.periodRange("上午"))
    }

    @Test
    fun periodRange_reversedBecomesSingle() {
        assertEquals(4 to 4, api.periodRange("4-2"))
    }

    @Test
    fun periodRange_threePartTakesFirstTwo() {
        assertEquals(1 to 2, api.periodRange("1-2-3"))
    }

    @Test
    fun parse_basicRow() {
        val body = """
        {"kbList":[
          {"kcmc":"高等数学","xqj":"1","jcs":"1-2","zcd":"1-16","cdmc":"教1-101","xm":"张三","kch":"M001","xf":"5"}
        ]}
        """.trimIndent()
        val r = parse(body)
        assertTrue(r is NetResult.Ok)
        val list = (r as NetResult.Ok).data
        assertEquals(1, list.size)
        val c = list[0]
        assertEquals("高等数学", c.name)
        assertEquals("张三", c.teacher)
        assertEquals("M001", c.code)
        assertEquals(1, c.sections.size)
        assertEquals(1, c.sections[0].day)
        assertEquals(1, c.sections[0].startPeriod)
        assertEquals(2, c.sections[0].endPeriod)
        assertEquals("1-16", c.sections[0].weeks)
        assertEquals("教1-101", c.sections[0].room)
        assertTrue(c.occursInWeek(16))
        assertFalse(c.occursInWeek(17))
    }

    @Test
    fun parse_dropsOutOfRangeWeekday() {
        // xqj=8 是教务的「时间待定」，塞进第 8 列会让整张表错位
        val body = """{"kbList":[{"kcmc":"待定课","xqj":"8","jcs":"1-2","zcd":"1-16"}]}"""
        assertEquals(0, (parse(body) as NetResult.Ok).data.size)
    }

    @Test
    fun parse_dropsRowsWithoutPeriods() {
        val body = """{"kbList":[{"kcmc":"没节次","xqj":"2","jcs":"","zcd":"1-16"}]}"""
        assertEquals(0, (parse(body) as NetResult.Ok).data.size)
    }

    @Test
    fun parse_mergesRowsOfSameCourse() {
        val body = """
        {"kbList":[
          {"kcmc":"英语","xqj":"1","jcs":"1-2","zcd":"1-16","cdmc":"A101","xm":"李四"},
          {"kcmc":"英语","xqj":"3","jcs":"5-6","zcd":"1-16","cdmc":"A102","xm":"李四"}
        ]}
        """.trimIndent()
        val list = (parse(body) as NetResult.Ok).data
        assertEquals(1, list.size)
        assertEquals(2, list[0].sections.size)
        assertEquals(listOf(1, 3), list[0].days)
    }

    @Test
    fun parse_keepsDifferentTeacherAsSeparateSection() {
        val body = """
        {"kbList":[
          {"kcmc":"体育","xqj":"2","jcs":"3-4","zcd":"1-8","xm":"王老师"},
          {"kcmc":"体育","xqj":"2","jcs":"3-4","zcd":"1-8","xm":"赵老师"}
        ]}
        """.trimIndent()
        val list = (parse(body) as NetResult.Ok).data
        assertEquals(2, list[0].sections.size)
    }

    @Test
    fun parse_exactDuplicateCollapses() {
        val body = """
        {"kbList":[
          {"kcmc":"物理","xqj":"4","jcs":"1-2","zcd":"1-8","cdmc":"B1","xm":"陈"},
          {"kcmc":"物理","xqj":"4","jcs":"1-2","zcd":"1-8","cdmc":"B1","xm":"陈"}
        ]}
        """.trimIndent()
        assertEquals(1, (parse(body) as NetResult.Ok).data[0].sections.size)
    }

    @Test
    fun parse_unknownWeekTextIsKeptVerbatim() {
        // 认不出的周次必须原样留着：回空串的含义是「每周都上」
        val body = """{"kbList":[{"kcmc":"课","xqj":"1","jcs":"1-2","zcd":"每周都上"}]}"""
        val s = (parse(body) as NetResult.Ok).data[0].sections[0]
        assertEquals("每周都上", s.weeks)
    }

    @Test
    fun parse_oddEvenWeekTextKeepsParity() {
        val body = """{"kbList":[{"kcmc":"课","xqj":"1","jcs":"1-2","zcd":"1-16周(单)"}]}"""
        val s = (parse(body) as NetResult.Ok).data[0].sections[0]
        // 存的是**展开后的真实周号**，所以第 2 周绝不在里面。
        // 这里原来断言的是 "1-15" —— 那是错的：「1-15」会被读成第 1 到第 15 周
        // 每周都上（含 2、4…14 这些双周），等于把单周课排成了每周两次。
        assertEquals("1,3,5,7,9,11,13,15", s.weeks)
        assertFalse(com.haut.assistant.core.time.WeekParser.weeks(s.weeks).contains(2))
        assertTrue(com.haut.assistant.core.time.WeekParser.weeks(s.weeks).contains(15))
        assertFalse(com.haut.assistant.core.time.WeekParser.weeks(s.weeks).contains(16))
    }

    @Test
    fun parse_plainWeekRangeIsCompacted() {
        val body = """{"kbList":[{"kcmc":"课","xqj":"1","jcs":"1-2","zcd":"1-16周"}]}"""
        val s = (parse(body) as NetResult.Ok).data[0].sections[0]
        assertEquals("1-16", s.weeks)
    }

    @Test
    fun parse_emptyListIsSuccessNotError() {
        val r = parse("""{"kbList":[]}""")
        assertTrue(r is NetResult.Ok)
        assertEquals(0, (r as NetResult.Ok).data.size)
    }

    @Test
    fun parse_serverMessageBecomesRejected() {
        val r = parse("""{"success":false,"message":"请先选择学年学期"}""")
        assertTrue(r is NetResult.Rejected)
        assertEquals("请先选择学年学期", (r as NetResult.Rejected).message)
    }

    @Test
    fun parse_nonJsonBecomesFailed() {
        assertTrue(parse("<html>登录</html>") is NetResult.Failed)
    }

    @Test
    fun parse_semesterIsCarriedIntoCourses() {
        val body = """{"kbList":[{"kcmc":"课","xqj":"1","jcs":"1-2","zcd":"1-4"}]}"""
        val c = (parse(body) as NetResult.Ok).data[0]
        assertEquals("2023-2024", c.semester.xnm)
        assertEquals("3", c.semester.xqm)
    }

    @Test
    fun businessUrl_alwaysCarriesRoute() {
        val u = ZfHttp.businessUrl("https://jwglxt.haut.edu.cn", "ABC123", "/kbcx/x.html?gnmkdm=N2151")
        assertTrue(u.startsWith("https://jwglxt.haut.edu.cn/jwglxt/kbcx/x.html"))
        assertTrue(u.contains("gnmkdm=N2151"))
        assertTrue(u.contains("route=ABC123"))
    }

    @Test
    fun businessUrl_noRouteWhenBlank() {
        val u = ZfHttp.businessUrl("https://jwglxt.haut.edu.cn/", "", "/xtgl/index.html")
        assertEquals("https://jwglxt.haut.edu.cn/jwglxt/xtgl/index.html", u)
    }

    @Test
    fun businessUrl_doesNotDoubleJwglxt() {
        val u = ZfHttp.businessUrl("https://a.b", "", "/jwglxt/x.html")
        assertEquals("https://a.b/jwglxt/x.html", u)
    }

    @Test
    fun withRoute_keepsExistingQuery() {
        val u = ZfHttp.withRoute("https://a.b/jwglxt/x.html?gnmkdm=N1", "R")
        assertTrue(u.contains("gnmkdm=N1"))
        assertTrue(u.contains("route=R"))
    }

    @Test
    fun withRoute_doesNotDuplicate() {
        val u = ZfHttp.withRoute("https://a.b/x.html?route=R", "R")
        assertEquals(1, u.split("route=").size - 1)
    }

    @Test
    fun semesterLabels() {
        assertEquals("第一学期", Semester.termLabel("3"))
        assertEquals("第二学期", Semester.termLabel("12"))
        assertEquals("2023-2024 学年 第一学期", Semester("2023-2024", "3").label)
        assertEquals("3", Semester.guess(java.util.GregorianCalendar(2026, 9, 1)).xqm)
        assertEquals("12", Semester.guess(java.util.GregorianCalendar(2026, 2, 1)).xqm)
    }

    /**
     * 没登录 / 还没选过学期时，界面上显示的是「未设置学年学期」。
     *
     * 原来这里拼出来的是 `学年 学期()` —— 空括号看着像程序坏了，
     * 用户也不知道该点哪里（课表页那颗按钮就是它的落点）。
     */
    @Test
    fun emptySemesterDoesNotRenderEmptyParentheses() {
        assertEquals("未设置学年学期", Semester("", "").label)
        assertEquals("学期", Semester.termLabel(""))
        assertEquals("2023-2024 学年 学期", Semester("2023-2024", "").label)
    }

    @Test
    fun loginPageDetection() {
        val s = com.haut.assistant.net.SessionStore().open(1L, "2021", "jwglxt.haut.edu.cn")
        val zf = ZfHttp(s)
        assertTrue(zf.looksLikeLoginPage("<html>统一身份认证</html>", "https://jwglxt.haut.edu.cn/jwglxt/x.html"))
        assertTrue(zf.looksLikeLoginPage("", "https://x/login_slogin.html"))
        assertFalse(zf.looksLikeLoginPage("""{"kbList":[]}""", "https://jwglxt.haut.edu.cn/jwglxt/x.html"))
    }
}
