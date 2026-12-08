package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 智能体的规则层（2026-11-30）。
 *
 * 这一层是**唯一的安全边界**：模型只能调用 `availableTools` 给出的名字。
 * 所以每条断言都在守某个越权口子：
 * 普通模式一个工具都不给、无 ROOT 档看不到写系统文件、全拒时写操作直接不给。
 */
class AgentSpecTest {

    private val tiers get() = AgentSpec.Tier.values().toList()
    private val perms get() = AgentSpec.Permission.values().toList()

    @Test
    fun `普通模式一个工具都不给`() {
        for (tier in tiers) for (perm in perms) {
            assertTrue(
                "普通模式在 " + tier.key + "/" + perm.key + " 下不该有工具",
                AgentSpec.availableTools(AgentSpec.Mode.NORMAL, tier, perm).isEmpty()
            )
        }
    }

    @Test
    fun `普通模式的提示词明令禁止调工具`() {
        val p = AgentSpec.promptFor(AgentSpec.Mode.NORMAL, AgentSpec.Tier.ROOT, AgentSpec.Permission.TRUST, "", false, false)
        assertTrue(p.contains("普通模式不调任何工具"))
        assertTrue(p.contains("Pro 模式"))
    }

    @Test
    fun `无 ROOT 档看不到点屏幕与系统文件`() {
        val tools = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST).map { it.name }
        assertFalse(tools.any { it.startsWith("phone.") })
        assertFalse(tools.contains("sys.file"))
        // 但应用内数据与工作区都该在
        assertTrue(tools.contains("app.timetable"))
        assertTrue(tools.contains("file.list"))
    }

    @Test
    fun `无障碍档能点屏幕但仍看不到系统文件`() {
        val tools = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.TRUST).map { it.name }
        assertTrue(tools.any { it.startsWith("phone.") })
        assertFalse(tools.contains("sys.file"))
    }

    @Test
    fun `ROOT 档才看得到系统文件`() {
        val tools = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.ROOT, AgentSpec.Permission.TRUST).map { it.name }
        assertTrue(tools.contains("sys.file"))
    }

    @Test
    fun `全拒时写操作不给 读操作还在`() {
        val tools = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.ROOT, AgentSpec.Permission.DENY)
        assertTrue(tools.none { it.effect == AgentSpec.Effect.WRITE })
        assertTrue(tools.any { it.effect == AgentSpec.Effect.READ })
    }

    @Test
    fun `询问时只有真机操作要确认`() {
        val phone = AgentSpec.TOOLS.first { it.name == "phone.longpress" }
        val device = AgentSpec.TOOLS.first { it.name == "device.brightness" }
        val fileWrite = AgentSpec.TOOLS.first { it.name == "file.write" }
        val read = AgentSpec.TOOLS.first { it.effect == AgentSpec.Effect.READ }
        // 2026-12-03 用户要求：只有 phone.* / device.* 才问
        assertTrue(AgentSpec.needsConfirm(phone, AgentSpec.Permission.ASK))
        assertTrue(AgentSpec.needsConfirm(device, AgentSpec.Permission.ASK))
        assertFalse(AgentSpec.needsConfirm(fileWrite, AgentSpec.Permission.ASK))
        assertFalse(AgentSpec.needsConfirm(read, AgentSpec.Permission.ASK))
        assertFalse(AgentSpec.needsConfirm(phone, AgentSpec.Permission.TRUST))
    }

    @Test
    fun `提示词里列出白名单与调用格式`() {
        val p = AgentSpec.promptFor(AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.ASK, "文档", true, true)
        assertTrue(p.contains("app.timetable"))
        assertTrue(p.contains("<tool>".replace("<tool>", "```tool")))
        assertTrue(p.contains("工作区 文档"))
        assertTrue(p.contains("深度思考"))
        assertTrue(p.contains("允许联网"))
        // 无 ROOT 档不许在提示词里出现系统文件工具
        assertFalse(p.contains("sys.file"))
    }

    @Test
    fun `提示词要求不编造工具没返回的数据`() {
        val p = AgentSpec.promptFor(AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.ASK, "", false, false)
        assertTrue(p.contains("不编造"))
    }

    @Test
    fun `解析白名单内的调用`() {
        val text = """
            我先查一下课表。
            ```tool
            {"tool":"app.timetable","args":{}}
            ```
        """.trimIndent()
        val call = AgentSpec.parseCall(text)
        assertNotNull(call)
        assertEquals("app.timetable", call!!.tool)
    }

    @Test
    fun `白名单外的调用一律不认`() {
        val text = "```tool\n{\"tool\":\"sys.file\",\"args\":{}}\n```"
        assertNull("不在白名单里的名字必须被丢掉", AgentSpec.parseCall(text, AgentSpec.TOOLS.filter { false }))
    }

    @Test
    fun `没有调用块回 null`() {
        assertNull(AgentSpec.parseCall("普通一句话"))
        assertNull(AgentSpec.parseCall(""))
        assertNull(AgentSpec.parseCall("```tool\n不是 json\n```"))
        assertNull(AgentSpec.parseCall("```tool\n{\"args\":{}}\n```"))
    }

    @Test
    fun `带参数的调用`() {
        val text = "```tool\n{\"tool\":\"app.freeroom\",\"args\":{\"day\":3,\"start\":5,\"end\":6}}\n```"
        val call = AgentSpec.parseCall(text)!!
        assertEquals("app.freeroom", call.tool)
        assertTrue(call.argsJson.contains("\"day\":3"))
    }

    @Test
    fun `进度文案用人话`() {
        assertEquals("正在查课表…", AgentSpec.progressText("app.timetable"))
        assertTrue(AgentSpec.progressText("unknown.tool").contains("unknown.tool"))
    }

    // ------------------------------------------------------------ 第三批（2026-11-30）：真能操作手机与文件

    @Test
    fun `无障碍档六个手机工具都在`() {
        val tools = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.TRUST)
            .map { it.name }
        for (name in listOf("phone.open", "phone.screen", "phone.tap", "phone.type", "phone.swipe", "phone.back")) {
            assertTrue("少了 " + name, tools.contains(name))
        }
        // 读屏是只读工具：全拒时它也还在
        val deny = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.DENY)
            .map { it.name }
        assertTrue(deny.contains("phone.screen"))
        assertFalse("全拒时不许留写操作", deny.contains("phone.tap"))
    }

    @Test
    fun `文件工具补上了新建文件夹与复制`() {
        val tools = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST)
            .map { it.name }
        assertTrue(tools.contains("file.mkdir"))
        assertTrue(tools.contains("file.copy"))
    }

    @Test
    fun `脚本两个入口跟着同一个开关走`() {
        val off = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST)
            .map { it.name }
        assertFalse(off.contains("shell.run"))
        assertFalse(off.contains("shell.runFile"))
        val on = AgentSpec.availableTools(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST, shellOn = true
        ).map { it.name }
        assertTrue(on.contains("shell.run"))
        assertTrue(on.contains("shell.runFile"))
    }

    @Test
    fun `脚本没打开时提示词里也不许出现`() {
        val off = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.ASK, "", false, false
        )
        assertFalse("没开脚本就不该提 shell.run", off.contains("shell.run"))
        val on = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.ASK, "", false, false, shellOn = true
        )
        assertTrue(on.contains("shell.run"))
    }

    @Test
    fun `A11Y 档的提示词写了操作纪律`() {
        val p = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.ASK, "", false, false
        )
        assertTrue(p.contains("phone.look") || p.contains("phone.screen"))
        // 细节外置到攻略文档（2026-12-03 压缩提示词）
        assertTrue("要指向手机 SOP", p.contains("攻略-手机操作SOP.md"))
        assertTrue("要有做一步看一步", p.contains("做一步看一步"))
    }

    /**
     * 2026-12-01 用户要求：**告诉 AI 它能调什么**（截图/点击/操作文件），
     * 并把两个例子写进提示词 —— 用户原话就是「打开微信扫一扫」「告诉我明天的课表」。
     */
    @Test
    fun `提示词写清手机工具怎么串成流程`() {
        val p = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.TRUST, "", false, false
        )
        // 三个能力必须在名单里（截图 / 点击 / 操作文件）
        assertTrue(p.contains("phone.look"))
        assertTrue(p.contains("phone.tap"))
        assertTrue(p.contains("file.write"))
        // 节奏与范例外置到攻略文档，常驻只留一句
        assertTrue(p.contains("做一步看一步"))
        assertTrue(p.contains("攻略-手机操作SOP.md"))
        assertTrue(p.contains("desc"))
    }

    @Test
    fun `查整天的课有专门工具，提示词里点了名`() {
        val tools = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST)
            .map { it.name }
        assertTrue("缺 app.dayplan", tools.contains("app.dayplan"))
        val p = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST, "", false, false
        )
        assertTrue(p.contains("app.dayplan"))
        // 别让模型自己拿原始课表去算星期几
        assertTrue(p.contains("别自己换算星期几"))
    }

    @Test
    fun `phone_look 是只读的，全拒时也还在`() {
        val deny = AgentSpec.availableTools(AgentSpec.Mode.PRO, AgentSpec.Tier.A11Y, AgentSpec.Permission.DENY)
            .map { it.name }
        assertTrue("看一眼不该算写操作", deny.contains("phone.look"))
        // 截屏（写文件）与点击仍然不给
        assertFalse(deny.contains("phone.shot"))
        assertFalse(deny.contains("phone.tap"))
    }
}
