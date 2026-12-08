package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工大 AI 的纯逻辑（2026-11-30）。
 *
 * 规则来自 `协议文档/05-河南工业大学教务图书馆AI协议.md` 第三节与 qqbot 的 `ai_cas.py`：
 * 登录地址两层编码、SSE 增量拼接、Dify 要 `inputs.text`。
 */
class AiTextTest {

    @Test
    fun `登录地址两层编码都在`() {
        val url = AiText.loginUrl()
        assertTrue(url.startsWith(AiText.CAS_HOST + "/cas/login?service="))
        // service 与 current 都被 URL 编码过（%3A%2F%2F 是 https:// 的编码）
        assertTrue(url.contains("%3A%2F%2F"))
        // 目标页的 base64 里含 ai-capability-center 的编码痕迹
        assertTrue(url.contains("callback"))
    }

    /**
     * 2026-12-01 的真因回归：`current` **只能编码一次**。
     *
     * 老写法把 base64 的 `current` 先 `URLEncoder.encode` 一次、再编整条 service 一次，
     * 于是 `current` 里的 `=` 变成 `%3D`；CAS 给的票 Dify 不认，静默 302 回登录页，
     * 第二跳的票没有 `current`，callback 解码空值 ⇒ 手机上恒定 500。
     * 电脑端 Node / curl / QQBot 一直是 200，就是因为它们只编码一次。
     */
    @Test
    fun `current 只编码一次，里面不许出现二次编码的痕迹`() {
        val url = AiText.loginUrl()
        // %25 是「%」被再编码一次的特征；出现它说明 current 被编了两遍
        assertFalse("current 被编码了两次：" + url, url.contains("%25"))
        // 取回 service 原文：它应当是 callback?current=<base64 原文>
        val service = AiText.callbackService()
        assertEquals(
            AiText.CALLBACK + "?current=" + AiText.currentOf(),
            service
        )
        // base64 原文解开后是百分号编码过的目标页（只有一层）
        val decoded = String(
            java.util.Base64.getDecoder().decode(AiText.currentOf()),
            Charsets.UTF_8
        )
        assertEquals(AiText.quoteTarget(AiText.TARGET_PAGE), decoded)
        assertTrue(decoded.startsWith("https%3A//chat.haut.edu.cn/"))
        // `current` 与整条 service 原文里都不该出现百分号（百分号只属于最后那次整条编码）
        assertFalse("current 里出现了百分号：" + AiText.currentOf(), AiText.currentOf().contains("%"))
        assertFalse("service 原文里出现了百分号：" + AiText.callbackService(), AiText.callbackService().contains("%"))
    }

    @Test
    fun `quoteTarget 只放行字母数字与短横线下划线与点和波浪线和斜杠`() {
        assertEquals("https%3A//chat.haut.edu.cn/ai-capability-center", AiText.quoteTarget(AiText.TARGET_PAGE))
        assertEquals("a-b_c.d~e/f", AiText.quoteTarget("a-b_c.d~e/f"))
        // 空格与非 ASCII 都按 UTF-8 逐字节编码
        assertEquals("a%20b", AiText.quoteTarget("a b"))
        assertEquals("%E4%B8%AD", AiText.quoteTarget("中"))
    }

    /**
     * 站点默认应用码的真相源：`/` 会 301 到 `/chat/<code>`。
     *
     * 用 `/console/api/apps` 列表第一项会换到另一个应用的票，随后 `chat-messages` 回 400。
     */
    @Test
    fun `从落点里抠站点默认应用码`() {
        assertEquals("8CwKb6wDWZvP5NzQ", AiText.appCodeOfUrl("https://chat.haut.edu.cn/chat/8CwKb6wDWZvP5NzQ"))
        assertEquals("8CwKb6wDWZvP5NzQ", AiText.appCodeOfUrl("https://chat.haut.edu.cn/chat/8CwKb6wDWZvP5NzQ/"))
        // 认不出就回空串（调用方退回常量），不猜
        assertEquals("", AiText.appCodeOfUrl("https://chat.haut.edu.cn/"))
        assertEquals("", AiText.appCodeOfUrl("https://chat.haut.edu.cn/console/api/apps"))
    }

    /**
     * 2026-12-01 用户截图：回答里混进整段网页源码（`<div style="…">` + CSS 声明），
     * 气泡被撑成一屏代码。现在要洗掉，并且**正常正文要完整保留**。
     */
    @Test
    fun `回答里混进的网页源码要剪掉`() {
        val html = "结论：明天第一节是人工智能与大数据通识A，08:30 到 10:05。\n" +
            "<div style=\"font-family: 'Segoe UI'; margin: 0 auto;\">" +
            "<div class=\"responsive-div\" style=\"background: white; padding: 12px;\">" +
            "<span style=\"font-size: 11px; color: #666;\">docs.matrixorigin.cn</span>" +
            "<h3 style=\"margin: 0 0 8px;\"><a href=\"https://x/y.html\">文档标题</a></h3>" +
            "<p style=\"height: 36px;\">指南</p></div></div>"
        val clean = AiText.plainAnswer(html)
        assertTrue("正文要留下", clean.contains("人工智能与大数据通识A"))
        assertFalse("不许再有标签", clean.contains("<div") || clean.contains("<span") || clean.contains("<h3"))
        assertFalse("不许再有 style 声明", clean.contains("font-size:") || clean.contains("background: white"))
        assertTrue("要说明后面的源码被藏了", clean.contains("网页源码已隐藏"))
    }

    @Test
    fun `CSS 声明行与实体也要清掉，长回答要截断`() {
        assertEquals("你好", AiText.plainAnswer("你好&nbsp;"))
        val css = "说明：\ncolor: #666;\nfont-size: 11px;\n结束"
        val clean = AiText.plainAnswer(css)
        assertFalse(clean.contains("color: #666"))
        assertFalse(clean.contains("font-size"))
        assertTrue(clean.contains("说明"))
        // 超长回答截断，并明说截断（不要让一条消息只剩滚动条）
        val long = "啊".repeat(AiText.MAX_ANSWER_CHARS + 500)
        val cut = AiText.plainAnswer(long)
        assertTrue(cut.length <= AiText.MAX_ANSWER_CHARS + 20)
        assertTrue(cut.endsWith("已截断）"))
    }

    @Test
    fun `发给 chat 的 Cookie 不许带 CAS 的票据`() {
        // 2026-12-01 真机 debug 包：每条 chat-messages 都带着 CASTGC/JSESSIONID，
        // 学校 WAF 回了 `<title>waf拦截</title>`
        val all = "JSESSIONID=abc; CASTGC=TGT-1-x; CASPRIVACY=; my_client_ticket=xyz; access_token=eyJxx; SITE_TOTAL_ID=9"
        val send = AiText.chatCookieOf(all)
        assertFalse("不许带 CASTGC", send.contains("CASTGC"))
        assertFalse("不许带 JSESSIONID", send.contains("JSESSIONID"))
        assertFalse("不许带 my_client_ticket", send.contains("my_client_ticket"))
        assertTrue("该留的 access_token 要留", send.contains("access_token=eyJxx"))
        // 什么都没有就回空串（宁可少带）
        assertEquals("", AiText.chatCookieOf(""))
    }

    @Test
    fun `WAF 拦截后重试要用精简提示词，且用户那句原样保留`() {
        val full = "你是助手。\n可用工具：\n- app.dayplan：查某天的课\n- phone.tap：点屏幕\n" +
            "\n## 一大段说明\n" + "啰嗦".repeat(900) + "\n\n[用户问题]\n明天第一节什么课"
        val slim = AiText.slimQuery(full)
        assertTrue("要比原提示词短很多", slim.length < full.length / 5)
        assertTrue(slim.contains("app.dayplan"))
        assertTrue("用户那句要原样保留", slim.endsWith("明天第一节什么课"))
        // 没有 [用户问题] 标记时，退回「整段当问题」也不崩
        assertTrue(AiText.slimQuery("你好").contains("你好"))
    }

    @Test
    fun `服务端历史里的提示词要切掉，只留用户那句`() {
        val q = "你是助手。\n可用工具：\n- app.timetable：查课表\n\n[用户问题]\n告诉我明天的课表"
        assertEquals("告诉我明天的课表", AiText.questionOf(q))
        // 没有标记就原样返回（老数据 / 别的客户端写的），不猜也不删
        assertEquals("你好", AiText.questionOf("你好"))
        assertEquals("", AiText.questionOf(""))
    }

    @Test
    fun `回答里的星号与工具块要洗掉再显示`() {
        // 气泡是纯文本：**粗** 会原样显示成星号；```tool 块是给程序看的，不该念给用户
        val raw = "明天第一节是**人工智能与大数据通识A**，08:30 到 10:05。\n" +
            "```tool\n{\"tool\":\"app.grades\",\"args\":{}}\n```\n" +
            "行内 `code` 也去掉反引号。"
        val clean = AiText.plainAnswer(raw)
        assertFalse(clean.contains("**"))
        assertFalse(clean.contains("```"))
        assertFalse("工具调用块要整段删掉", clean.contains("app.grades"))
        assertTrue(clean.contains("人工智能与大数据通识A"))
        assertTrue(clean.contains("行内 code 也去掉反引号。"))
    }

    @Test
    fun `Dify 的错误信封能抠出人话`() {
        assertEquals(
            "Internal Server Error",
            AiText.jsonMessageOf("{\"message\":\"Internal Server Error\",\"code\":\"unknown\",\"status\":500}")
        )
        // 不是 JSON 就把原文压平交出去，不编
        assertEquals("502 Bad Gateway", AiText.jsonMessageOf("  502\nBad   Gateway "))
        assertEquals("", AiText.jsonMessageOf(""))
    }

    @Test
    fun `请求体带 online 与 teaching_task_ids，不再塞 text`() {
        // 2026-11-30 用真账号抓到的浏览器请求体：这个站的主应用表单只有一个 online（是/否），
        // 多塞 inputs.text 会让它的代码节点拆错东西（400 not enough values to unpack）。
        val body = AiText.chatBody("你好")
        assertTrue(body.contains("\"inputs\""))
        assertTrue(body.contains("\"online\""))
        assertTrue(body.contains("\"teaching_task_ids\""))
        assertTrue(body.contains("\"query\":\"你好\""))
        assertTrue(body.contains("\"response_mode\":\"streaming\""))
        assertFalse("不该再塞 text", body.contains("\"text\""))
    }

    @Test
    fun `自定义 inputs 原样带上`() {
        val body = AiText.chatBody("问", inputs = mapOf("online" to "是"))
        assertTrue(body.contains("\"online\":\"是\""))
    }

    @Test
    fun `解析一条 message 事件`() {
        val ev = AiText.parseLine("""data: {"event":"message","answer":"你好","conversation_id":"c1"}""")
        assertTrue(ev != null)
        assertEquals("message", ev!!.event)
        assertEquals("你好", ev.answer)
        assertEquals("c1", ev.conversationId)
    }

    @Test
    fun `非 data 行与结束标记都回 null`() {
        assertNull(AiText.parseLine(""))
        assertNull(AiText.parseLine("event: ping"))
        assertNull(AiText.parseLine("data: [DONE]"))
        assertNull(AiText.parseLine("data: not-json"))
    }

    @Test
    fun `增量要拼起来而不是覆盖`() {
        val evs = listOf(
            AiText.parseLine("""data: {"event":"message","answer":"第一"}""")!!,
            AiText.parseLine("""data: {"event":"message","answer":"第二"}""")!!,
            AiText.parseLine("""data: {"event":"message_end"}""")!!
        )
        assertEquals("第一第二", AiText.accumulate(evs))
    }

    @Test
    fun `会话 id 取最后一个非空`() {
        val evs = listOf(
            AiText.parseLine("""data: {"event":"message","answer":"a","conversation_id":"c1"}""")!!,
            AiText.parseLine("""data: {"event":"message","answer":"b","conversation_id":""}""")!!
        )
        assertEquals("c1", AiText.conversationOf(evs))
    }

    @Test
    fun `令牌三种位置都认`() {
        assertEquals("t1", AiText.tokenOf("""{"access_token":"t1"}"""))
        assertEquals("t2", AiText.tokenOf("""{"token":"t2"}"""))
        assertEquals("t3", AiText.tokenOf("""{"data":{"token":"t3"}}"""))
        assertEquals("", AiText.tokenOf("""{"nothing":1}"""))
        assertEquals("", AiText.tokenOf("不是 json"))
    }

    @Test
    fun `从 Cookie 里挑名字带 token 的`() {
        val h = "session=abc; access_token=xyz; SITE_TOTAL_ID=1"
        assertEquals("xyz", AiText.tokenFromCookies(h))
        assertEquals("", AiText.tokenFromCookies("session=abc"))
    }

    @Test
    fun `CAS 隐藏域能抠出来`() {
        val html = """
            <form action="/cas/login">
              <input type="hidden" name="lt" value="LT-1">
              <input type="hidden" name="execution" value="e1s1">
              <input type="text" name="username" value="">
            </form>
        """.trimIndent()
        val f = AiText.hiddenFields(html)
        assertEquals("LT-1", f["lt"])
        assertEquals("e1s1", f["execution"])
    }

    @Test
    fun `判断是不是登录页`() {
        assertTrue(AiText.looksLikeLoginPage("""<input name="execution" type="hidden">"""))
        assertFalse(AiText.looksLikeLoginPage("""<html>随便一个页面</html>"""))
    }

    @Test
    fun `登录失败那句能抠出来`() {
        val html = """<div class="error-msg">用户名或密码不正确</div>"""
        assertEquals("用户名或密码不正确", AiText.errorTextOf(html))
    }
}
