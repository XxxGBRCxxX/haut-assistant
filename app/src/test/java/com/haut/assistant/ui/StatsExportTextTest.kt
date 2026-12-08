package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.Semester
import com.haut.assistant.export.ExportPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 导出图上每一句话、文件名规则与出图前的判据测试（纯 JVM，不碰 android.*）。
 *
 * 盯的是四类真会出错的事：
 *   1. **图上不许有姓名、学号**：这张图会被发给别人，任何一段文案里出现长数字串就是漏了。
 *   2. **文案与页面是同一句**：口径那几句必须说清「按日历天、按教学周」的差别，
 *      以及「调休看不出来」—— 图片脱离界面单独流传，口径丢了就没人能解释数字。
 *   3. **判据不许把「还没读到」当成「没有」**：空数据时不画图，且要说清去哪儿补。
 *   4. **逐点那一行一个点都不许省**：图上点太密时数值画不到每个点上方，
 *      这一行是唯一的兜底，少一天就是丢数据。
 */
class StatsExportTextTest {

    private val rule = TimeEngine.TimeRule()

    /** 2024-01-01 是星期一（与 StatsPhaseTextTest / StatsChartTest 同一个锚点） */
    private fun cal(year: Int, month: Int, day: Int, hour: Int, minute: Int): Calendar {
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, day, hour, minute, 0)
        return c
    }

    private fun sec(day: Int, from: Int, to: Int, weeks: String = "1-16") = CourseSection(
        day = day,
        startPeriod = from,
        endPeriod = to,
        weeks = weeks,
        periodsRaw = weeks,
        room = "A101",
        teacher = "张老师"
    )

    private fun course(name: String = "高等数学", sections: List<CourseSection> = listOf(sec(1, 1, 2))) =
        Course(
            id = 1L,
            accountId = 1L,
            name = name,
            sections = sections,
            override = TimeEngine.CourseOverride(),
            semester = Semester("2024-2025", "3")
        )

    private fun grade(name: String = "高等数学", jd: String = "3.5") = Grade(
        kch = "K" + name.hashCode(),
        kcmc = name,
        xf = "3.0",
        cj = "85",
        jd = jd,
        kcxz = "必修",
        xnm = "2024",
        xqm = "12"
    )

    private fun minutesSeries(vararg values: Int, labels: List<String> = emptyList()): StatsChart.Series =
        StatsChart.Series(
            name = "近 7 天上课时长（小时）",
            unit = StatsChart.UNIT_HOURS,
            points = values.mapIndexed { i, v ->
                StatsChart.Point(
                    label = labels.getOrElse(i) { "第${i + 1}天" },
                    value = StatsChart.hoursOf(v),
                    valueText = StatsChart.hoursText(v),
                    detail = "明细"
                )
            },
            note = "按你设置的上课时间算，只统计本机存着的课"
        )

    private fun gpaSeries(): StatsChart.Series = StatsChart.Series(
        name = "各学期绩点",
        unit = StatsChart.UNIT_GPA,
        points = listOf(StatsChart.Point("第一学期", 3.42f, "3.42", "明细")),
        note = "只算本机缓存里有绩点的课"
    )

    // ---------------------------------------------------------------- 图上的字

    @Test
    fun 标题与文件名主干就是学习统计四个字() {
        assertEquals("学习统计", StatsExportText.TITLE)
        assertEquals("学习统计", StatsExportText.FILE_BASE)
        assertEquals("学习统计图片", StatsExportText.WHAT)
    }

    @Test
    fun 文件名由主干加时间戳与扩展名拼出来不带多余分隔() {
        // 与「生成图片」页那一行的落盘规则一致：ExportPages 负责拼、ExtraWriter 负责同分钟去重
        assertEquals("学习统计-20260214-1035.png", ExportPages.fileName(StatsExportText.FILE_BASE, "20260214-1035", "png"))
        assertFalse(StatsExportText.FILE_BASE.contains("-"))
        assertFalse(StatsExportText.FILE_BASE.contains("."))
    }

    @Test
    fun 图上任何一段固定文案里都不出现长数字串() {
        val all = buildString {
            append(StatsExportText.TITLE).append('\n')
            append(StatsExportText.SUBTITLE).append('\n')
            append(StatsExportText.FOOTER).append('\n')
            append(StatsExportText.WHAT).append('\n')
            append(StatsExportText.TODAY_HEADING).append('\n')
            append(StatsExportText.SCOPE_HEADING).append('\n')
            append(StatsExportText.PER_POINT_HEAD).append('\n')
            StatsExportText.SCOPE_NOTES.forEach { append(it).append('\n') }
        }
        // 学号、身份证号这类东西万一被拼进来，一定是一串 6 位以上的数字
        assertFalse("图上出现了像学号或身份证号一样的数字串：\n$all", Regex("\\d{6,}").containsMatchIn(all))
    }

    @Test
    fun 副标题自己说清图上没有姓名学号() {
        assertTrue(StatsExportText.SUBTITLE.contains("没有姓名"))
        assertTrue(StatsExportText.SUBTITLE.contains("学号"))
        assertTrue(StatsExportText.SUBTITLE.contains("本机"))
    }

    @Test
    fun 页脚说了本机画的没上传也不是官方软件() {
        assertTrue(StatsExportText.FOOTER.contains("本机"))
        assertTrue(StatsExportText.FOOTER.contains("没有上传过"))
        assertTrue(StatsExportText.FOOTER.contains("不是学校官方软件"))
    }

    @Test
    fun 口径那几句把日历天与教学周的差别和看不出什么都写了() {
        assertTrue(StatsExportText.SCOPE_NOTES.size >= 4)
        assertEquals(StatsExportText.SCOPE_NOTES.size, StatsExportText.SCOPE_NOTES.distinct().size)
        val all = StatsExportText.SCOPE_NOTES.joinToString("\n")
        assertTrue(all.contains("按日历天"))
        assertTrue(all.contains("教学周"))
        assertTrue(all.contains("不上传"))
        assertTrue(all.contains("调休"))
        assertTrue(StatsExportText.SCOPE_NOTES.none { it.isBlank() })
    }

    // ---------------------------------------------------------------- 出图前的判据

    @Test
    fun 本机两样都没有时给出该去哪儿补() {
        val hint = StatsExportText.blocker(emptyList(), emptyList())
        assertTrue(hint != null && hint.contains("课表页"))
    }

    @Test
    fun 只有课表或者只有成绩都算出得来图() {
        assertNull(StatsExportText.blocker(listOf(course()), emptyList()))
        assertNull(StatsExportText.blocker(emptyList(), listOf(grade())))
    }

    // ---------------------------------------------------------------- 今日那一段

    @Test
    fun 此刻的阶段与页面用的是同一套判定() {
        val c = cal(2024, 1, 1, 10, 0)
        val phase = StatsExportText.phaseOf(listOf(course()), rule, 5, c)
        val direct = StatsPhaseText.decide(
            courses = listOf(course()),
            rule = rule,
            week = 5,
            dayOfWeek = StatsPhaseText.dayOfWeekOf(c),
            nowMinutes = StatsPhaseText.minutesOfDay(c)
        )
        assertEquals(direct.stage, phase.stage)
        assertEquals(direct.headline, phase.headline)
        assertEquals(direct.detail, phase.detail)
        assertEquals(direct.reason, phase.reason)
        assertEquals("周一 10:00", StatsExportText.nowLine(phase))
    }

    @Test
    fun 上课那一刻是上课而不是等待() {
        val phase = StatsExportText.phaseOf(listOf(course()), rule, 5, cal(2024, 1, 1, 8, 30))
        assertEquals(StatsPhaseText.STAGE_IN_CLASS, phase.stage)
        assertFalse(phase.missing)
    }

    @Test
    fun 没有课表时图上先说缺的是哪一样() {
        val phase = StatsExportText.phaseOf(emptyList(), rule, 5, cal(2024, 1, 1, 10, 0))
        val progress = StatsPhaseText.progressOf(phase)
        val rows = StatsExportText.todayRows(phase, progress)
        assertTrue(phase.missing)
        assertEquals("数据不全", rows.first().label)
        assertEquals(phase.reason, rows.first().value)
    }

    @Test
    fun 每一行都既有标签也有内容不画空行() {
        val phase = StatsExportText.phaseOf(listOf(course()), rule, 5, cal(2024, 1, 1, 10, 0))
        val rows = StatsExportText.todayRows(phase, StatsPhaseText.progressOf(phase))
        assertEquals(
            listOf("什么时候看的", "此刻", "细节", "今天这段轴", "进度条口径"),
            rows.map { it.label }
        )
        assertTrue(rows.all { it.value.isNotBlank() })
        assertTrue(rows.all { it.label.isNotBlank() })
    }

    @Test
    fun 今天这段轴上的课一行一节且用的是同一份字段() {
        val phase = StatsExportText.phaseOf(listOf(course()), rule, 5, cal(2024, 1, 1, 10, 0))
        val spans = StatsExportText.spanLines(phase)
        assertEquals(1, spans.size)
        assertEquals("${phase.spans[0].periodLabel} ${phase.spans[0].timeLabel} 高等数学".trim(), spans[0])
        assertTrue(spans[0].contains("高等数学"))
    }

    // ---------------------------------------------------------------- 曲线上的文案

    @Test
    fun 时长曲线逐点那一行把每一天都写全了() {
        val s = minutesSeries(0, 45, 90, labels = listOf("周一", "周二", "今天"))
        val line = StatsExportText.perPointMinutes(s)
        assertEquals("每天的上课时长（小时）：周一 0 小时 · 周二 0.8 小时 · 今天 1.5 小时", line)
        assertTrue(line.startsWith(StatsExportText.PER_POINT_HEAD))
        for (p in s.points) assertTrue(line.contains(p.label))
        for (i in s.points.indices) assertTrue(line.contains(StatsChart.pointLabel(s, i)))
    }

    @Test
    fun 绩点曲线不出逐点那一行() {
        assertEquals("", StatsExportText.perPointMinutes(gpaSeries()))
    }

    @Test
    fun 一个点都没有的曲线也不出逐点那一行() {
        val empty = StatsChart.Series("近 7 天上课时长（分钟）", StatsChart.UNIT_MINUTES, emptyList(), "口径")
        assertEquals("", StatsExportText.perPointMinutes(empty))
    }

    @Test
    fun 一条全是零的分钟曲线按没有数据处理() {
        val zero = minutesSeries(0, 0, 0)
        assertTrue(StatsChart.isEmptySeries(zero))
        assertTrue(StatsExportText.emptyLine(zero).contains("这几天没有课"))
    }

    @Test
    fun 绩点一条都没有时说的是另一句话() {
        val empty = StatsChart.Series("各学期绩点", StatsChart.UNIT_GPA, emptyList(), "口径")
        val minutes = StatsChart.Series("时长", StatsChart.UNIT_MINUTES, emptyList(), "口径")
        assertNotEquals(StatsExportText.emptyLine(minutes), StatsExportText.emptyLine(empty))
        assertTrue(StatsExportText.emptyLine(empty).contains("绩点"))
    }

    @Test
    fun 点多了就不把数值压在点上而是隔一个画标签() {
        assertTrue(StatsExportText.showPointValues(1))
        assertTrue(StatsExportText.showPointValues(StatsExportText.MAX_POINT_VALUES))
        assertFalse(StatsExportText.showPointValues(StatsExportText.MAX_POINT_VALUES + 1))
        assertEquals(1, StatsExportText.labelStep(StatsExportText.MAX_POINT_VALUES))
        assertEquals(2, StatsExportText.labelStep(StatsExportText.MAX_POINT_VALUES + 1))
    }
}
