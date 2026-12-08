package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-03 提示词压缩的验收（用户给的清单）：
 * 五段结构、工具名唯一、常驻缩短 50% 以上、写操作标确认、长内容外置。
 */
class PromptCompactTest {

    private fun full() = AgentSpec.promptFor(
        AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK,
        "文档", deepThink = false, webSearch = false, shellOn = true, askOn = true,
        subAgentsOn = true, slim = false
    )

    @Test
    fun `五段结构齐全`() {
        val p = full()
        for (h in listOf("# 角色与硬约束", "# 工具调用与决策规则", "# 工具索引", "# 输出格式", "# 按需加载")) {
            assertTrue("缺 $h", p.contains(h))
        }
    }

    @Test
    fun `常驻文本比上一版缩短一半以上`() {
        // 上一版实测 19,037 字符（Alpha 9.14）
        val p = full()
        assertTrue("现在 ${p.length} 字符，压缩不够", p.length < 19_037 / 2)
    }

    @Test
    fun `工具名唯一`() {
        val names = AgentSpec.TOOLS.map { it.name }
        assertEquals(names.size, names.distinct().size)
    }

    @Test
    fun `索引里每个工具只出现一次`() {
        val p = full()
        val idx0 = p.indexOf("# 工具索引")
        val idx1 = p.indexOf("# 输出格式")
        val indexOnly = p.substring(idx0, idx1)
        val list = AgentSpec.availableTools(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK,
            shellOn = true, askOn = true, subAgentsOn = true
        )
        for (t in list) {
            val n = Regex("(?m)^- " + Regex.escape(t.name) + " ").findAll(indexOnly).count()
            assertTrue("${t.name} 出现 $n 次", n == 1)
        }
    }

    @Test
    fun `手机与设备的写操作标了确认`() {
        val p = full()
        val tap = AgentSpec.TOOLS.first { it.name == "phone.tap" }
        assertTrue(p.contains("- " + tap.name + " "))
        assertTrue(p.contains("【确认】"))
        // 只读的 phone.look 不该被标确认（同一行不含）
        val lookLine = p.lineSequence().first { it.startsWith("- phone.look ") }
        assertFalse(lookLine, lookLine.contains("【确认】"))
    }

    @Test
    fun `长内容外置成五篇攻略`() {
        val p = full()
        for (doc in listOf(
            "攻略-手机操作SOP.md", "攻略-文件整理格式.md", "攻略-办公工具.md",
            "攻略-校园平台登录.md", "攻略-App功能FAQ.md"
        )) {
            assertTrue("缺 $doc", p.contains(doc))
        }
        // 功能清单与范例不再常驻
        assertFalse(p.contains("打开微信扫一扫"))
        assertFalse(p.contains("本软件的功能清单"))
    }

    @Test
    fun `精简版更短且仍列出所有工具名`() {
        val slim = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK,
            "文档", deepThink = false, webSearch = false, shellOn = true, askOn = true,
            subAgentsOn = true, slim = true
        )
        assertTrue(slim.length < full().length)
        val list2 = AgentSpec.availableTools(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK,
            shellOn = true, askOn = true, subAgentsOn = true
        )
        for (t in list2) assertTrue("缺 ${t.name}", slim.contains(t.name))
    }
}
