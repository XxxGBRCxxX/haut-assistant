package com.haut.assistant.ui

import com.haut.assistant.platform.FailureAction
import com.haut.assistant.platform.FailCardLedger
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 失败卡片账本的双向核对（Alpha 9.78.18）。
 *
 * 一边扫源码、一边扫账本：
 *
 * - 页面上画了 `GdError(` 却**没登记** ⇒ 红（新页面不许悄悄加一张失败卡片）；
 * - 账本登记了某个文件、那个文件却**不画**失败卡片 ⇒ 红（登记项过期了）；
 * - 登记成「由 FailureAction 判」的页面，源码里必须真出现 `FailureAction.of`；
 * - 只登记 RETRY 的页面不许自己画第二颗按钮（那说明它其实需要别的动作，该来改账本）。
 */
class FailCardLedgerTest {

    private fun repoRoot(): File {
        var d = File("").absoluteFile
        while (!File(d, "app/src/main/java/com/haut/assistant").isDirectory) {
            d = d.parentFile ?: break
        }
        return File(d, "app/src/main/java/com/haut/assistant")
    }

    private fun source(where: String): String = File(repoRoot(), where).readText().replace("\r\n", "\n")

    /**
     * 扫 `ui/` 下所有画失败卡片的源文件。
     *
     * 两类标记都算（9.78.19 起）：`GdError(` 与自绘的 `State.Problem(`。
     * `common/GdUi.kt` 是 `GdError` 的定义处、`UnipusCoursesScreen.kt` 里 `State.Problem`
     * 的 data class 声明也算「用到了这个标记」—— 后者本来就要登记，前者跳过。
     */
    private fun drawnCards(): List<String> {
        val ui = File(repoRoot(), "ui")
        val markers = FailCardLedger.Kind.values().map { it.marker }
        return ui.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "GdUi.kt" }
            .filter { f -> markers.any { f.readText().contains(it) } }
            .map { "ui/" + it.relativeTo(ui).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    @Test
    fun every_drawn_card_is_registered() {
        val drawn = drawnCards()
        assertTrue("一个失败卡片都没扫到，扫描路径不对", drawn.isNotEmpty())
        val missing = drawn.filter { FailCardLedger.of(it) == null }
        assertEquals("这些页面画了失败卡片却没登记：$missing", emptyList<String>(), missing)
    }

    @Test
    fun every_registered_card_is_still_drawn() {
        val drawn = drawnCards().toSet()
        val stale = FailCardLedger.ALL.map { it.where }.filter { it !in drawn }
        assertEquals("账本里这些页面已经不画失败卡片了：$stale", emptyList<String>(), stale)
    }

    @Test
    fun judgment_by_failure_action_matches_the_source() {
        FailCardLedger.ALL.filter { it.byFailureAction }.forEach { card ->
            val s = source(card.where)
            assertTrue("${card.where} 登记为由 FailureAction 判，源码里却没有", s.contains("FailureAction.of("))
        }
    }

    @Test
    fun retry_only_cards_do_not_add_a_second_button() {
        FailCardLedger.ALL
            .filter { it.actions == listOf(FailureAction.Action.RETRY) || it.actions.isEmpty() }
            .forEach { card ->
                val s = source(card.where)
                assertFalse(
                    "${card.where} 只登记了重试（或什么都不给），却画了第二颗按钮 —— 该来改账本",
                    s.contains("actionLabel = FailureAction.label(")
                )
            }
    }

    @Test
    fun no_card_offers_login_without_a_route() {
        FailCardLedger.ALL
            .filter { FailureAction.Action.LOGIN in it.actions }
            .forEach { card ->
                val s = source(card.where)
                assertTrue(
                    "${card.where} 说要给「去登录」，源码里却找不到 push",
                    s.contains("nav.push(") || s.contains("onLogin")
                )
            }
    }

    @Test
    fun unipus_problem_card_is_in_the_ledger_as_problem_kind() {
        val card = FailCardLedger.of("ui/UnipusCoursesScreen.kt")
        assertTrue("U校园课程页自绘的 Problem 卡片没进账", card != null)
        assertEquals(FailCardLedger.Kind.PROBLEM, card!!.kind)
        assertTrue("它的失败动作要由 FailureAction 判", card.byFailureAction)
        // 卡片本身得真在画 actionLabel（否则「给了动作」只是账上写着）
        val s = source("ui/UnipusCoursesScreen.kt")
        assertTrue("卡片没把动作画成按钮", s.contains("FailureAction.label("))
    }

    @Test
    fun four_screens_switched_to_failure_action_in_9_78_20() {
        // 校历 / 选课 / 成绩 / 教务信息页：失败都是 NetResult，9.78.20 起一律由 FailureAction 判
        listOf(
            FailCardLedger.CALENDAR, FailCardLedger.GRAB,
            FailCardLedger.GRADES, FailCardLedger.INFO_DETAIL
        ).forEach { card ->
            assertTrue("${card.where} 应由 FailureAction 判", card.byFailureAction)
            assertTrue("${card.where} 应允许登录动作", FailureAction.Action.LOGIN in card.actions)
            assertTrue("${card.where} 应允许查协议账本", FailureAction.Action.CHECK_SPEC in card.actions)
            val src = source(card.where)
            assertTrue("${card.where} 没真调用 FailureAction.of", src.contains("FailureAction.of("))
            assertTrue("${card.where} 没把动作画成按钮", src.contains("actionLabel = FailureAction.label("))
        }
    }

    @Test
    fun side_buttons_exist_in_the_source_and_are_not_counted_as_actions() {
        FailCardLedger.ALL.filter { it.sideButtons.isNotEmpty() }.forEach { card ->
            val s = source(card.where)
            card.sideButtons.forEach { b ->
                assertTrue("${card.where} 登记了旁路按钮「${b.label}」，源码里找不到", s.contains(b.label))
            }
            // 9.78.20 起 `LibCommon` 的登录交回了 `FailureAction.of` 判（LOGIN 在 actions 里），
            // 旁路按钮只要求「源码里真找得到」；仍旧只登记 RETRY 的卡片不许把 LOGIN 混进 actions
            if (!card.byFailureAction) {
                assertTrue("旁路按钮要与失败动作分开，不该混进 actions", card.actions.none { it == FailureAction.Action.LOGIN })
            }
        }
    }
}
