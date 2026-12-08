package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.82.0：可动态加载的工具插件（纯逻辑）。 */
class ToolPluginTest {

    @Test
    fun `名字统一加 my 前缀且只留合法字符`() {
        assertEquals("my.weather", ToolPlugin.normalizeName("weather"))
        assertEquals("my.weather", ToolPlugin.normalizeName("my.Weather"))
        assertEquals("", ToolPlugin.normalizeName("!!!"))
        assertEquals("", ToolPlugin.normalizeName("1abc"))
    }

    @Test
    fun `模板替换缺失参数原样保留`() {
        val out = ToolPlugin.fill("城市={{city}} 时间={{t}}", mapOf("city" to "郑州"))
        assertTrue(out.contains("郑州"))
        assertTrue(out.contains("{{t}}"))
    }

    @Test
    fun `校验各 kind 的必填`() {
        val http = ToolPlugin.Plugin("my.a", "A", kind = ToolPlugin.Kind.HTTP, url = "")
        assertTrue(ToolPlugin.validate(http).contains("url"))
        val shell = ToolPlugin.Plugin("my.b", "B", kind = ToolPlugin.Kind.SHELL, body = "")
        assertTrue(ToolPlugin.validate(shell).contains("命令"))
        val chain = ToolPlugin.Plugin("my.c", "C", kind = ToolPlugin.Kind.CHAIN, body = "[{\"tool\":\"\"}]")
        assertTrue(ToolPlugin.validate(chain).contains("没有 tool"))
        val ok = ToolPlugin.Plugin("my.d", "D", kind = ToolPlugin.Kind.TEXT, body = "hi")
        assertEquals("", ToolPlugin.validate(ok))
    }

    @Test
    fun `编码解码往返`() {
        val p = ToolPlugin.Plugin(
            name = "my.w", title = "天气", desc = "查天气",
            kind = ToolPlugin.Kind.HTTP, url = "https://x/api?c={{city}}", method = "POST",
            headers = mapOf("X-A" to "1"), body = "{}", write = false, enabled = true
        )
        val back = ToolPlugin.decode(ToolPlugin.encode(listOf(p))).first()
        assertEquals("my.w", back.name)
        assertEquals(ToolPlugin.Kind.HTTP, back.kind)
        assertEquals("POST", back.method)
        assertFalse(back.write)
        assertEquals("1", back.headers["X-A"])
    }

    @Test
    fun `停用的插件不算启用`() {
        val p = ToolPlugin.Plugin("my.x", "X", kind = ToolPlugin.Kind.TEXT, body = "a", enabled = false)
        val list = ToolPlugin.decode(ToolPlugin.encode(listOf(p)))
        assertFalse(list.first().enabled)
    }

    // ── 2026-12-03：Python 代码工具 ───────────────────────────────

    @Test
    fun `代码工具要有代码`() {
        val empty = ToolPlugin.Plugin("my.py", "脚本", kind = ToolPlugin.Kind.CODE, body = "")
        assertTrue(ToolPlugin.validate(empty).contains("Python"))
        val ok = ToolPlugin.Plugin("my.py", "脚本", kind = ToolPlugin.Kind.CODE, body = "print(1)")
        assertEquals("", ToolPlugin.validate(ok))
    }

    @Test
    fun `代码工具能编码解码回来`() {
        val p = ToolPlugin.Plugin(
            name = "my.py", title = "算数", desc = "Python 工具",
            kind = ToolPlugin.Kind.CODE, body = "print(ARGS['a'])", write = true
        )
        val back = ToolPlugin.decode(ToolPlugin.encode(listOf(p))).first()
        assertEquals(ToolPlugin.Kind.CODE, back.kind)
        assertTrue(back.body.contains("ARGS"))
        assertTrue(ToolPlugin.line(back).contains("Python"))
    }
}
