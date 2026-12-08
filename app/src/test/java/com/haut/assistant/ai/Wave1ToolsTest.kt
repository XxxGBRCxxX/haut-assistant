package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

/** 8.44.0：编码识别、上下文预算、diff、检查点账本、会话导出、审计 CSV。 */
class Wave1ToolsTest {

    // ── TextCodec ──

    @Test
    fun `UTF-8 与 GBK 都能认`() {
        assertEquals("UTF-8", TextCodec.detect("你好，世界".toByteArray(Charsets.UTF_8)).charset)
        assertEquals("GBK", TextCodec.detect("你好，世界".toByteArray(Charset.forName("GBK"))).charset)
    }

    @Test
    fun `二进制不当文本`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0x0D)
        assertTrue(TextCodec.detect(png).binary)
        assertFalse(TextCodec.isText(png))
        assertEquals(null, TextCodec.decode(png))
    }

    @Test
    fun `BOM 与 CRLF 标出来`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "abc\r\n".toByteArray()
        val d = TextCodec.detect(bom)
        assertEquals("UTF-8", d.charset)
        assertEquals(3, d.bom)
        assertTrue(d.crlf)
    }

    @Test
    fun `写回保持编码与 BOM`() {
        val bytes = TextCodec.encode("中文", "GBK", bom = false)
        assertEquals("GBK", TextCodec.detect(bytes).charset)
        val withBom = TextCodec.encode("中文", "UTF-8", bom = true)
        assertEquals(3, TextCodec.detect(withBom).bom)
    }

    // ── ContextPlan ──

    @Test
    fun `预算百分比与压缩阈值`() {
        val b = ContextPlan.budget(30_000, 6_000, 48_000)
        assertEquals(75, b.percent)
        assertTrue(b.shouldCompress)
        assertFalse(ContextPlan.budget(1_000, 0, 48_000).shouldCompress)
    }

    @Test
    fun `压缩保留关键行与最近一段`() {
        val long = buildString {
            for (i in 1..400) appendLine("噪音第 $i 行 " + "x".repeat(40))
            appendLine("已保存到 /sdcard/a.js")
            appendLine("失败：连接超时")
        }
        val out = ContextPlan.compress(long, maxChars = 3000)
        assertTrue(out.length <= 3000)
        assertTrue(out.contains("已保存到"))
        assertTrue(out.contains("失败"))
        assertTrue(out.contains("最近"))
    }

    @Test
    fun `没超长就不动`() {
        val s = "短文本"
        assertEquals(s, ContextPlan.compress(s, 3000))
    }

    @Test
    fun `关键行判定`() {
        assertTrue(ContextPlan.keyLine("已保存到 note.txt"))
        assertTrue(ContextPlan.keyLine("失败：权限不足"))
        assertFalse(ContextPlan.keyLine("开始执行工作流"))
    }

    // ── PatchPlan ──

    @Test
    fun `标准 diff 能打上`() {
        val old = "a\nb\nc\n"
        val diff = "@@ -1,2 +1,2 @@\n a\n-b\n+B\n"
        val r = PatchPlan.apply(old, diff)
        assertTrue(r.ok)
        assertEquals("a\nB\nc\n", r.text)
    }

    @Test
    fun `上下文对不上就拒绝`() {
        val r = PatchPlan.apply("a\nX\nc\n", "@@ -1,2 +1,2 @@\n a\n-b\n+B\n")
        assertFalse(r.ok)
        assertTrue(r.error.contains("对不上") || r.error.contains("不一致"))
    }

    @Test
    fun `不是 diff 直接说清`() {
        assertFalse(PatchPlan.apply("x", "hello").ok)
        assertFalse(PatchPlan.parse("hello").ok)
    }

    @Test
    fun `摘要数新增删除行`() {
        val s = PatchPlan.diffSummary("a\nb\nc", "a\nB\nc\nd")
        assertTrue(s.contains("+2"))
        assertTrue(s.contains("−1"))
    }

    @Test
    fun `多段 diff 依次应用`() {
        val old = "1\n2\n3\n4\n5\n"
        val diff = "@@ -1,1 +1,1 @@\n-1\n+one\n@@ -4,1 +4,1 @@\n-4\n+four\n"
        val r = PatchPlan.apply(old, diff)
        assertTrue(r.ok)
        assertEquals(2, r.appliedHunks)
        assertEquals("one\n2\n3\nfour\n5\n", r.text)
    }

    // ── SnapshotPlan ──

    @Test
    fun `检查点清单往返`() {
        val s = SnapshotPlan.Snapshot(
            "20261202-101010-000", 1000L, "写文件前",
            listOf(SnapshotPlan.Entry("a.txt", 12, "abc"), SnapshotPlan.Entry("d/b.js", 3))
        )
        val back = SnapshotPlan.decodeSnapshot(SnapshotPlan.encodeSnapshot(s))!!
        assertEquals(s.id, back.id)
        assertEquals(2, back.entries.size)
        assertEquals("d/b.js", back.entries[1].path)
    }

    @Test
    fun `回收站目录名与 id 稳定`() {
        val t = 1_700_000_000_000L
        assertTrue(SnapshotPlan.trashDir(t).startsWith(".trash/"))
        assertTrue(SnapshotPlan.newId(t, 0).matches(Regex("\\d{8}-\\d{6}-000")))
        assertTrue(SnapshotPlan.newId(t, 7).endsWith("-007"))
    }

    // ── ConvExport ──

    @Test
    fun `导出 markdown 与 json`() {
        val msgs = listOf(
            ConvStore.Msg("c1", "你", "帮我读文件"),
            ConvStore.Msg("c1", "AI", "读到了", "THINK|先看目录")
        )
        val md = ConvExport.markdown(msgs, "测试会话")
        assertTrue(md.contains("**你**：帮我读文件"))
        assertTrue(md.contains("**AI**：读到了"))
        val js = ConvExport.json(msgs, "测试会话")
        assertTrue(js.contains("\"messages\""))
        assertTrue(js.contains("帮我读文件"))
        assertFalse("默认不导轨迹", js.contains("trace"))
    }

    @Test
    fun `导出文件名去掉危险字符`() {
        val n = ConvExport.fileName("a/b:c*", "md")
        assertTrue(n.endsWith(".md"))
        assertFalse(n.contains("/"))
        assertFalse(n.contains(":"))
    }

    // ── AuditLog.csv ──

    @Test
    fun `审计导出 csv 转义引号`() {
        val e = AuditLog.Entry(0, true, "file.write", "{\"name\":\"a,b\"}", "好")
        val csv = AuditLog.csv(listOf(e))
        assertTrue(csv.startsWith("时间,成功,工具,参数,结果"))
        assertTrue(csv.contains("\"file.write\""))
        assertTrue(csv.contains("\"\"name\"\""))
    }
}
