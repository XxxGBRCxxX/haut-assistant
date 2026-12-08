package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「等 AI 完全思考后再操作」靠的是：把回答里**所有**工具调用一次解析出来、按顺序执行
 * （2026-12-01 用户要求）。这里钉住解析这一层。
 */
class MultiCallTest {

    private val allowed = AgentSpec.availableTools(
        AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK
    )

    @Test
    fun `一条回答里的多个调用全部解析出来，顺序不变`() {
        val answer = """
            我先把两件事都办了：
            ```tool
            {"tool":"file.mkdir","args":{"name":"音频"}}
            ```
            然后移动：
            ```tool
            {"tool":"file.move","args":{"from":"a.mp3","toDir":"音频"}}
            ```
        """.trimIndent()
        val calls = AgentSpec.parseCalls(answer, allowed)
        assertEquals(2, calls.size)
        assertEquals("file.mkdir", calls[0].tool)
        assertEquals("file.move", calls[1].tool)
    }

    @Test
    fun `重复调用去重，最多 6 个`() {
        val one = "```tool\n{\"tool\":\"file.list\",\"args\":{}}\n```"
        val many = (1..10).joinToString("\n") { one }
        val calls = AgentSpec.parseCalls(many, allowed)
        assertEquals("同一个调用只留一次", 1, calls.size)

        val diff = (1..8).joinToString("\n") {
            "```tool\n{\"tool\":\"file.list\",\"args\":{\"dir\":\"d$it\"}}\n```"
        }
        assertEquals("最多 6 个", 6, AgentSpec.parseCalls(diff, allowed).size)
    }

    @Test
    fun `白名单外的工具解析不出来`() {
        val answer = "```tool\n{\"tool\":\"sys.file\",\"args\":{\"path\":\"/system\"}}\n```"
        val calls = AgentSpec.parseCalls(answer, allowed)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `完全信任（原免授权）下不需要任何确认`() {
        // 2026-12-01 两档合并：TRUST 就是原来的"免授权"
        val write = allowed.first { it.effect == AgentSpec.Effect.WRITE }
        assertTrue(
            "完全信任必须全免", !AgentSpec.needsConfirm(write, AgentSpec.Permission.TRUST)
        )
        // 2026-12-03：ASK 下只有真机操作（phone.* / device.*）要确认
        val tap = AgentSpec.Tool("phone.tap", "点一下", AgentSpec.Effect.WRITE, AgentSpec.Tier.A11Y)
        assertTrue(
            "ASK 模式下真机操作要确认", AgentSpec.needsConfirm(tap, AgentSpec.Permission.ASK)
        )
        assertTrue(
            "文件写不问", !AgentSpec.needsConfirm(write, AgentSpec.Permission.ASK)
        )
    }
}
