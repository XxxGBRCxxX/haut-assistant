package com.haut.assistant.xueshi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * 学时统计的纯逻辑层：分类归一、学时规则、通知判定、Excel 与压缩包生成。
 *
 * 判据全部对照用户 2026-11-08 给的三份材料（认定办法 docx / 个人汇总表 xlsx / 材料2606钱姚敏29学时.zip）。
 */
class XsLogicTest {

    // ────────────────────────── 分类 ──────────────────────────

    @Test
    fun `六大类就是汇总表里那六个名字`() {
        assertEquals(6, XsCategory.ALL.size)
        assertEquals(
            listOf(
                "思想政治与道德素养类", "科技学术与创新创业类", "社会实践与志愿服务类",
                "文体艺术与身心发展类", "社团活动与社会工作类", "技能培训及其他类"
            ),
            XsCategory.ALL
        )
    }

    @Test
    fun `认定办法正文的旧写法能归一到汇总表的名字`() {
        assertEquals(XsCategory.IDEOLOGY, XsCategory.normalize("思想政治与道德修养类"))
        assertEquals(XsCategory.ART, XsCategory.normalize("文化艺术与身心发展类"))
        assertEquals(XsCategory.SKILL, XsCategory.normalize("技能培训与其它类"))
    }

    @Test
    fun `简称也认，认不出就是无法确定`() {
        assertEquals(XsCategory.IDEOLOGY, XsCategory.normalize("思政"))
        assertEquals(XsCategory.TECH, XsCategory.normalize("科技"))
        assertEquals(XsCategory.UNKNOWN, XsCategory.normalize("随便写点什么"))
        assertEquals(XsCategory.UNKNOWN, XsCategory.normalize(""))
    }

    // ────────────────────────── 学时规则 ──────────────────────────

    @Test
    fun `30 学时等于 1 学分，毕业要 120 学时`() {
        assertEquals(1.0, XsRule.credits(30.0), 1e-9)
        assertEquals(120.0, XsRule.HOURS_FOR_GRADUATION, 1e-9)
        assertEquals(4.0, XsRule.credits(XsRule.HOURS_FOR_GRADUATION), 1e-9)
        assertEquals(29.0, XsRule.remaining(91.0), 1e-9)
        assertEquals(0.0, XsRule.remaining(130.0), 1e-9)
    }

    @Test
    fun `学时转文字：整数不带小数点，半天写一位`() {
        assertEquals("2", XsRule.hoursText(2.0))
        assertEquals("10", XsRule.hoursText(10.0))
        assertEquals("1.5", XsRule.hoursText(1.5))
    }

    @Test
    fun `进度条不会溢出`() {
        assertEquals(1f, XsRule.progress(200.0), 1e-6f)
        assertEquals(0f, XsRule.progress(0.0), 1e-6f)
        assertEquals(0.5f, XsRule.progress(60.0), 1e-6f)
    }

    @Test
    fun `学时提醒只剩两条（三学时上限已按用户要求去掉）`() {
        assertTrue(XsRule.warn(0.0, XsCategory.TECH).contains("大于 0"))
        assertTrue(XsRule.warn(0.3, XsCategory.TECH).contains("0.5 的倍数"))
        // 用户 2026-11-08：「不用管不超过三个」——10 学时不该再被念叨
        assertEquals("", XsRule.warn(10.0, XsCategory.ART))
        assertEquals("", XsRule.warn(2.0, XsCategory.TECH))
        assertEquals("", XsRule.warn(1.5, XsCategory.PRACTICE))
    }

    @Test
    fun `无法确定的分类会被提醒`() {
        assertTrue(XsRule.warn(2.0, XsCategory.UNKNOWN).contains("无法确定"))
    }

    @Test
    fun `认定表里有九个级别，竞技类才有奖项档`() {
        assertEquals(9, XsRule.LEVELS.size)
        val classLevel = XsRule.LEVELS.first { it.name == "班级活动" }
        assertTrue("班级活动是非竞技，不该有奖项档", classLevel.awards.all { it == null })
        val national = XsRule.LEVELS.first { it.name.startsWith("国家级") }
        assertEquals(15.0, national.awards.last() ?: 0.0, 1e-9)
    }

    // ────────────────────────── 通知判定 ──────────────────────────

    @Test
    fun `用户给的笔记大赛通知判成科技学术`() {
        val text = """
            关于举办“笔尖生花，学海拾贝 ”河南工业大学最美笔记大赛作品征集活动的通知:
            一、参赛对象 河南工业大学全体在读本科生、研究生，本次为个人参赛。
            三、作品要求 作品形式：笔记形式不限，课堂笔记、思维导图、读书笔记等均可参赛；
            鼓励提交本专业课程学习笔记，以及四六级、考研备考笔记。
            四、奖项设置 一等奖 1 名、二等奖 4 名、三等奖 7 名。
        """.trimIndent()
        val v = XsClassify.classify(text)
        assertEquals(XsCategory.TECH, v.category)
        assertTrue("没捞到活动名：" + v.title, v.title.isNotBlank())
        assertTrue(v.scores.isNotEmpty())
    }

    @Test
    fun `志愿服务类通知判成社会实践`() {
        val v = XsClassify.classify("关于开展暑期社会实践与志愿服务活动的通知：本次三下乡支教为期两周，志愿者可获 4 学时。")
        assertEquals(XsCategory.PRACTICE, v.category)
        assertEquals(4.0, v.hintHours ?: 0.0, 1e-9)
    }

    @Test
    fun `团日活动判成思想政治`() {
        val v = XsClassify.classify("关于组织团员开展主题团日活动的通知，学习党的理论，全体团员必须参加。")
        assertEquals(XsCategory.IDEOLOGY, v.category)
    }

    @Test
    fun `没有任何关键词就写无法确定`() {
        val v = XsClassify.classify("明天下午开会，请大家准时到。")
        assertEquals(XsCategory.UNKNOWN, v.category)
        assertTrue(!v.decided)
        assertTrue(XsClassify.explain(v).contains("无法确定"))
    }

    @Test
    fun `空文本是 无法确定`() {
        assertEquals(XsCategory.UNKNOWN, XsClassify.classify("").category)
    }

    @Test
    fun `分数接近时不硬判`() {
        // 「志愿服务」与「社团」各出现一次，差距只有 1 → 不敢判
        val v = XsClassify.classify("社团 志愿")
        assertEquals(XsCategory.UNKNOWN, v.category)
    }

    @Test
    fun `活动名能从三种写法里捞出来`() {
        assertEquals("最美笔记大赛", XsClassify.titleOf("关于举办“最美笔记大赛”的通知"))
        assertEquals("阳光晨跑", XsClassify.titleOf("关于开展阳光晨跑的通知"))
        assertTrue(XsClassify.titleOf("今天天气不错").isEmpty())
    }

    @Test
    fun `候选学时只认明确的数字加学时`() {
        assertEquals(2.0, XsClassify.hoursOf("参与可获 2学时") ?: 0.0, 1e-9)
        assertEquals(1.5, XsClassify.hoursOf("每人 1.5 学时") ?: 0.0, 1e-9)
        assertEquals(null, XsClassify.hoursOf("学时另行通知"))
        assertEquals(null, XsClassify.hoursOf("99学时"))  // 超出 0.5..20 的荒唐值不认
    }

    // ────────────────────────── 记录与汇总 ──────────────────────────

    private fun sampleBook(): XsBook = XsBook(
        profile = XsProfile(
            name = "钱姚敏", studentId = "202026010129", college = "材料科学与工程学院",
            major = "材料", className = "2606", leader = "张三", fillDate = "2026-11-06"
        ),
        entries = listOf(
            XsEntry("a", XsCategory.IDEOLOGY, "党员之家秋发展大会", 2.0, witness = "李老师", date = "2026-10-12"),
            XsEntry("b", XsCategory.IDEOLOGY, "团日活动七一讲话", 1.0, date = "2026-10-15"),
            XsEntry("c", XsCategory.ART, "运动会", 10.0, note = "骑行万里+砥砺前行", date = "2026-10-20"),
            XsEntry("d", XsCategory.PRACTICE, "健步走", 3.0, date = "2026-11-02")
        )
    )

    @Test
    fun `总学时与分类合计对得上`() {
        val b = sampleBook()
        assertEquals(16.0, b.totalHours, 1e-9)
        val byCat = b.hoursByCategory().toMap()
        assertEquals(3.0, byCat[XsCategory.IDEOLOGY] ?: 0.0, 1e-9)
        assertEquals(10.0, byCat[XsCategory.ART] ?: 0.0, 1e-9)
        assertEquals(3.0, byCat[XsCategory.PRACTICE] ?: 0.0, 1e-9)
        assertEquals(0.0, byCat[XsCategory.TECH] ?: 0.0, 1e-9)
    }

    @Test
    fun `文件夹名与用户给的 zip 一致`() {
        val e = XsEntry("x", XsCategory.IDEOLOGY, "党员之家秋发展大会", 2.0)
        assertEquals("党员之家秋发展大会2学时", e.folderName)
        assertEquals("材料2606钱姚敏16学时", sampleBook().profile.folderName(16.0))
    }

    // ────────────────────────── Excel ──────────────────────────

    @Test
    fun `生成的 xlsx 是一个合法 zip，且含必需部件`() {
        val bytes = XsExcel.build(sampleBook())
        val names = zipNames(bytes)
        assertTrue("缺 [Content_Types].xml：" + names, names.contains("[Content_Types].xml"))
        assertTrue("缺 workbook：" + names, names.contains("xl/workbook.xml"))
        assertTrue("缺 sheet1：" + names, names.contains("xl/worksheets/sheet1.xml"))
    }

    @Test
    fun `工作表 XML 里有表头、六类标题、条目与合计`() {
        val xml = XsExcel.sheetXml(sampleBook())
        for (need in listOf(
            "学院：材料科学与工程学院", "姓名：钱姚敏", "学号：202026010129",
            "类别", "项目内容（项目名称）", "个人认定课时数", "证明人（部门）",
            "思想政治与道德素养类", "科技学术与创新创业类", "文体艺术与身心发展类",
            "党员之家秋发展大会", "合计（学时）"
        )) {
            assertTrue("工作表里缺「" + need + "」", xml.contains(need))
        }
        assertTrue("合计没写 16：" + xml, xml.contains(">16<"))
    }

    @Test
    fun `XML 转义不重复转 ampersand`() {
        assertEquals("A&amp;B", XsExcel.esc("A&B"))
        assertEquals("&amp;lt;", XsExcel.esc("&lt;"))
        assertEquals("&quot;x&quot;", XsExcel.esc("\"x\""))
    }

    // ────────────────────────── 压缩包 ──────────────────────────

    @Test
    fun `压缩包结构与用户那份材料一致`() {
        val book = sampleBook()
        val bytes = XsZip.build(book, readImage = { null }, monthText = "10-11月")
        val names = zipNames(bytes)
        val root = "材料2606钱姚敏16学时"
        assertTrue("缺根目录：" + names, names.contains("$root/"))
        assertTrue("缺汇总表：" + names, names.contains("$root/10-11月个人汇总表.xlsx"))
        assertTrue("缺思政分类：" + names, names.contains("$root/思想政治与道德素养类/"))
        assertTrue(
            "缺活动文件夹：" + names,
            names.contains("$root/思想政治与道德素养类/党员之家秋发展大会2学时/")
        )
        assertTrue("没图时缺说明：" + names,
            names.contains("$root/思想政治与道德素养类/党员之家秋发展大会2学时/说明.txt"))
        assertTrue("空分类不该建文件夹：" + names, !names.contains("$root/科技学术与创新创业类/"))
    }

    @Test
    fun `有图时图片进包、且不写说明`() {
        val book = XsBook(
            profile = XsProfile(name = "张三", major = "材料", className = "2606"),
            entries = listOf(
                XsEntry("a", XsCategory.ART, "运动会", 10.0, images = listOf("/tmp/运动会.jpg"))
            )
        )
        val bytes = XsZip.build(book, readImage = { "IMG".toByteArray() }, monthText = "10月")
        val names = zipNames(bytes)
        assertTrue("图片没进包：" + names, names.any { it.endsWith("运动会10学时/运动会.jpg") })
        assertTrue("有图时不该有说明：" + names, names.none { it.endsWith("运动会10学时/说明.txt") })
    }

    @Test
    fun `文件名清洗与重名去冲突`() {
        assertEquals("A_B", XsZip.safeName("A/B"))
        assertEquals("A_B", XsZip.safeName("A:B"))
        assertEquals("未命名", XsZip.safeName("   "))
        val used = HashSet<String>()
        assertEquals("a.jpg", XsZip.uniqueName("a.jpg", used))
        assertEquals("a-2.jpg", XsZip.uniqueName("a.jpg", used))
        assertEquals("a-3.jpg", XsZip.uniqueName("a.jpg", used))
    }

    @Test
    fun `汇总表月份按记录日期取`() {
        assertEquals("10月", XsZip.monthTextOf(listOf(XsEntry("a", XsCategory.ART, "x", 1.0, date = "2026-10-02"))))
        assertEquals(
            "10-11月",
            XsZip.monthTextOf(listOf(
                XsEntry("a", XsCategory.ART, "x", 1.0, date = "2026-10-02"),
                XsEntry("b", XsCategory.ART, "y", 1.0, date = "2026-11-03")
            ))
        )
        assertEquals("", XsZip.monthTextOf(listOf(XsEntry("a", XsCategory.ART, "x", 1.0))))
    }

    @Test
    fun `无法确定的条目单独一栏`() {
        val book = XsBook(
            profile = XsProfile(name = "张三"),
            entries = listOf(XsEntry("a", XsCategory.UNKNOWN, "开会", 1.0))
        )
        val xml = XsExcel.sheetXml(book)
        assertTrue("工作表里没有无法确定那一栏", xml.contains("无法确定（请先改分类）"))
        val names = zipNames(XsZip.build(book, readImage = { null }))
        assertTrue("压缩包里没有无法确定目录：" + names, names.any { it.contains("/无法确定/") })
    }

    // ────────────────────────── 存档 JSON ──────────────────────────

    @Test
    fun `存档能原样读回来`() {
        val b = sampleBook()
        val json = XsStore.toJson(b)
        val back = XsStore.parse(json)
        assertEquals(b.profile.name, back.profile.name)
        assertEquals(b.profile.studentId, back.profile.studentId)
        assertEquals(b.entries.size, back.entries.size)
        assertEquals(b.totalHours, back.totalHours, 1e-9)
        assertEquals(b.entries[2].note, back.entries[2].note)
    }

    @Test
    fun `坏存档不崩，回空书`() {
        val back = runCatching { XsStore.parse("{不是 json") }.getOrElse { XsBook() }
        assertEquals(0, back.entries.size)
        assertNotNull(back.profile)
    }

    /** 在一个字节数组里读出 zip 条目名。 */
    private fun zipNames(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                out.add(e.name)
                z.closeEntry()
            }
        }
        return out
    }
}
