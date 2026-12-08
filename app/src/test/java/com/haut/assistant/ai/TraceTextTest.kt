package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 思考/对话文案（2026-12-01 用户要求照 DSH 那种样式：`✻ 工具调用 · ops_bash · …`）。
 */
class TraceTextTest {

    @Test
    fun `时长按人话写`() {
        assertEquals("0 秒", TraceText.duration(0))
        assertEquals("27 秒", TraceText.duration(27_000))
        assertEquals("1 分 27 秒", TraceText.duration(87_000))
        assertEquals("2 分 05 秒", TraceText.duration(125_000))
        assertEquals("1 小时 03 分", TraceText.duration(3_780_000))
    }

    @Test
    fun `运行中与收尾的标题`() {
        assertEquals("✻ 正在分析请求", TraceText.runningTitle(""))
        assertEquals("✻ 正在调用工具", TraceText.runningTitle("file.list"))
        assertEquals("✻ 已完成分析", TraceText.DONE_TITLE)
        assertEquals("▶ 本轮花费", TraceText.costToggle(false))
        assertEquals("▼ 本轮花费", TraceText.costToggle(true))
    }

    @Test
    fun `运行中子行带用时`() {
        val s = TraceText.runningSub("", 87_000)
        assertTrue(s.startsWith("↳ 深度求索中"))
        assertTrue(s.contains("1 分 27 秒"))
        assertTrue(s.endsWith("…"))
        assertTrue(TraceText.runningSub("file.list", 5_000).contains("file.list"))
    }

    @Test
    fun `每一步的图标与前缀`() {
        val think = TraceText.stepLine(AgentTrace.Step(AgentTrace.Kind.THINK, "先看看会话列表"))
        assertTrue(think.startsWith("✻ 思考 · "))
        val tool = TraceText.stepLine(AgentTrace.Step(AgentTrace.Kind.TOOL, "ops_bash · 看 Shell 里球的渲染条件"))
        assertTrue(tool.startsWith("✻ 工具调用 · ops_bash"))
        assertTrue(tool.contains("看 Shell 里球的渲染条件"))
        val result = TraceText.stepLine(AgentTrace.Step(AgentTrace.Kind.RESULT, "已完成"))
        assertTrue(result.startsWith("⤷ 结果 · "))
        val err = TraceText.stepLine(AgentTrace.Step(AgentTrace.Kind.ERROR, "网关拦了"))
        assertTrue(err.startsWith("✗ 失败 · "))
    }

    @Test
    fun `过程标题数清思考工具文件`() {
        val steps = listOf(
            AgentTrace.Step(AgentTrace.Kind.THINK, "先列一下目录"),
            AgentTrace.Step(AgentTrace.Kind.TOOL, "file.list · /sdcard"),
            AgentTrace.Step(AgentTrace.Kind.RESULT, "12 个文件"),
            AgentTrace.Step(AgentTrace.Kind.THINK, "再写一份"),
            AgentTrace.Step(AgentTrace.Kind.TOOL, "file.write · 周报.md"),
            AgentTrace.Step(AgentTrace.Kind.TOOL, "app.open · 微信")
        )
        assertEquals("过程 · 思考 2 · 工具 3 · 文件 2", TraceText.digest(steps))
    }

    @Test
    fun `过程标题zero节不写`() {
        assertEquals("过程", TraceText.digest(emptyList()))
        assertEquals(
            "过程 · 工具 1",
            TraceText.digest(listOf(AgentTrace.Step(AgentTrace.Kind.TOOL, "app.open")))
        )
        assertTrue(
            "只思考不调工具时不写「工具」",
            !TraceText.digest(listOf(AgentTrace.Step(AgentTrace.Kind.THINK, "想想"))).contains("工具")
        )
    }

    @Test
    fun `动过文件的那几类工具名`() {
        assertTrue(TraceText.isFileTool("file.write"))
        assertTrue(TraceText.isFileTool("doc.read"))
        assertTrue(TraceText.isFileTool("zip.pack"))
        assertTrue(!TraceText.isFileTool("app.open"))
        assertTrue(!TraceText.isFileTool("phone.look"))
        assertTrue("空串不是文件工具", !TraceText.isFileTool(""))
    }

    @Test
    fun `花费摘要不冒充钱`() {
        val s = TraceText.costSummary(3, 2, 87_000)
        assertTrue(s.contains("共 3 步"))
        assertTrue(s.contains("调了 2 次工具"))
        assertTrue(s.contains("1 分 27 秒"))
        assertTrue("必须说明拿不到 token 用量", s.contains("不返回 token"))
    }

    @Test
    fun `详情优先用原文而不是摘要`() {
        // 界面那一行是截短的摘要，点开要看得到完整原文
        val long = "工具调用：" + "很长的入参".repeat(80)
        val step = AgentTrace.withDetail(AgentTrace.Step(AgentTrace.Kind.TOOL, long))
        val lines = TraceText.detailLines(step)
        assertTrue("应当有内容", lines.isNotEmpty())
        assertTrue("详情里带完整原文", step.detail.length >= lines.first().length)
        // 摘要那一行本身不截断（截断交给界面按行数做），但详情必须留得住全文
        assertTrue("详情不短于原文", step.detail.length >= long.length - 1)
    }

    @Test
    fun `没有详情时工具行至少给出工具名`() {
        val step = AgentTrace.Step(AgentTrace.Kind.TOOL, "工具调用：ops_bash · Read draft block code")
        val lines = TraceText.detailLines(step)
        assertTrue(lines.isNotEmpty())
        assertTrue("至少能看出是哪个工具", lines.first().contains("ops_bash"))
        // 思考行没有工具名，没有详情就 «没东西可点»
        assertTrue(TraceText.detailLines(AgentTrace.Step(AgentTrace.Kind.THINK, "思考：先读一遍")).isEmpty())
    }

    @Test
    fun `详情行数有上限并收尾说明`() {
        val many = (1..80).joinToString("\n") { "第 " + it + " 行" }
        val step = AgentTrace.Step(AgentTrace.Kind.RESULT, "工具返回：一长段", detail = many)
        val lines = TraceText.detailLines(step)
        assertEquals(TraceText.MAX_DETAIL_LINES + 1, lines.size)
        assertTrue("最后一行要说还有", lines.last().contains("后面还有"))
    }

    @Test
    fun `单行过长会被截断`() {
        val one = "字".repeat(900)
        val step = AgentTrace.Step(AgentTrace.Kind.RESULT, "工具返回：一段", detail = one)
        val line = TraceText.detailLines(step).first()
        assertTrue(line.length <= TraceText.MAX_DETAIL_CHARS + 1)
        assertTrue(line.endsWith("…"))
    }

    @Test
    fun `可点开与否跟着详情走`() {
        assertFalse(TraceText.expandable(AgentTrace.Step(AgentTrace.Kind.THINK, "思考：随便想想")))
        assertTrue(
            TraceText.expandable(
                AgentTrace.Step(AgentTrace.Kind.TOOL, "工具调用：file.read · a.txt", detail = "工具：file.read")
            )
        )
    }
}
