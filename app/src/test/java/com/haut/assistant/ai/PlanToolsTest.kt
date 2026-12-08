package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.46.0：目标/待办账本、技能渲染、工作流拓扑与重试策略。 */
class PlanToolsTest {

    // ── PlanStore ──

    @Test
    fun `目标往返与进度`() {
        val g = PlanStore.Goal("写完实验报告", listOf("查资料", "写初稿", "改格式"), setOf(0, 2))
        val back = PlanStore.decodeGoal(PlanStore.encodeGoal(g), 123L)!!
        assertEquals("写完实验报告", back.text)
        assertEquals(3, back.steps.size)
        assertEquals(66, back.percent)
        assertFalse(back.finished)
    }

    @Test
    fun `目标全做完就标完成`() {
        val g = PlanStore.decodeGoal("目标\n[x] a\n[x] b")!!
        assertTrue(g.finished)
        assertEquals(100, g.percent)
        assertTrue(PlanStore.goalLine(g).contains("已完成"))
    }

    @Test
    fun `空目标回 null`() {
        assertNull(PlanStore.decodeGoal(""))
        assertNull(PlanStore.decodeGoal("\n\n"))
    }

    @Test
    fun `待办往返与下一个 id`() {
        val list = listOf(PlanStore.Todo(1, "交作业"), PlanStore.Todo(3, "买书", true))
        val back = PlanStore.decodeTodos(PlanStore.encodeTodos(list))
        assertEquals(2, back.size)
        assertTrue(back[1].done)
        assertEquals(4, PlanStore.nextTodoId(back))
    }

    @Test
    fun `待办一行带勾选`() {
        assertTrue(PlanStore.todoLine(PlanStore.Todo(2, "买书", true)).startsWith("[x]"))
        assertTrue(PlanStore.todoLine(PlanStore.Todo(2, "买书")).startsWith("[ ]"))
    }

    // ── SkillPlan ──

    @Test
    fun `技能往返与同名覆盖`() {
        var list = emptyList<SkillPlan.Skill>()
        list = SkillPlan.upsert(list, SkillPlan.Skill("查签到", "先列", "先 xxt.signList 再 {{course}}", listOf("xxt.signList")))
        list = SkillPlan.upsert(list, SkillPlan.Skill("查签到", "新说明", "v2", emptyList()))
        assertEquals(1, list.size)
        assertEquals("v2", list[0].template)
        val back = SkillPlan.decode(SkillPlan.encode(list))
        assertEquals("查签到", back[0].name)
    }

    @Test
    fun `模板填参数，缺的留着`() {
        val s = SkillPlan.Skill("t", "", "查 {{a}} 和 {{b}}")
        val out = SkillPlan.render(s, mapOf("a" to "签到"))
        assertTrue(out.contains("查 签到"))
        assertTrue("没给的参数要留着，提醒模型问", out.contains("{{b}}"))
    }

    @Test
    fun `技能按名字找，大小写不敏感`() {
        val list = listOf(SkillPlan.Skill("CheckIn", "d", "t"))
        assertNotNull(SkillPlan.find(list, "checkin"))
        assertNull(SkillPlan.find(list, "nope"))
    }

    // ── WorkflowPlan ──

    private fun step(id: String, after: List<String> = emptyList()) =
        WorkflowPlan.Step(id, "file.read", "{\"name\":\"" + id + ".txt\"}", after)

    @Test
    fun `按依赖排序`() {
        val p = WorkflowPlan.parse(
            """{"steps":[{"id":"b","tool":"file.read","args":{},"after":["a"]},{"id":"a","tool":"file.list","args":{}}]}"""
        )
        assertTrue(p.ok)
        assertEquals(listOf("a", "b"), p.steps.map { it.id })
    }

    @Test
    fun `环与缺依赖要拒绝`() {
        val cyc = WorkflowPlan.parse(
            """{"steps":[{"id":"a","tool":"x","after":["b"]},{"id":"b","tool":"x","after":["a"]}]}"""
        )
        assertFalse(cyc.ok)
        val missing = WorkflowPlan.parse("""{"steps":[{"id":"a","tool":"x","after":["zz"]}]}""")
        assertFalse(missing.ok)
    }

    @Test
    fun `没有 tool 或空步骤要拒绝`() {
        assertFalse(WorkflowPlan.parse("""{"steps":[{"id":"a"}]}""").ok)
        assertFalse(WorkflowPlan.parse("""{"steps":[]}""").ok)
        assertFalse(WorkflowPlan.parse("not json").ok)
    }

    @Test
    fun `稳定排序保持同层原始顺序`() {
        val steps = listOf(step("a"), step("c"), step("b"))
        assertEquals(listOf("a", "c", "b"), WorkflowPlan.topo(steps)!!.map { it.id })
    }

    // ── RetryPlan ──

    @Test
    fun `退避递增且有上限`() {
        assertTrue(RetryPlan.delayMs(0) < RetryPlan.delayMs(1))
        assertTrue(RetryPlan.delayMs(9) <= 4000)
    }

    @Test
    fun `哪些失败值得重试`() {
        assertTrue(RetryPlan.worthRetry("连接超时"))
        assertTrue(RetryPlan.worthRetry("HTTP 502", 502))
        assertTrue(RetryPlan.worthRetry("too many requests", 429))
        assertFalse(RetryPlan.worthRetry("参数错误", 400))
        assertFalse(RetryPlan.worthRetry("没找到文件", 404))
    }
}
