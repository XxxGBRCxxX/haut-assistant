package com.haut.assistant.export

import android.content.Context
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.repo.GpaStat
import com.haut.assistant.ui.StatsChart
import com.haut.assistant.ui.StatsExportText
import com.haut.assistant.ui.StatsPhaseText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 三种新导出图的**排版计划层**（纯 JVM，零 Android 依赖，只在标题里用到 `Context` 是为了
 * 与 [ExtraWriter] 的调用签名对齐 —— 真正画图的是 [ExtraWriter]）。
 *
 * ## 为什么要分两层
 *
 * 与 [TimetableImage] 同一套做法：这个对象只算「画布多大、每个方块画在哪、每一行写什么」，
 * 真正动 `android.graphics.Canvas` 的是 [ExtraWriter]。这样一来：
 * - 排版（折行、列宽、行高、柱高、有没有画出界）全部能在 JVM 单测里钉住，
 *   不需要真机也不需要模拟器；
 * - 配色与字号集中在这里，[ExtraWriter] 只负责照单画。
 *
 * ## 画布宽度为什么是 1240
 *
 * 与 `ExportWriter.IMAGE_W` 一致，比微信「原图」上限 1440 窄一点，发出去不会被动压缩。
 * 图的高度**不设上限**（内容多就长），所以内容再多的教务页也不会被截断。
 *
 * ## 四种图各画什么
 *
 * - [grades]：成绩单（总览 + 每学期一张表），数据来自本机缓存的 [Grade]；
 * - [infoPage]：一张教务页（段落 / 字段对 / 表格），数据来自 `HtmlPage.parse`；
 * - [chart]：学习统计（上课时长按天、绩点按学期的柱状图），数据来自 [StatsChart]；
 * - [stats]：整页学习统计（今日进度 + 两条折线 + 图上的口径），给「导出这一页」用；
 * - [menuList]：教务首页那份真菜单的清单。
 */
object ExtraImages {

    /** 所有图的画布宽度。与 [ExportWriter] 的长图导出一致。 */
    const val WIDTH = 1240

    /** 左右页边距。 */
    const val MARGIN = 56f

    /** 正文可用宽度。 */
    val CONTENT_W: Float get() = WIDTH - MARGIN * 2f

    /**
     * 一次都不能省的落款。
     *
     * 与 `DocBuild.gradeFooter` / `PromoImage` 的隐私声明同一个口径：
     * 说明这东西是什么、数据从哪来。**不许写「已导出到相册」** ——
     * 文件只落在 `filesDir/exports` 里，那话是撒谎。
     */
    const val SOURCE_NOTE: String =
        "这张图由「HAUT」在本机画出来，图像没有上传过。数据来自河南工业大学教务系统，" +
            "不是学校官方软件。"

    /** 竖排居中的标题。 */
    const val ALIGN_CENTER = 1

    /** 竖排右对齐（数值常用）。 */
    const val ALIGN_RIGHT = 2

    /** [stats] 里折线的笔画宽度。测试按这个值数线段，所以它是公开常量，不是魔法数字。 */
    const val CHART_LINE_WIDTH = 3f

    /** 成绩表的表头，与 `DocBuild.grades` 逐字一致（同一份数据两个出口长得一样）。 */
    val GRADE_HEADERS: List<String> = listOf("课程", "学分", "成绩", "绩点", "性质")

    // ------------------------------------------------------------------ 数据

    /**
     * 计划里的一条绘制指令。
     *
     * 比 [TimetableImage.Op] 多一个 [Bar]：柱状图只描述「相对高度」，
     * 绝对的纵坐标由 [chart] 自己算，[ExtraWriter] 不需要知道上半轴是什么。
     */
    sealed interface Op {
        data class Fill(
            val rect: Rect,
            val color: Int,
            val radius: Float = 0f
        ) : Op

        data class Stroke(
            val a: Point,
            val b: Point,
            val color: Int,
            val width: Float
        ) : Op

        data class Text(
            val x: Float,
            val y: Float,
            val size: Float,
            val text: String,
            val color: Int,
            val bold: Boolean = false,
            val align: Int = 0,
            /** 大于 0 时按这个宽度截断并加省略号（**不缩字号**）。 */
            val maxWidth: Float = 0f
        ) : Op

        /** 一根柱子：[top] 是柱顶、[bottom] 是基线，[label] 画在基线下面。 */
        data class Bar(
            val left: Float,
            val right: Float,
            val top: Float,
            val bottom: Float,
            val color: Int,
            val valueText: String,
            val label: String,
            val valueSize: Float,
            val labelSize: Float
        ) : Op
    }

    data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float)
    data class Point(val x: Float, val y: Float)

    /** 一张排好版的图。 */
    data class Plan(val width: Int, val height: Int, val ops: List<Op>)

    /** 成绩单里的一行。 */
    data class GradeRow(
        val course: String,
        val credit: String,
        val score: String,
        val gradePoint: String,
        val kind: String
    )

    /** 成绩单按学期分的一组。 */
    data class GradeTerm(val title: String, val rows: List<GradeRow>)

    /** 教务页上的一个字段对。 */
    data class Field(val label: String, val value: String)

    /** 菜单清单里的一项。 */
    data class MenuRow(val label: String, val detail: String)

    /** 菜单清单里的一组。 */
    data class MenuGroup(val heading: String, val rows: List<MenuRow>)

    /** 所有图共用的头。 */
    data class Head(val title: String, val subtitle: String, val meta: String, val footer: String)

    // ------------------------------------------------------------------ 出图

    /**
     * 成绩单。
     *
     * @param grades 本机缓存的成绩（`GradeRepo.allGrades` 的结果）
     * @param stat [GpaStat.compute] 的结果，**不许自己再算一遍**，否则两个出口的绩点会不一样
     * @param accountLabel 账号标签，显示在副标题里
     */
    fun grades(
        grades: List<Grade>,
        stat: GpaStat.Result,
        accountLabel: String,
        now: Long = System.currentTimeMillis()
    ): Plan {
        val head = Head(
            title = "成绩单",
            subtitle = accountLabel.trim().ifEmpty { "本机账号" },
            meta = "本页共 ${grades.size} 门课 · 生成于 ${stampTime(now)}",
            footer = SOURCE_NOTE
        )
        val terms = gradeTerms(grades)
        return build(head) { emit ->
            emit.paragraph("总览", size = 30f, ink = INK, bold = true, gap = 26f)
            for (f in overviewFields(stat)) emit.field(f.label, f.value)
            if (terms.isEmpty()) {
                emit.paragraph("本机还没有可导出的成绩。", size = 26f, ink = SUB_INK, gap = 40f)
                return@build
            }
            for (t in terms) {
                emit.tableHead(t.title)
                emit.dataTable(GRADE_HEADERS, t.rows.map { rowOf(it) })
            }
        }
    }

    /**
     * 一张教务页。
     *
     * @param tableHeaders / @param tableRows 只画第一张表（`HtmlPage.parse` 也只挑一张最好的）
     */
    fun infoPage(
        title: String,
        path: String,
        accountLabel: String,
        paragraphs: List<String>,
        fields: List<Field>,
        tableHeaders: List<String> = emptyList(),
        tableRows: List<List<String>> = emptyList(),
        now: Long = System.currentTimeMillis()
    ): Plan {
        val t = title.trim().ifEmpty { "教务页面" }
        val head = Head(
            title = t,
            subtitle = accountLabel.trim().ifEmpty { "本机账号" },
            meta = "教务路径 $path · 生成于 ${stampTime(now)}",
            footer = SOURCE_NOTE
        )
        return build(head) { emit ->
            var wrote = false
            for (p in paragraphs) {
                emit.paragraph(p, size = 26f, ink = INK, gap = 18f)
                wrote = true
            }
            if (fields.isNotEmpty()) {
                if (wrote) emit.paragraph("详细信息", size = 30f, ink = INK, bold = true, gap = 30f)
                for (f in fields) emit.field(f.label, f.value)
                wrote = true
            }
            if (tableHeaders.isNotEmpty() && tableRows.isNotEmpty()) {
                emit.tableHead(if (wrote) "表格" else "这一页的表格")
                emit.dataTable(tableHeaders, tableRows)
                wrote = true
            }
            if (!wrote) {
                // 真的什么都没有：说清是「这一页确实没内容」，而不是留一张白纸
                emit.paragraph(
                    "这一页教务上没有回任何可显示的段落、字段或表格。",
                    size = 26f,
                    ink = SUB_INK,
                    gap = 40f
                )
            }
        }
    }

    /**
     * 学习统计：每个系列一条柱状图。
     *
     * @param series 一般是 `StatsChart.classMinutesByDay(...)` 与 `StatsChart.gpaByTerm(...)`
     */
    fun chart(
        title: String,
        subtitle: String,
        series: List<StatsChart.Series>,
        now: Long = System.currentTimeMillis()
    ): Plan {
        val head = Head(
            title = title.trim().ifEmpty { "学习统计" },
            subtitle = subtitle.trim().ifEmpty { "本机账号" },
            meta = "生成于 ${stampTime(now)}",
            footer = SOURCE_NOTE
        )
        val kept = series.take(MAX_SERIES)
        return build(head) { emit ->
            if (kept.isEmpty()) {
                emit.paragraph("还没有能画出来的统计。", size = 26f, ink = SUB_INK, gap = 40f)
                return@build
            }
            for (s in kept) {
                if (StatsChart.isEmptySeries(s)) {
                    emit.paragraph(s.name, size = 30f, ink = INK, bold = true, gap = 26f)
                    emit.paragraph(
                        "这一组还没有数据（同一条曲线上的点一个都没有）。",
                        size = 26f,
                        ink = SUB_INK,
                        gap = 34f
                    )
                    continue
                }
                emit.chartSeries(s)
            }
            if (series.size > kept.size) {
                emit.paragraph(
                    "这张图只画了前 ${kept.size} 组统计。",
                    size = 24f,
                    ink = SUB_INK,
                    gap = 30f
                )
            }
        }
    }

    /**
     * 整页「学习统计」：今天上不上课 + 两条折线 + 图上的口径。
     *
     * 与 [chart] 的关系：那张只画几条柱状图（「生成图片」页最早的做法），
     * 这张是**页面上有什么就画什么** —— 今日进度卡上的每一行、曲线下面的逐点分钟数、
     * 汇总与口径都照页面的写法来，所以两条曲线在图上也是**折线**（页面上就是折线）。
     *
     * **这一张图里不许出现姓名、学号与身份证号**：所以它不收账号标签参数，
     * 图上每一句话都由 [StatsExportText] 定死（有 JVM 单测钉着）。
     *
     * @param phase / @param progress 由 `StatsPhaseText.decide` / `progressOf` 算好传进来，
     *   **这里不重算** —— 重算一遍会让图上的「现在几点、上没上课」与页面差出几分钟
     * @param series 一般是 `StatsChart.classMinutesByDay(...)` 与 `StatsChart.gpaByTerm(...)`
     */
    fun stats(
        phase: StatsPhaseText.Phase,
        progress: StatsPhaseText.Progress,
        series: List<StatsChart.Series>,
        now: Long = System.currentTimeMillis()
    ): Plan {
        val head = Head(
            title = StatsExportText.TITLE,
            subtitle = StatsExportText.SUBTITLE,
            meta = "生成于 ${stampTime(now)} · ${StatsExportText.nowLine(phase)}",
            footer = StatsExportText.FOOTER
        )
        val kept = series.take(MAX_SERIES)
        return build(head) { emit ->
            emit.paragraph(StatsExportText.TODAY_HEADING, size = 30f, ink = INK, bold = true, gap = 20f)
            for (r in StatsExportText.todayRows(phase, progress)) emit.field(r.label, r.value)
            val spans = StatsExportText.spanLines(phase)
            if (spans.isNotEmpty()) {
                emit.paragraph("今天这段轴上的课：", size = 22f, ink = SUB_INK, gap = 6f)
                for (line in spans) emit.paragraph(line, size = 24f, ink = INK, gap = 6f)
            }

            emit.paragraph(StatsExportText.SCOPE_HEADING, size = 30f, ink = INK, bold = true, gap = 20f)
            for (n in StatsExportText.SCOPE_NOTES) {
                emit.paragraph(n, size = 22f, ink = SUB_INK, gap = 12f)
            }

            if (kept.isEmpty()) {
                emit.paragraph("还没有能画出来的统计。", size = 26f, ink = SUB_INK, gap = 40f)
                return@build
            }
            for (s in kept) {
                if (StatsChart.isEmptySeries(s)) {
                    emit.paragraph(s.name, size = 30f, ink = INK, bold = true, gap = 8f)
                    emit.paragraph(StatsExportText.emptyLine(s), size = 24f, ink = SUB_INK, gap = 12f)
                    emit.paragraph(s.note, size = 20f, ink = SUB_INK, gap = CHART_SERIES_GAP)
                    continue
                }
                emit.lineSeries(s)
            }
            if (series.size > kept.size) {
                emit.paragraph(
                    "这张图只画了前 ${kept.size} 组统计。",
                    size = 24f,
                    ink = SUB_INK,
                    gap = 30f
                )
            }
        }
    }

    /**
     * 教务首页菜单的清单图。
     *
     * [groups] 为空时**调用方不要出图** —— 一张写着「没拿到菜单」的图没有意义，
     * 界面上直接说清为什么没拿到就够了。
     */
    fun menuList(
        subtitle: String,
        groups: List<MenuGroup>,
        now: Long = System.currentTimeMillis()
    ): Plan {
        val count = groups.sumOf { it.rows.size }
        val head = Head(
            title = "教务里的页面",
            subtitle = subtitle.trim().ifEmpty { "本机账号" },
            meta = "教务首页菜单上共 $count 项 · 生成于 ${stampTime(now)}",
            footer = SOURCE_NOTE
        )
        return build(head) { emit ->
            for (g in groups) {
                emit.paragraph(g.heading, size = 28f, ink = BRAND, bold = true, gap = 26f)
                for (r in g.rows) emit.menuRow(r.label, r.detail)
            }
        }
    }

    // ------------------------------------------------------------------ 纯逻辑

    /** 生成时刻，形如 `2026-02-14 09:30`。文件名不用它（那里不允许冒号，见 `ExportWriter.stamp`）。 */
    fun stampTime(now: Long = System.currentTimeMillis()): String =
        SimpleDateFormat(DATE_TIME, Locale.US).format(Date(now))

    /**
     * 成绩按 `xnm + xqm` 分组，**顺序稳定**（先学年、再学期升序），
     * 与 `DocBuild.grades` 的分组方式一致 —— 两个出口的顺序必须一样。
     */
    fun gradeTerms(grades: List<Grade>): List<GradeTerm> {
        if (grades.isEmpty()) return emptyList()
        val keys = LinkedHashSet<Pair<String, String>>()
        for (g in grades) keys.add(g.xnm to g.xqm)
        val sorted = keys.sortedWith(compareBy({ it.first }, { termOrder(it.second) }))
        val out = ArrayList<GradeTerm>(sorted.size)
        for (k in sorted) {
            val rows = ArrayList<GradeRow>()
            for (g in grades) {
                if (g.xnm != k.first || g.xqm != k.second) continue
                rows.add(
                    GradeRow(
                        course = g.kcmc.trim().ifEmpty { "教务没给课程名" },
                        credit = creditText(g),
                        score = g.cj.trim().ifEmpty { "还没出分" },
                        gradePoint = g.jd.trim().ifEmpty { "教务没给" },
                        kind = g.kcxz.trim().ifEmpty { "教务没给" }
                    )
                )
            }
            out.add(GradeTerm(termTitle(k.first, k.second), rows))
        }
        return out
    }

    /** 学分的人话。**认不出时说「教务没给」，不写 0** —— 0 学分的课是另一回事。 */
    fun creditText(g: Grade): String {
        val c = GpaStat.creditOf(g)
        return if (c == NO_CREDIT) "教务没给" else trimNumber(c)
    }

    /** 总览那几个字段。**算不出来的绩点写「算不出」而不是 0**，与 [GpaStat] 的口径一致。 */
    fun overviewFields(stat: GpaStat.Result): List<Field> = listOf(
        Field("课程条数", stat.count.toString()),
        Field("已获学分 / 总学分", trimNumber(stat.earnedCredit) + " / " + trimNumber(stat.totalCredit)),
        Field("平均绩点", stat.gpa?.let { trimNumber(it) } ?: "算不出"),
        Field("加权平均分", stat.weighted?.let { trimNumber(it) } ?: "算不出"),
        Field("挂科门数", stat.failedCount.toString()),
        Field("绩点口径", stat.formula)
    )

    /** 学期表头的人话，如 `2026 学年 第一学期`；学年没填时说清是没填，不凭空补一个。 */
    fun termTitle(xnm: String, xqm: String): String {
        val year = xnm.trim()
        val term = Semester.termLabel(xqm)
        // 学年没填时**不能只写「第一学期」** —— 一份成绩单里出现一个没有学年的学期，
        // 用户没法判断这是哪一学年的（教务确实会漏这个字段）。如实写「学年没填」。
        return if (year.isEmpty()) "学年没填 $term" else "$year 学年 $term"
    }

    /**
     * 表格列宽。
     *
     * 交给 [ExportLayout.columnWidths]（它保证**总和恒等于 total**），
     * 于是图片上的列边界永远对得上表头 —— 这是它已有的单测钉着的不变量。
     */
    fun tableWidths(headers: List<String>, rows: List<List<String>>): List<Int> =
        ExportLayout.columnWidths(headers, rows, COLUMN_TOTAL)

    /** 把一个 [GradeRow] 摊成表格要的字符串列表（顺序与 [GRADE_HEADERS] 一致）。 */
    fun rowOf(r: GradeRow): List<String> =
        listOf(r.course, r.credit, r.score, r.gradePoint, r.kind)

    /** 去掉小数末尾的零：`3.00` → `3`、`3.50` → `3.5`；非有限值写破折号（不写 0）。 */
    fun trimNumber(v: Double): String {
        if (!v.isFinite()) return "—"
        val rounded = Math.round(v * 100.0) / 100.0
        if (rounded == Math.floor(rounded) && Math.abs(rounded) < 1e15) {
            return rounded.toLong().toString()
        }
        return String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
    }

    private fun termOrder(xqm: String): Int = when (xqm.trim()) {
        "3" -> 1
        "12" -> 2
        "16" -> 3
        else -> 9
    }

    private const val MAX_SERIES = 4
    private const val COLUMN_TOTAL = 78
    private const val NO_CREDIT = -1.0

    /** 生成时刻的格式。**不含冒号以外的花招**：文件名另有 `ExportWriter.stamp`，这里只管念给人看。 */
    private const val DATE_TIME = "yyyy-MM-dd HH:mm"

    // ------------------------------------------------------------------ 配色（与 PromoImage / 品牌色同一个值）

    private val BRAND = 0xFF1E40AF.toInt()
    private val INK = 0xFF0F172A.toInt()
    private val SUB_INK = 0xFF475569.toInt()
    private val ROW_LINE = 0xFFE2E8F0.toInt()
    private val ROW_ALT = 0xFFF1F5F9.toInt()
    private val HEAD_BG = 0xFFDCE7F7.toInt()
    private val BAR = 0xFF3B82F6.toInt()
    private val AXIS = 0xFF94A3B8.toInt()

    // 字号
    private const val TITLE_SIZE = 36f
    private const val SUB_SIZE = 26f
    private const val META_SIZE = 22f
    private const val FOOT_SIZE = 21f
    private const val LABEL_SIZE = 26f
    private const val BODY_SIZE = 26f

    // 间距
    private const val TITLE_GAP = 58f
    private const val SUB_GAP = 38f
    private const val META_GAP = 30f
    private const val BODY_TOP_MIN = 34f

    /**
     * 正文与页脚之间至少留的空隙（见 `Emitter.finish`）。
     *
     * 与 [BODY_TOP_MIN] 是两回事：那个是「正文至少占这么高」，这个是「页脚别贴着正文最后一行」。
     */
    private const val FOOT_TAIL_GAP = 44f
    private const val FIELD_PAD = 3f
    private const val TABLE_CELL_PAD = 7f
    private const val TABLE_CELL_GAP = 8f
    private const val TABLE_STROKE = 1.5f
    private const val TABLE_HEAD_LINE_H = 30f
    private const val TABLE_ROW_LINE_H = 27f
    private const val MENU_ROW_H = 62f
    private const val CHART_H = 420f
    private const val CHART_LABEL_PAD = 36f
    private const val CHART_SERIES_GAP = 66f

    // ------------------------------------------------------------------ 排版

    /**
     * 表里的一个可画行。
     *
     * [cells] 是**按列**折好行的文字（`[列][行]`），[xs] 是每一列的起始 x。
     * 于是渲染层只要「第 c 列所有行都从 xs[c] 起画」，不需要等宽字体也能对齐 ——
     * 靠字体等宽属性排中文表格在中英混排时一定会错位。
     */
    private data class TableRow(
        val cells: List<List<String>>,
        val xs: List<Float>,
        val height: Float,
        val isHeader: Boolean
    )

    private class Emitter(val ops: MutableList<Op>, val footerTop: Float) {
        var y = 0f

        fun paragraph(
            text: String,
            size: Float,
            ink: Int,
            bold: Boolean = false,
            align: Int = 0,
            gap: Float = 16f
        ) {
            if (text.isBlank()) return
            val lines = ExportLayout.wrap(text.trim(), charsFor(CONTENT_W, size))
            for (line in lines) {
                if (line.isNotEmpty()) {
                    ops.add(Op.Text(MARGIN, y, size, line, ink, bold, align))
                }
                y += size + 6f
            }
            y += gap
        }

        fun field(label: String, value: String) {
            val size = LABEL_SIZE
            val lLines = ExportLayout.wrap(label, charsFor(CONTENT_W * 0.34f, size - 4f))
            val vLines = ExportLayout.wrap(value, charsFor(CONTENT_W * 0.60f, size))
            val rows = maxOf(lLines.size, vLines.size)
            for (i in 0 until rows) {
                if (i < lLines.size) {
                    ops.add(Op.Text(MARGIN, y + FIELD_PAD, size - 4f, lLines[i], SUB_INK))
                }
                if (i < vLines.size) {
                    ops.add(Op.Text(MARGIN + CONTENT_W * 0.38f, y + FIELD_PAD, size, vLines[i], INK))
                }
                y += (size - 4f) + 6f
            }
            ops.add(
                Op.Stroke(
                    Point(MARGIN, y + FIELD_PAD),
                    Point(MARGIN + CONTENT_W, y + FIELD_PAD),
                    ROW_LINE,
                    1f
                )
            )
            y += FIELD_PAD + 10f
        }

        /** 表头上面那一行标题（例如学期的名字）。 */
        fun tableHead(title: String) {
            y += 12f
            paragraph(title, size = 29f, ink = BRAND, bold = true, gap = TABLE_CELL_GAP)
        }

        /**
         * 一张表：表头带底色、数据行隔行浅底、每一行画一条横线。
         *
         * 整张表**一行一行画**（[ExportLayout.tableLines] 的同一套折行规则），
         * 所以某一行里有长文字时是「这一行变高」，不会把字挤出格子外面。
         */
        fun dataTable(headers: List<String>, cells: List<List<String>>) {
            val widths = tableWidths(headers, cells)
            if (widths.isEmpty()) return
            val xs = columnXs(widths, CONTENT_W)
            for (row in tableRows(headers, cells, widths, xs)) {
                val top = y
                val bg = if (row.isHeader) HEAD_BG else ROW_ALT
                ops.add(Op.Fill(Rect(MARGIN, top, MARGIN + CONTENT_W, top + row.height), bg))
                val lineH = if (row.isHeader) TABLE_HEAD_LINE_H else TABLE_ROW_LINE_H
                for (c in row.cells.indices) {
                    for (i in row.cells[c].indices) {
                        val line = row.cells[c][i]
                        if (line.isBlank()) continue
                        ops.add(
                            Op.Text(
                                x = MARGIN + row.xs[c],
                                y = top + TABLE_CELL_PAD + lineH * 0.72f + i * lineH,
                                size = if (row.isHeader) 24f else 22f,
                                text = line,
                                color = if (row.isHeader) BRAND else INK,
                                bold = row.isHeader,
                                maxWidth = widthOfColumn(row.xs, c, CONTENT_W, TABLE_CELL_GAP)
                            )
                        )
                    }
                }
                y = top + row.height
                ops.add(
                    Op.Stroke(
                        Point(MARGIN, y),
                        Point(MARGIN + CONTENT_W, y),
                        if (row.isHeader) SUB_INK else ROW_LINE,
                        if (row.isHeader) TABLE_STROKE else 1f
                    )
                )
            }
            y += 16f
        }

        fun menuRow(label: String, detail: String) {
            val top = y
            ops.add(Op.Fill(Rect(MARGIN, top, MARGIN + CONTENT_W, top + MENU_ROW_H - 6f), ROW_ALT))
            var ty = top + 26f
            for (line in ExportLayout.wrap(label, charsFor(CONTENT_W - 32f, BODY_SIZE)).take(2)) {
                ops.add(Op.Text(MARGIN + 16f, ty, BODY_SIZE, line, INK, bold = true))
                ty += 30f
            }
            for (line in ExportLayout.wrap(detail, charsFor(CONTENT_W - 32f, 20f)).take(2)) {
                ops.add(Op.Text(MARGIN + 16f, ty, 20f, line, SUB_INK))
                ty += 24f
            }
            y = top + MENU_ROW_H
        }

        /** 一个系列的柱状图。 */
        fun chartSeries(s: StatsChart.Series) {
            paragraph(s.name, size = 30f, ink = INK, bold = true, gap = 10f)
            val bounds = StatsChart.axisBounds(s.points.map { it.value })
            val lo = bounds.first
            val hi = bounds.second
            val span = (hi - lo).let { if (it <= 0f) 1f else it }
            val axisY = y + CHART_H
            ops.add(Op.Stroke(Point(MARGIN, axisY), Point(MARGIN + CONTENT_W, axisY), AXIS, 2f))
            for (t in StatsChart.axisTicks(bounds)) {
                val ty = axisY - ((t - lo) / span) * CHART_H
                if (ty < y || ty > axisY) continue
                ops.add(Op.Stroke(Point(MARGIN, ty), Point(MARGIN + CONTENT_W, ty), ROW_LINE, 1f))
                ops.add(
                    Op.Text(
                        x = MARGIN + CONTENT_W,
                        y = ty - 4f,
                        size = 18f,
                        text = StatsChart.numberText(t.toDouble()),
                        color = SUB_INK,
                        align = ALIGN_RIGHT
                    )
                )
            }
            y = axisY
            val n = s.points.size
            val slot = CONTENT_W / n
            val barW = (slot * 0.52f).coerceAtLeast(8f)
            for (i in s.points.indices) {
                val p = s.points[i]
                val cx = MARGIN + slot * (i + 0.5f)
                val h = ((p.value - lo) / span * CHART_H).coerceIn(0f, CHART_H)
                ops.add(
                    Op.Bar(
                        left = cx - barW / 2f,
                        right = cx + barW / 2f,
                        top = axisY - h,
                        bottom = axisY,
                        color = BAR,
                        valueText = p.valueText,
                        label = p.label,
                        valueSize = 20f,
                        labelSize = 20f
                    )
                )
            }
            y += CHART_LABEL_PAD
            paragraph(s.note, size = 20f, ink = SUB_INK, gap = CHART_SERIES_GAP)
        }

        /**
         * 一个系列的折线图（页面上那两条曲线就是折线，所以图上也是折线）。
         *
         * **没有加新的 [Op] 类型**：`ExtraWriter.draw` 的 `when` 是穷尽的，加一种它就得跟着改，
         * 而那个文件不归这一批动 —— 所以折线用现成的 [Op.Stroke] 一段一段连，点用 [Op.Fill]
         * 画成小方块（[Op.Fill] 只有矩形，没有圆）。
         */
        fun lineSeries(s: StatsChart.Series) {
            val nameTop = y
            paragraph(s.name, size = 30f, ink = INK, bold = true, gap = 10f)
            val total = StatsChart.totalText(s)
            if (total.isNotEmpty()) {
                ops.add(Op.Text(MARGIN + CONTENT_W, nameTop, 22f, total, SUB_INK, align = ALIGN_RIGHT))
            }
            val perPoint = StatsExportText.perPointMinutes(s)
            if (perPoint.isNotEmpty()) paragraph(perPoint, size = 20f, ink = SUB_INK, gap = 10f)

            val bounds = StatsChart.axisBounds(s.points.map { it.value })
            val lo = bounds.first
            val hi = bounds.second
            val span = (hi - lo).let { if (it <= 0f) 1f else it }
            val top = y
            val axisY = y + CHART_H
            ops.add(Op.Stroke(Point(MARGIN, axisY), Point(MARGIN + CONTENT_W, axisY), AXIS, 2f))
            for (t in StatsChart.axisTicks(bounds)) {
                val ty = axisY - ((t - lo) / span) * CHART_H
                if (ty < top || ty > axisY) continue
                ops.add(Op.Stroke(Point(MARGIN, ty), Point(MARGIN + CONTENT_W, ty), ROW_LINE, 1f))
                ops.add(
                    Op.Text(
                        x = MARGIN + CONTENT_W,
                        y = ty - 4f,
                        size = 18f,
                        text = StatsChart.numberText(t.toDouble()),
                        color = SUB_INK,
                        align = ALIGN_RIGHT
                    )
                )
            }

            val n = s.points.size
            val slot = CONTENT_W / n
            val xs = FloatArray(n) { i -> MARGIN + slot * (i + 0.5f) }
            val ys = FloatArray(n) {
                axisY - ((s.points[it].value - lo) / span * CHART_H).coerceIn(0f, CHART_H)
            }
            for (i in 1 until n) {
                ops.add(
                    Op.Stroke(
                        Point(xs[i - 1], ys[i - 1]),
                        Point(xs[i], ys[i]),
                        BAR,
                        CHART_LINE_WIDTH
                    )
                )
            }
            val withValues = StatsExportText.showPointValues(n)
            val step = StatsExportText.labelStep(n)
            for (i in 0 until n) {
                // 点画成一个小方块：Op.Fill 只有矩形，没有圆
                ops.add(Op.Fill(Rect(xs[i] - 5f, ys[i] - 5f, xs[i] + 5f, ys[i] + 5f), BAR))
                if (withValues) {
                    ops.add(
                        Op.Text(
                            x = xs[i],
                            y = (ys[i] - 12f).coerceAtLeast(top - 8f),
                            size = 20f,
                            text = StatsChart.pointLabel(s, i),
                            color = BAR,
                            bold = true,
                            align = ALIGN_CENTER,
                            maxWidth = slot
                        )
                    )
                }
                if (i % step == 0 || i == n - 1) {
                    ops.add(
                        Op.Text(
                            x = xs[i],
                            y = axisY + 28f,
                            size = 20f,
                            text = s.points[i].label,
                            color = SUB_INK,
                            align = ALIGN_CENTER,
                            maxWidth = slot
                        )
                    )
                }
            }
            y = axisY + CHART_LABEL_PAD + 10f
            val highlight = StatsChart.highlightText(s)
            if (highlight.isNotEmpty()) paragraph(highlight, size = 20f, ink = SUB_INK, gap = 8f)
            paragraph(s.note, size = 20f, ink = SUB_INK, gap = CHART_SERIES_GAP)
        }

        /**
         * 收尾：在正文之后画一条分隔线，再画页脚。
         *
         * **页脚的位置按正文实际高度算**：正文常常比 [BODY_TOP_MIN] 预留的那点高度长得多
         * （学习统计那张图有五六段正文），照固定位置画会把页脚压在正文上 ——
         * 实测过：图上「什么时候看的」那一行与页脚两行叠在一起，两边都读不出来。
         */
        fun finish(footer: String) {
            val footTop = maxOf(footerTop, y + FOOT_TAIL_GAP)
            if (footTop - y > 4f) {
                ops.add(
                    Op.Stroke(
                        Point(MARGIN, footTop - 20f),
                        Point(MARGIN + CONTENT_W, footTop - 20f),
                        ROW_LINE,
                        1f
                    )
                )
            }
            var fy = footTop
            for (line in ExportLayout.wrap(footer.trim(), charsFor(CONTENT_W, FOOT_SIZE))) {
                ops.add(Op.Text(MARGIN, fy, FOOT_SIZE, line, SUB_INK))
                fy += FOOT_SIZE + 8f
            }
            y = fy
        }
    }

    private fun build(head: Head, body: (Emitter) -> Unit): Plan {
        val titleLines = ExportLayout.wrap(head.title.trim(), charsFor(CONTENT_W, TITLE_SIZE))
        val subLines = ExportLayout.wrap(head.subtitle.trim(), charsFor(CONTENT_W, SUB_SIZE))
        val metaLines = ExportLayout.wrap(head.meta.trim(), charsFor(CONTENT_W, META_SIZE))
        val footLines = ExportLayout.wrap(head.footer.trim(), charsFor(CONTENT_W, FOOT_SIZE))

        val titleH = titleLines.size * (TITLE_SIZE + 8f)
        val subH = subLines.size * (SUB_SIZE + 6f)
        val metaH = metaLines.size * (META_SIZE + 6f)
        val footH = footLines.size * (FOOT_SIZE + 8f)
        val footerTop = MARGIN + titleH + TITLE_GAP + subH + SUB_GAP + metaH + META_GAP + BODY_TOP_MIN
        val footerBottom = footerTop + footH + MARGIN

        val ops = ArrayList<Op>(512)
        var y = MARGIN
        for (line in titleLines) {
            ops.add(Op.Text(MARGIN, y, TITLE_SIZE, line, INK, bold = true))
            y += TITLE_SIZE + 8f
        }
        y += TITLE_GAP
        for (line in subLines) {
            ops.add(Op.Text(MARGIN, y, SUB_SIZE, line, BRAND))
            y += SUB_SIZE + 6f
        }
        y += SUB_GAP
        for (line in metaLines) {
            ops.add(Op.Text(MARGIN, y, META_SIZE, line, SUB_INK))
            y += META_SIZE + 6f
        }
        y += META_GAP

        val emit = Emitter(ops, footerTop)
        emit.y = y
        body(emit)
        emit.finish(head.footer)

        val bottom = maxOf(emit.y + 24f, footerBottom)
        return Plan(WIDTH, bottom.toInt().coerceAtLeast(MIN_HEIGHT), ops)
    }

    /** 画布最低高度：内容再少也留出一块正常的版面，不做成一条细长条。 */
    private const val MIN_HEIGHT = 600

    /**
     * 按字号估「这一行放得下几个字」。
     *
     * 汉字按 `size` 宽、半角按 `size * 0.55` 估 —— 这只是**排版预算**，
     * 真正的字宽由 [ExtraWriter] 画的时候现量。预算偏保守（宁可一行少放几个字），
     * 所以不会出现两行叠在一起。
     */
    private fun charsFor(width: Float, size: Float): Int {
        val avg = (size * 0.92f).coerceAtLeast(1f)
        return (width / avg).toInt().coerceAtLeast(8)
    }

    /**
     * 每一列的起始 x（相对正文左边界）。列宽由 [tableWidths] 定，
     * 列与列之间留 [TABLE_CELL_GAP]，**只有间隔没有边框**，所以两列的字不会贴在一起。
     */
    private fun columnXs(widths: List<Int>, totalWidth: Float): List<Float> {
        if (widths.isEmpty()) return emptyList()
        val sum = widths.sum().coerceAtLeast(1)
        val unit = (totalWidth - TABLE_CELL_GAP * (widths.size - 1)) / sum
        var x = 0f
        return widths.map { w ->
            val at = x
            x += w * unit + TABLE_CELL_GAP
            at
        }
    }

    /** 第 c 列的可用宽度（px）：列宽按字宽换算成像素，再留一点呼吸。 */
    private fun widthOfColumn(xs: List<Float>, c: Int, totalWidth: Float, gap: Float): Float {
        if (xs.isEmpty()) return totalWidth
        val end = if (c + 1 < xs.size) xs[c + 1] - gap else totalWidth
        return (end - xs[c]).coerceAtLeast(16f)
    }

    /** 把一张表折成可画的行。 */
    private fun tableRows(
        headers: List<String>,
        cells: List<List<String>>,
        widths: List<Int>,
        xs: List<Float>
    ): List<TableRow> {
        val out = ArrayList<TableRow>(cells.size + 1)
        out.add(tableRow(headers, widths, xs, isHeader = true))
        for (r in cells) out.add(tableRow(r, widths, xs, isHeader = false))
        return out
    }

    private fun tableRow(
        cells: List<String>,
        widths: List<Int>,
        xs: List<Float>,
        isHeader: Boolean
    ): TableRow {
        val wrapped = widths.indices.map { c -> ExportLayout.wrap(cells.getOrElse(c) { "" }, widths[c]) }
        val hi = wrapped.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        val lineH = if (isHeader) TABLE_HEAD_LINE_H else TABLE_ROW_LINE_H
        return TableRow(
            cells = wrapped,
            xs = xs,
            height = TABLE_CELL_PAD * 2f + hi * lineH,
            isHeader = isHeader
        )
    }
}
