package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 这一批新增能力的**纯逻辑**（2026-12-01 用户点名的 15 项里，能脱离 Android 验的那部分）。
 */
class NewFeaturesLogicTest {

    // ── 会话管理（置顶/归档/导出） ──────────────────────────────
    @Test
    fun `置顶与归档能存能读`() {
        var m = mapOf<String, ChatMeta.Flags>()
        m = ChatMeta.togglePin(m, "c1")
        m = ChatMeta.toggleArchive(m, "c2")
        val back = ChatMeta.decode(ChatMeta.encode(m))
        assertTrue(back["c1"]!!.pinned)
        assertFalse(back["c1"]!!.archived)
        assertTrue(back["c2"]!!.archived)
    }

    @Test
    fun `排序：置顶在前、归档在后`() {
        val m = mapOf(
            "a" to ChatMeta.Flags(archived = true),
            "b" to ChatMeta.Flags(pinned = true),
            "c" to ChatMeta.Flags()
        )
        val order = ChatMeta.order(listOf("a", "b", "c"), { it }, m)
        assertEquals(listOf("b", "c", "a"), order)
    }

    @Test
    fun `导出成 Markdown`() {
        val md = ChatMeta.toMarkdown(
            "今天的问题",
            listOf(ConvStore.Msg("c", "你", "你好"), ConvStore.Msg("c", "AI", "你也好"))
        )
        assertTrue(md.startsWith("# 今天的问题"))
        assertTrue(md.contains("**我**：你好"))
        assertTrue(md.contains("**AI**：你也好"))
    }

    // ── 检索来源 ────────────────────────────────────────────
    @Test
    fun `检索来源能解析，也能容忍没有`() {
        val json = """{"event":"message_end","metadata":{"retriever_resources":[
            {"dataset_name":"学校制度","document_name":"办法","url":"https://x.edu.cn/a","score":0.82}]}}"""
        val list = RetrievalSources.parse(json)
        assertEquals(1, list.size)
        assertEquals("学校制度", list[0].title)
        assertTrue(RetrievalSources.lines(list)[0].contains("0.82"))
        // 没有这个字段时回空（不假装"已联网检索"）
        assertTrue(RetrievalSources.parse("""{"event":"message","answer":"x"}""").isEmpty())
    }

    // ── 文件：批量重命名 / 搜索 / 预览 ──────────────────────────
    @Test
    fun `批量重命名按模板与序号`() {
        val plan = FileOpsEx.planRename(
            listOf("a.jpg", "b.jpg"), FileOpsEx.Rule(pattern = "照片_{n}", start = 1, pad = 2), "20261201"
        )
        assertEquals("照片_01.jpg", plan[0].second)
        assertEquals("照片_02.jpg", plan[1].second)
    }

    @Test
    fun `同一批里撞名字会自动加序号`() {
        val plan = FileOpsEx.planRename(listOf("a.txt", "b.txt"), FileOpsEx.Rule(pattern = "同名"))
        assertEquals("同名.txt", plan[0].second)
        assertTrue("第二个不能与第一个同名", plan[0].second.lowercase() != plan[1].second.lowercase())
    }

    @Test
    fun `全文搜索忽略大小写并带行号`() {
        val hits = FileOpsEx.searchIn("a.md", "第一行\nHello World\n第三行", "hello")
        assertEquals(1, hits.size)
        assertEquals(2, hits[0].line)
        assertTrue(hits[0].text.contains("Hello"))
        // 二进制不搜
        assertTrue(FileOpsEx.searchIn("b.bin", "abc\u0000def", "abc").isEmpty())
    }

    @Test
    fun `预览种类与大小上限`() {
        assertEquals(FileOpsEx.Preview.IMAGE, FileOpsEx.previewOf("JPG"))
        assertEquals(FileOpsEx.Preview.PDF, FileOpsEx.previewOf("pdf"))
        assertEquals(FileOpsEx.Preview.OFFICE, FileOpsEx.previewOf("docx"))
        assertEquals(FileOpsEx.Preview.TEXT, FileOpsEx.previewOf("md"))
        assertEquals(FileOpsEx.Preview.NONE, FileOpsEx.previewOf("exe"))
        assertTrue(FileOpsEx.previewLimitBytes(FileOpsEx.Preview.IMAGE) > FileOpsEx.previewLimitBytes(FileOpsEx.Preview.TEXT))
    }

    // ── 课表 ics ────────────────────────────────────────────
    @Test
    fun `导出 ics 能被自己读回来`() {
        val events = listOf(
            Ics.Event("高等数学", 1, 8 * 60, 9 * 60 + 40, weeks = 16, location = "3 号楼 201"),
            Ics.Event("大学物理", 3, 10 * 60, 11 * 60 + 40, weeks = 16)
        )
        val text = Ics.export(events, Ics.TermStart(2026, 9, 7), "2026 秋")
        assertTrue(text.contains("BEGIN:VCALENDAR"))
        assertTrue(text.contains("RRULE:FREQ=WEEKLY;COUNT=16"))
        val back = Ics.parse(text)
        assertEquals(2, back.size)
        assertEquals("高等数学", back[0].title)
        assertEquals(1, back[0].dayOfWeek)
        assertEquals(8 * 60, back[0].startMin)
        assertTrue(back[0].location.contains("3 号楼"))
    }

    @Test
    fun `周几算得对`() {
        assertEquals("2026-12-01 是周二", 2, Ics.dayOfWeek(2026, 12, 1))
        assertEquals("2026-09-07 是周一", 1, Ics.dayOfWeek(2026, 9, 7))
        assertEquals("2026-12-06 是周日", 7, Ics.dayOfWeek(2026, 12, 6))
    }

    // ── 审计日志 ────────────────────────────────────────────
    @Test
    fun `审计日志会脱敏并只留最近 200 条`() {
        val args = FileOpsExTestHelper.summarize("""{"password":"abc123","path":"/sdcard/a.txt"}""")
        assertFalse("密码不许进日志", args.contains("abc123"))
        assertTrue(args.contains("***"))
        var list = listOf<AuditLog.Entry>()
        repeat(250) { list = AuditLog.add(list, AuditLog.Entry(it.toLong(), true, "file.move", "", "ok")) }
        assertEquals(200, list.size)
        // 编解码往返
        val back = AuditLog.decode(AuditLog.encode(list))
        assertEquals(200, back.size)
        assertTrue(AuditLog.filter(back, onlyFailed = true).isEmpty())
    }

    // ── 权限体检 ────────────────────────────────────────────
    @Test
    fun `权限体检挑出缺项，优先关键的`() {
        val results = PermAudit.ALL.map { PermAudit.Result(it, it.key == "camera") }
        val s = PermAudit.summary(results)
        assertTrue(s.contains("1/8"))
        assertTrue(s.contains("麦克风"))
        // 麦克风是 critical → 先修它
        assertEquals("麦克风", PermAudit.firstMissing(results)?.title)
        val all = PermAudit.ALL.map { PermAudit.Result(it, true) }
        assertTrue(PermAudit.summary(all).contains("全齐了"))
    }
}

/** 小工具：把审计脱敏函数摊出来，免得测试里写一长串转义。 */
private object FileOpsExTestHelper {
    fun summarize(json: String): String = AuditLog.summarizeArgs(json)
}
