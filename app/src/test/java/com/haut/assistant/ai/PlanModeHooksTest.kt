package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 计划模式与钩子的纯逻辑测试（2026-12-14）。
 *
 * 只测不碰 Context 的部分：允许判定、提示词尾巴、规则解析/编码、通配匹配、拦截挑选。
 */
class PlanModeHooksTest {

    @Test
    fun planModeAllowsRead() {
        assertTrue(PlanMode.allows(AgentSpec.Effect.READ))
    }

    @Test
    fun planModeBlocksWrite() {
        assertFalse(PlanMode.allows(AgentSpec.Effect.WRITE))
    }

    @Test
    fun planModeSuffixEmptyWhenOff() {
        assertEquals("", PlanMode.suffix(false))
    }

    @Test
    fun planModeSuffixMentionsReadOnly() {
        val s = PlanMode.suffix(true)
        assertTrue(s.contains("只读"))
        assertTrue(s.contains("批准"))
    }

    @Test
    fun refusalCarriesToolName() {
        assertTrue(PlanMode.refusal("file.write").contains("file.write"))
    }

    @Test
    fun parseSkipsBlankAndComment() {
        val rules = Hooks.parseLines("\n# 注释\n\n")
        assertTrue(rules.isEmpty())
    }

    @Test
    fun parseSkipsBadPhaseAndAction() {
        assertTrue(Hooks.parseLines("maybe|file.*|block|x").isEmpty())
        assertTrue(Hooks.parseLines("before|file.*|explode|x").isEmpty())
        assertTrue(Hooks.parseLines("before||block|x").isEmpty())
    }

    @Test
    fun parseKeepsTextWithPipes() {
        val r = Hooks.parseLines("before|file.*|block|别删 a|b").single()
        assertEquals("别删 a|b", r.text)
    }

    @Test
    fun parseLogWithoutText() {
        val r = Hooks.parseLines("after|xxt.*|log").single()
        assertEquals("", r.text)
        assertEquals(Hooks.Phase.AFTER, r.phase)
        assertEquals(Hooks.Action.LOG, r.action)
    }

    @Test
    fun encodeRoundTrips() {
        val raw = "before|file.*|block|别删工作区\nbefore|phone.*|note|点之前先说\nafter|xxt.*|log|"
        assertEquals(raw, Hooks.encode(Hooks.parseLines(raw)))
    }

    @Test
    fun matchesWildcardSuffix() {
        assertTrue(Hooks.matches("file.*", "file.write"))
        assertFalse(Hooks.matches("file.*", "phone.tap"))
    }

    @Test
    fun matchesExactAndStar() {
        assertTrue(Hooks.matches("file.write", "file.write"))
        assertFalse(Hooks.matches("file.write", "file.write2"))
        assertTrue(Hooks.matches("*", "anything"))
    }

    @Test
    fun blockingPicksFirstBeforeBlockOnly() {
        val rules = Hooks.parseLines(
            "after|file.*|block|事后拦没用\n" +
                "before|file.*|note|先说一声\n" +
                "before|file.*|block|不准写"
        )
        assertEquals("不准写", Hooks.blocking(rules, "file.write")?.text)
        assertNull(Hooks.blocking(rules, "phone.tap"))
    }

    @Test
    fun notesArePhaseScoped() {
        val rules = Hooks.parseLines("before|file.*|note|A\nafter|file.*|note|B")
        assertEquals("A", Hooks.preNotes(rules, "file.write"))
        assertEquals("B", Hooks.postNotes(rules, "file.write"))
    }

    @Test
    fun wantsLogPerPhase() {
        val rules = Hooks.parseLines("after|file.*|log|")
        assertTrue(Hooks.wantsLog(rules, "file.read", Hooks.Phase.AFTER))
        assertFalse(Hooks.wantsLog(rules, "file.read", Hooks.Phase.BEFORE))
    }

    @Test
    fun afterBlockIsNotBlocking() {
        val r = Hooks.parseLines("after|file.*|block|x").single()
        assertFalse(Hooks.isBlocking(r))
    }
}
