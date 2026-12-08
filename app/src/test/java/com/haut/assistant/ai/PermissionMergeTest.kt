package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 权限两档合并（2026-12-01 用户要求：完全信任 = 免授权，合并为一个；
 * 完全信任下不再让用户确认任何写操作）。
 */
class PermissionMergeTest {

    private val write = AgentSpec.Tool("file.move", "移动文件", AgentSpec.Effect.WRITE, AgentSpec.Tier.NO_ROOT)
    private val read = AgentSpec.Tool("file.list", "列目录", AgentSpec.Effect.READ, AgentSpec.Tier.NO_ROOT)

    @Test
    fun `界面上只有三档`() {
        val keys = AgentSpec.Permission.selectable.map { it.key }
        assertEquals(listOf("trust", "ask", "deny"), keys)
        assertTrue(
            "标签要写明合并了免授权",
            AgentSpec.Permission.TRUST.label.contains("免授权")
        )
    }

    @Test
    fun `老偏好里的 bypass 读成完全信任`() {
        assertEquals(AgentSpec.Permission.TRUST, AgentSpec.Permission.of("bypass"))
        assertEquals(AgentSpec.Permission.TRUST, AgentSpec.Permission.of("trust"))
        assertEquals(AgentSpec.Permission.ASK, AgentSpec.Permission.of("ask"))
        assertEquals(AgentSpec.Permission.DENY, AgentSpec.Permission.of("deny"))
        // 乱写的值一律回「每次询问」——宁可多问一句，也不能悄悄放开
        assertEquals(AgentSpec.Permission.ASK, AgentSpec.Permission.of(""))
        assertEquals(AgentSpec.Permission.ASK, AgentSpec.Permission.of("whatever"))
    }

    @Test
    fun `完全信任下写操作也不问`() {
        assertFalse(AgentSpec.needsConfirm(write, AgentSpec.Permission.TRUST))
        assertFalse(AgentSpec.needsConfirm(read, AgentSpec.Permission.TRUST))
        // 2026-12-03：每次询问档下，只有 phone.* / device.* 才问；文件写不问
        assertFalse(AgentSpec.needsConfirm(write, AgentSpec.Permission.ASK))
        assertFalse(AgentSpec.needsConfirm(read, AgentSpec.Permission.ASK))
        val tap = AgentSpec.Tool("phone.tap", "点一下", AgentSpec.Effect.WRITE, AgentSpec.Tier.A11Y)
        assertTrue(AgentSpec.needsConfirm(tap, AgentSpec.Permission.ASK))
    }

    @Test
    fun `完全信任下手机操作也不问`() {
        val tap = AgentSpec.Tool("phone.tap", "点一下", AgentSpec.Effect.WRITE, AgentSpec.Tier.A11Y)
        assertFalse(AgentSpec.needsConfirm(tap, AgentSpec.Permission.TRUST))
        assertTrue(AgentSpec.needsConfirm(tap, AgentSpec.Permission.ASK))
    }
}
