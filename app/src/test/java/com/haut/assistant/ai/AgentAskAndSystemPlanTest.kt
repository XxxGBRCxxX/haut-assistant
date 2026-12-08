package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-01 这一批新加的**判定层**（都只碰纯逻辑，不碰 Android）。
 *
 * 覆盖用户点名的四类说法：
 * - 「帮我把 xx 追加写入 xx」→ `file.write` 的 append（不在本文件，`Workspace` 里走 "wa"）；
 * - 「帮我打开设置」→ [PhonePlan.systemActionOf] 的别名表；
 * - 「让用户做选择」→ [AgentSpec.parseAsk]；
 * - 「明天第一节什么课」→ [NextClass.tomorrowFirstAnswer]（要算明天周几 + 第几周）。
 */
class AgentAskAndSystemPlanTest {

    @Test
    fun `打开设置这类系统页有别名，认不出就回空`() {
        assertEquals(
            android.provider.Settings.ACTION_SETTINGS,
            PhonePlan.systemActionOf("设置")
        )
        assertEquals(
            android.provider.Settings.ACTION_SETTINGS,
            PhonePlan.systemActionOf("帮我打开系统设置")
        )
        assertEquals(
            android.provider.Settings.ACTION_WIFI_SETTINGS,
            PhonePlan.systemActionOf("WLAN")
        )
        assertEquals(
            android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,
            PhonePlan.systemActionOf("蓝牙")
        )
        assertEquals(
            android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS,
            PhonePlan.systemActionOf("无障碍")
        )
        // 认不出就回空串，让调用方去「按已装应用名找」，不猜
        assertEquals("", PhonePlan.systemActionOf("微信"))
        assertEquals("", PhonePlan.systemActionOf("网易云音乐"))
    }

    @Test
    fun `AI 追问的选项要能解析，少于两项就当没问`() {
        val a = AgentSpec.parseAsk(
            """{"question":"写到哪个文件？","options":["main.js","app.js","先别写"]}"""
        )
        assertTrue(a != null)
        assertEquals("写到哪个文件？", a!!.question)
        assertEquals(3, a.options.size)
        assertEquals("main.js", a.options[0])
        // 只有一项：界面会出现一颗「好」的假选择，宁可当没问
        assertNull(AgentSpec.parseAsk("""{"question":"选哪个？","options":["只有这个"]}"""))
        // 没有 options / 没有 question / 不是 JSON
        assertNull(AgentSpec.parseAsk("""{"question":"选哪个？"}"""))
        assertNull(AgentSpec.parseAsk("""{"options":["a","b"]}"""))
        assertNull(AgentSpec.parseAsk("不是 json"))
        // 选项太多截到 4 个、太长截 20 字
        val many = AgentSpec.parseAsk(
            """{"question":"选","options":["1","2","3","4","5"]}"""
        )
        assertEquals(4, many!!.options.size)
        val long = AgentSpec.parseAsk(
            """{"question":"选","options":["""" + "长".repeat(40) + """","b"]}"""
        )
        assertTrue(long!!.options[0].endsWith("…"))
    }

    @Test
    fun `关掉开关时 ask_user 既不在白名单也不在提示词里`() {
        val off = AgentSpec.availableTools(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST, askOn = false
        ).map { it.name }
        assertTrue("关掉就该消失", !off.contains("ask.user"))
        val on = AgentSpec.availableTools(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST, askOn = true
        ).map { it.name }
        assertTrue(on.contains("ask.user"))
        val promptOff = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST, "", false, false, askOn = false
        )
        assertTrue("关掉就别提它", !promptOff.contains("ask.user"))
        val promptOn = AgentSpec.promptFor(
            AgentSpec.Mode.PRO, AgentSpec.Tier.NO_ROOT, AgentSpec.Permission.TRUST, "", false, false, askOn = true
        )
        assertTrue(promptOn.contains("ask.user"))
    }
}
