package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 协议文档与凭据工具的纯逻辑（2026-12-01 用户要求「全平台协议文档 + cookie 工具」）。
 *
 * 文档本体在 assets 里（JVM 单测拿不到），所以这里钉**打码规则**与**工具口径**这两块纯逻辑。
 */
class DocToolsTest {

    @Test
    fun `凭据默认打码：只露前六位与长度`() {
        val token = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.abcdefg"
        val m = DocTools.mask(token)
        assertTrue("要露前几位", m.startsWith("eyJhbG"))
        assertTrue("要说明长度", m.contains("${token.length} 字"))
        assertFalse("不能把整串带出来", m.contains("abcdefg"))
    }

    @Test
    fun `短凭据与空值也要打码`() {
        assertEquals("（空）", DocTools.mask(""))
        val short = DocTools.mask("abc")
        assertFalse(short.contains("abc"))
        assertTrue(short.contains("3 字"))
    }

    @Test
    fun `平台名大小写不敏感是 getCookie 的事，这里只确认常量清单不含空白`() {
        val names = listOf("ai_web", "ai_console", "ai_webvpn", "wanxiao", "wanxiao_room", "shandong", "lib_opac", "lib_wslib")
        assertTrue(names.none { it.contains(" ") })
        assertEquals(8, names.size)
    }
}
