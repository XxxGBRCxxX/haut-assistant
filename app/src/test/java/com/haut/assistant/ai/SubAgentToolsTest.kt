package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.34.0：子代理能调「不抢操作」的工具。
 *
 * 判据不是「是不是写」，而是「会不会跟主代理/用户抢同一块东西」：
 * 点屏幕、改删文件、开子代理、拉浏览器、读剪贴板 —— 一律不给。
 */
class SubAgentToolsTest {

    private val all = AgentSpec.availableTools(
        AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK
    )

    @Test
    fun `点屏幕与写文件都不给子代理`() {
        val names = SubAgentPlan.toolNames(all)
        assertTrue("phone.tap 不许给", !names.contains("phone.tap"))
        assertTrue(!names.contains("phone.look"))
        assertTrue("写作工具不许给", !names.contains("file.write"))
        assertTrue(!names.contains("file.multi"))
        assertTrue(!names.contains("app.install"))
        assertTrue(!names.contains("shell.run"))
    }

    @Test
    fun `读数据与搜文档给子代理`() {
        val names = SubAgentPlan.toolNames(all)
        for (n in listOf(
            "app.timetable", "app.grades", "file.list", "file.read", "file.find",
            "doc.search", "net.read", "app.map", "protocol.list", "media.list"
        )) assertTrue(n + " 应当能给子代理用", names.contains(n))
    }

    @Test
    fun `会抢状态或碰隐私的只读工具也挡掉`() {
        for (n in listOf("app.open", "flow.run", "cookie.get", "device.clipboard", "file.zipopen", "media.probe", "ask.user", "agent.spawn")) {
            assertFalse(n + " 不该给子代理", SubAgentPlan.toolAllowed(n))
        }
    }

    @Test
    fun `web_browse 只许抓文字，不许拉起浏览器`() {
        assertNull(SubAgentPlan.argsAllowed("web.browse", "{\"url\":\"https://a.cn\"}"))
        assertNotNull(SubAgentPlan.argsAllowed("web.browse", "{\"url\":\"https://a.cn\",\"open\":true}"))
        assertNull(SubAgentPlan.argsAllowed("app.timetable", "{}"))
    }

    @Test
    fun `子代理提示词带工具表与禁令`() {
        val p = SubAgentPlan.promptOf("查明天几节课", "", 1, 2, listOf("app.dayplan", "file.list"))
        assertTrue(p.contains("只读"))
        assertTrue(p.contains("app.dayplan"))
        assertTrue(p.contains("不许"))
        assertTrue(p.contains("```tool"))
        // 没有工具时一个字都不提工具
        val plain = SubAgentPlan.promptOf("随便聊聊")
        assertFalse(plain.contains("```tool"))
        assertFalse(plain.contains("可以调用"))
    }

    @Test
    fun `结果里带出子代理实际查过什么`() {
        val merged = SubAgentPlan.merge(
            listOf(
                SubAgentPlan.Child(1, "查课表", "明天两节课", true, listOf("app.dayplan"), 2),
                SubAgentPlan.Child(2, "查成绩", "没登录", false, emptyList(), 1)
            )
        )
        assertTrue(merged.contains("查过：app.dayplan"))
        assertTrue(merged.contains("没答上来：没登录"))
    }

    @Test
    fun `轮数与工具数从结果里读得到`() {
        val c = SubAgentPlan.Child(3, "t", "a", true, listOf("file.read"), 2)
        assertEquals(1, c.tools.size)
        assertEquals(2, c.rounds)
        assertEquals(3, SubAgentPlan.MAX_ROUNDS)
    }
}
