package com.haut.assistant.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.47.0：失败分类、影响面、路径策略、轨迹导出、审计统计。 */
class Wave4Test {

    // ── FailTaxonomy ──

    @Test
    fun `票过期与网关要分开`() {
        assertEquals(FailTaxonomy.Kind.TICKET, FailTaxonomy.classify("HTTP 401 未授权"))
        assertEquals(FailTaxonomy.Kind.TICKET, FailTaxonomy.classify("票过期了，请重新登录"))
        assertEquals(FailTaxonomy.Kind.GATEWAY, FailTaxonomy.classify("被 WAF 拦了"))
        assertEquals(FailTaxonomy.Kind.NETWORK, FailTaxonomy.classify("连接超时"))
        assertEquals(FailTaxonomy.Kind.TOOL, FailTaxonomy.classify("缺少参数 name"))
        assertEquals(FailTaxonomy.Kind.OTHER, FailTaxonomy.classify("说不清"))
    }

    @Test
    fun `分类给一句怎么做`() {
        assertTrue(FailTaxonomy.line("票过期").contains("统一登录"))
        assertTrue(FailTaxonomy.line("连接超时").contains("网络"))
    }

    @Test
    fun `计数按类聚合`() {
        val c = FailTaxonomy.counts(listOf("票过期", "401", "网络超时"))
        assertEquals(2, c[FailTaxonomy.Kind.TICKET])
        assertEquals(1, c[FailTaxonomy.Kind.NETWORK])
    }

    // ── Impact ──

    @Test
    fun `写操作给出影响面`() {
        assertTrue(Impact.summary("file.delete", JSONObject("{\"name\":\"a.txt\"}")).contains("a.txt"))
        assertTrue(Impact.summary("file.write", JSONObject("{\"name\":\"b.txt\",\"text\":\"123\"}")).contains("覆盖"))
        assertTrue(Impact.summary("file.multi", JSONObject("{\"ops\":[{},{},{}]}")).contains("3"))
        assertEquals("", Impact.summary("file.list", JSONObject()))
    }

    @Test
    fun `预览要说明只是预览`() {
        val s = Impact.summary("file.patch", JSONObject("{\"name\":\"a\",\"dryRun\":true}"))
        assertTrue(s.contains("预览"))
    }

    // ── PathPolicy ──

    @Test
    fun `系统区与密钥区不许写`() {
        assertFalse(PathPolicy.canWrite("/system/etc/x"))
        assertFalse(PathPolicy.canWrite("/data/data/com.x/a"))
        assertFalse(PathPolicy.canWrite("/sdcard/keys/a.txt"))
        assertFalse(PathPolicy.canWrite("/storage/emulated/0/.ssh/id_rsa"))
        assertFalse(PathPolicy.canWrite("/sdcard/project/.git/config"))
    }

    @Test
    fun `用户目录可以写`() {
        assertTrue(PathPolicy.canWrite("/sdcard/Download/a.txt"))
        assertTrue(PathPolicy.canWrite("/storage/emulated/0/mine/x.js"))
    }

    @Test
    fun `点点斜杠绕过要拦住`() {
        // /sdcard/a/../../system/x 规范化后是 /system/x
        assertFalse(PathPolicy.canWrite("/sdcard/a/../../system/x"))
        assertEquals("/sdcard/x", PathPolicy.normalize("/sdcard//a/../x"))
    }

    @Test
    fun `拒绝时说清为什么`() {
        assertTrue(PathPolicy.denyHint("/system/x").contains("不许写"))
    }

    // ── TraceExport ──

    @Test
    fun `轨迹导出 json 与 md`() {
        val steps = listOf(
            AgentTrace.Step(AgentTrace.Kind.THINK, "先看目录"),
            AgentTrace.Step(AgentTrace.Kind.TOOL, "file.list")
        )
        val js = TraceExport.json(steps)
        assertTrue(js.contains("\"kind\""))
        assertTrue(js.contains("先看目录"))
        val md = TraceExport.markdown(steps)
        assertTrue(md.contains("[THINK]"))
        assertTrue(md.contains("[TOOL]"))
        assertEquals("（没有轨迹）", TraceExport.markdown(emptyList()))
    }

    // ── AuditLog.stats ──

    @Test
    fun `按工具统计次数与失败`() {
        val list = listOf(
            AuditLog.Entry(1, true, "file.write", "", "ok"),
            AuditLog.Entry(2, false, "file.write", "", "fail"),
            AuditLog.Entry(3, false, "shell.run", "", "fail")
        )
        val s = AuditLog.stats(list)
        assertEquals("file.write", s[0].tool)
        assertEquals(2, s[0].count)
        assertEquals(1, s[0].fail)
    }
}
