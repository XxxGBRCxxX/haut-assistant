package com.haut.assistant.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「按钮上的字」与「按钮干的事」必须一致（Alpha 9.78.16）。
 *
 * 起因：`TikuScreen` 里一个空状态写着「重试」，点了却直接退出页面 —— 用户以为在重试，
 * 实际被踢回上一页。这类毛病不会崩、不会红 lint，只在手里过一遍才会发现，所以用源码扫描钉住。
 *
 * 另一条：**失败态不许无条件给「重试」**。学习通课程页以前不看失败类别，登录没了也给重试。
 */
class UiAffordanceTest {

    private fun src(rel: String): String {
        val f = File("src/main/java/com/haut/assistant/" + rel)
        assertTrue("找不到源码：$rel", f.isFile)
        return f.readText().replace("\r\n", "\n")
    }

    @Test
    fun gd_error_supports_a_second_action() {
        val ui = src("ui/common/GdUi.kt")
        assertTrue("GdError 少了第二颗按钮的参数", ui.contains("actionLabel: String? = null"))
        assertTrue("GdError 少了第二颗按钮的去处", ui.contains("onAction: (() -> Unit)? = null"))
        assertTrue("第二颗按钮没画出来", ui.contains("Text(actionLabel)"))
    }

    @Test
    fun xxt_course_failure_follows_the_action() {
        val s = src("ui/XxtCourseScreen.kt")
        assertTrue("没算失败动作", s.contains("failAction = FailureAction.of(res)"))
        assertTrue(
            "重试只在 RETRY 时才给",
            s.contains("if (failAction == FailureAction.Action.RETRY)")
        )
        assertTrue("登录失效要给「去登录」", s.contains("FailureAction.Action.LOGIN"))
        assertTrue(
            "登录按钮要真的能去登录页",
            s.contains("onAction = if (login) onLogin else null")
        )
        assertFalse("不许再写死一颗「重试」", s.contains("OutlinedButton(onClick = { round++ }) { Text(\"重试\") }"))
    }

    @Test
    fun empty_state_button_says_what_it_does() {
        val t = src("ui/TikuScreen.kt")
        assertFalse(
            "空状态不许把「退出」写成「重试」",
            t.contains("GdError(\"这本题库里没有题目。\") { onExit() }")
        )
        assertTrue("空状态要用 GdEmpty 并如实写动作", t.contains("text = \"回题库列表\"") || t.contains("Text(\"回题库列表\")"))
        assertTrue("空状态没标题", t.contains("title = \"这本题库里没有题目\""))
    }

    @Test
    fun shell_passes_the_login_route() {
        val sh = src("ui/Shell.kt")
        assertTrue(
            "学习通课程页没接上登录页",
            sh.contains("onLogin = { vm.nav.push(Route.Xxt) }")
        )
    }

    @Test
    fun `教务菜单失败时按类别给按钮`() {
        val s = src("ui/JwMenuScreen.kt")
        assertTrue("要判一次类别", s.contains("FailureAction.of(got)"))
        assertTrue("登录没了不给重试", s.contains("if (failAction == FailureAction.Action.RETRY)"))
        assertTrue("去登录推到教务页", s.contains("nav.push(Route.Jw)"))
    }

    @Test
    fun shell_consumes_outer_padding_before_nested_scaffolds() {
        val sh = src("ui/Shell.kt")
        assertTrue(
            "外层 Scaffold 的 padding 必须标记为已消费，否则 GdPage 会重复让出系统栏",
            sh.contains(".padding(inner)") && sh.contains(".consumeWindowInsets(inner)")
        )
        assertTrue(
            "实际内容区要消费 inner，而不只是 import",
            Regex("""\.padding\(inner\)(?:\s*//[^\n]*\n)*\s*\.consumeWindowInsets\(inner\)""").containsMatchIn(sh)
        )
    }
}
