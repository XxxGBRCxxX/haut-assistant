package com.haut.assistant.export

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.repo.GpaStat
import com.haut.assistant.ui.StatsChart
import com.haut.assistant.ui.StatsExportText
import com.haut.assistant.ui.StatsPhaseText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * [ExtraImages] 的排版计划层单测。
 *
 * 这一层是**纯 JVM** 的（只算矩形、字号、文字），所以「图会不会画错」能在这里钉死：
 * 分组顺序、认不出的学分/绩点、列宽总和、空数据时不留白纸。
 * 真正动 Canvas 的是 [ExtraWriter]，那部分只能靠人看图。
 */
class ExtraImagesTest {

    // ---------------------------------------------------------------- 夹具

    private fun grade(
        kcmc: String,
        xf: String = "3.0",
        cj: String = "85",
        jd: String = "3.5",
        kcxz: String = "必修",
        xnm: String = "2024",
        xqm: String = "12"
    ) = Grade(
        kch = "K" + kcmc.hashCode(),
        kcmc = kcmc,
        xf = xf,
        cj = cj,
        jd = jd,
        kcxz = kcxz,
        xnm = xnm,
        xqm = xqm
    )

    private fun series(name: String, values: List<Float>) = StatsChart.Series(
        name = name,
        unit = StatsChart.UNIT_MINUTES,
        points = values.mapIndexed { i, v ->
            StatsChart.Point("第${i + 1}天", v, StatsChart.minutesText(v.toInt()), "明细")
        },
        note = "口径说明"
    )

    private fun texts(p: ExtraImages.Plan): List<String> =
        p.ops.filterIsInstance<ExtraImages.Op.Text>().map { it.text }

    private fun allText(p: ExtraImages.Plan): String = texts(p).joinToString("\n")

    // ---------------------------------------------------------------- 分组与顺序

    @Test
    fun `成绩按学年学期分组，先学年再学期升序`() {
        val terms = ExtraImages.gradeTerms(
            listOf(
                grade("数据结构", xnm = "2025", xqm = "12"),
                grade("高等数学", xnm = "2024", xqm = "3"),
                grade("大学物理", xnm = "2024", xqm = "12")
            )
        )
        assertEquals(3, terms.size)
        assertEquals("2024 学年 第一学期", terms[0].title)
        assertEquals("2024 学年 第二学期", terms[1].title)
        assertEquals("2025 学年 第二学期", terms[2].title)
        assertEquals("高等数学", terms[0].rows.single().course)
        assertEquals("大学物理", terms[1].rows.single().course)
        assertEquals("数据结构", terms[2].rows.single().course)
    }

    @Test
    fun `同一学期的课在同一组里，且组内顺序按原成绩顺序`() {
        val terms = ExtraImages.gradeTerms(
            listOf(grade("甲"), grade("乙"), grade("丙", xnm = "2025", xqm = "3"))
        )
        assertEquals(2, terms.size)
        assertEquals(listOf("甲", "乙"), terms[0].rows.map { it.course })
    }

    @Test
    fun `一门课都没有时不编出任何学期`() {
        assertTrue(ExtraImages.gradeTerms(emptyList()).isEmpty())
    }

    @Test
    fun `学期标题认不出学期号时不假装是某一学期`() {
        val t = ExtraImages.termTitle("2025", "99")
        assertTrue(t.contains("2025"))
        assertFalse(t.contains("第一学期"))
        assertFalse(t.contains("第二学期"))
    }

    @Test
    fun `学年没填时说清没填，不凭空补一个年份`() {
        assertEquals("学年没填 第一学期", ExtraImages.termTitle("", "3"))
        assertEquals("学年没填 第一学期", ExtraImages.termTitle("   ", "3"))
    }

    // ---------------------------------------------------------------- 认不出来就说认不出来

    @Test
    fun `学分认不出时写教务没给，不写零`() {
        assertEquals("教务没给", ExtraImages.creditText(grade("甲", xf = "无")))
        assertEquals("教务没给", ExtraImages.creditText(grade("甲", xf = "-")))
        assertEquals("3", ExtraImages.creditText(grade("甲", xf = "3.0")))
        assertEquals("2.5", ExtraImages.creditText(grade("甲", xf = "2.50")))
    }

    @Test
    fun `成绩没出分时写还没出分，不写零`() {
        val rows = ExtraImages.gradeTerms(listOf(grade("甲", cj = "")))
        assertEquals("还没出分", rows[0].rows.single().score)
    }

    @Test
    fun `绩点没给时写教务没给，不写零`() {
        val rows = ExtraImages.gradeTerms(listOf(grade("甲", jd = "")))
        assertEquals("教务没给", rows[0].rows.single().gradePoint)
    }

    @Test
    fun `绩点是零时照实写零——零是合法值，跟没给不是一回事`() {
        val rows = ExtraImages.gradeTerms(listOf(grade("甲", jd = "0")))
        assertEquals("0", rows[0].rows.single().gradePoint)
    }

    @Test
    fun `课程性质没给时写教务没给，不写空的`() {
        val rows = ExtraImages.gradeTerms(listOf(grade("甲", kcxz = " ")))
        assertEquals("教务没给", rows[0].rows.single().kind)
    }

    @Test
    fun `课程名没给时写教务没给课程名，不留空白格`() {
        val rows = ExtraImages.gradeTerms(listOf(grade("  ")))
        assertEquals("教务没给课程名", rows[0].rows.single().course)
    }

    @Test
    fun `算不出平均绩点时说算不出，不写零`() {
        val stat = GpaStat.compute(listOf(grade("甲", xf = "0", cj = "85", jd = "无")))
        val fields = ExtraImages.overviewFields(stat)
        assertEquals("算不出", fields.first { it.label == "平均绩点" }.value)
        assertEquals("算不出", fields.first { it.label == "加权平均分" }.value)
    }

    @Test
    fun `总览里一定带上绩点口径这句话`() {
        val stat = GpaStat.compute(listOf(grade("甲")))
        val formula = ExtraImages.overviewFields(stat).first { it.label == "绩点口径" }.value
        assertTrue(formula.isNotBlank())
        assertEquals(stat.formula, formula)
    }

    @Test
    fun `小数去掉多余的零，整数不带小数点，非有限值写破折号`() {
        assertEquals("3", ExtraImages.trimNumber(3.0))
        assertEquals("3.5", ExtraImages.trimNumber(3.5))
        assertEquals("3.25", ExtraImages.trimNumber(3.25))
        assertEquals("0", ExtraImages.trimNumber(0.0))
        assertEquals("—", ExtraImages.trimNumber(Double.NaN))
        assertEquals("—", ExtraImages.trimNumber(Double.POSITIVE_INFINITY))
    }

    // ---------------------------------------------------------------- 表格

    @Test
    fun `表格总宽是个固定值，与内容长短无关——否则表头与格子会对不上`() {
        val narrow = ExtraImages.rowOf(
            ExtraImages.gradeTerms(listOf(grade("短"))).single().rows.single()
        )
        val wide = ExtraImages.rowOf(
            ExtraImages.gradeTerms(listOf(grade("一门名字特别特别长的课程名称"))).single().rows.single()
        )
        val w1 = ExtraImages.tableWidths(ExtraImages.GRADE_HEADERS, listOf(narrow))
        val w2 = ExtraImages.tableWidths(ExtraImages.GRADE_HEADERS, listOf(wide))
        assertEquals(ExtraImages.GRADE_HEADERS.size, w1.size)
        assertEquals(w1.size, w2.size)
        assertEquals(w1.sum(), w2.sum())
        assertTrue(w1.all { it >= ExportLayout.MIN_COLUMN })
        // 名字长的那一列确实分到了更宽，而不是所有列永远等分
        assertTrue(w2.first() > w1.first())
    }

    @Test
    fun `成绩行的列顺序与表头逐字对应`() {
        val r = ExtraImages.GradeRow("甲", "3", "85", "3.5", "必修")
        assertEquals(listOf("甲", "3", "85", "3.5", "必修"), ExtraImages.rowOf(r))
        assertEquals(listOf("课程", "学分", "成绩", "绩点", "性质"), ExtraImages.GRADE_HEADERS)
    }

    // ---------------------------------------------------------------- 整张图

    @Test
    fun `成绩单画出了标题、副标题、总览与每一门课`() {
        val grades = listOf(grade("高等数学"), grade("大学物理", xnm = "2025", xqm = "3"))
        val plan = ExtraImages.grades(grades, GpaStat.compute(grades), "张三 202600000000")
        assertEquals(ExtraImages.WIDTH, plan.width)
        assertTrue(plan.height >= 600)
        val t = allText(plan)
        assertTrue(t.contains("成绩单"))
        assertTrue(t.contains("张三"))
        assertTrue(t.contains("总览"))
        assertTrue(t.contains("高等数学"))
        assertTrue(t.contains("大学物理"))
    }

    @Test
    fun `成绩为空时也画出标题与一句说明，不留白纸`() {
        val t = allText(ExtraImages.grades(emptyList(), GpaStat.compute(emptyList()), ""))
        assertTrue(t.contains("成绩单"))
        assertTrue(t.contains("本机还没有可导出的成绩"))
    }

    @Test
    fun `账号标签为空时副标题退回本机账号，不留空行`() {
        val g = listOf(grade("甲"))
        assertTrue(texts(ExtraImages.grades(g, GpaStat.compute(g), "   ")).contains("本机账号"))
    }

    @Test
    fun `每张图都带上不是学校官方软件这句话`() {
        val plans = listOf(
            ExtraImages.grades(listOf(grade("甲")), GpaStat.compute(listOf(grade("甲"))), "甲"),
            ExtraImages.infoPage("个人信息", "/x.html", "甲", listOf("一段话"), emptyList()),
            ExtraImages.chart("学习统计", "甲", listOf(series("上课时长", listOf(10f, 20f)))),
            ExtraImages.menuList(
                "甲",
                listOf(ExtraImages.MenuGroup("课表", listOf(ExtraImages.MenuRow("个人课表查询", "N2151"))))
            )
        )
        for (p in plans) assertTrue(allText(p).contains("不是学校官方软件"))
    }

    @Test
    fun `成绩单的每一门课都画出来了，不是只画第一门`() {
        val grades = listOf(grade("甲"), grade("乙"), grade("丙"))
        val t = allText(ExtraImages.grades(grades, GpaStat.compute(grades), "甲"))
        assertTrue(t.contains("甲"))
        assertTrue(t.contains("乙"))
        assertTrue(t.contains("丙"))
        assertTrue(t.contains("共 3 门课"))
    }

    // ---------------------------------------------------------------- 教务页

    @Test
    fun `教务页把段落、字段与表格都画出来`() {
        val plan = ExtraImages.infoPage(
            title = "个人信息",
            path = "/xsxxxggl/xsgrxxwh_cxXsGrxx.html",
            accountLabel = "甲",
            paragraphs = listOf("第一段"),
            fields = listOf(ExtraImages.Field("姓名", "张三")),
            tableHeaders = listOf("项目", "值"),
            tableRows = listOf(listOf("民族", "汉族"))
        )
        val t = allText(plan)
        assertTrue(t.contains("第一段"))
        assertTrue(t.contains("姓名"))
        assertTrue(t.contains("张三"))
        assertTrue(t.contains("民族"))
        assertTrue(t.contains("汉族"))
        assertTrue(t.contains("/xsxxxggl/xsgrxxwh_cxXsGrxx.html"))
    }

    @Test
    fun `教务页真的什么都没有时说清这一页没内容，不冒充没有数据`() {
        val t = allText(ExtraImages.infoPage("空白页", "/x.html", "甲", emptyList(), emptyList()))
        assertTrue(t.contains("没有回任何可显示的段落"))
    }

    @Test
    fun `标题为空时退回一个能看懂的名字，不画空标题`() {
        assertTrue(texts(ExtraImages.infoPage("   ", "/x.html", "甲", listOf("正文"), emptyList())).contains("教务页面"))
    }

    // ---------------------------------------------------------------- 柱状图

    @Test
    fun `柱子数等于数据点数，且每根都落在画布内`() {
        val plan = ExtraImages.chart("学习统计", "甲", listOf(series("上课时长", listOf(0f, 60f, 0f, 120f))))
        val bars = plan.ops.filterIsInstance<ExtraImages.Op.Bar>()
        assertEquals(4, bars.size)
        for (b in bars) {
            assertTrue(b.left >= 0f)
            assertTrue(b.right <= ExtraImages.WIDTH)
            assertTrue(b.bottom >= b.top)
        }
    }

    @Test
    fun `一条全是零的分钟曲线按没有数据处理，口径与 StatsChart 一致`() {
        // 这一条的口径由 StatsChart.isEmptySeries 定（上课时长全是 0 = 这一周没上课，
        // 与「还没有数据」是一回事），StatsChartTest 里三条老用例钉着它。
        // 这里钉的是「两处说法一致」：屏幕上说没有数据、导出的图上却画一排零长度柱子，
        // 同一份数据两个地方两个说法，用户不知道该信哪个。
        val plan = ExtraImages.chart("学习统计", "甲", listOf(series("上课时长", listOf(0f, 0f))))
        assertTrue(plan.ops.filterIsInstance<ExtraImages.Op.Bar>().isEmpty())
        assertTrue(allText(plan).contains("这一组还没有数据"))
    }

    @Test
    fun `一条曲线一个点都没有时说清这一组没数据，而不是画一张空轴`() {
        val plan = ExtraImages.chart("学习统计", "甲", listOf(series("绩点", emptyList())))
        assertTrue(plan.ops.filterIsInstance<ExtraImages.Op.Bar>().isEmpty())
        assertTrue(allText(plan).contains("这一组还没有数据"))
    }

    @Test
    fun `一条统计都没有时也画出一句说明`() {
        assertTrue(allText(ExtraImages.chart("学习统计", "甲", emptyList())).contains("还没有能画出来的统计"))
    }

    @Test
    fun `两组统计都画得出来`() {
        val plan = ExtraImages.chart(
            "学习统计", "甲",
            listOf(series("上课时长", listOf(60f, 120f)), series("绩点", listOf(3f, 4f)))
        )
        val t = allText(plan)
        assertTrue(t.contains("上课时长"))
        assertTrue(t.contains("绩点"))
        assertEquals(4, plan.ops.filterIsInstance<ExtraImages.Op.Bar>().size)
    }

    // ---------------------------------------------------------------- 菜单清单

    @Test
    fun `菜单清单把每一组与每一项都画出来，并报出总项数`() {
        val plan = ExtraImages.menuList(
            "甲",
            listOf(
                ExtraImages.MenuGroup("课表", listOf(ExtraImages.MenuRow("个人课表查询", "教务标识 N2151"))),
                ExtraImages.MenuGroup("成绩", listOf(ExtraImages.MenuRow("学生成绩查询", "教务标识 N305005")))
            )
        )
        val t = allText(plan)
        assertTrue(t.contains("课表"))
        assertTrue(t.contains("个人课表查询"))
        assertTrue(t.contains("N2151"))
        assertTrue(t.contains("学生成绩查询"))
        assertTrue(t.contains("共 2 项"))
    }

    @Test
    fun `生成时刻是可读的，形如 2026-02-14 09：30`() {
        val t = ExtraImages.stampTime(0L)
        assertEquals(16, t.length)
        assertEquals("-", t.substring(4, 5))
        assertEquals(":", t.substring(13, 14))
    }

    // ---------------------------------------------------------------- 整页学习统计图

    private val rule = TimeEngine.TimeRule()

    /** 2024-01-01 是星期一（与 StatsPhaseTextTest / StatsChartTest 同一个锚点） */
    private fun cal(year: Int, month: Int, day: Int, hour: Int, minute: Int): Calendar {
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, day, hour, minute, 0)
        return c
    }

    /** 周一第 1-2 节的高等数学（08:30–10:05） */
    private fun classCourse() = Course(
        id = 1L,
        accountId = 1L,
        name = "高等数学",
        sections = listOf(
            CourseSection(
                day = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = "1-16",
                periodsRaw = "1-16",
                room = "A101",
                teacher = "张老师"
            )
        ),
        override = TimeEngine.CourseOverride(),
        semester = Semester("2024-2025", "3")
    )

    /** 周一 10:00 —— 第 1-2 节还没下课，所以图上「此刻」是「上课」 */
    private fun statsPhase(): StatsPhaseText.Phase =
        StatsExportText.phaseOf(listOf(classCourse()), rule, 5, cal(2024, 1, 1, 10, 0))

    private fun gpaCurve() = StatsChart.Series(
        name = "各学期绩点",
        unit = StatsChart.UNIT_GPA,
        points = listOf(
            StatsChart.Point("第一学期", 3.42f, "3.42", "明细"),
            StatsChart.Point("第二学期", 3.80f, "3.80", "明细")
        ),
        note = "口径说明"
    )

    /**
     * 图上的字被 `ExportLayout` 折过行（断行处还会吃掉一个空格），
     * 所以断言「这句话在不在图上」之前先把两边空白全去掉 —— 否则话一长就断言不到。
     */
    private fun flat(s: String): String = s.filter { !it.isWhitespace() }

    private fun flatText(p: ExtraImages.Plan): String = flat(allText(p))

    /** 折线用 [ExtraImages.CHART_LINE_WIDTH]，轴是 2f、参考线与分隔线是 1f ⇒ 按宽度就能数出线段。 */
    private fun lineStrokes(p: ExtraImages.Plan): Int =
        p.ops.filterIsInstance<ExtraImages.Op.Stroke>().count { it.width == ExtraImages.CHART_LINE_WIDTH }

    /** 每个点画成 10×10 的小方块 */
    private fun pointDots(p: ExtraImages.Plan): Int =
        p.ops.filterIsInstance<ExtraImages.Op.Fill>().count {
            it.rect.right - it.rect.left == 10f && it.rect.bottom - it.rect.top == 10f
        }

    private fun statsPlan(series: List<StatsChart.Series>): ExtraImages.Plan {
        val phase = statsPhase()
        return ExtraImages.stats(phase, StatsPhaseText.progressOf(phase), series, now = 0L)
    }

    @Test
    fun `学习统计图上把标题、今日那一段与口径都画出来`() {
        val plan = statsPlan(listOf(series("上课时长", listOf(0f, 60f, 0f, 120f)), gpaCurve()))
        val t = flatText(plan)
        assertTrue(t.contains(StatsExportText.TITLE))
        assertTrue(t.contains(flat(StatsExportText.TODAY_HEADING)))
        assertTrue(t.contains(flat(StatsExportText.SCOPE_HEADING)))
        assertTrue(t.contains(flat(StatsExportText.FOOTER)))
        assertTrue(t.contains("上课时长"))
        assertTrue(t.contains("各学期绩点"))
    }

    @Test
    fun `正文比预留高度长时，页脚画在正文下面，不许压着正文`() {
        val plan = statsPlan(listOf(series("上课时长", listOf(0f, 60f, 0f, 120f)), gpaCurve()))
        val texts = plan.ops.filterIsInstance<ExtraImages.Op.Text>()
        val footTop = texts.filter { flat(it.text).startsWith(flat("这张图由")) }.minOf { it.y }
        val footLast = texts.filter { it.y >= footTop }.maxOf { it.y }
        val bodyLast = texts.filter { it.y < footTop }.maxOf { it.y }
        // 学习统计那张图的正文有五六段，比 BODY_TOP_MIN 预留的那点高度长得多：
        // 页脚必须落在正文最后一行下面，不能按固定位置画（那样两边的字会叠在一起）
        assertTrue("页脚压住了正文：页脚 y=$footTop，正文最后一行 y=$bodyLast", footTop - bodyLast > 20f)
        assertTrue("画布高度没盖住页脚：height=${plan.height}，页脚最后一行 y=$footLast", plan.height > footLast)
    }

    @Test
    fun `今日那一段的每一行都上了图，一节一行`() {
        val phase = statsPhase()
        val progress = StatsPhaseText.progressOf(phase)
        val plan = ExtraImages.stats(phase, progress, listOf(series("上课时长", listOf(60f, 120f))), now = 0L)
        val t = flatText(plan)
        for (row in StatsExportText.todayRows(phase, progress)) {
            assertTrue("少了「${row.label}」这一行：\n$t", t.contains(flat(row.label)))
            assertTrue("「${row.label}」的内容没上图：\n$t", t.contains(flat(row.value)))
        }
        for (line in StatsExportText.spanLines(phase)) {
            assertTrue("今天那一节没上图：$line", t.contains(flat(line)))
        }
    }

    @Test
    fun `两条曲线在图上画的是折线，线段数等于点数减一，而且一根柱子都没有`() {
        val plan = statsPlan(listOf(series("上课时长", listOf(0f, 60f, 0f, 120f)), gpaCurve()))
        assertEquals(4, lineStrokes(plan)) // 4 个点 3 段 + 2 个点 1 段
        assertEquals(6, pointDots(plan)) // 每个点一个小方块
        // 这个实现画的是折线（页面上也是折线），不是柱状图
        assertTrue(plan.ops.filterIsInstance<ExtraImages.Op.Bar>().isEmpty())
    }

    @Test
    fun `一条全是零的分钟曲线在图上不画成一条贴着底边的直线`() {
        val plan = statsPlan(listOf(series("上课时长", listOf(0f, 0f, 0f))))
        assertEquals(0, lineStrokes(plan))
        assertEquals(0, pointDots(plan))
        assertTrue(flatText(plan).contains("这几天没有课"))
    }

    @Test
    fun `绩点一条都没有时说的是绩点那句话，不是这几天没有课`() {
        val plan = statsPlan(listOf(gpaCurve().copy(points = emptyList())))
        val t = flatText(plan)
        assertTrue(t.contains("还没有能算出绩点的学期"))
        assertFalse(t.contains("这几天没有课"))
    }

    @Test
    fun `曲线一个点都没有时说清这一条画不出来`() {
        val plan = statsPlan(listOf(series("上课时长", emptyList())))
        assertTrue(flatText(plan).contains("这条曲线一个点都没有"))
    }

    @Test
    fun `图上任何一段文字都不出现像学号或身份证号一样的数字串`() {
        val plan = statsPlan(listOf(series("上课时长", listOf(0f, 60f)), gpaCurve()))
        val t = allText(plan)
        assertFalse("图上出现了长数字串：\n$t", Regex("\\d{6,}").containsMatchIn(t))
    }

    @Test
    fun `一组统计都没有时也留一句话，不留一张白纸`() {
        val phase = StatsExportText.phaseOf(emptyList(), rule, 5, cal(2024, 1, 1, 10, 0))
        val plan = ExtraImages.stats(phase, StatsPhaseText.progressOf(phase), emptyList(), now = 0L)
        assertTrue(plan.ops.isNotEmpty())
        assertTrue(plan.height >= 600) // 画布有下限（ExtraImages.MIN_HEIGHT），不会返回一张没有内容的薄图
        assertTrue(flatText(plan).contains("还没有能画出来的统计"))
        assertTrue(flatText(plan).contains(flat(StatsExportText.SCOPE_NOTES.first())))
    }

    @Test
    fun `只画前四组统计，多出来的在图上说清`() {
        val many = (1..5).map { series("第${it}组", listOf(60f, 120f)) }
        val plan = statsPlan(many)
        val t = flatText(plan)
        // 图上的原话是「这张图只画了前 4 组统计。」，折行与断行处会吃掉空格；
        // 待查的那串也**必须过一遍 flat** —— 只有一边去空格，比对必然对不上（这条用例原先就栽在这儿）
        assertTrue("图上没说清多出来的组去哪了：\n$t", t.contains(flat("这张图只画了前 4 组统计。")))
        assertEquals(4, lineStrokes(plan)) // 4 组 × 2 个点 = 4 段
        // 被截掉的第 5 组一个字都不许出现在图上（既要说清、也不能偷偷多画）
        assertFalse("第 5 组也画上去了：\n$t", t.contains("第5组"))
    }
}
