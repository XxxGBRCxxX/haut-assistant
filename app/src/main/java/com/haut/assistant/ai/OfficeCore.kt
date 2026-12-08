package com.haut.assistant.ai

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * **最基本的 Office 读写**（2026-12-01 用户要求：让 AI 会 Word / Excel / PPT，并能 Word→PDF）。
 *
 * ## 为什么自己拼 OOXML，而不是引 Apache POI
 * POI 一进来是十几 MB、还要一堆 `javax.xml` 依赖，离线构建也容易卡；而我们要的只是
 * 「写段落 / 写表格 / 写幻灯片」这点事，`docx/xlsx/pptx` 本质就是 **zip + 几个 XML**。
 * 自己拼的好处：包体几乎不变、离线可编、每一个字节都看得懂；坏处：**复杂排版做不了**
 * （样式、图片、页眉页脚、图表一律不支持）—— 这是如实写在工具说明里的。
 *
 * ## 各格式的最小骨架
 * - docx：`[Content_Types].xml` + `_rels/.rels` + `word/document.xml`（段落 = `<w:p>`）
 * - xlsx：`[Content_Types].xml` + `_rels/.rels` + `xl/workbook.xml` + `xl/_rels/workbook.xml.rels`
 *   + `xl/worksheets/sheet1.xml`（单元格 = `<c r="A1"><v>…</v></c>`，字符串走内联 `<is><t>`）
 * - pptx：`[Content_Types].xml` + `_rels/.rels` + `ppt/presentation.xml` + `ppt/_rels/presentation.xml.rels`
 *   + `ppt/slides/slideN.xml`（标题 + 项目符号）
 *
 * ## 读
 * 从 zip 里抠 `word/document.xml`、`xl/sharedStrings.xml`、`xl/worksheets/sheet*.xml`、`ppt/slides/slide*.xml`，
 * 去标签取文字 —— 只取**文字内容**，取不到格式。
 */
object OfficeCore {

    // ───────────────────────── 写：docx ─────────────────────────

    /** 一行内容：标题或正文。 */
    data class Para(val text: String, val heading: Boolean = false)

    /** 写一个 docx。`paras` 按顺序成段；空行就是空段落。 */
    fun writeDocx(file: File, paras: List<Para>, title: String = ""): Boolean = runCatching {
        val body = StringBuilder()
        if (title.isNotBlank()) body.append(p(title, true))
        for (x in paras) body.append(p(x.text, x.heading))
        val doc = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr/></w:body></w:document>"""
        zip(
            file,
            linkedMapOf(
                "[Content_Types].xml" to CONTENT_TYPES_DOCX,
                "_rels/.rels" to RELS_ROOT_DOCX,
                "word/document.xml" to doc
            )
        )
    }.getOrDefault(false)

    private fun p(text: String, heading: Boolean): String {
        val style = if (heading) """<w:pPr><w:pStyle w:val="Heading1"/></w:pPr>""" else ""
        val run = """<w:r><w:rPr>${if (heading) "<w:b/><w:sz w:val=\"32\"/>" else ""}</w:rPr>""" +
            """<w:t xml:space="preserve">${esc(text)}</w:t></w:r>"""
        return "<w:p>$style$run</w:p>"
    }

    // ───────────────────────── 写：xlsx ─────────────────────────

    /**
     * 写一个 xlsx：`rows` 是二维字符串（第一行常常是表头）。
     *
     * 全部按**字符串**写（内联字符串 `<is><t>`），不猜数字 —— 猜错会变成 `1.0E5` 那种。
     */
    fun writeXlsx(file: File, rows: List<List<String>>, sheetName: String = "Sheet1"): Boolean = runCatching {
        val sheet = StringBuilder()
        rows.forEachIndexed { r, row ->
            sheet.append("<row r=\"").append(r + 1).append("\">")
            row.forEachIndexed { c, v ->
                if (v.isBlank()) return@forEachIndexed
                sheet.append("<c r=\"").append(colName(c)).append(r + 1)
                    .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                    .append(esc(v)).append("</t></is></c>")
            }
            sheet.append("</row>")
        }
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$sheet</sheetData></worksheet>"""
        zip(
            file,
            linkedMapOf(
                "[Content_Types].xml" to CONTENT_TYPES_XLSX,
                "_rels/.rels" to RELS_ROOT_XLSX,
                "xl/workbook.xml" to workbookXml(sheetName),
                "xl/_rels/workbook.xml.rels" to WORKBOOK_RELS,
                "xl/worksheets/sheet1.xml" to xml
            )
        )
    }.getOrDefault(false)

    /** 0→A、25→Z、26→AA。 */
    fun colName(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val r = (n - 1) % 26
            sb.insert(0, ('A' + r))
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    private fun workbookXml(name: String) = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(name)}" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    // ───────────────────────── 写：pptx ─────────────────────────

    /** 一页幻灯片：标题 + 若干条项目符号。 */
    data class Slide(val title: String, val bullets: List<String> = emptyList())

    fun writePptx(file: File, slides: List<Slide>, title: String = ""): Boolean = runCatching {
        val entries = LinkedHashMap<String, String>()
        entries["[Content_Types].xml"] = contentTypesPptx(slides.size)
        entries["_rels/.rels"] = RELS_ROOT_PPTX
        entries["ppt/presentation.xml"] = presentationXml(slides.size)
        entries["ppt/_rels/presentation.xml.rels"] = presentationRels(slides.size)
        val all = if (title.isBlank()) slides else listOf(Slide(title, emptyList())) + slides
        all.forEachIndexed { i, s ->
            entries["ppt/slides/slide" + (i + 1) + ".xml"] = slideXml(i + 1, s)
        }
        zip(file, entries)
    }.getOrDefault(false)

    private fun slideXml(idx: Int, s: Slide): String {
        val titleBox = "<a:p><a:r><a:rPr lang=\"zh-CN\" sz=\"3200\" b=\"1\"/><a:t>${esc(s.title)}</a:t></a:r></a:p>"
        val body = if (s.bullets.isEmpty()) ""
        else s.bullets.joinToString("") {
            "<a:p><a:pPr><a:buChar char=\"•\"/></a:pPr><a:r><a:rPr lang=\"zh-CN\" sz=\"2000\"/>" +
                "<a:t>${esc(it)}</a:t></a:r></a:p>"
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"><p:cSld><p:spTree>
<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>
<p:sp><p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr/></p:nvSpPr>
<p:spPr><a:xfrm><a:off x="600000" y="400000"/><a:ext cx="8000000" cy="1200000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
<p:txBody><a:bodyPr/><a:lstStyle/>$titleBox</p:txBody></p:sp>
<p:sp><p:nvSpPr><p:cNvPr id="3" name="Body"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr/></p:nvSpPr>
<p:spPr><a:xfrm><a:off x="600000" y="1800000"/><a:ext cx="8000000" cy="3800000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
<p:txBody><a:bodyPr/><a:lstStyle/>$body</p:txBody></p:sp>
</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"""
    }

    private fun presentationXml(n: Int) = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldIdLst>""" +
        (1..n).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rId$it\"/>" } +
        """</p:sldIdLst><p:sldSz cx="9144000" cy="6858000"/></p:presentation>"""

    private fun presentationRels(n: Int) = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        (1..n).joinToString("") {
            "<Relationship Id=\"rId$it\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"slides/slide$it.xml\"/>"
        } + "</Relationships>"

    private fun contentTypesPptx(n: Int) = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="xml" ContentType="application/xml"/>
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""" +
        (1..n).joinToString("") {
            "<Override PartName=\"/ppt/slides/slide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>"
        } + "</Types>"

    // ───────────────────────── 读（取文字） ─────────────────────────

    /** 从 docx / xlsx / pptx 里取纯文本（段落换行）。认不出就回空串。 */
    fun readText(file: File): String = runCatching {
        val entries = unzip(file)
        when (file.extension.lowercase()) {
            "docx" -> fromDocx(entries["word/document.xml"].orEmpty())
            "xlsx" -> fromXlsx(entries)
            "pptx" -> fromPptx(entries)
            else -> ""
        }
    }.getOrDefault("")

    private fun fromDocx(xml: String): String =
        Regex("<w:p[ >][\\s\\S]*?</w:p>").findAll(xml)
            .map { m -> stripTags(m.value).trim() }
            .joinToString("\n")

    private fun fromXlsx(entries: Map<String, String>): String {
        val shared = Regex("<t[ >]([\\s\\S]*?)</t>").findAll(entries["xl/sharedStrings.xml"].orEmpty())
            .map { unesc(it.groupValues[1]) }.toList()
        val sheet = entries.entries.firstOrNull { it.key.startsWith("xl/worksheets/sheet") }?.value.orEmpty()
        val lines = ArrayList<String>()
        for (row in Regex("<row[ >][\\s\\S]*?</row>").findAll(sheet)) {
            val cells = Regex("<c [^>]*?(?:t=\"(\\w+)\")?[^>]*>([\\s\\S]*?)</c>").findAll(row.value).map { m ->
                val type = m.groupValues[1]
                val inner = m.groupValues[2]
                val v = Regex("<v>([\\s\\S]*?)</v>").find(inner)?.groupValues?.get(1).orEmpty()
                if (type == "s") shared.getOrNull(v.toIntOrNull() ?: -1).orEmpty()
                else if (inner.contains("<is>")) unesc(stripTags(inner))
                else v
            }
            lines.add(cells.joinToString("\t"))
        }
        return lines.joinToString("\n")
    }

    private fun fromPptx(entries: Map<String, String>): String {
        val slides = entries.filterKeys { it.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
            .toSortedMap(compareBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 })
        return slides.entries.withIndex().joinToString("\n\n") { (i, e) ->
            "— 第 " + (i + 1) + " 页 —\n" +
                Regex("<a:p>[\\s\\S]*?</a:p>").findAll(e.value)
                    .map { m -> stripTags(m.value).trim() }
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
        }
    }

    // ───────────────────────── 小工具 ─────────────────────────

    fun zip(file: File, entries: Map<String, String>): Boolean = runCatching {
        file.parentFile?.mkdirs()
        ZipOutputStream(file.outputStream().buffered()).use { z ->
            for ((name, content) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        file.isFile && file.length() > 0
    }.getOrDefault(false)

    fun unzip(file: File): Map<String, String> = runCatching {
        val map = HashMap<String, String>()
        ZipInputStream(file.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val bos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = z.read(buf)
                    if (n <= 0) break
                    bos.write(buf, 0, n)
                }
                map[e.name] = bos.toString("UTF-8")
            }
        }
        map
    }.getOrDefault(emptyMap())

    /** 去标签（`<w:t>` 之类）并反转义。 */
    fun stripTags(xml: String): String =
        unesc(xml.replace(Regex("</(w:p|a:p|w:br)>"), "\n").replace(Regex("<[^>]+>"), ""))

    fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun unesc(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    // ───────────────────────── 常量 ─────────────────────────

    private const val CONTENT_TYPES_DOCX = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""

    private const val RELS_ROOT_DOCX = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""

    private const val CONTENT_TYPES_XLSX = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>"""

    private const val RELS_ROOT_XLSX = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    private const val WORKBOOK_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>"""

    private const val RELS_ROOT_PPTX = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/></Relationships>"""
}
