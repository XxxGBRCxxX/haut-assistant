package com.haut.assistant.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 压缩解压与 Word 文本抽取（2026-11-30）。
 *
 * 最要紧的一条：**zip slip**。条目名里带 `../` 就照着写，会覆盖应用自己的数据目录 ——
 * 所以 `safeName` 必须把 `..` 段剥掉，而且解压时要按剥掉后的名字写。
 */
class ArchiveToolTest {

    // ────────────────────────── 压缩 / 解压 ──────────────────────────

    @Test
    fun `压缩再解压内容一致`() {
        val files = listOf(
            "a.txt" to "你好".toByteArray(),
            "dir/b.bin" to byteArrayOf(1, 2, 3)
        )
        val zip = ArchiveTool.zip(files)
        assertTrue(zip.isNotEmpty())
        val r = ArchiveTool.unzip(zip)
        assertTrue(r.ok)
        assertEquals(2, r.entries.count { !it.isDirectory })
        assertEquals("你好", r.entries.first { it.name == "a.txt" }.bytes.toString(Charsets.UTF_8))
        assertEquals(3, r.entries.first { it.name == "dir/b.bin" }.bytes.size)
    }

    @Test
    fun `空文件与空名字被跳过`() {
        val zip = ArchiveTool.zip(listOf("" to "x".toByteArray(), "a.txt" to ByteArray(0)))
        val r = ArchiveTool.unzip(zip)
        assertFalse(r.ok)   // 什么都没写进去
    }

    @Test
    fun `zip slip 的条目名会被剥掉点点`() {
        assertEquals("etc/passwd", ArchiveTool.safeName("../../etc/passwd"))
        assertEquals("abs/a.txt", ArchiveTool.safeName("/abs/a.txt"))
        // 盘符去掉、反斜杠统一成斜杠
        assertEquals("x/a.txt", ArchiveTool.safeName("C:\\x\\a.txt"))
        assertEquals("", ArchiveTool.safeName(".."))
    }

    @Test
    fun `带点点滑的包解出来落在相对路径上`() {
        // 手工造一个含 ../ 的 zip（正常压缩不会产生，但别人发来的可以是假的）
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("../evil.txt"))
            z.write("bad".toByteArray())
            z.closeEntry()
        }
        val r = ArchiveTool.unzip(out.toByteArray())
        assertTrue(r.ok)
        val e = r.entries.first { !it.isDirectory }
        assertEquals("evil.txt", e.name)      // 没有 ../
        assertFalse("不许保留上级目录：" + e.name, e.name.contains(".."))
        // 而且被记为「名字被改过」
        assertTrue(r.skipped >= 1)
    }

    @Test
    fun `不是 zip 的文件如实说`() {
        val r = ArchiveTool.unzip("这不是压缩包".toByteArray())
        assertFalse(r.ok)
        assertTrue(r.why, r.why.contains("zip") || r.why.contains("包"))
    }

    @Test
    fun `空文件说空`() {
        assertTrue(ArchiveTool.unzip(ByteArray(0)).why.contains("空"))
    }

    @Test
    fun `目录项单独标记`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("dir/"))
            z.closeEntry()
            z.putNextEntry(ZipEntry("dir/a.txt"))
            z.write("x".toByteArray())
            z.closeEntry()
        }
        val r = ArchiveTool.unzip(out.toByteArray())
        assertTrue(r.entries.any { it.isDirectory })
        assertEquals(1, r.entries.count { !it.isDirectory })
    }

    @Test
    fun `大小说成人话`() {
        assertEquals("512 B", ArchiveTool.sizeText(512))
        assertEquals("1.0 KB", ArchiveTool.sizeText(1024))
        assertEquals("1.5 MB", ArchiveTool.sizeText((1024 * 1024 * 1.5).toLong()))
        assertEquals("—", ArchiveTool.sizeText(-1))
    }

    // ────────────────────────── Word 文本 ──────────────────────────

    private val docXml = """<?xml version="1.0"?>
        <w:document xmlns:w="x"><w:body>
          <w:p><w:r><w:t>第一段</w:t></w:r></w:p>
          <w:p><w:r><w:t>第二</w:t></w:r><w:r><w:t>段</w:t></w:r></w:p>
          <w:p><w:r><w:t> </w:t></w:r></w:p>
          <w:p><w:r><w:t>含 &amp; 实体</w:t></w:r></w:p>
        </w:body></w:document>
    """.trimIndent()

    @Test
    fun `按段落抽文字`() {
        val paras = DocxText.paragraphsOf(docXml)
        assertEquals(3, paras.size)            // 空段落被丢掉
        assertEquals("第一段", paras[0])
        assertEquals("第二段", paras[1])        // 同一段里多个 w:t 要拼起来
        assertEquals("含 & 实体", paras[2])     // 实体还原
    }

    @Test
    fun `写出来的 docx 能被读回来`() {
        val bytes = DocxText.write(listOf("标题", "正文一", "正文二"))
        val doc = DocxText.read(bytes)
        assertTrue(doc.ok)
        assertEquals(listOf("标题", "正文一", "正文二"), doc.paragraphs)
        assertEquals("标题", doc.title)
    }

    @Test
    fun `不是 docx 的文件如实说`() {
        val doc = DocxText.read("随便".toByteArray())
        assertFalse(doc.ok)
        assertTrue(doc.why.contains("不是"))
    }

    @Test
    fun `没有 document 点 xml 时说清是老格式还是坏文件`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("word/other.xml"))
            z.write("<x/>".toByteArray())
            z.closeEntry()
        }
        val doc = DocxText.read(out.toByteArray())
        assertFalse(doc.ok)
        assertTrue(doc.why.contains("document.xml"))
        assertTrue(doc.why.contains(".doc"))
    }

    @Test
    fun `空文档说没文字`() {
        val doc = DocxText.read(DocxText.write(emptyList()))
        assertFalse(doc.ok)
        assertTrue(doc.why.contains("没有可抽出"))
    }

    @Test
    fun `口径说明写明不保留排版且不做 PDF 转 Word`() {
        assertTrue(DocxText.LIMIT_NOTE.contains("图片"))
        assertTrue(DocxText.LIMIT_NOTE.contains("PDF 转 Word 这一版没做"))
    }
}
