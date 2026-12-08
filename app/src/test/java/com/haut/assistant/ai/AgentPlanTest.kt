package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「先出计划、确认后再一步步做」（2026-12-01 用户给的例子：
 * 打开 bilibili → 截图判断页面 → 点赞 → 判断是否点赞）。
 */
class AgentPlanTest {

    @Test
    fun `围栏里的计划能抠出来`() {
        val answer = """
            我先列个计划：
            ```plan
            1. 打开 bilibili
            2. 截图判断页面
            3. 给当前视频点赞
            4. 判断是否点赞成功
            ```
            你确认后我就开始。
        """.trimIndent()
        val steps = AgentPlan.parse(answer)
        assertEquals(4, steps.size)
        assertEquals("打开 bilibili", steps[0])
        assertEquals("判断是否点赞成功", steps[3])
    }

    @Test
    fun `没有围栏时认编号行`() {
        val answer = "1. 打开设置\n2. 找到 WLAN\n3. 打开它"
        val steps = AgentPlan.parse(answer)
        assertEquals(3, steps.size)
        assertTrue(AgentPlan.title(steps).contains("3 步"))
    }

    @Test
    fun `只有一条编号不算计划`() {
        assertTrue(AgentPlan.parse("1. 只有一步").isEmpty())
        assertTrue(AgentPlan.parse("明天第一节是高等数学").isEmpty())
    }

    @Test
    fun `计划最多八步`() {
        val many = (1..12).joinToString("\n") { "$it. 第 $it 步" }
        assertEquals(AgentPlan.MAX_STEPS, AgentPlan.parse(many).size)
    }

    @Test
    fun `识别操作手机类请求`() {
        assertTrue(AgentPlan.looksLikePhoneTask("帮我打开bilibili并且给当前视频点个赞"))
        assertTrue(AgentPlan.looksLikePhoneTask("点一下微信右上角的＋"))
        assertTrue(!AgentPlan.looksLikePhoneTask("明天第一节什么课"))
        assertEquals("1. a\n2. b", AgentPlan.format(listOf("a", "b")))
    }

    @Test
    fun `解题步骤不算操作计划`() {
        // 真账号实测（2026-12-03）：「证明根号2是无理数」的回答是一串 1./2./3. 的推导，
        // 没有 plan 围栏。旧逻辑只看「抠出了编号步骤」，就把它当成操作计划弹卡、
        // 甚至完全信任下还反复重跑（用户图 4/5 的『思考卡住』）。
        val proof = """1. 假设根号2是有理数
2. 那么可以写成 a/b
3. 两边平方得 2b² = a²
4. 所以 a 是偶数""".trimIndent()
        val allowed = listOf(
            AgentSpec.Tool("phone.tap", "点一下", AgentSpec.Effect.WRITE, AgentSpec.Tier.A11Y)
        )
        assertTrue(AgentPlan.parse(proof).isNotEmpty())
        assertTrue(!AgentPlan.isOperationPlan(proof, allowed))

        val real = """```plan
1. phone.tap 点开微信
2. phone.tap 点右上角加号
```"""
        assertTrue(AgentPlan.isOperationPlan(real, allowed))
    }
}
