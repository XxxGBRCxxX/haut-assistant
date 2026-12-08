package com.haut.assistant.export

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.ui.timetable.WeekLayout
import java.util.Calendar

/**
 * 把三个模块的领域模型拼成可导出的 [ExportData.Doc]。
 *
 * 零 Android 依赖（只用 `java.util.Calendar` 取星期），所以排版规则能在 JVM 单测里钉住：
 * **同一门课、同一份成绩，导出多少次都应该长得一模一样**。
 *
 * ## 三条不编造
 *
 * 1. 读不出来的字段写 [ExportData.DASH]，**绝不写 0**（导出物要发出去存档，
 *    假 0 分比破折号严重）。
 * 2. 绩点是 **null 就写破折号**：`GpaStat` 在数据不够时回 null，那表示
 *    「算不出来」，不表示「0 绩点」。
 * 3. 页脚只放调用方给的免责声明，本文件不硬编码任何身份声明 ——
 *    成绩单和课表图片要说的话不一样（课表那张额外要说「本机改的课不会回传教务」）。
 */
object DocBuild {

    private const val DASH = ExportData.DASH

    /** 空格也算「没填」：教务经常回一个全空格的字段。 */
    private fun or(t: String?): String = t?.trim().orEmpty()

    /** 空写破折号。 */
    fun text(t: String?): String = or(t).ifEmpty { DASH }

    /**
     * 数字写两位小数、去尾零；**null 写破折号**。
     *
     * `-0.0` 会被写成 `0`（负零在成绩单上是印刷事故）。
     */
    fun num(v: Double?): String {
        if (v == null || v.isNaN() || v.isInfinite()) return DASH
        val r = if (v == 0.0) 0.0 else v
        val s = String.format(java.util.Locale.US, "%.2f", r)
        return s.trimEnd('0').trimEnd('.').ifEmpty { "0" }
    }

    // ------------------------------------------------------------------ 成绩

    /** 成绩单页脚（调用方可以再拼上账号）。 */
    fun gradeFooter(): String =
        "本页由「HAUT」在本机生成。它是第三方工具、不是学校官方软件，" +
            "成绩以河南工业大学教务系统里的为准。"

    /**
     * 成绩文档。
     *
     * 结构：[总览] 一段（条数、学分、平均绩点、挂科数）→ **每个学年学期一张表**
     * （按学期分组，表内按课程号排序）→ 可选页脚。
     *
     * 分组而不是把所有成绩堆成一张大表，是因为成绩单天然按学期看；
     * 堆一起之后用户在 40 行的表里找「大二上」比翻两张表慢得多。
     */
    fun grades(
        grades: List<Grade>,
        stat: com.haut.assistant.data.repo.GpaStat.Result,
        accountLabel: String,
        footer: String = gradeFooter()
    ): ExportData.Doc {
        val headingParts = ArrayList<String>()
        if (accountLabel.isNotBlank()) headingParts.add(accountLabel)
        val subtitle = headingParts.joinToString("　")

        val summary = ExportData.Section(
            heading = "总览",
            lines = buildList {
                add("课程条数：${stat.count}")
                add("已获学分：${num(stat.earnedCredit)}　总学分：${num(stat.totalCredit)}")
                add("平均绩点：${num(stat.gpa)}")
                add("加权平均分：${num(stat.weighted)}")
                add("挂科门数：${stat.failedCount}")
                if (stat.formula.isNotBlank()) add("绩点口径：${stat.formula}")
            }
        )

        val sections = ArrayList<ExportData.Section>()
        sections.add(summary)

        val byTerm = grades
            .groupBy { it.xnm.trim() to it.xqm.trim() }
            .entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second }))

        for ((key, list) in byTerm) {
            val (xnm, xqm) = key
            val label = com.haut.assistant.data.model.Semester(xnm, xqm).label.trim()
            val rows = list
                .sortedWith(compareBy({ it.kch.trim() }, { it.kcmc.trim() }))
                .map { g ->
                    listOf(
                        text(g.kcmc),
                        text(g.xf),
                        text(g.cj),
                        text(g.jd),
                        text(g.kcxz)
                    )
                }
            sections.add(
                ExportData.Section(
                    heading = if (label.isEmpty()) "成绩" else label,
                    table = ExportData.Table(
                        headers = listOf("课程", "学分", "成绩", "绩点", "性质"),
                        rows = rows
                    )
                )
            )
        }

        if (byTerm.isEmpty()) {
            sections.add(
                ExportData.Section(
                    heading = "成绩",
                    lines = listOf("这个学期还没有可导出的成绩。")
                )
            )
        }

        return ExportData.Doc(
            title = "成绩单",
            subtitle = subtitle,
            sections = sections,
            footer = footer
        )
    }

    // ------------------------------------------------------------------ 教务信息

    /** 教务信息页页脚。 */
    fun infoFooter(): String =
        "本页由「HAUT」在本机生成，内容来自河南工业大学教务系统，" +
            "可能与系统当前显示的不一致（比如数据更新过）。以教务系统为准。"

    /**
     * 一个教务信息页。
     *
     * 段落放前面、表格放后面：教务页面大多是「上面一段说明、下面一张表」，
     * 顺序反过来读者会先看到一张没有上下文的表。
     */
    fun infoPage(
        page: InfoPage,
        accountLabel: String,
        footer: String = infoFooter()
    ): ExportData.Doc {
        val sections = ArrayList<ExportData.Section>()
        sections.add(
            ExportData.Section(
                heading = "说明",
                lines = page.paragraphs.map { it.trim() }.filter { it.isNotEmpty() }
            )
        )
        if (page.headers.isNotEmpty() || page.rows.isNotEmpty()) {
            sections.add(
                ExportData.Section(
                    heading = "表格",
                    table = ExportData.Table(
                        headers = page.headers.map { it.trim() },
                        rows = page.rows.map { r -> r.map { it.trim() } }
                    )
                )
            )
        }
        val subtitle = buildList {
            if (accountLabel.isNotBlank()) add(accountLabel)
            add(page.title)
        }.joinToString("　")

        return ExportData.Doc(
            title = page.title.ifBlank { "教务信息" },
            subtitle = subtitle,
            sections = sections.filter { it.lines.isNotEmpty() || it.table != null },
            footer = footer
        )
    }

    // ------------------------------------------------------------------ 课表

    /** 课表图片的页脚：这一条必须说，否则「本机改的课」会被当成教务排的。 */
    fun timetableFooter(accountLabel: String): String = buildList {
        if (accountLabel.isNotBlank()) add(accountLabel)
        add("本图由「HAUT」在本机生成，不是学校官方课表；上面手动添加或改过时间的课只存在这台手机上，不会回传到教务系统。")
    }.joinToString("　")

    /**
     * 课表文档：一天一个分块，块内一张表（节次 / 时间 / 课程 / 教室 / 教师）。
     *
     * 时间是按 [rule] 现算的（与课表页用的是同一套引擎），所以图上印的时刻
     * 与用户在手机上看到的一致 —— 这正是需求里「自定义时间引擎」要的效果。
     *
     * @param week `> 0` 只看这一周（本周课表那一份 PDF）；`<= 0` **不按周过滤**，
     *   一学期所有分段都列出来（全部课表那一份）。
     * @param withWeeks 表里加一列「周次」。**只在不按周过滤时打开**：只看一周的那份
     *   PDF 上每一行都发生在同一周里，再写一列周次是废话；全部课表那一份如果不写周次，
     *   一门课「哪几周上」就完全看不出来，那份 PDF 也就白导了。
     */
    fun timetable(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        accountLabel: String,
        semesterLabel: String,
        footer: String = timetableFooter(accountLabel),
        maxPeriod: Int = WeekLayout.MAX_PERIOD,
        withWeeks: Boolean = week <= 0
    ): ExportData.Doc {
        val cells = WeekLayout.cells(courses, week, rule, maxPeriod)
            .sortedWith(compareBy({ it.day }, { it.startPeriod }, { it.course.name }))

        val subtitle = buildList {
            if (accountLabel.isNotBlank()) add(accountLabel)
            if (semesterLabel.isNotBlank()) add(semesterLabel)
            add(WeekLayout.weekLabel(week))
        }.joinToString("　")

        val headers = if (withWeeks) {
            listOf("节次", "时间", "课程", "周次", "教室", "教师")
        } else {
            listOf("节次", "时间", "课程", "教室", "教师")
        }

        val sections = ArrayList<ExportData.Section>()
        val byDay = cells.groupBy { it.day }.toSortedMap()
        for ((day, list) in byDay) {
            val rows = list.map { c ->
                val head = listOf(
                    c.periodLabel,
                    c.startText + "-" + c.endText,
                    c.course.name + if (c.course.isLocal) "（本机添加）" else ""
                )
                val tail = listOf(
                    text(c.section.room),
                    text(c.section.teacher)
                )
                if (withWeeks) head + weeksCell(c.section.weeks) + tail else head + tail
            }
            sections.add(
                ExportData.Section(
                    heading = WeekdayLabel.of(day),
                    table = ExportData.Table(
                        headers = headers,
                        rows = rows
                    )
                )
            )
        }
        if (sections.isEmpty()) {
            sections.add(
                ExportData.Section(
                    heading = "课表",
                    lines = listOf(
                        if (week > 0) "第 $week 周没有课。" else "这个学期的课表还是空的。",
                        "如果是刚登录的账号，先在课表页点一次刷新。"
                    )
                )
            )
        }

        val localCount = cells.count { it.course.isLocal }
        if (localCount > 0) {
            sections.add(
                ExportData.Section(
                    heading = "说明",
                    lines = listOf(
                        "本图有 $localCount 节课是手动添加的（标了「本机添加」），教务系统里没有它们。"
                    )
                )
            )
        }

        return ExportData.Doc(
            title = "课表",
            subtitle = subtitle,
            sections = sections,
            footer = footer
        )
    }

    /**
     * 「全部课表」那份 PDF 里的周次列：`1-16 周`、`1-8,10-16 周`、`每周`。
     *
     * 空串在教务那边的含义本来就是「每周都上」，所以写「每周」不是编造；
     * 但**认不出的原文照写**并挂一句「（未认出）」—— 把看不懂的措辞改写成「每周」
     * 会让用户以为这门课天天有，比留着原文危险得多。
     */
    private fun weeksCell(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return "每周"
        val n = WeekParser.normalize(t)
        if (n.isBlank()) return "每周"
        if (!WeekParser.parse(n).ok) return n + "（未认出）"
        return n + " 周"
    }

    /** 今天星期几（1 = 周一 … 7 = 周日；0 表示取不到）。课表导出要标「今天」。 */
    fun todayDay(now: Calendar = Calendar.getInstance()): Int =
        com.haut.assistant.ui.timetable.todayColumn(now)

    /** 「周一」这类标签。认不出的天数照实写「第 N 天」，不硬凑成周一。 */
    private object WeekdayLabel {
        fun of(day: Int): String = com.haut.assistant.data.model.Weekday.of(day)?.label ?: "第 $day 天"
    }
}
