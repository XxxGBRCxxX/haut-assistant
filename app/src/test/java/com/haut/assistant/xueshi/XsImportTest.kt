package com.haut.assistant.xueshi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 学时导入（2026-11-30）。
 *
 * ## 金标准是**真文件**
 * `app/src/test/resources/xs/sample.xlsx` 是用户给的
 * `材料2606钱姚敏29学时.zip` 里那张 `9-10月个人汇总表.xlsx` **原样拷出来的**
 * （17,537 字节）。测试直接读它，断言：
 * - 读出 **11 条**（思政 4 + 实践 4 + 文体 3）；
 * - 合计 **29 学时**（与表里「合计学时 29」对得上）；
 * - 表头认出姓名「钱姚敏」、学号「261070100625」、班级「材料2606」。
 *
 * 拿真文件当金标准，比手写一段 XML 可信得多 —— 各院模板列位会挪，
 * 只有真文件能证明「按表头文字找列」这套是站得住的。
 */
class XsImportTest {

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }

    // ────────────────────────── 真汇总表 ──────────────────────────

    @Test
    fun `真汇总表读出十一条与二十九学时`() {
        val out = XsImport.fromXlsx(resource("xs/sample.xlsx"))
        assertEquals("条数对不上，可能是表头列定位错了", 11, out.entries.size)
        assertEquals(29.0, out.entries.sumOf { it.hours }, 1e-6)
    }

    @Test
    fun `真汇总表认出表头`() {
        val p = XsImport.fromXlsx(resource("xs/sample.xlsx")).profile
        assertNotNull("表头一个字都没认出来", p)
        assertEquals("钱姚敏", p!!.name)
        assertEquals("261070100625", p.studentId)
        assertEquals("材料2606", p.majorClass)
    }

    @Test
    fun `三类各自学时对得上`() {
        val e = XsImport.fromXlsx(resource("xs/sample.xlsx")).entries
        val byCat = e.groupBy { XsCategory.normalize(it.category) }
        assertEquals(4, byCat[XsCategory.IDEOLOGY]?.size ?: 0)
        assertEquals(5.0, byCat[XsCategory.IDEOLOGY]?.sumOf { it.hours } ?: -1.0, 1e-6)
        assertEquals(4, byCat[XsCategory.PRACTICE]?.size ?: 0)
        assertEquals(10.0, byCat[XsCategory.PRACTICE]?.sumOf { it.hours } ?: -1.0, 1e-6)
        assertEquals(3, byCat[XsCategory.ART]?.size ?: 0)
        assertEquals(14.0, byCat[XsCategory.ART]?.sumOf { it.hours } ?: -1.0, 1e-6)
    }

    @Test
    fun `真汇总表的类别是合并单元格那样往下带的`() {
        // 表里只有每块第一行写了类别，后面几行是合并的 —— 读的时候必须往下带，
        // 不然除第一条之外全落到「无法确定」。
        val e = XsImport.fromXlsx(resource("xs/sample.xlsx")).entries
        val unknown = e.count { XsCategory.normalize(it.category) == XsCategory.UNKNOWN }
        assertEquals("有 $unknown 条没带上类别（合并单元格没处理）", 0, unknown)
    }

    // ────────────────────────── 压缩包 ──────────────────────────

    /** 现造一个与老师那种结构一致的小包：根/类别/活动N学时/图。 */
    private fun sampleZip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun dir(n: String) { zip.putNextEntry(ZipEntry(n)); zip.closeEntry() }
            fun file(n: String, body: String) {
                zip.putNextEntry(ZipEntry(n)); zip.write(body.toByteArray()); zip.closeEntry()
            }
            dir("材料2606张三7学时/")
            dir("材料2606张三7学时/思想政治与道德素养类/")
            dir("材料2606张三7学时/思想政治与道德素养类/团日活动七一讲话1学时/")
            file("材料2606张三7学时/思想政治与道德素养类/团日活动七一讲话1学时/a.jpg", "fakejpg")
            dir("材料2606张三7学时/文体艺术与身心发展类/")
            dir("材料2606张三7学时/文体艺术与身心发展类/校庆音乐会2学时/")
            file("材料2606张三7学时/文体艺术与身心发展类/校庆音乐会2学时/b.png", "fakepng")
            dir("材料2606张三7学时/社会实践与志愿服务类/")
            dir("材料2606张三7学时/社会实践与志愿服务类/心理委员点赞2学时/")
            file("材料2606张三7学时/社会实践与志愿服务类/心理委员点赞2学时/c.jpg", "x")
            // 一个没有「N学时」后缀的怪文件夹：应被跳过，不硬塞
            dir("材料2606张三7学时/技能培训及其他类/没写学时的活动/")
            file("材料2606张三7学时/技能培训及其他类/没写学时的活动/d.jpg", "y")
        }
        return out.toByteArray()
    }

    @Test
    fun `压缩包按类别与学时读出记录`() {
        val out = XsImport.fromZip(sampleZip()) { _, _, _ -> "fake.jpg" }
        assertEquals(3, out.entries.size)
        assertEquals(5.0, out.entries.sumOf { it.hours }, 1e-6)
        val t = out.entries.map { it.title }.toSet()
        assertTrue(t.contains("团日活动七一讲话"))
        assertTrue(t.contains("校庆音乐会"))
        assertTrue(t.contains("心理委员点赞"))
        // 认不出学时的那个文件夹被计入 skipped，而不是塞成 0 学时
        assertTrue("没写学时的文件夹应该被跳过", out.skipped >= 1)
    }

    @Test
    fun `压缩包根目录名能反推姓名与专业班级`() {
        val p = XsImport.fromZip(sampleZip()) { _, _, _ -> "fake.jpg" }.profile
        assertNotNull(p)
        assertEquals("张三", p!!.name)
        assertEquals("材料2606", p.majorClass)
    }

    @Test
    fun `活动文件夹名解析`() {
        assertEquals("团日活动七一讲话" to 1.0, XsImport.parseActivity("团日活动七一讲话1学时"))
        assertEquals("校庆音乐会" to 2.0, XsImport.parseActivity("校庆音乐会2学时"))
        assertEquals("健步走" to 3.0, XsImport.parseActivity("健步走3学时"))
        assertEquals("半天活动" to 1.5, XsImport.parseActivity("半天活动1.5学时"))
        // 没有学时后缀：学时为 0（调用方会跳过）
        assertEquals("没写学时" to 0.0, XsImport.parseActivity("没写学时"))
    }

    @Test
    fun `根目录名认不出时回空而不瞎猜`() {
        assertNull(XsImport.profileFromFolder("随便一个名字"))
        assertNull(XsImport.profileFromFolder(""))
    }

    // ────────────────────────── 合并 ──────────────────────────

    @Test
    fun `同名同学时的条目不重复导入`() {
        val one = XsEntry(id = "a", category = XsCategory.IDEOLOGY, title = "团日活动", hours = 1.0)
        val book = XsBook(entries = listOf(one))
        val incoming = listOf(
            one.copy(id = "b"),                                   // 同一条
            XsEntry(id = "c", category = XsCategory.IDEOLOGY, title = "团日活动", hours = 2.0) // 学时不同
        )
        val (merged, added) = XsImport.merge(book, incoming)
        assertEquals(1, added)
        assertEquals(2, merged.entries.size)
        // 原有那条不被覆盖（id 还是 a）
        assertEquals("a", merged.entries.first().id)
    }

    @Test
    fun `示例数据覆盖六大类`() {
        val s = XsImport.sampleEntries()
        assertEquals(6, s.size)
        assertEquals(6, s.map { it.category }.toSet().size)
        assertTrue("示例总学时应该 > 0", s.sumOf { it.hours } > 0)
    }

    // ────────────────────────── xlsx 读取细节 ──────────────────────────

    @Test
    fun `列字母换算`() {
        assertEquals(0, XsXlsxReader.colIndex("A"))
        assertEquals(25, XsXlsxReader.colIndex("Z"))
        assertEquals(26, XsXlsxReader.colIndex("AA"))
        assertEquals(-1, XsXlsxReader.colIndex(""))
    }

    @Test
    fun `共享字符串与单元格按列号定位`() {
        val shared = listOf("类别", "项目内容", "2")
        val xml = """
            <worksheet><sheetData>
              <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
              <row r="2"><c r="A2" s="3"/><c r="C2"><v>42</v></c><c r="D2" t="s"><v>2</v></c></row>
            </sheetData></worksheet>
        """.trimIndent()
        val rows = XsXlsxReader.parseSheet(xml, shared)
        assertEquals("类别", rows[0][0])
        assertEquals("项目内容", rows[0][2])
        assertEquals("空格子不该出现", null, rows[1][0])
        assertEquals("42", rows[1][2])
        assertEquals("2", rows[1][3])
    }

    @Test
    fun `富文本共享字符串会拼起来`() {
        val xml = "<sst><si><t>河南工业大学</t></si><si><r><t>材料</t></r><r><t>学院</t></r></si></sst>"
        val list = XsXlsxReader.parseShared(xml)
        assertEquals(2, list.size)
        assertEquals("河南工业大学", list[0])
        assertEquals("材料学院", list[1])
    }
}
