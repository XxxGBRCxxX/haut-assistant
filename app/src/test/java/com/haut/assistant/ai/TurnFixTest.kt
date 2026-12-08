package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/** 8.32.0：附件类型、批量工具、解压剥根、公式渲染（纯逻辑那部分）。 */
class TurnFixTest {

    @Test
    fun `图片附件按 image 发，且两个键都写`() {
        val body = JSONObject(
            AiText.chatBody("看图", fileIds = listOf("file-1", "file-2"), fileNames = listOf("a.png", "b.pdf"))
        )
        val files = body.getJSONArray("files")
        assertEquals(2, files.length())
        assertEquals("image", files.getJSONObject(0).getString("type"))
        assertEquals("file-1", files.getJSONObject(0).getString("upload_file_id"))
        assertEquals("file-1", files.getJSONObject(0).getString("url"))
        assertEquals("document", files.getJSONObject(1).getString("type"))
    }

    @Test
    fun `没给文件名时退回 document，不瞎猜图片`() {
        val body = JSONObject(AiText.chatBody("x", fileIds = listOf("f")))
        assertEquals("document", body.getJSONArray("files").getJSONObject(0).getString("type"))
    }

    @Test
    fun `手机动作只做一个，其余可以连着做`() {
        fun call(n: String) = AgentSpec.Call(n, "{}")
        assertEquals(1, AgentSpec.pickBatch(listOf(call("phone.tap"), call("file.read"))))
        assertEquals(2, AgentSpec.pickBatch(listOf(call("file.read"), call("app.grades"))))
        assertEquals(4, AgentSpec.pickBatch(listOf(call("file.read"), call("file.list"), call("app.grades"), call("app.exams"), call("app.weather"))))
        assertEquals(1, AgentSpec.pickBatch(listOf(call("ask.user"))))
        assertEquals(0, AgentSpec.pickBatch(emptyList()))
    }

    @Test
    fun `解压时同名根目录要剥掉`() {
        val names = listOf("素材/", "素材/a.png", "素材/子目录/b.txt")
        assertEquals("素材", ZipPlan.stripCommonRoot(names))
        assertEquals("a.png", ZipPlan.stripRoot("素材/a.png", "素材"))
        assertEquals("", ZipPlan.stripRoot("素材/", "素材"))
    }

    @Test
    fun `根目录不一致就不剥`() {
        assertEquals("", ZipPlan.stripCommonRoot(listOf("2026/a.txt", "2027/b.txt")))
        assertEquals("", ZipPlan.stripCommonRoot(listOf("a.png", "素材/b.png")))
        assertEquals("", ZipPlan.stripCommonRoot(listOf("素材/a.png", "素材/b.png", "readme.txt")))
        assertEquals("", ZipPlan.stripCommonRoot(emptyList()))
    }

    @Test
    fun `资料夹里多一层但根名不同时保留那一层`() {
        val names = listOf("2026/a.png", "2026/b.png")
        assertEquals("2026", ZipPlan.stripCommonRoot(names))
        assertEquals("2026/a.png", ZipPlan.stripRoot("2026/a.png", ""))
    }

    @Test
    fun `精简提示词比完整的小很多，但工具表还在`() {
        val full = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK, "工作区", false, false
        )
        val slim = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK, "工作区", false, false, slim = true
        )
        assertTrue("精简版应当明显更短（slim=" + slim.length + " / full=" + full.length + "）",
            slim.length < full.length - 1500 && slim.length < full.length * 0.75)
        assertTrue("工具表要留着", slim.contains("app.timetable"))
        assertTrue("调用格式要留着", slim.contains("```tool"))
        assertTrue("五段结构要在", full.contains("# 工具索引") && full.contains("攻略-手机操作SOP.md"))
    }

    @Test
    fun `新工具都进了白名单，提示词里也提了`() {
        val tools = AgentSpec.availableTools(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK
        ).map { it.name }
        for (n in listOf(
            "app.map", "flow.add", "flow.run", "watch.add", "watch.report", "protocol.submit",
            "media.probe", "web.browse", "web.feed", "draw.image", "audio.make", "prompt.back",
            "file.writeMany", "file.zipopen", "agent.spawn"
        )) assertTrue(n + " 应当在白名单里", tools.contains(n))
        val prompt = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK, "", false, false
        )
        assertTrue(prompt.contains("app.map"))
        assertTrue(prompt.contains("protocol.submit"))
    }

    @Test
    fun `完全信任下写工具不问，其它档只问真机`() {
        val write = AgentSpec.TOOLS.first { it.name == "file.write" }
        assertTrue(!AgentSpec.needsConfirm(write, AgentSpec.Permission.TRUST))
        // 2026-12-03：文件写不再问，只有 phone.* / device.* 问
        assertTrue(!AgentSpec.needsConfirm(write, AgentSpec.Permission.ASK))
        val tap = AgentSpec.TOOLS.first { it.name.startsWith("phone.") && it.effect == AgentSpec.Effect.WRITE }
        assertTrue(AgentSpec.needsConfirm(tap, AgentSpec.Permission.ASK))
    }
}
