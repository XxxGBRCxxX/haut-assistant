package com.haut.assistant.ui.timetable

import androidx.compose.ui.graphics.luminance
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表布局的算术测试。
 *
 * 这一批用例盯的是三类真会出现的事故：
 *   1. **行高**：按「有没有课」伸缩，且空周不能被别的周的课撑高。
 *   2. **周次过滤**：空串 = 每周；认不出 = 也按每周（宁可多显示，不可少显示）。
 *   3. **时间**：同一天多段课要按 [TimeEngine.buildDay] 的连锁关系算，不能各自从基准时间起算。
 */
class WeekLayoutTest {

    private val rule = TimeEngine.TimeRule()

    private fun course(
        id: Long,
        name: String,
        sections: List<CourseSection>,
        override: TimeEngine.CourseOverride = TimeEngine.CourseOverride()
    ) = Course(
        id = id,
        accountId = 1L,
        name = name,
        sections = sections,
        override = override,
        semester = Semester("2024-2025", "3")
    )

    private fun sec(day: Int, from: Int, to: Int, weeks: String = "1-16", room: String = "A101") =
        CourseSection(day = day, startPeriod = from, endPeriod = to, weeks = weeks, room = room)

    // ------------------------------------------------------------ 行高

    @Test
    fun `有课的节次比没课的高`() {
        val cells = WeekLayout.cells(
            listOf(course(1, "离散数学", listOf(sec(1, 1, 2)))),
            week = 1,
            rule = rule
        )
        val busy = WeekLayout.withCourse(cells)
        val (tops, total) = WeekLayout.rowTops(busy)

        assertEquals(setOf(1, 2), busy)
        // 1、2 两节是 BUSY，其余 9 节（共 11 节）是 IDLE
        val expect = 2 * WeekLayout.BUSY_ROW_HEIGHT +
            (WeekLayout.MAX_PERIOD - 2) * WeekLayout.IDLE_ROW_HEIGHT
        assertEquals(expect, total, 0.01f)
        assertEquals(0f, tops[1], 0.01f)
        assertEquals(WeekLayout.BUSY_ROW_HEIGHT, tops[2], 0.01f)
        assertEquals(2 * WeekLayout.BUSY_ROW_HEIGHT, tops[3], 0.01f)
    }

    @Test
    fun `空周的行高不被别的周的课撑高`() {
        // 这门课只在第 3 周上
        val c = course(1, "形势与政策", listOf(sec(3, 5, 6, weeks = "3")))
        val week1 = WeekLayout.cells(listOf(c), week = 1, rule = rule)
        val week3 = WeekLayout.cells(listOf(c), week = 3, rule = rule)

        assertTrue(week1.isEmpty())
        assertEquals(1, week3.size)

        val tops1 = WeekLayout.rowTops(WeekLayout.withCourse(week1))
        val tops3 = WeekLayout.rowTops(WeekLayout.withCourse(week3))
        assertTrue(tops1.second < tops3.second)
    }

    @Test
    fun `格子高度等于它覆盖的节次之和`() {
        val cells = WeekLayout.cells(
            listOf(course(1, "大学英语", listOf(sec(2, 3, 4)))),
            week = 1,
            rule = rule
        )
        val busy = WeekLayout.withCourse(cells)
        val (tops, _) = WeekLayout.rowTops(busy)
        val h = WeekLayout.cellHeight(tops, 3, 4, busy)
        assertEquals(2 * WeekLayout.BUSY_ROW_HEIGHT, h, 0.01f)
    }

    @Test
    fun `节次越界的格子被夹到上限内`() {
        // 教务给个 3-15 节，第 13~15 节在课表上根本画不出来
        val cells = WeekLayout.cells(
            listOf(course(1, "实验课", listOf(sec(4, 3, 15)))),
            week = 1,
            rule = rule
        )
        assertEquals(1, cells.size)
        assertEquals(WeekLayout.MAX_PERIOD, cells[0].endPeriod)
        assertTrue(cells[0].endPeriod <= WeekLayout.MAX_PERIOD)
    }

    @Test
    fun `起始节次超过上限的整段丢掉而不是画到最后一节`() {
        val cells = WeekLayout.cells(
            listOf(course(1, "晚课", listOf(sec(5, 14, 15)))),
            week = 1,
            rule = rule
        )
        assertTrue(cells.isEmpty())
    }

    // ------------------------------------------------------------ 周次过滤

    @Test
    fun `周次空串表示每周都有`() {
        val cells = WeekLayout.cells(
            listOf(course(1, "体育", listOf(sec(6, 1, 2, weeks = "")))),
            week = 7,
            rule = rule
        )
        assertEquals(1, cells.size)
    }

    @Test
    fun `周次认不出时按每周处理而不是藏起来`() {
        val cells = WeekLayout.cells(
            listOf(course(1, "军事理论", listOf(sec(1, 1, 1, weeks = "见通知")))),
            week = 5,
            rule = rule
        )
        assertEquals(1, cells.size)
    }

    @Test
    fun `单双周真的生效`() {
        val c = course(1, "线性代数", listOf(sec(2, 1, 2, weeks = "1-16(单)")))
        assertTrue(WeekLayout.cells(listOf(c), week = 3, rule = rule).isNotEmpty())
        assertTrue(WeekLayout.cells(listOf(c), week = 4, rule = rule).isEmpty())
    }

    @Test
    fun `week 为 0 时不过滤`() {
        val c = course(1, "只在第 9 周的课", listOf(sec(3, 1, 2, weeks = "9")))
        assertEquals(1, WeekLayout.cells(listOf(c), week = 0, rule = rule).size)
        assertEquals(1, WeekLayout.cells(listOf(c), week = 9, rule = rule).size)
        assertEquals(0, WeekLayout.cells(listOf(c), week = 10, rule = rule).size)
    }

    @Test
    fun `无效分段被丢掉`() {
        val bad = listOf(
            CourseSection(day = 0, startPeriod = 1, endPeriod = 2),
            CourseSection(day = 1, startPeriod = 3, endPeriod = 2),
            CourseSection(day = 8, startPeriod = 1, endPeriod = 1)
        )
        assertTrue(WeekLayout.cells(listOf(course(1, "脏数据", bad)), week = 1, rule = rule).isEmpty())
    }

    @Test
    fun `occursIn 对空串与认不出的原文都回 true`() {
        assertTrue(WeekLayout.occursIn(CourseSection(1, 1, 2, weeks = ""), 20))
        assertTrue(WeekLayout.occursIn(CourseSection(1, 1, 2, weeks = "待定"), 20))
        assertFalse(WeekLayout.occursIn(CourseSection(1, 1, 2, weeks = "1-4"), 5))
    }

    // ------------------------------------------------------------ 时间

    @Test
    fun `上午第一二节的时间是 08-30 到 10-05`() {
        // 45 + 5 + 45 = 95 分钟：08:30 → 10:05
        val slots = WeekLayout.slotsOf(course(1, "高等数学", listOf(sec(1, 1, 2))), rule)
        assertEquals(1, slots.size)
        assertEquals("08:30", slots[0].start)
        assertEquals("10:05", slots[0].end)
    }

    @Test
    fun `同一天多段课按连锁关系算起始时间`() {
        // 第 1-2 节 08:30-10:05；第 3-4 节的自然起点是 10:10，
        // 而「上一门课结束 + 20 分钟」= 10:25，取更晚的那个 → 10:25
        val c = course(
            1, "一天两段",
            listOf(sec(1, 1, 2), sec(1, 3, 4))
        )
        val slots = WeekLayout.slotsOf(c, rule).sortedBy { it.startPeriod }
        assertEquals(2, slots.size)
        assertEquals("08:30", slots[0].start)
        assertEquals("10:05", slots[0].end)
        assertEquals("10:25", slots[1].start)
    }

    @Test
    fun `不同天的课互不影响起始时间`() {
        val c = course(
            1, "跨天",
            listOf(sec(1, 3, 4), sec(2, 3, 4))
        )
        val slots = WeekLayout.slotsOf(c, rule)
        assertEquals(2, slots.size)
        // 两天都是第 3-4 节，起点应当相同（第 3 节的自然起点 10:25，第 2→3 节之间是 20 分钟大课间）
        val starts = slots.map { it.start }.distinct()
        assertEquals(1, starts.size)
        assertEquals("10:25", starts[0])
    }

    @Test
    fun `下午的课按下午基准时间起算`() {
        val slots = WeekLayout.slotsOf(course(1, "大学物理", listOf(sec(4, 5, 6))), rule)
        assertEquals("14:30", slots[0].start)
    }

    @Test
    fun `晚上的课按晚上基准时间起算`() {
        val slots = WeekLayout.slotsOf(course(1, "选修", listOf(sec(3, 9, 10))), rule)
        assertEquals("19:30", slots[0].start)
    }

    @Test
    fun `课程自定义开始时间优先于基准时间`() {
        val c = course(
            1, "早上提前的课",
            listOf(sec(1, 1, 2)),
            override = TimeEngine.CourseOverride(startTime = "07:50")
        )
        val slots = WeekLayout.slotsOf(c, rule)
        assertEquals("07:50", slots[0].start)
    }

    @Test
    fun `自定义单节时长会改变结束时间`() {
        val c = course(
            1, "两节连上不休息",
            listOf(sec(1, 1, 2)),
            override = TimeEngine.CourseOverride(durationMinutes = 60, breakInCourse = 0)
        )
        val slots = WeekLayout.slotsOf(c, rule)
        assertEquals("08:30", slots[0].start)
        // 60 + 0 + 60 = 120 分钟
        assertEquals("10:30", slots[0].end)
    }

    @Test
    fun `cell 的 key 对同一门课不同分段是唯一的`() {
        val c = course(7, "两段同一天", listOf(sec(1, 1, 2), sec(1, 3, 4)))
        val cells = WeekLayout.cells(listOf(c), week = 1, rule = rule)
        assertEquals(2, cells.size)
        assertEquals(2, cells.map { it.key }.distinct().size)
    }

    @Test
    fun `cell 带上算出来的起止文字`() {
        val cells = WeekLayout.cells(listOf(course(1, "英语", listOf(sec(2, 1, 2)))), week = 1, rule = rule)
        assertEquals("08:30", cells[0].startText)
        assertEquals("10:05", cells[0].endText)
        assertEquals("第 1-2 节", cells[0].periodLabel)
    }

    @Test
    fun `单节的 periodLabel 不写区间`() {
        val cells = WeekLayout.cells(listOf(course(1, "班会", listOf(sec(5, 7, 7)))), week = 1, rule = rule)
        assertEquals("第 7 节", cells[0].periodLabel)
    }

    @Test
    fun `weekLabel 与 dayLabel 的文案`() {
        assertEquals("第 5 周", WeekLayout.weekLabel(5))
        assertEquals("本学期", WeekLayout.weekLabel(0))
        assertEquals("今周一", WeekLayout.dayLabel("周一", isToday = true, isWeekend = false))
        assertEquals("周六", WeekLayout.dayLabel("周六", isToday = false, isWeekend = true))
    }

    // ------------------------------------------------------------ 配色

    @Test
    fun `同一课名的颜色稳定`() {
        val a = CourseColors.base("离散数学", 0, dark = false)
        val b = CourseColors.base("离散数学", 0, dark = false)
        assertEquals(a, b)
    }

    @Test
    fun `不同课名的颜色大概率不同`() {
        val names = listOf("高等数学", "大学英语", "离散数学", "数据结构", "计算机网络", "操作系统")
        val colors = names.map { CourseColors.base(it, 0, dark = false) }.distinct()
        assertTrue("六门课应当至少分出四种颜色，实际 ${colors.size} 种", colors.size >= 4)
    }

    @Test
    fun `课程名两端的空格不影响取色`() {
        assertEquals(
            CourseColors.base("高等数学", 0, false),
            CourseColors.base("  高等数学  ", 0, false)
        )
    }

    @Test
    fun `用户手选颜色优先于哈希`() {
        val picked = 0xFF123456.toInt()
        assertEquals(
            androidx.compose.ui.graphics.Color(picked),
            CourseColors.base("高等数学", picked, dark = false)
        )
    }

    @Test
    fun `override 为 0 或全透明时回落到哈希`() {
        val hash = CourseColors.base("高等数学", 0, dark = false)
        assertEquals(hash, CourseColors.base("高等数学", 0x00FFFFFF, dark = false))
    }

    @Test
    fun `深色主题下底色比浅色下更暗`() {
        val light = CourseColors.base("离散数学", 0, dark = false)
        val dark = CourseColors.base("离散数学", 0, dark = true)
        assertTrue(dark.luminance() < light.luminance())
    }

    @Test
    fun `文字色与底色有足够对比`() {
        for (name in listOf("高等数学", "大学英语", "体育", "思想政治理论实践课")) {
            for (dark in listOf(false, true)) {
                val base = CourseColors.base(name, 0, dark)
                val on = CourseColors.on(base)
                val gap = kotlin.math.abs(base.luminance() - on.luminance())
                assertTrue("$name dark=$dark 的对比度不足：$gap", gap > 0.3f)
            }
        }
    }

    @Test
    fun `浅底用深字 深底用白字`() {
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF10202E),
            CourseColors.on(androidx.compose.ui.graphics.Color(0xFFFFF59D))
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFFFFFFFF),
            CourseColors.on(androidx.compose.ui.graphics.Color(0xFF102030))
        )
    }

    @Test
    fun `长课程名的字号更小但不会小于 9sp`() {
        assertTrue(CourseColors.titleSizeSp("体育") > CourseColors.titleSizeSp("毛泽东思想和中国特色社会主义理论体系概论"))
        for (n in 1..40) {
            val s = CourseColors.titleSizeSp("课".repeat(n))
            assertTrue("长度 $n 的字号 $s 小于 9sp", s >= 9f)
            assertTrue("长度 $n 的辅助字号小于 9sp", CourseColors.subSizeSp("课".repeat(n)) >= 9f)
        }
    }

    @Test
    fun `哈希对负数取模不出负数下标`() {
        // 找一批能产生「负数哈希」的课名，确保 base 不抛异常
        for (i in 0 until 200) {
            val name = "课程$i"
            val c = CourseColors.base(name, 0, dark = false)
            assertNotNull(c)
            assertTrue(CourseColors.hashOf(name) != 0L || name.isNotEmpty())
        }
    }

    // ------------------------------------------------------------ 重叠并排

    /** 取某一天的格子，按起始节次排好，方便断言 */
    private fun day(day: Int, vararg ranges: Pair<Int, Int>): List<WeekLayout.Cell> {
        val courses = ranges.mapIndexed { i, r ->
            course((i + 1).toLong(), "课$i", listOf(sec(day, r.first, r.second)))
        }
        return WeekLayout.cells(courses, week = 1, rule = rule).sortedBy { it.startPeriod }
    }

    @Test
    fun `同一天时间不重叠时不并排`() {
        val cells = day(1, 1 to 2, 3 to 4)
        assertTrue(WeekLayout.shares(cells).isEmpty())
    }

    @Test
    fun `两门课完全同时上要各占一半`() {
        val cells = day(1, 1 to 2, 1 to 2)
        val shares = WeekLayout.shares(cells)
        assertEquals(2, shares.size)
        val s = shares.values.toList()
        assertEquals(0, s[0].index)
        assertEquals(1, s[1].index)
        assertEquals(2, s[0].count)
        assertEquals(0.5f, s[1].widthFraction, 0.001f)
        assertEquals(0f, s[0].leftFraction, 0.001f)
        assertEquals(0.5f, s[1].leftFraction, 0.001f)
    }

    @Test
    fun `部分重叠也算一组`() {
        // 1-2 节与 2-3 节在「第 2 节」上重叠
        val cells = day(1, 1 to 2, 2 to 3)
        val shares = WeekLayout.shares(cells)
        assertEquals(2, shares.size)
        assertEquals(2, shares.values.first().count)
    }

    @Test
    fun `一节之差不算重叠`() {
        // 1-2 与 3-4 没有公共节次
        val cells = day(1, 1 to 2, 3 to 4)
        assertTrue(WeekLayout.shares(cells).isEmpty())
    }

    @Test
    fun `三门课链式重叠要平分三份`() {
        // 1-2、2-3、3-4：1-2 与 3-4 并不重叠，但都与 2-3 重叠 ⇒ 必须同一组，
        // 否则 1-2 与 3-4 各占半宽、2-3 占满宽，三格在屏幕上互相压住。
        val cells = day(1, 1 to 2, 2 to 3, 3 to 4)
        val shares = WeekLayout.shares(cells)
        assertEquals(3, shares.size)
        assertTrue(shares.values.all { it.count == 3 })
        assertEquals(setOf(0, 1, 2), shares.values.map { it.index }.toSet())
    }

    @Test
    fun `不同天的重叠互不影响`() {
        val cells = day(1, 1 to 2, 1 to 2) + day(3, 1 to 2, 1 to 2)
        val shares = WeekLayout.shares(cells)
        assertEquals(4, shares.size)
        assertTrue(shares.values.all { it.count == 2 })
        assertEquals(0f, shares.values.first { it.index == 0 }.leftFraction, 0.001f)
    }

    @Test
    fun `单独一门课不并排`() {
        assertTrue(WeekLayout.shares(day(1, 1 to 2)).isEmpty())
        assertTrue(WeekLayout.shares(emptyList()).isEmpty())
    }

    @Test
    fun `并排只发生在同一天内部`() {
        // 同一天两门重叠、另一天一门不重叠
        val cells = day(2, 5 to 6, 6 to 7) + day(4, 5 to 6)
        val shares = WeekLayout.shares(cells)
        assertEquals(2, shares.size)
        val thursday = cells.first { it.day == 4 }
        assertFalse(shares.containsKey(thursday.key))
    }

    // ------------------------------------------------------------ 课间行

    @Test
    fun `关掉课间时行高与从前一模一样`() {
        val cells = day(1, 1 to 2)
        val busy = WeekLayout.withCourse(cells)
        val plain = WeekLayout.rowTops(busy)
        val off = WeekLayout.rowTops(busy, WeekLayout.MAX_PERIOD, WeekLayout.breakHeights(emptyList()))

        assertEquals(plain.second, off.second, 0.01f)
        // 关掉课间之后还是老账：两节有课 + 其余没课（共 11 节）
        assertEquals(
            2 * WeekLayout.BUSY_ROW_HEIGHT + (WeekLayout.MAX_PERIOD - 2) * WeekLayout.IDLE_ROW_HEIGHT,
            off.second,
            0.01f
        )
        assertTrue(WeekLayout.bands(busy).none { it.isBreak })
    }

    @Test
    fun `课间行的高度之和与整表高度对得上`() {
        val cells = day(1, 1 to 2)
        val busy = WeekLayout.withCourse(cells)
        val gaps = BreakPlan.gaps(rule)
        val (tops, total) = WeekLayout.rowTops(busy, WeekLayout.MAX_PERIOD, WeekLayout.breakHeights(gaps))
        val bands = WeekLayout.bands(busy, WeekLayout.MAX_PERIOD, gaps)

        assertEquals(total, bands.fold(0f) { acc, b -> acc + b.height }, 0.01f)
        // 画的和算的必须出自同一份 gaps：每条带的 top 是上一条的下沿，有课节的 top 就是 tops[节次]
        var y = 0f
        for (b in bands) {
            assertEquals(y, b.top, 0.01f)
            if (!b.isBreak) assertEquals(tops[b.period], b.top, 0.01f)
            y += b.height
        }
        assertTrue(bands.any { it.isBreak })
    }

    @Test
    fun `第四节课之后插的是午休那一段`() {
        val busy = WeekLayout.withCourse(day(1, 1 to 2))
        val bands = WeekLayout.bands(busy, WeekLayout.MAX_PERIOD, BreakPlan.gaps(rule))
        val afterFour = bands.first { it.isBreak && it.gap?.afterPeriod == 4 }

        assertEquals(WeekLayout.BREAK_REST_HEIGHT, afterFour.height, 0.01f)
        assertEquals(BreakPlan.Kind.REST, afterFour.gap?.kind)
        // 课间行紧跟在第 4 节那条带后面
        assertEquals(4, bands[bands.indexOf(afterFour) - 1].period)
        assertEquals(4, afterFour.period)
    }

    @Test
    fun `连堂的课块高度把中间的课间行算进去`() {
        // 1-4 节连堂：中间三节课间（5 分钟、20 分钟大课间、5 分钟）都要算进高度里，
        // 否则课块会盖住课间那一行
        val cells = day(1, 1 to 4)
        val busy = WeekLayout.withCourse(cells)
        val gaps = BreakPlan.gaps(rule).filter { it.afterPeriod in 1..3 }
        assertEquals(3, gaps.size)
        assertEquals(BreakPlan.Kind.SHORT, gaps[0].kind)
        assertEquals(BreakPlan.Kind.LONG, gaps[1].kind)
        assertEquals(BreakPlan.Kind.SHORT, gaps[2].kind)
        val heights = WeekLayout.breakHeights(gaps)
        val (tops, _) = WeekLayout.rowTops(busy, WeekLayout.MAX_PERIOD, heights)

        assertEquals(
            4 * WeekLayout.BUSY_ROW_HEIGHT + heights.values.sum(),
            WeekLayout.cellHeight(tops, 1, 4, busy),
            0.01f
        )
    }

    // ------------------------------------------------------------ 课块位置

    @Test
    fun `课块位置把四周留白算进去了`() {
        val cells = day(1, 1 to 2)
        val busy = WeekLayout.withCourse(cells)
        val (tops, _) = WeekLayout.rowTops(busy)
        val placed = WeekLayout.place(cells, tops, WeekLayout.shares(cells))

        assertEquals(1, placed.size)
        val p = placed[0]
        assertEquals(tops[1] + 2f, p.top, 0.01f)
        assertEquals(2 * WeekLayout.BUSY_ROW_HEIGHT - 4f, p.height, 0.01f)
        assertEquals(2f, p.left, 0.01f)
        assertEquals(WeekLayout.DAY_COLUMN_WIDTH - 4f, p.width, 0.01f)
    }

    @Test
    fun `并排的课块各占半宽且互不相压`() {
        val cells = day(1, 1 to 2, 1 to 2)
        val busy = WeekLayout.withCourse(cells)
        val (tops, _) = WeekLayout.rowTops(busy)
        val placed = WeekLayout.place(cells, tops, WeekLayout.shares(cells)).sortedBy { it.left }

        assertEquals(2, placed.size)
        val half = WeekLayout.DAY_COLUMN_WIDTH / 2f
        assertEquals(2f, placed[0].left, 0.01f)
        assertEquals(half - 4f, placed[0].width, 0.01f)
        assertEquals(half + 2f, placed[1].left, 0.01f)
        assertEquals(half - 4f, placed[1].width, 0.01f)
        assertTrue(placed[0].left + placed[0].width <= placed[1].left)
    }

    @Test
    fun `高度不够画出留白时不画`() {
        val cells = day(1, 1 to 1)
        val busy = WeekLayout.withCourse(cells)
        val (tops, _) = WeekLayout.rowTops(busy)
        // 留白比一整节还高：宁可不画，也不画一条看不出是什么的线
        assertTrue(WeekLayout.place(cells, tops, emptyMap(), inset = 40f).isEmpty())
    }

    // ------------------------------------------------------------ 自动定位

    @Test
    fun `今天有课时纵向定位到第一门课`() {
        val cells = day(1, 5 to 6)
        val busy = WeekLayout.withCourse(cells)
        val (tops, _) = WeekLayout.rowTops(busy)
        val y = WeekLayout.focusY(tops, cells, 1)

        assertEquals(tops[5] - 4f, y, 0.01f)
        assertTrue(y > 0f)
    }

    @Test
    fun `今天没课或从第一节开始时纵向不滑`() {
        val cells = day(1, 5 to 6)
        val (tops, _) = WeekLayout.rowTops(WeekLayout.withCourse(cells))
        assertEquals(0f, WeekLayout.focusY(tops, cells, 3), 0.01f)

        val early = day(2, 1 to 2)
        val (tops2, _) = WeekLayout.rowTops(WeekLayout.withCourse(early))
        assertEquals(0f, WeekLayout.focusY(tops2, early, 2), 0.01f)
    }

    @Test
    fun `横向定位把今天那一列摆到视口中间`() {
        val viewport = 400f
        val left = WeekLayout.TIME_COLUMN_WIDTH + 3 * WeekLayout.DAY_COLUMN_WIDTH
        assertEquals(left - (viewport - WeekLayout.DAY_COLUMN_WIDTH) / 2f, WeekLayout.dayScrollX(4, viewport), 0.01f)
    }

    @Test
    fun `周一周二不用横向滑而越界列号不崩`() {
        assertEquals(0f, WeekLayout.dayScrollX(1, 400f), 0.01f)
        assertEquals(0f, WeekLayout.dayScrollX(2, 400f), 0.01f)
        assertTrue(WeekLayout.dayScrollX(7, 400f) > WeekLayout.dayScrollX(3, 400f))
        assertEquals(0f, WeekLayout.dayScrollX(0, 400f), 0.01f)
        assertEquals(WeekLayout.dayScrollX(7, 400f), WeekLayout.dayScrollX(9, 400f), 0.01f)
    }

    // ------------------------------------------------------------ 一屏七列（第 10 项）

    @Test
    fun `一屏七列的列宽刚好把七天放进视口`() {
        val viewport = 393f
        val day = WeekLayout.screenDayWidth(viewport)
        // 细轴 + 七天 + 右边那点留白 = 视口宽度：不溢出一个像素，也不留一大块空白
        assertEquals(
            viewport,
            WeekLayout.SCREEN_TIME_AXIS_WIDTH + day * 7f + WeekLayout.TRAILING_GAP_WIDTH,
            0.01f
        )
        // 比导出图的 78dp 窄：屏幕上的宽度要让位给七列（导出图是长图，不用让）
        assertTrue(day < WeekLayout.DAY_COLUMN_WIDTH)
        assertTrue(day > 0f)
    }

    @Test
    fun `窄屏上七列仍然全在屏幕里`() {
        val viewport = 320f
        val day = WeekLayout.screenDayWidth(viewport)
        assertTrue(day > 0f)
        // 「第 7 列被裁在屏幕外」是这一批要修的毛病，再窄的屏也不许出现
        assertTrue(
            WeekLayout.SCREEN_TIME_AXIS_WIDTH + day * 7f + WeekLayout.TRAILING_GAP_WIDTH <=
                viewport + 0.01f
        )
        assertTrue(WeekLayout.isCompactDayColumn(day))
    }

    @Test
    fun `屏宽量不出来时给一个能画的宽度而不是零宽`() {
        assertEquals(WeekLayout.FALLBACK_DAY_COLUMN_WIDTH, WeekLayout.screenDayWidth(0f), 0.01f)
        assertEquals(WeekLayout.FALLBACK_DAY_COLUMN_WIDTH, WeekLayout.screenDayWidth(-100f), 0.01f)
        assertEquals(WeekLayout.FALLBACK_DAY_COLUMN_WIDTH, WeekLayout.screenDayWidth(Float.NaN), 0.01f)
        // 比细轴还窄（量都没法量）：算出来会是负数，同样退回那个能画的宽度
        assertEquals(WeekLayout.FALLBACK_DAY_COLUMN_WIDTH, WeekLayout.screenDayWidth(8f), 0.01f)
        // 宽得离谱的屏也不会算出零或负
        assertTrue(WeekLayout.screenDayWidth(4000f) > 0f)
    }

    @Test
    fun `宽屏上列宽跟着变宽而窄列标志只看阈值`() {
        assertTrue(WeekLayout.screenDayWidth(800f) > WeekLayout.screenDayWidth(400f))
        assertFalse(WeekLayout.isCompactDayColumn(WeekLayout.screenDayWidth(800f)))
        // 阈值本身算不窄，差一点点就算窄（边界写成断言，免得以后随手调阈值）
        assertFalse(WeekLayout.isCompactDayColumn(WeekLayout.COMPACT_DAY_COLUMN_WIDTH))
        assertTrue(WeekLayout.isCompactDayColumn(WeekLayout.COMPACT_DAY_COLUMN_WIDTH - 0.01f))
    }

    @Test
    fun `传了屏幕列宽时课块按它算左边与宽度`() {
        val cells = day(1, 1 to 2)
        val busy = WeekLayout.withCourse(cells)
        val (tops, _) = WeekLayout.rowTops(busy)
        val dayWidth = 51f
        val narrow = WeekLayout.place(cells, tops, emptyMap(), dayWidth = dayWidth).single()

        assertEquals(2f, narrow.left, 0.01f)
        assertEquals(dayWidth - 4f, narrow.width, 0.01f)
        // 不传列宽时仍按导出图那份常量算 —— 导出那条路一个像素都没变
        val exported = WeekLayout.place(cells, tops, emptyMap()).single()
        assertEquals(WeekLayout.DAY_COLUMN_WIDTH - 4f, exported.width, 0.01f)
    }

    @Test
    fun `瞎传的列宽退回导出图那份常量`() {
        val cells = day(1, 1 to 2)
        val (tops, _) = WeekLayout.rowTops(WeekLayout.withCourse(cells))
        for (bad in listOf(0f, -5f, Float.NaN)) {
            val p = WeekLayout.place(cells, tops, emptyMap(), dayWidth = bad).single()
            assertEquals(WeekLayout.DAY_COLUMN_WIDTH - 4f, p.width, 0.01f)
        }
    }

    @Test
    fun `并排的课块按屏幕列宽各占半宽`() {
        val cells = day(1, 1 to 2, 1 to 2)
        val (tops, _) = WeekLayout.rowTops(WeekLayout.withCourse(cells))
        val dayWidth = 48f
        val placed = WeekLayout.place(cells, tops, WeekLayout.shares(cells), dayWidth = dayWidth)
            .sortedBy { it.left }

        assertEquals(2, placed.size)
        assertEquals(dayWidth / 2f - 4f, placed[0].width, 0.01f)
        assertEquals(dayWidth / 2f + 2f, placed[1].left, 0.01f)
        assertTrue(placed[0].left + placed[0].width <= placed[1].left)
    }

    @Test
    fun `细轴表头只写周次数字而不重复写页名`() {
        assertEquals("12 周", WeekLayout.axisLabel(12))
        assertEquals("全", WeekLayout.axisLabel(0))
        assertEquals("全", WeekLayout.axisLabel(-3))
        // 完整说法仍然留给导出图（纸够宽），两处不许写反
        assertEquals("第 12 周", WeekLayout.weekLabel(12))
        assertEquals("本学期", WeekLayout.weekLabel(0))
    }

    // ------------------------------------- 节次时间轴（没课也要有，第 1 项）

    @Test
    fun `一节课都没有时节次轴仍然是十一行且每行都带起止时刻`() {
        val slots = TimeEngine.buildSlots(WeekLayout.MAX_PERIOD, rule)
        val rows = WeekLayout.axisRows(slots, busy = emptySet())

        // 「没课就什么都不画」是这一批要修的毛病：空周同样要 11 行，与有课时一模一样
        assertEquals(WeekLayout.MAX_PERIOD, rows.size)
        assertEquals(TimeEngine.PERIOD_COUNT, rows.size)
        assertEquals((1..WeekLayout.MAX_PERIOD).toList(), rows.map { it.period })
        for (r in rows) {
            assertTrue("第 ${r.period} 节没写时间", r.hasTime)
            // 第一行是节次，后两行是起 + 止：一行都不能少
            assertEquals("第 ${r.period} 节的字不止三行", 3, r.lines.size)
            assertTrue(r.startText.isNotBlank())
            assertTrue(r.endText.isNotBlank())
            assertFalse("空周里不该有任何一节被标成有课", r.busy)
        }
        // 具体时刻由 TimeEngine 的规则算（这一层不另算一套）
        assertEquals("08:30", rows[0].startText)
        assertEquals("09:15", rows[0].endText)
        assertEquals("21:20", rows[10].startText)
        assertEquals("22:05", rows[10].endText)

        // 画的那一层读的是同一份：bands 里节次行仍然是 11 条（课间行另算）
        val bands = WeekLayout.bands(emptySet(), WeekLayout.MAX_PERIOD, BreakPlan.gaps(rule))
        assertEquals(WeekLayout.MAX_PERIOD, bands.count { !it.isBreak })
        // 空周的行高与从前逐 dp 相同 —— 这一批没有动 IDLE_ROW_HEIGHT
        assertEquals(
            WeekLayout.MAX_PERIOD * WeekLayout.IDLE_ROW_HEIGHT,
            WeekLayout.rowTops(emptySet()).second,
            0.01f
        )
    }

    @Test
    fun `只有上午有课时下午与晚上的时间照样在`() {
        val cells = day(1, 1 to 2)
        val busy = WeekLayout.withCourse(cells)
        val rows = WeekLayout.axisRows(TimeEngine.buildSlots(WeekLayout.MAX_PERIOD, rule), busy)

        assertEquals(setOf(1, 2), busy)
        assertTrue(rows[0].busy)
        assertTrue(rows[1].busy)
        // 第 5 节（下午）与第 9 节（晚上）没课，但时刻一个都不少
        assertFalse(rows[4].busy)
        assertEquals("14:30", rows[4].startText)
        assertEquals("15:15", rows[4].endText)
        assertFalse(rows[8].busy)
        assertEquals("19:30", rows[8].startText)
        assertEquals("20:15", rows[8].endText)
        assertTrue(rows.all { it.hasTime })
    }

    @Test
    fun `时刻算不出来时宁可不写也不编一个时间`() {
        val rows = WeekLayout.axisRows(emptyMap(), busy = setOf(1))
        assertEquals(WeekLayout.MAX_PERIOD, rows.size)
        assertFalse(rows[0].hasTime)
        // 只剩节次那一行：不许留两个空行占位置
        assertEquals(listOf("1"), rows[0].lines)
    }

    // ------------------------------------- 今天那一列（只有正看着本周才标）

    private fun noon(y: Int, m: Int, d: Int) = java.util.Calendar.getInstance().apply {
        set(y, m - 1, d, 12, 0, 0)
    }

    @Test
    fun `正看着本周才标今天那一列`() {
        val wed = noon(2026, 10, 14)   // 2026-10-14 是星期三
        assertEquals(3, todayColumn(wed))
        assertEquals(3, todayColumnForWeek(7, 7, wed))
        // 翻到别的周、看全部周次、周次算不出来：一处都不标（0 是 WeekGrid 的约定）
        assertEquals(0, todayColumnForWeek(7, 20, wed))
        assertEquals(0, todayColumnForWeek(7, 0, wed))
        assertEquals(0, todayColumnForWeek(0, 0, wed))
        assertEquals(0, todayColumnForWeek(-1, 3, wed))
    }

    @Test
    fun `星期日算第七列`() {
        val sun = noon(2026, 10, 18)
        assertEquals(7, todayColumn(sun))
        assertEquals(7, todayColumnForWeek(7, 7, sun))
    }
}
