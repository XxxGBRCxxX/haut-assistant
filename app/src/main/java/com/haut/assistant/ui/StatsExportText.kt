package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Grade
import java.util.Calendar

/**
 * 「学习统计」导出成图片时，图上每一句话的出处，以及出图前的判据。
 *
 * ## 为什么单独一层
 *
 * 1. 图会被**发给别人看**，所以图上写的话必须与页面上写的话是同一句 ——
 *    两处各编一套，迟早会出现「页面上写按日历天、图上写成按教学周」这种自相矛盾。
 * 2. 这一版刚加了「请勿外传」的提示，导出的图却是给外人看的，
 *    所以图上**一个字的姓名、学号、身份证号都不许有**：这里所有文案都是固定句子，
 *    没有任何一个函数拿账号标签做参数（成绩单那边的 `ExportUi.accountLabel` 照旧，两回事）。
 * 3. 只有字符串与算术，连 `android.*` 都不引，能在 JVM 单测里逐句钉住。
 *
 * 每一句口径都与 [StatsScreen] 页面上写的一致（见 [SCOPE_NOTES]）。
 */
object StatsExportText {

    /** 图的标题，与页面名字一致。 */
    const val TITLE = "学习统计"

    /** 副标题。图是给外人看的，先自报家门：**这里不许拼姓名与学号**。 */
    const val SUBTITLE = "按本机存着的课表与成绩画出来的图，里面没有姓名、学号与身份证号"

    /**
     * 文件名主干。
     *
     * 时间戳与 `.png` 由 `ExportPages.fileName` 拼（`ExportWriter.stamp` 给的是 `20260214-1035`），
     * 同一分钟里连点两次时由 `ExtraWriter` 那边的去重逻辑加 `-2`，**这里不自己编号**。
     */
    const val FILE_BASE = "学习统计"

    /** 分享提示里那张图的人话名字，与「生成图片」页那一行是同一个词。 */
    const val WHAT = "学习统计图片"

    /**
     * 页脚：这张图是怎么来的。
     *
     * 口径与 `ExtraImages.SOURCE_NOTE` 一样（本机画的、没上传过、不是官方软件），
     * 但数据来源写清是**本机存着的课表与成绩**，因为这张图里没有一个数来自服务器。
     */
    const val FOOTER =
        "这张图由「HAUT」在本机画出来，图像没有上传过，也没有经过任何服务器。" +
            "数据是本机存着的课表与成绩，不是学校官方软件。"

    /** 「今天上不上课」那一段的标题。 */
    const val TODAY_HEADING = "今天上不上课"

    /** 口径那一段的标题。 */
    const val SCOPE_HEADING = "这张图的口径"

    /** 逐点那一行的开头。单测与页面文案都认这一句。 */
    const val PER_POINT_HEAD = "每天的上课时长（小时）："

    /** 点上方的数值最多画到几个点；再多就只画曲线，数值靠下面那一行写全。 */
    const val MAX_POINT_VALUES = 8

    /**
     * 图上必须写清的口径。
     *
     * 顺序有意义：先说「图上没有什么」（隐私），再说数字是怎么来的；
     * 前两句是这一页上面那两句原话，后两句是两条曲线各自的 `note` 里最要紧的部分。
     */
    val SCOPE_NOTES: List<String> = listOf(
        "这张图里没有姓名、学号与身份证号，可以直接发给别人；课表和成绩本身还是你的个人信息，发给谁由你决定。",
        "所有数字都是拿本机存着的课表和成绩算的，不上传、也不经过任何服务器。",
        "上课时长按日历天算（今天往回数 7 天）；课表页和个人主页里的「本周」是按你设的教学周过滤的，两者不是同一回事。",
        "上课时间用的是你自己设的上课时间，教务只给节次编号、没有真实钟点；调休、临时停课、换教室与实训周都看不出来。",
        "上课时长只统计本机存着的课（课表没从教务拉过就是 0）；绩点按本机缓存的成绩算，缓考、免修与考查课不参与。"
    )

    /** 图上一行「标签 + 内容」。与 `ExtraImages.Field` 同一个形状，但这一层不引 export 包。 */
    data class Row(val label: String, val value: String)

    // ------------------------------------------------------------ 出图前的判据

    /**
     * 「本机还没数据」时说清该去干什么；返回 null 表示可以出图。
     *
     * **「还没读到」与「本机确实没有」是两件事**：这里只管后者 —— 还在读的时候
     * 界面连按钮都不给（见 [StatsScreen] 与 `ImageExportScreen` 的 `enabled`），不会走到这儿。
     * 空数据时**不出一张什么都不画的图**：那种图与「导出失败」用户分不清。
     */
    fun blocker(courses: List<Course>, grades: List<Grade>): String? {
        if (courses.isEmpty() && grades.isEmpty()) {
            return "本机还没有课表和成绩，先去课表页从教务拉一次课表（成绩要等教务那边出了才有），再回来导出。"
        }
        return null
    }

    /**
     * 此刻的阶段。**与页面用的是同一个 [StatsPhaseText.decide]**，不许在这边另算一套 ——
     * 不然图上的「现在几点、上没上课」会和页面差出几分钟去。
     */
    fun phaseOf(
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        cal: Calendar
    ): StatsPhaseText.Phase = StatsPhaseText.decide(
        courses = courses,
        rule = rule,
        week = week,
        dayOfWeek = StatsPhaseText.dayOfWeekOf(cal),
        nowMinutes = StatsPhaseText.minutesOfDay(cal)
    )

    /** 头部那行时间：「周二 09:30」。与页面上那一行的写法一致。 */
    fun nowLine(phase: StatsPhaseText.Phase): String = "${phase.dayLabel} ${phase.nowText}"

    /**
     * 「今天上不上课」那一段的每一行，**照页面上那张卡片的顺序**来。
     *
     * 数据不全时（[StatsPhaseText.Phase.missing]）把原因提到最前面，那是最该看见的一句；
     * 值为空的行不画，免得留一个只有标签的空行（但不许因此把「数据不全」那条吃掉）。
     */
    fun todayRows(
        phase: StatsPhaseText.Phase,
        progress: StatsPhaseText.Progress
    ): List<Row> {
        val rows = ArrayList<Row>(6)
        if (phase.missing) rows.add(Row("数据不全", phase.reason))
        rows.add(Row("什么时候看的", nowLine(phase)))
        rows.add(Row("此刻", phase.headline))
        rows.add(Row("细节", phase.detail))
        rows.add(Row("今天这段轴", progress.caption))
        rows.add(Row("进度条口径", progress.note))
        return rows.filter { it.label.isNotBlank() && it.value.isNotBlank() }
    }

    /** 今天这段轴上一节一节的课，与页面上那几行同形：「第 1-2 节 08:30–10:05 高等数学」。 */
    fun spanLines(phase: StatsPhaseText.Phase): List<String> =
        phase.spans.map { "${it.periodLabel} ${it.timeLabel} ${it.name}".trim() }

    // ------------------------------------------------------------ 曲线上的文案

    /**
     * 分钟曲线逐点那一行：「每天的上课时长（分钟）：周一 45 分钟 · 今天 90 分钟」。
     *
     * 与「学习统计」页上 `GdLineChart` 里那行**同一个形状**（那边是私有的，这里照抄一遍，
     * 单测钉住「一个点都不省、说的就是分钟」）。点数再多也不截断：手机上点距太窄，
     * 数值画不到每个点上面，但这一行放得下。绩点曲线返回空串（纵轴刻度已经是分数，再来一行是重复）。
     */
    fun perPointMinutes(series: StatsChart.Series): String {
        if (series.unit != StatsChart.UNIT_HOURS) return ""
        if (series.points.isEmpty()) return ""
        val sb = StringBuilder(PER_POINT_HEAD)
        series.points.forEachIndexed { i, p ->
            if (i > 0) sb.append(" · ")
            sb.append(p.label).append(' ').append(StatsChart.pointLabel(series, i))
        }
        return sb.toString()
    }

    /**
     * 一条画不出来的曲线该怎么说。
     *
     * 分钟那条**全是 0** 时也不画轴：空坐标系配一条贴着底边的直线，会被读成
     * 「天天都有课、只是很短」（与 `GdLineChart` 的判断一致）。
     * 绩点那条先按单位说话 —— 「这几天没有课」用在绩点上是答非所问。
     */
    fun emptyLine(series: StatsChart.Series): String = when {
        series.unit == StatsChart.UNIT_GPA -> "还没有能算出绩点的学期，这条曲线画不出来。"
        series.points.isEmpty() -> "这条曲线一个点都没有，画不出来。"
        else -> "这几天没有课（每天的分钟数都是 0），这条曲线画不出来。"
    }

    /** 横轴标签隔几个画一个：点多的时候隔一个，否则会糊成一片（与页面那条规则一致）。 */
    fun labelStep(count: Int): Int = if (count > 8) 2 else 1

    /** 数值要不要画在每个点的正上方：点多、点距窄就不画，免得压成一团。 */
    fun showPointValues(count: Int): Boolean = count in 1..MAX_POINT_VALUES
}
