package com.haut.assistant.campus

import com.haut.assistant.platform.UnipusApi
import com.haut.assistant.platform.UnipusCapture
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * U校园课程列表的解析与接线（2026-12-14）。
 *
 * 三块：
 * 1. JSON 扫描（手写的，不是 org.json —— 单测里 org.json 全是默认值，测不到真东西）；
 * 2. 「空课表」与「字段变了」必须分得开；
 * 3. 路由/入口/存 Cookie 的接线（扫源码，防止只写了一个没人能到得了的页）。
 */
class UnipusCourseTest {

    // ── 1. 真实回包形状 ─────────────────────────────────────────────────────

    private val real = """
        {"code":0,"message":"success","value":[
          {"courseId":353892,
           "courseInstanceId":"course-v2:abc+book1+202609",
           "courseResourceId":20001217658,
           "resourceId":"course-v2:Unipus+book1+202609",
           "courseName":"新视野大学英语（一）",
           "learnState":1,
           "coursePcImage":"https://ucontent.cdn.unipus.cn/edx/x.png"},
          {"courseId":353893,
           "courseInstanceId":"course-v2:def+book2+202609",
           "courseName":"视听说（二）",
           "learnState":0}
        ]}
    """.trimIndent()

    @Test
    fun parses_two_courses_with_name_and_state() {
        val list = UnipusParse.courses(real)
        assertEquals(2, list.size)
        assertEquals(353892L, list[0].courseId)
        assertEquals("course-v2:abc+book1+202609", list[0].instance)
        assertEquals("新视野大学英语（一）", list[0].name)
        assertEquals(1, list[0].learnState)
        assertTrue(list[0].image.endsWith("x.png"))
        assertEquals(0, list[1].learnState)
        assertEquals("", list[1].image)
    }

    @Test
    fun line_shows_state_only_when_we_know_it() {
        val list = UnipusParse.courses(real)
        assertEquals("新视野大学英语（一）", list[0].line)  // learnState=1 认不出 → 不印
        assertEquals("视听说（二） · 还没开始", list[1].line)
    }

    @Test
    fun state_text_only_for_zero() {
        assertEquals("还没开始", UnipusParse.stateText(0))
        assertEquals("", UnipusParse.stateText(1))
        assertEquals("", UnipusParse.stateText(7))
        assertEquals("", UnipusParse.stateText(-1))
    }

    @Test
    fun drops_entries_without_instance_id() {
        val json = """{"value":[{"courseId":1,"courseName":"没实例"},{"courseId":2,"courseInstanceId":"course-v2:x","courseName":"好"}]}"""
        val list = UnipusParse.courses(json)
        assertEquals(1, list.size)
        assertEquals("好", list[0].name)
    }

    @Test
    fun missing_name_falls_back_not_blank() {
        val json = """{"value":[{"courseId":1,"courseInstanceId":"course-v2:x"}]}"""
        assertEquals("(没有课程名)", UnipusParse.courses(json)[0].name)
    }

    @Test
    fun learn_state_absent_is_minus_one_not_zero() {
        // -1 = 回包里没有这个键；不许默认成 0 冒充「还没开始」
        val json = """{"value":[{"courseId":1,"courseInstanceId":"course-v2:x","courseName":"a"}]}"""
        assertEquals(-1, UnipusParse.courses(json)[0].learnState)
        assertEquals("a", UnipusParse.courses(json)[0].line)
    }

    // ── 2. 手写 JSON 扫描的边角 ─────────────────────────────────────────────

    @Test
    fun string_value_with_escaped_quote_and_brace() {
        val json = """{"value":[{"courseInstanceId":"course-v2:a\"b{c}","courseName":"带\"引号\"的课"}]}"""
        val c = UnipusParse.courses(json)
        assertEquals(1, c.size)
        assertEquals("course-v2:a\"b{c}", c[0].instance)
        assertEquals("带\"引号\"的课", c[0].name)
    }

    @Test
    fun nested_object_inside_object_does_not_break_splitting() {
        val json = """{"value":[{"courseInstanceId":"course-v2:a","courseName":"n","extra":{"k":"}"}}]}"""
        val c = UnipusParse.courses(json)
        assertEquals(1, c.size)
        assertEquals("course-v2:a", c[0].instance)
    }

    @Test
    fun empty_or_garbage_json_gives_empty_list() {
        assertEquals(0, UnipusParse.courses("").size)
        assertEquals(0, UnipusParse.courses("not json").size)
        assertEquals(0, UnipusParse.courses("""{"code":0,"value":[]}""").size)
    }

    // ── 3. 「没登录」与「真没课」必须分开说 ──────────────────────────────────

    @Test
    fun empty_note_differs_by_cookie() {
        val noCookie = UnipusParse.emptyNote(false)
        val noCourse = UnipusParse.emptyNote(true)
        assertTrue(noCookie, noCookie.contains("登"))
        assertTrue(noCourse, noCourse.contains("没有课程"))
        assertFalse(noCourse, noCourse.contains("登"))
        assertTrue(noCookie != noCourse)
    }

    // ── 4. UnipusApi 的几个判据 ─────────────────────────────────────────────

    @Test
    fun looks_json() {
        assertTrue(UnipusApi.looksJson("""{"a":1}"""))
        assertTrue(UnipusApi.looksJson("  [1,2]"))
        assertFalse(UnipusApi.looksJson("<html>login</html>"))
        assertFalse(UnipusApi.looksJson(""))
    }

    @Test
    fun has_value_array_distinguishes_schema_change() {
        assertTrue(UnipusApi.hasValueArray("""{"value":[]}"""))
        assertTrue(UnipusApi.hasValueArray("""{"Value":[{}]}"""))
        assertFalse(UnipusApi.hasValueArray("""{"code":0,"data":[]}"""))
    }

    @Test
    fun why_of_names_the_kind_of_failure() {
        assertTrue(UnipusApi.whyOf(java.net.SocketTimeoutException("timeout")).contains("超时"))
        assertTrue(UnipusApi.whyOf(java.net.UnknownHostException("x")).contains("解析不到"))
        assertTrue(UnipusApi.whyOf(IllegalStateException("boom")).contains("boom"))
    }

    @Test
    fun hosts_cover_login_page_and_api() {
        assertTrue(UnipusApi.HOSTS.contains(UnipusApi.HOST))
        assertTrue(UnipusApi.HOSTS.contains("uai.unipus.cn"))
        assertTrue(UnipusApi.URL.startsWith("https://ucloud.unipus.cn/api/tla/courseStudy/courseList"))
        assertFalse("前一版把 host 写成 ucontent 是错的（实测 404）", UnipusApi.URL.contains("ucontent"))
        assertTrue(UnipusApi.INFO_PREFIX.contains("/api/cmgt/course/getCourseResourceInfoById/"))
    }

    // ── 5. 接线（扫源码，防「写了页没人到得了」）────────────────────────────

    private fun src(rel: String): String {
        val f = File("src/main/java/com/haut/assistant/" + rel)
        assertTrue("找不到源码：$rel", f.isFile)
        return f.readText().replace("\r\n", "\n")
    }

    private fun code(text: String): String = text.lines()
        .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
        .joinToString("\n")

    private fun testSrc(rel: String): String {
        val f = File("src/test/java/com/haut/assistant/" + rel)
        assertTrue("找不到源码：$rel", f.isFile)
        return f.readText().replace("\r\n", "\n")
    }

    @Test
    fun route_and_shell_branch_exist() {
        assertTrue(src("ui/Nav.kt").contains("data object UnipusCourses : Route"))
        assertTrue(src("ui/Shell.kt").contains("Route.UnipusCourses -> UnipusCoursesScreen(vm)"))
    }

    @Test
    fun entry_lives_under_school_web() {
        val s = code(src("ui/SchoolWebScreen.kt"))
        assertTrue("入口没挂到校内网页页上", s.contains("nav.push(Route.UnipusCourses)"))
        assertTrue("没有分块标题", s.contains("原生读（不走网页）"))
    }

    @Test
    fun screen_reads_cookie_and_says_the_three_states() {
        val s = code(src("ui/UnipusCoursesScreen.kt"))
        assertTrue("没有从 CookieManager 兜底存 cookie", s.contains("UnipusApi.HOSTS"))
        assertTrue("没有调用接口", s.contains("UnipusApi(ctx).courses(resourceId)"))
        assertTrue("失败态没有", s.contains("State.Problem"))
        assertTrue("空课表文案没走纯逻辑", s.contains("UnipusParse.emptyNote(true)"))
    }

    @Test
    fun embedded_page_saves_platform_cookie() {
        val s = code(src("ui/EmbeddedWebScreen.kt"))
        assertTrue("平台页没存 cookie", s.contains("page.inAppHosts.isNotEmpty() && host.isNotBlank()"))
        assertTrue("存的不是加密偏好", s.contains("SecureStore.putCookie(c, host, jar)"))
    }

    @Test
    fun secure_store_has_cookie_api() {
        val s = code(src("data/prefs/SecureStore.kt"))
        assertTrue(s.contains("fun putCookie(ctx: Context, host: String, header: String): Boolean"))
        assertTrue(s.contains("fun cookieOf(ctx: Context, host: String): String"))
        assertTrue(s.contains("fun removeCookie(ctx: Context, host: String)"))
    }

    // ── 6. jwt 取 openId（2026-12-14 第二批新增）────────────────────────────

    private fun fakeJwt(payload: String): String {
        val enc = java.util.Base64.getUrlEncoder().withoutPadding()
        val head = enc.encodeToString("""{"alg":"RS256"}""".toByteArray())
        val body = enc.encodeToString(payload.toByteArray())
        return head + "." + body + ".sig"
    }

    @Test
    fun jwtFromCookie_picks_the_jwt_segment() {
        val ck = "TGC=abc; SSOExpireTime=1; jwt=eyJh.bb.cc; OTHER=1"
        assertEquals("eyJh.bb.cc", UnipusToken.jwtFromCookie(ck))
        assertEquals("", UnipusToken.jwtFromCookie("TGC=abc; OTHER=1"))
        assertEquals("", UnipusToken.jwtFromCookie(""))
    }

    @Test
    fun openId_comes_out_of_the_payload() {
        val t = fakeJwt("""{"sub":"1","openId":"abc123","username":"u"}""")
        assertEquals("abc123", UnipusToken.openId(t))
        assertEquals("u", UnipusToken.claim(t, "username"))
        assertTrue(UnipusToken.looksJwt(t))
    }

    @Test
    fun missing_claim_returns_blank_not_a_guess() {
        val t = fakeJwt("""{"sub":"1"}""")
        assertEquals("", UnipusToken.openId(t))
        assertEquals("", UnipusToken.claim(t, "nope"))
        assertEquals("", UnipusToken.openId("not-a-jwt"))
        assertFalse(UnipusToken.looksJwt("not-a-jwt"))
        assertFalse(UnipusToken.looksJwt(""))
    }

    @Test
    fun escaped_quote_inside_claim_is_decoded() {
        val t = fakeJwt("""{"openId":"a\"b"}""")
        assertEquals("a\"b", UnipusToken.openId(t))
    }

    @Test
    fun resource_id_must_be_digits() {
        assertTrue(UnipusApi.looksResourceId("20001217658"))
        assertFalse(UnipusApi.looksResourceId(""))
        assertFalse(UnipusApi.looksResourceId("2000 1217658"))
        assertFalse(UnipusApi.looksResourceId("course-v2:Unipus+nhce"))
        assertEquals("39", UnipusApi.APP_ID)
        assertEquals("2", UnipusApi.PLATFORM)
        assertEquals("res.u-cloud", UnipusApi.KEY_RESOURCE)
    }

    @Test
    fun screen_requires_a_resource_id_and_says_why() {
        val s = code(src("ui/UnipusCoursesScreen.kt"))
        assertTrue("没有 ID 输入框", s.contains("课程资源 ID"))
        assertTrue("没有把 ID 记下来", s.contains("api.rememberResourceId(rid)"))
        assertTrue("没有解释为什么要 ID", s.contains("没有「列出全部课程」的接口") || s.contains("courseResourceId"))
        assertTrue("没有无 ID 时的失败态", s.contains("还没有课程资源 ID"))
    }

    @Test
    fun protocol_doc_records_the_real_host_and_the_dead_ends() {
        val f = java.io.File("../../docs/协议文档/10-在线学习平台.md")
        if (!f.isFile) return
        val s = f.readText().replace("\r\n", "\n")
        assertTrue("协议文档没记真 host", s.contains("ucloud.unipus.cn/api/tla/courseStudy/courseList"))
        assertTrue("协议文档没记 code 500 的空体口径", s.contains("server error"))
        assertTrue("协议文档没记 iTEST 换票 500", s.contains("HTTP 500") || s.contains("500"))
        assertTrue("协议文档没记学堂在线 403", s.contains("403"))
    }

    // ── 6. 课程 ID 自动抓（2026-12-14，用户 m02476）────────────────────────────

    @Test
    fun id_comes_out_of_the_address_bar_in_three_shapes() {
        assertEquals(
            "20001217658",
            UnipusCourseId.fromUrl("https://u.unipus.cn/course/study?courseResourceId=20001217658&tab=1")
        )
        assertEquals(
            "20001217658",
            UnipusCourseId.fromUrl("https://u.unipus.cn/study/courseResourceId/20001217658/index")
        )
        assertEquals(
            "20001217658",
            UnipusCourseId.fromUrl(
                "https://ucloud.unipus.cn/api/cmgt/course/getCourseResourceInfoById/20001217658"
            )
        )
        assertEquals(
            "20001217658",
            UnipusCourseId.fromUrl("https://u.unipus.cn/x?a=1&COURSERESOURCEID=20001217658")
        )
    }

    @Test
    fun id_comes_out_of_a_request_body() {
        assertEquals(
            "20001217658",
            UnipusCourseId.fromText("""{"courseResourceId":"20001217658","courseId":353892}""")
        )
        assertEquals(
            "20001217658",
            UnipusCourseId.fromText("""{"courseResourceId":20001217658}""")
        )
        assertEquals(
            "20001217658",
            UnipusCourseId.fromText(
                """POST https://ucloud.unipus.cn/api/tla/courseStudy/courseList """ +
                    """{"courseResourceId":"20001217658"}"""
            )
        )
    }

    @Test
    fun nothing_is_guessed_when_there_is_no_id() {
        assertEquals("", UnipusCourseId.fromUrl(""))
        assertEquals("", UnipusCourseId.fromUrl("https://u.unipus.cn/course/study"))
        // 太短的多半是筛选参数，不是课程 ID
        assertEquals("", UnipusCourseId.fromUrl("https://u.unipus.cn/x?courseResourceId=1"))
        assertEquals("", UnipusCourseId.fromText("""{"courseId":353892}"""))
        assertFalse(UnipusCourseId.looksLikeId("course-v2:Unipus"))
        assertFalse(UnipusCourseId.looksLikeId("1234"))
        assertTrue(UnipusCourseId.looksLikeId("20001217658"))
    }

    @Test
    fun web_screen_captures_the_id_and_remembers_it() {
        val s = code(src("ui/EmbeddedWebScreen.kt"))
        assertTrue("没挂 JS 桥", s.contains("addJavascriptInterface("))
        assertTrue("没按 host 判断要不要挂钩子", s.contains("UnipusCapture.wanted(host)"))
        assertTrue("没注入钩子脚本", s.contains("UnipusCapture.HOOK_JS"))
        assertTrue("没从地址里认 ID", s.contains("UnipusCourseId.fromUrl(url)"))
        assertTrue("没把认到的 ID 存下来", s.contains("UnipusApi.noteCaught("))
        // U校园 是单页应用：换课程只改 URL，onPageFinished 不会再响
        assertTrue("没在单页应用换路由时补一次", s.contains("newProgress % 25 == 0"))
        assertTrue("钩子没做成复用的小函数", s.contains("private fun hookUnipusPage"))
    }

    @Test
    fun capture_only_hooks_unipus_pages() {
        assertTrue(UnipusCapture.wanted("ucloud.unipus.cn"))
        assertTrue(UnipusCapture.wanted("u.unipus.cn"))
        assertTrue(UnipusCapture.wanted("unipus.cn"))
        assertTrue(UnipusCapture.wanted("SSO.UNIPUS.CN"))
        assertFalse(UnipusCapture.wanted("haut.edu.cn"))
        assertFalse(UnipusCapture.wanted("chaoxing.com"))
        assertFalse(UnipusCapture.wanted(""))
        assertFalse("名字里带 unipus 不算", UnipusCapture.wanted("notunipus.cn"))
    }

    @Test
    fun hook_is_read_only_and_guarded() {
        val js = UnipusCapture.HOOK_JS
        assertTrue("没包 XMLHttpRequest.send", js.contains("XMLHttpRequest.prototype.send"))
        assertTrue("没包 fetch", js.contains("window.fetch"))
        assertTrue("没防重复注入", js.contains("__hautCidHooked = true"))
        assertTrue("没把文本回传原生", js.contains("onRequest"))
        assertFalse("钩子不该改请求头", js.contains("setRequestHeader"))
        assertFalse("钩子不该改请求体", js.contains("arguments[0] ="))
    }

    @Test
    fun screen_says_the_id_is_captured_automatically() {
        val s = code(src("ui/UnipusCoursesScreen.kt"))
        assertTrue("页面没说 ID 是自动记下的", s.contains("课程 ID 会自动记下"))
        assertTrue("没有「已记下」的说明", s.contains("已经记下课程资源 ID"))
        assertTrue("仍然只让用户手填", s.contains("自动记不下时可手填"))
        assertTrue("手填框没有被保留为兜底", s.contains("OutlinedTextField("))
    }

    // ── 7. 最近进过的课程（2026-12-14，Alpha 9.78.12）──────────────────────────

    @Test
    fun captured_ids_go_through_the_book_not_straight_to_prefs() {
        val cap = code(src("platform/UnipusCapture.kt"))
        assertTrue("采集路没写进小本子", cap.contains("UnipusApi.noteCaught("))
        assertFalse("采集路绕过了小本子直接写偏好", cap.contains("SecureStore.putCookie("))
        val web = code(src("ui/EmbeddedWebScreen.kt"))
        assertTrue("地址那一路没写进小本子", web.contains("UnipusApi.noteCaught("))
    }

    @Test
    fun api_exposes_the_book() {
        val s = code(src("platform/UnipusApi.kt"))
        assertTrue("没有小本子的键", s.contains("KEY_BOOK"))
        assertTrue("没有最近课程列表", s.contains("fun recentResourceIds()"))
        assertTrue("没有采集入口", s.contains("fun noteCaught("))
        assertTrue("没有删除入口", s.contains("fun forgetResourceId("))
        assertEquals("res.u-cloud", UnipusApi.KEY_RESOURCE)
        assertEquals("res.u-cloud.book", UnipusApi.KEY_BOOK)
    }

    @Test
    fun screen_lets_user_switch_between_recent_courses() {
        val s = code(src("ui/UnipusCoursesScreen.kt"))
        assertTrue("页面没读最近课程", s.contains("api.recentResourceIds()"))
        assertTrue("没有可点的标签", s.contains("AssistChip("))
        assertTrue("标签点下去没切课程", s.contains("rid = id"))
        assertTrue("切过去没记住", s.contains("api.rememberResourceId(id)"))
    }

    @Test
    fun test_class_registered() {
        assertTrue(testSrc("campus/UnipusCourseTest.kt").contains("class UnipusCourseTest"))
    }
}
