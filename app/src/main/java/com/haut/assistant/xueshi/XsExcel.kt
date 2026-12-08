package com.haut.assistant.xueshi

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 生成 `.xlsx`（**纯逻辑**，可单测）。
 *
 * ## 为什么自己拼 XML 而不是引 POI
 * Apache POI 给 Android 用要 10MB 以上的依赖，而这个表只有一个工作表、十几个样式都没有 ——
 * xlsx 本质就是「一个 zip 里放几个 XML」，自己拼反而更小更可控（也方便单测直接验 XML 片段）。
 *
 * ## 版式照用户给的那份 `个人汇总表.xlsx`
 * ```
 * 学院：材料科学与工程学院       专业班：       填表日期：       班长（签名）：
 * 姓名：           学号：           专业：           班级：
 * 类别 | 项目内容（项目名称） | 项目完成情况（备注） | 个人认定课时数 | 证明人（部门）
 * 思想政治与道德素养类
 *   …条目行…
 * 科技学术与创新创业类
 *   …条目行…
 * （六类依序，每类至少留 3 行空行 —— 手写补录时用得上）
 * 合计（学时）
 * ```
 */
object XsExcel {

    /** 六类在表里各留几行空位（与用户那份模板一样，方便打印后手写补）。 */
    const val BLANK_ROWS_PER_CATEGORY = 3

    /** 生成一份汇总表，返回 xlsx 的字节。 */
    fun build(book: XsBook): ByteArray {
        val sheet = sheetXml(book)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            put(zip, "[Content_Types].xml", CONTENT_TYPES)
            put(zip, "_rels/.rels", RELS)
            put(zip, "xl/workbook.xml", WORKBOOK)
            put(zip, "xl/_rels/workbook.xml.rels", WB_RELS)
            put(zip, "xl/worksheets/sheet1.xml", sheet)
        }
        return out.toByteArray()
    }

    private fun put(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    /** 工作表 XML（行、列、内联字符串）。 */
    fun sheetXml(book: XsBook): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<cols>""")
        sb.append("""<col min="1" max="1" width="26" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="40" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="30" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="18" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="20" customWidth="1"/>""")
        sb.append("""</cols><sheetData>""")

        var r = 1
        val p = book.profile
        // 行 1：学院 / 专业班 / 填表日期 / 班长（签名）
        row(sb, r++, listOf(
            "学院：" + p.college.trim(),
            "专业班：" + p.majorClass,
            "填表日期：" + p.fillDate.trim(),
            "班长（签名）：" + p.leader.trim(),
            ""
        ))
        // 行 2：姓名 / 学号 / 专业 / 班级
        row(sb, r++, listOf(
            "姓名：" + p.name.trim(),
            "学号：" + p.studentId.trim(),
            "专业：" + p.major.trim(),
            "班级：" + p.className.trim(),
            ""
        ))
        // 行 3：表头
        row(sb, r++, listOf(
            "类别", "项目内容（项目名称）", "项目完成情况（备注）", "个人认定课时数", "证明人（部门）"
        ))
        // 六类
        for (cat in XsCategory.ALL) {
            row(sb, r++, listOf(cat, "", "", "", ""))
            val items = book.of(cat)
            for (e in items) {
                row(sb, r++, listOf(
                    cat, e.title, e.done, XsRule.hoursText(e.hours), e.witness
                ))
            }
            val pad = maxOf(BLANK_ROWS_PER_CATEGORY, 1)
            repeat(pad) { row(sb, r++, listOf("", "", "", "", "")) }
        }
        // 无法确定的条目单独一栏（不混进六类，避免被当成某类交上去）
        val unknown = book.entries.filter { XsCategory.normalize(it.category) == XsCategory.UNKNOWN }
        if (unknown.isNotEmpty()) {
            row(sb, r++, listOf(XsCategory.UNKNOWN + "（请先改分类）", "", "", "", ""))
            for (e in unknown) {
                row(sb, r++, listOf(XsCategory.UNKNOWN, e.title, e.done, XsRule.hoursText(e.hours), e.witness))
            }
        }
        // 合计
        row(sb, r++, listOf("合计（学时）", "", "", XsRule.hoursText(book.totalHours), ""))
        row(sb, r++, listOf("折合学分（30 学时 = 1 学分）", "", "", XsRule.credits(book.totalHours).toString(), ""))

        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    /** 写一行（内联字符串，不用共享字符串表 —— 小表用不上，还少一个 part）。 */
    private fun row(sb: StringBuilder, r: Int, cells: List<String>) {
        sb.append("<row r=\"").append(r).append("\">")
        cells.forEachIndexed { i, v ->
            val ref = col(i) + r
            if (v.isBlank()) {
                sb.append("<c r=\"").append(ref).append("\"/>")
            } else {
                sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t>")
                sb.append(esc(v))
                sb.append("</t></is></c>")
            }
        }
        sb.append("</row>")
    }

    private fun col(i: Int): String = ('A' + i).toString()

    /** XML 转义（`&` 必须第一个换，否则会把后面新生成的 `&amp;` 再转一遍）。 */
    fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""

    private const val RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private const val WORKBOOK = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="个人汇总表" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

    private const val WB_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
}
