package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 技能匹配（2026-11-30）：常见问题直接本地答，不绕大模型。 */
class SkillsTest {

    private val readOnly = AgentSpec.availableTools(
        AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST
    ).filter { it.effect == AgentSpec.Effect.READ }

    @Test
    fun `问成绩命中成绩技能`() {
        assertEquals("grades", Skills.match("我成绩多少")?.key)
        assertEquals("grades", Skills.match("这学期绩点呢")?.key)
    }

    @Test
    fun `问课表命中课表技能`() {
        assertEquals("timetable", Skills.match("我的课表")?.key)
        // 「今天有课吗」问的是今天这一天，走 dayplan 更快更准（2026-12-03 快答）
        assertEquals("dayplan_today", Skills.match("今天有课吗")?.key)
    }

    @Test
    fun `问下一节命中下一节技能`() {
        // 2026-11-30：更具体的「下节课/明天第一节」优先于泛泛的「课表」
        assertEquals("nextclass", Skills.match("下节课是什么")?.key)
        assertEquals("nextclass", Skills.match("明天第一节课是什么")?.key)
    }

    @Test
    fun `空教室优先于课表`() {
        // 「哪有空教室自习」同时含「空」与「课」的语感，必须落在空教室上
        assertEquals("freeroom", Skills.match("哪有空教室自习")?.key)
    }

    @Test
    fun `无关问题不给技能`() {
        assertNull(Skills.match("帮我写一篇作文"))
        assertNull(Skills.match(""))
    }

    @Test
    fun `白名单里没有就匹配不到`() {
        val none = emptyList<AgentSpec.Tool>()
        assertNull(Skills.match("我成绩多少", none))
    }

    @Test
    fun `只读白名单下能匹配到成绩`() {
        assertNotNull(Skills.match("我成绩多少", readOnly))
    }

    @Test
    fun `技能用的工具都在工具表里`() {
        for (s in Skills.ALL) {
            assertTrue("技能 " + s.key + " 指向了不存在的工具 " + s.tool,
                AgentSpec.TOOLS.any { it.name == s.tool })
        }
    }

    @Test
    fun `技能全是只读`() {
        for (s in Skills.ALL) {
            val t = AgentSpec.TOOLS.first { it.name == s.tool }
            assertEquals("技能 " + s.key + " 不该是写操作", AgentSpec.Effect.READ, t.effect)
        }
    }

    @Test
    fun `提示文案带技能名`() {
        val s = Skills.ALL.first { it.key == "grades" }
        assertTrue(Skills.runningText(s).contains("成绩"))
    }
}
