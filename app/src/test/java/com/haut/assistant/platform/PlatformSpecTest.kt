package com.haut.assistant.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 协议账本（2026-12-14，Alpha 9.78.13）。
 *
 * 这份测试守的是**话术与事实**，不是排版：
 * 1. 「没打过」不许被说成可用；
 * 2. 被拒绝 / 走不通的端点必须单独列得出来（界面上要提醒用户别当它能用）；
 * 3. 页面是离线的（一个请求都不许发），且入口真接上了。
 */
class PlatformSpecTest {

    @Test
    fun every_platform_has_a_host_conclusion_and_endpoints() {
        assertTrue(PlatformSpec.ALL.isNotEmpty())
        PlatformSpec.ALL.forEach { p ->
            assertTrue("${p.key} 没 host", p.host.isNotBlank())
            assertTrue("${p.key} 没结论", p.conclusion.isNotBlank())
            assertTrue("${p.key} 没有端点", p.endpoints.isNotEmpty())
            p.endpoints.forEach { e ->
                assertTrue("${p.key} 有一条端点没有依据", e.note.isNotBlank())
                assertTrue("${p.key} 方法要写全大写", e.method == e.method.uppercase())
                assertTrue("${p.key} 路径不该为空", e.path.isNotBlank())
            }
        }
        assertEquals(
            "key 不许重复",
            PlatformSpec.ALL.size,
            PlatformSpec.ALL.map { it.key }.distinct().size
        )
    }

    @Test
    fun unipus_facts_are_the_measured_ones() {
        val u = PlatformSpec.of("unipus")!!
        assertEquals(3, u.endpoints.count { it.kind == PlatformSpec.Kind.VERIFIED })
        assertEquals(2, u.endpoints.count { it.kind == PlatformSpec.Kind.DENIED })
        // 「列出我所有课」的两个接口一律被拒 —— 这条是产品结论的地基，不许悄悄改成 VERIFIED
        assertTrue(
            u.endpoints.filter { it.path.contains("getMyCourseList") || it.path.contains("getCourseList") }
                .all { it.kind == PlatformSpec.Kind.DENIED }
        )
    }

    @Test
    fun itest_and_xuetang_stay_honest_about_being_blocked() {
        val i = PlatformSpec.of("itest")!!
        assertTrue(
            "iTEST 换票 500 那条必须记成走不通",
            i.endpoints.any { it.kind == PlatformSpec.Kind.BLOCKED && it.path.contains("/itest/login") }
        )
        val x = PlatformSpec.of("xuetang")!!
        assertTrue(
            "学堂在线 403 那条必须记成被拒绝",
            x.endpoints.any { it.kind == PlatformSpec.Kind.DENIED && it.path.contains("user-courses") }
        )
        assertTrue(
            "学堂在线 公开列表参数没试对，不许写成已验通",
            x.endpoints.any {
                it.path.contains("get_product_list") && it.method == "POST" &&
                    it.kind == PlatformSpec.Kind.UNTRIED
            }
        )
    }

    @Test
    fun kind_words_never_promise_availability() {
        PlatformSpec.Kind.values().forEach { k ->
            val t = PlatformSpec.kindText(k)
            assertTrue("状态词不该为空", t.isNotBlank())
            assertFalse("状态词不许写「可用」：$t", t.contains("可用"))
            assertFalse("状态词不许写「支持」：$t", t.contains("支持"))
        }
        assertEquals("没打过", PlatformSpec.kindText(PlatformSpec.Kind.UNTRIED))
    }

    @Test
    fun summary_counts_match_the_list() {
        PlatformSpec.ALL.forEach { p ->
            val s = PlatformSpec.summary(p)
            val v = p.endpoints.count { it.kind == PlatformSpec.Kind.VERIFIED }
            if (v > 0) assertTrue("${p.key} 的汇总没提已验通条数", s.contains("$v 条已验通"))
            val bad = p.endpoints.count {
                it.kind == PlatformSpec.Kind.DENIED || it.kind == PlatformSpec.Kind.BLOCKED
            }
            if (bad > 0) assertTrue("${p.key} 的汇总没提被拒/走不通", s.contains("条被拒绝") || s.contains("条走不通"))
        }
        val total = PlatformSpec.ALL.sumOf { it.endpoints.size }
        assertEquals(total, PlatformSpec.totals().values.sum())
    }

    @Test
    fun not_usable_is_exactly_denied_plus_blocked() {
        val bad = PlatformSpec.notUsable()
        val expected = PlatformSpec.ALL.sumOf {
            it.endpoints.count { e ->
                e.kind == PlatformSpec.Kind.DENIED || e.kind == PlatformSpec.Kind.BLOCKED
            }
        }
        assertEquals(expected, bad.size)
        assertTrue("一条都没有反而不正常（实测有 403/500）", bad.isNotEmpty())
    }

    // ── 接线：页面是离线的，入口真能到 ───────────────────────────────────────

    private fun src(rel: String): String {
        val f = File("src/main/java/com/haut/assistant/" + rel)
        assertTrue("找不到源码：$rel", f.isFile)
        return f.readText().replace("\r\n", "\n")
    }

    private fun code(text: String): String = text.lines()
        .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
        .joinToString("\n")

    @Test
    fun page_is_offline_and_reachable() {
        val screen = code(src("ui/ProtocolStatusScreen.kt"))
        assertFalse("这一页不许发请求", screen.contains("OkHttpClient"))
        assertFalse("这一页不许碰网络结果", screen.contains("NetResult"))
        assertTrue("没印平台名", screen.contains("PlatformSpec.ALL.forEach"))
        assertTrue("没印被拒/走不通清单", screen.contains("PlatformSpec.notUsable()"))
        assertTrue("路由没定义", src("ui/Nav.kt").contains("data object ProtocolStatus : Route"))
        assertTrue(
            "Shell 没接这一页",
            src("ui/Shell.kt").contains("Route.ProtocolStatus -> ProtocolStatusScreen(vm)")
        )
        assertTrue(
            "登录状态页没有入口",
            src("ui/PlatformStatusScreen.kt").contains("vm.nav.push(Route.ProtocolStatus)")
        )
    }
    // ── 账本与协议文档不许走散（9.78.14 加的）──────────────────────────────

    /** 取路径的「签名段」：去掉协议主机与占位符，只留最后两段，例如 `courseStudy/courseList`。 */
    private fun tokenOf(path: String): String {
        var p = path
        val q = p.indexOf('?')
        if (q >= 0) p = p.substring(0, q)
        if (p.startsWith("http")) {
            val i = p.indexOf("://")
            if (i >= 0) p = p.substring(i + 3)
            val s = p.indexOf('/')
            p = if (s >= 0) p.substring(s + 1) else p
        }
        val segs = p.split('/')
            .filter { it.isNotEmpty() }
            .filterNot { it.startsWith("<") || it.startsWith("{") }
        return segs.takeLast(2).joinToString("/")
    }

    /**
     * 账本里每条**打过的**端点，协议文档第 10 篇里都得找得到。
     *
     * 这条测试防的就是「代码里补了一条端点、文档忘了写」——
     * 文档是给下一个人（和评审）看的唯一依据，两边走散以后谁也说不清哪个是真的。
     * `UNTRIED` 不查：那些还只是 URL 的样子，文档不承诺它们。
     */
    @Test
    fun ledger_endpoints_are_all_documented() {
        val doc = File("../../../../docs/协议文档/10-在线学习平台.md")
        if (!doc.isFile) {
            println("协议文档不在本机：" + doc.absolutePath + " —— 跳过这条")
            return
        }
        val text = doc.readText().replace("\r\n", "\n")
        val missing = ArrayList<String>()
        PlatformSpec.ALL.forEach { p ->
            p.endpoints
                .filter { it.kind != PlatformSpec.Kind.UNTRIED }
                .forEach { e ->
                    // 文档里写法不统一：有的写全 `/api/cmgt/course/getCourseList`，
                    // 有的只写末段 `getCourseList` —— 两段找不到就再拿末段找一次。
                    val tok = tokenOf(e.path)
                    val last = tok.substringAfterLast('/')
                    if (tok.isNotEmpty() && !text.contains(tok) && !text.contains(last)) {
                        missing.add(p.key + " " + e.method + " " + tok)
                    }
                }
        }
        assertTrue("协议文档里找不到这些端点（账本与文档走散了）：" + missing, missing.isEmpty())
    }

    @Test
    fun doc_still_carries_the_desensitised_rule() {
        val doc = File("../../../../docs/协议文档/README.md")
        if (!doc.isFile) return
        val text = doc.readText()
        assertTrue("脱敏规则不见了", text.contains("脱敏"))
        assertFalse("不许把完整手机号写进协议文档", Regex("(?<!\\d)1[3-9]\\d{9}(?!\\d)").containsMatchIn(text))
        assertFalse("不许把明文口令写进协议文档", Regex("密码\\s*[:：]\\s*[A-Za-z0-9]{6,}").containsMatchIn(text))
    }

    @Test
    fun course_screen_uses_the_failure_actions() {
        val screen = code(src("ui/UnipusCoursesScreen.kt"))
        assertTrue("失败卡片没按类别给按钮", screen.contains("FailureAction.label(s.action)"))
        assertTrue("点了没去处", screen.contains("FailureAction.Action.RETRY -> tick += 1"))
        assertTrue("协议类失败要能进账本", screen.contains("FailureAction.Action.CHECK_SPEC ->"))
        assertFalse("失败卡片不许写死「重试」", screen.contains("Text(\"重试\")"))
    }

}
