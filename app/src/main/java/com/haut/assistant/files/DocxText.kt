package com.haut.assistant.files

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * **Word（.docx）↔ PDF 的文本级转换**（2026-11-30 用户要求）。
 *
 * ## 说清能做到什么、做不到什么
 * 这里做的是**纯文本搬运**：
 * - **.docx → 段落文本**：解 zip 取 `word/document.xml`，按 `<w:p>` 分段、抽 `<w:t>` 的文字；
 * - **文本 → PDF**：用 Android 自带的 `PdfDocument` 画成 A4 页面（自动换行、分页）。
 *
 * ⚠️ **图片、表格、页眉页脚、字体与字号、页码、样式全部不保留**。
 * 这不是「Word 转 PDF」的完整含义，所以界面上的说明必须这么说，别让人拿它交作业排版稿。
 *
 * ## 为什么不做 PDF → Word
 * PDF 里没有「段落」这回事（只有画在坐标上的字形），要还原成 Word 得引一个
 * 几 MB 的 PDF 解析库，而且结果通常是一堆断行。**这一版不做**，界面上如实说，
 * 并建议用电脑上的工具。
 */
object DocxText {

    /** 一篇文档的文本。 */
    data class Doc(
        val title: String = "",
        val paragraphs: List<String> = emptyList(),
        /** 失败原因（成功空串）。 */
        val why: String = ""
    ) {
        val ok: Boolean get() = why.isBlank() && paragraphs.isNotEmpty()
    }

    /** 从 .docx 字节里抽段落。坏文件回 [Doc.why]。 */
    fun read(bytes: ByteArray): Doc {
        if (bytes.isEmpty()) return Doc(why = "文件是空的")
        var xml: String? = null
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val e: ZipEntry = zis.nextEntry ?: break
                    val n = e.name
                    if (n == "word/document.xml") {
                        xml = zis.readBytes().toString(Charsets.UTF_8)
                        break
                    }
                    zis.closeEntry()
                }
            }
        } catch (ex: Exception) {
            return Doc(why = "这不是一个正常的 .docx：" + (ex.message ?: ex.javaClass.simpleName))
        }
        val doc = xml ?: return Doc(
            why = "包里没有 word/document.xml —— 可能是 .doc（老格式）或者根本不是 Word 文件"
        )
        val paras = paragraphsOf(doc)
        if (paras.isEmpty()) return Doc(why = "这个 Word 里没有可抽出的文字（可能全是图片）")
        return Doc(title = paras.firstOrNull().orEmpty().take(40), paragraphs = paras)
    }

    /** 从 `document.xml` 里按 `<w:p>` 抽段落文字。 */
    fun paragraphsOf(xml: String): List<String> {
        val out = ArrayList<String>()
        val paraRe = Regex("<w:p[ >][\\s\\S]*?</w:p>|<w:p/>", RegexOption.IGNORE_CASE)
        val textRe = Regex("<w:t(?:\\s[^>]*)?>([\\s\\S]*?)</w:t>", RegexOption.IGNORE_CASE)
        for (m in paraRe.findAll(xml)) {
            val sb = StringBuilder()
            for (t in textRe.findAll(m.value)) sb.append(unescape(t.groupValues[1]))
            val line = sb.toString()
            // **空段落不进结果**：Word 里到处都是空段落，全留着 PDF 会一堆空行
            if (line.isNotBlank()) out.add(line)
        }
        return out
    }

    private fun unescape(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&amp;", "&")

    /**
     * 用最小结构写一个 .docx（段落文本）。
     *
     * 这一版没被界面用到（PDF→Word 没做），但留着当工具：
     * 以后要做「PDF 文本 → docx」时就不用再拆一遍 OOXML 的骨架。
     */
    fun write(paragraphs: List<String>): ByteArray {
        val body = StringBuilder()
        for (p in paragraphs) {
            body.append("<w:p><w:r><w:t xml:space=\"preserve\">")
                .append(escape(p))
                .append("</w:t></w:r></w:p>")
        }
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
            "<w:body>" + body + "</w:body></w:document>"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, content: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            put("[Content_Types].xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
                    "</Types>")
            put("word/document.xml", document)
        }
        return out.toByteArray()
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** 界面上的口径说明（必须显示）。 */
    const val LIMIT_NOTE =
        "只搬文字：Word 里的图片、表格、字体字号、页眉页脚与页码都不会保留。" +
            "PDF 转 Word 这一版没做 —— PDF 里没有段落，要还原得引一个几 MB 的解析库，结果还常是一堆断行。" +
            "要交排版稿请用电脑上的 Word / WPS。"
}
