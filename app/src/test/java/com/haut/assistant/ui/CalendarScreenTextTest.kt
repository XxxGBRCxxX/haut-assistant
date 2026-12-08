package com.haut.assistant.ui

import com.haut.assistant.net.api.CalendarText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CalendarScreenText] 的逐条分支。
 *
 * 这里的日期全是写死的常量，**一条也不读系统时间**：不然每个月的 1 号、
 * 每年的最后一天都会有一条测试莫名其妙地红，而且「今天」到底是什么时候
 * 在测试里根本钉不住。
 *
 * 最要紧的一组断言是「没拉到」与「没有安排」**必须说成两句不同的话** ——
 * 那是这一页最容易犯、也最伤人的错：把「不知道」画成「今天没安排」，
 * 用户会以为自己没课。
 *
 * 测试名一律用反引号包起来写中文，**不写半角冒号与斜杠**。
 */
class CalendarScreenTextTest {

    private fun ev(id: String, name: String, start: String, end: String) =
        CalendarText.Event(id, name, start, end)

    /**
     * 把一行拼成界面上看到的那一整行。
     *
     * [CalendarScreenText.MonthRow] 是**两段式**的（`lead` = 行首那一截，
     * `body` = 其余；月份标题行的 `body` 是空的）。整行比对的断言一律走这里，
     * 一个字面量里不许自己再拼一次「 · 」—— 自己拼重了就会出现
     * 「2026 年 10 月 · 共 1 条事件 · 」这种尾随分隔符，而那个分隔符**只在测试里存在**。
     */
    private fun render(row: CalendarScreenText.MonthRow): String =
        if (row.body.isEmpty()) row.lead else row.lead + " · " + row.body

    /** 三条事件，**故意不按开始日期排**，用来钉住排序。 */
    private val three = listOf(
        ev("c", "运动会", "2026-11-02", "2026-11-04"),
        ev("a", "考试通道周", "2027-01-11", "2027-01-17"),
        ev("b", "国庆节", "2026-10-13", "2026-10-13")
    )

    // ------------------------------------------------------------ 抬头

    @Test
    fun `抬头写出日期与星期`() {
        assertEquals("今天是 2026-10-13 星期二", CalendarScreenText.header("2026-10-13"))
        assertEquals("今天是 2027-01-11 星期一", CalendarScreenText.header("2027-01-11"))
        assertEquals("今天是 2026-10-18 星期日", CalendarScreenText.header("2026-10-18"))
    }

    @Test
    fun `抬头认不出日期时如实说认不出`() {
        assertEquals(CalendarScreenText.DATE_UNKNOWN, CalendarScreenText.header(""))
        assertEquals(CalendarScreenText.DATE_UNKNOWN, CalendarScreenText.header("十月十三"))
        // 2 月 30 日这种不存在的日期也必须认不出，不许悄悄挪成 3 月 2 日
        assertEquals(CalendarScreenText.DATE_UNKNOWN, CalendarScreenText.header("2026-02-30"))
    }

    // ------------------------------------------------------------ 今天

    @Test
    fun `今天有安排时逐条写出名称与起止`() {
        val lines = CalendarScreenText.todayLines(three, "2026-10-13", loaded = true)
        assertEquals(listOf("国庆节 · 2026-10-13 · 共 1 天"), lines)
    }

    @Test
    fun `起止同一天的行不写至`() {
        val lines = CalendarScreenText.todayLines(three, "2026-10-13", loaded = true)
        assertFalse(lines[0].contains("至"))
    }

    @Test
    fun `今天命中跨天事件时写出起止与共几天`() {
        val lines = CalendarScreenText.todayLines(three, "2026-11-03", loaded = true)
        assertEquals(listOf("运动会 · 2026-11-02 至 2026-11-04 · 共 3 天"), lines)
    }

    @Test
    fun `今天命中两条时各写一行`() {
        val both = listOf(
            ev("a", "考试通道周", "2027-01-11", "2027-01-17"),
            ev("b", "补考", "2027-01-13", "2027-01-13")
        )
        val lines = CalendarScreenText.todayLines(both, "2027-01-13", loaded = true)
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("考试通道周"))
        assertTrue(lines[1].startsWith("补考"))
    }

    @Test
    fun `今天真的没有安排时如实说没有`() {
        val lines = CalendarScreenText.todayLines(three, "2026-10-14", loaded = true)
        assertEquals(listOf(CalendarScreenText.NO_TODAY), lines)
    }

    @Test
    fun `拉到了但一条事件都没有时今天说没有安排`() {
        val lines = CalendarScreenText.todayLines(emptyList(), "2026-10-13", loaded = true)
        assertEquals(listOf(CalendarScreenText.NO_TODAY), lines)
    }

    @Test
    fun `校历没拉到时不许说今天没有安排`() {
        val lines = CalendarScreenText.todayLines(three, "2026-10-14", loaded = false)
        assertEquals(listOf(CalendarScreenText.NOT_LOADED_TODAY), lines)
        assertFalse(lines.contains(CalendarScreenText.NO_TODAY))
    }

    @Test
    fun `今天这个日期认不出时不谎报没有安排`() {
        val lines = CalendarScreenText.todayLines(three, "昨天", loaded = true)
        assertEquals(listOf(CalendarScreenText.TODAY_DATE_UNKNOWN), lines)
        assertFalse(lines.contains(CalendarScreenText.NO_TODAY))
    }

    // ------------------------------------------------------------ 一段区间

    @Test
    fun `区间内的事件按开始日期排序`() {
        val lines = CalendarScreenText.weekLines(three, "2026-10-01", "2027-02-01", loaded = true)
        assertEquals(3, lines.size)
        assertEquals("国庆节 · 2026-10-13 · 共 1 天", lines[0])
        assertEquals("运动会 · 2026-11-02 至 2026-11-04 · 共 3 天", lines[1])
        assertEquals("考试通道周 · 2027-01-11 至 2027-01-17 · 共 7 天", lines[2])
    }

    @Test
    fun `区间两端都含在内`() {
        // 区间正好卡住事件的第一天与最后一天，两端都该算命中
        val lines = CalendarScreenText.weekLines(three, "2026-11-02", "2026-11-04", loaded = true)
        assertEquals(listOf("运动会 · 2026-11-02 至 2026-11-04 · 共 3 天"), lines)
    }

    @Test
    fun `跨月又跨年的区间照样算得出`() {
        val lines = CalendarScreenText.weekLines(three, "2026-12-31", "2027-01-12", loaded = true)
        assertEquals(listOf("考试通道周 · 2027-01-11 至 2027-01-17 · 共 7 天"), lines)
    }

    @Test
    fun `区间为空时如实说没有安排`() {
        val lines = CalendarScreenText.weekLines(three, "2026-12-01", "2026-12-31", loaded = true)
        assertEquals(listOf(CalendarScreenText.NO_RANGE), lines)
    }

    @Test
    fun `校历没拉到时区间也不许说没有安排`() {
        val lines = CalendarScreenText.weekLines(three, "2026-12-01", "2026-12-31", loaded = false)
        assertEquals(listOf(CalendarScreenText.NOT_LOADED_RANGE), lines)
        assertFalse(lines.contains(CalendarScreenText.NO_RANGE))
    }

    @Test
    fun `区间日期认不出或前后颠倒时都不谎报`() {
        val a = CalendarScreenText.weekLines(three, "", "2026-12-31", loaded = true)
        assertEquals(listOf(CalendarScreenText.RANGE_UNKNOWN), a)
        val b = CalendarScreenText.weekLines(three, "2026-12-31", "2026-12-01", loaded = true)
        assertEquals(listOf(CalendarScreenText.RANGE_UNKNOWN), b)
        val c = CalendarScreenText.weekLines(three, "2026-12-31", "下个月", loaded = true)
        assertEquals(listOf(CalendarScreenText.RANGE_UNKNOWN), c)
    }

    @Test
    fun `接下来几天的标题带上区间`() {
        assertEquals(
            "接下来 7 天（2026-10-14 至 2026-10-20）",
            CalendarScreenText.rangeTitle(7, "2026-10-14", "2026-10-20")
        )
        // 区间算不出来时只留前半句，不写一对空日期
        assertEquals("接下来 7 天", CalendarScreenText.rangeTitle(7, "", ""))
        assertEquals("接下来", CalendarScreenText.rangeTitle(0, "", ""))
    }

    @Test
    fun `日期往后推几天能跨月跨年`() {
        assertEquals("2026-10-14", CalendarScreenText.addDays("2026-10-13", 1))
        assertEquals("2026-11-01", CalendarScreenText.addDays("2026-10-31", 1))
        assertEquals("2027-01-01", CalendarScreenText.addDays("2026-12-31", 1))
        assertEquals("2026-10-20", CalendarScreenText.addDays("2026-10-13", CalendarScreenText.WEEK_DAYS))
        assertEquals("2026-10-13", CalendarScreenText.addDays("2026-10-13", 0))
    }

    @Test
    fun `日期推不出来时回空串而不是编一个日期`() {
        assertEquals("", CalendarScreenText.addDays("", 1))
        assertEquals("", CalendarScreenText.addDays("明天", 1))
        assertEquals("", CalendarScreenText.addDays("2026-02-30", 1))
    }

    // ------------------------------------------------------------ 行里认不出来的日期

    @Test
    fun `天数认不出的行不写共几天`() {
        val weird = listOf(ev("a", "调休", "2026-10-13 上午", "2026-10-31"))
        val lines = CalendarScreenText.weekLines(weird, "2026-10-01", "2026-10-31", loaded = true)
        assertEquals(
            listOf("调休 · 2026-10-13 上午 至 2026-10-31 · " + CalendarScreenText.DAYS_UNKNOWN),
            lines
        )
    }

    @Test
    fun `起止写不出来时那一行如实说日期认不出`() {
        val weird = listOf(ev("a", "没有起始日期", "", "2026-10-31"))
        val lines = CalendarScreenText.weekLines(weird, "2026-10-01", "2026-10-31", loaded = true)
        assertEquals(listOf("没有起始日期 · " + CalendarScreenText.DATE_UNKNOWN), lines)
    }

    @Test
    fun `事件没有名字时用占位而不是空白`() {
        val weird = listOf(ev("a", "", "2026-10-31", "2026-10-31"))
        val lines = CalendarScreenText.weekLines(weird, "2026-10-01", "2026-10-31", loaded = true)
        assertEquals(
            listOf(CalendarScreenText.NAME_UNKNOWN + " · 2026-10-31 · 共 1 天"),
            lines
        )
    }

    // ------------------------------------------------------------ 总览

    @Test
    fun `没拉到校历时总览不报条数`() {
        val line = CalendarScreenText.overviewLine(emptyList(), loaded = false)
        assertEquals(CalendarScreenText.NOT_LOADED_ALL, line)
        // 一个字都不许让人以为「这次有 0 条」
        assertFalse(line.contains("0"))
    }

    @Test
    fun `拉到但一条都没有时总览如实说一条也没有`() {
        assertEquals(
            CalendarScreenText.NO_EVENT_AT_ALL,
            CalendarScreenText.overviewLine(emptyList(), loaded = true)
        )
    }

    @Test
    fun `总览写出一共几条与覆盖到哪一天`() {
        val line = CalendarScreenText.overviewLine(three, loaded = true)
        assertTrue(line.contains("一共 3 条事件"))
        assertTrue(line.contains("2026-10-13"))
        assertTrue(line.contains("2027-01-17"))
    }

    @Test
    fun `名称重复时总览补一句几种名称`() {
        val dup = listOf(
            ev("a", "考试通道周", "2027-01-11", "2027-01-17"),
            ev("b", "考试通道周", "2027-06-21", "2027-06-25")
        )
        val line = CalendarScreenText.overviewLine(dup, loaded = true)
        assertTrue(line.contains("一共 2 条事件"))
        assertTrue(line.contains("1 种名称"))
        assertEquals(1, CalendarText.distinctNames(dup).size)
    }

    @Test
    fun `日期都认不出时总览不编一个覆盖范围`() {
        val bad = listOf(
            ev("a", "手工加的", "", ""),
            ev("b", "另一个", "2027-1-1", "")
        )
        val line = CalendarScreenText.overviewLine(bad, loaded = true)
        assertTrue(line.contains("一共 2 条事件"))
        assertTrue(line.contains("日期"))
        assertFalse(line.contains(" 从 "))
    }

    // ------------------------------------------------------------ 全部事件（按月）

    @Test
    fun `按月分组写出月份标题与事件行`() {
        val rows = CalendarScreenText.monthRows(three, loaded = true)
        assertEquals(
            listOf(
                "2026 年 10 月 · 共 1 条事件",
                "2026-10-13 · 国庆节 · 2026-10-13 · 共 1 天",
                "2026 年 11 月 · 共 1 条事件",
                "2026-11-02 · 运动会 · 2026-11-02 至 2026-11-04 · 共 3 天",
                "2027 年 1 月 · 共 1 条事件",
                "2027-01-11 · 考试通道周 · 2027-01-11 至 2027-01-17 · 共 7 天"
            ),
            rows.map { render(it) }
        )
    }

    @Test
    fun `月份标题行只有标题没有正文`() {
        val rows = CalendarScreenText.monthRows(three, loaded = true)
        assertTrue(rows[0].body.isEmpty())
        assertTrue(rows[2].body.isEmpty())
        assertTrue(rows[4].body.isEmpty())
    }

    @Test
    fun `同日历里的两个年份不会并成一个月`() {
        val two = listOf(
            ev("a", "今年一月", "2026-01-05", "2026-01-09"),
            ev("b", "明年一月", "2027-01-05", "2027-01-09")
        )
        val rows = CalendarScreenText.monthRows(two, loaded = true)
        assertEquals("2026 年 1 月 · 共 1 条事件", render(rows[0]))
        assertEquals("2027 年 1 月 · 共 1 条事件", render(rows[2]))
    }

    @Test
    fun `跨月的事件补一句延续到哪个月`() {
        val e = listOf(ev("a", "期末考试周", "2027-01-28", "2027-02-03"))
        val rows = CalendarScreenText.monthRows(e, loaded = true)
        assertEquals("2027 年 1 月 · 共 1 条事件", rows[0].lead)
        assertEquals(
            "2027-01-28 · 期末考试周 · 2027-01-28 至 2027-02-03 · 共 7 天 · 并延续到 2027 年 2 月",
            render(rows[1])
        )
        // 这条只在开始那一个月里出现一次，不许在 2 月那块再出现一遍
        assertEquals(2, rows.size)
        assertEquals("2027 年 2 月", CalendarScreenText.monthNameOf("2027-02"))
    }

    @Test
    fun `不跨月的事件不写延续那句话`() {
        val e = listOf(ev("a", "考试周", "2027-01-11", "2027-01-17"))
        val rows = CalendarScreenText.monthRows(e, loaded = true)
        assertFalse(rows[1].body.contains("延续"))
    }

    @Test
    fun `同一天好几条时每条都说清还有几条`() {
        // 月内排序是「开始日期 -> 结束日期 -> 名称」（CalendarText.monthGroups 里定的），
        // 同一天的两条按名称排：乙（U+4E59）在甲（U+7532）前面，所以先出现的是乙。
        val two = listOf(
            ev("a", "甲考试", "2026-10-13", "2026-10-13"),
            ev("b", "乙考试", "2026-10-13", "2026-10-13")
        )
        val rows = CalendarScreenText.monthRows(two, loaded = true)
        assertEquals("2026 年 10 月 · 共 2 条事件", render(rows[0]))
        // 两段式：日期在 lead 上，说明段在 body 上；这里按两段分别钉住
        assertEquals("2026-10-13", rows[1].lead)
        assertEquals("乙考试 · 2026-10-13 · 共 1 天 · 同一天还有 1 条", rows[1].body)
        assertEquals("2026-10-13", rows[2].lead)
        assertEquals("甲考试 · 2026-10-13 · 共 1 天 · 同一天还有 1 条", rows[2].body)
    }

    @Test
    fun `只有一条时不写同一天还有`() {
        val one = listOf(ev("a", "独苗", "2026-10-13", "2026-10-13"))
        val rows = CalendarScreenText.monthRows(one, loaded = true)
        assertFalse(rows[1].body.contains("同一天"))
    }

    @Test
    fun `教务给了地点与备注就照写`() {
        val e = listOf(
            CalendarText.Event("a", "答辩", "2026-06-01", "2026-06-01", "三号楼302", "带学生证")
        )
        val rows = CalendarScreenText.monthRows(e, loaded = true)
        // 两段式：日期在 lead 上，名称 / 起止 / 地点 / 备注都在 body 上
        assertEquals("2026-06-01", rows[1].lead)
        assertEquals(
            "答辩 · 2026-06-01 · 共 1 天 · 地点：三号楼302 · 备注：带学生证",
            rows[1].body
        )
    }

    @Test
    fun `教务没给地点与备注时一个字都不编`() {
        val e = listOf(CalendarText.Event("a", "答辩", "2026-06-01", "2026-06-01"))
        val rows = CalendarScreenText.monthRows(e, loaded = true)
        assertEquals("答辩 · 2026-06-01 · 共 1 天", rows[1].body)
        assertFalse(rows[1].body.contains(CalendarScreenText.PLACE_PREFIX))
        assertFalse(rows[1].body.contains(CalendarScreenText.NOTE_PREFIX))
    }

    @Test
    fun `日期认不出来的事件单独一节不许丢`() {
        val weird = listOf(
            ev("a", "正常", "2026-10-01", "2026-10-01"),
            ev("b", "没日期", "", ""),
            ev("c", "乱码日期", "2026-13-45", "2026-13-50")
        )
        val rows = CalendarScreenText.monthRows(weird, loaded = true)
        assertEquals("2026 年 10 月 · 共 1 条事件", render(rows[0]))
        assertEquals("2026-10-01 · 正常 · 2026-10-01 · 共 1 天", render(rows[1]))
        // 日期认不出来的两条进不了任何月份，单独一节；一节里按名称排：乱、没
        assertEquals(CalendarScreenText.DATE_UNKNOWN_SECTION, rows[2].lead)
        assertTrue(rows[2].body.isEmpty())
        assertEquals("乱码日期 · " + CalendarScreenText.DATE_UNKNOWN +
            "（教务写的是 2026-13-45 至 2026-13-50）", render(rows[3]))
        assertEquals("没日期 · " + CalendarScreenText.DATE_UNKNOWN +
            "（教务没写日期）", render(rows[4]))
        assertEquals(5, rows.size)
    }

    @Test
    fun `拉到了却一条事件都没有时说清是一条也没有`() {
        val rows = CalendarScreenText.monthRows(emptyList(), loaded = true)
        assertEquals(listOf(CalendarScreenText.NO_EVENT_AT_ALL), rows.map { it.body })
    }

    @Test
    fun `校历没拉到时按月那一块只说没拉到`() {
        val rows = CalendarScreenText.monthRows(three, loaded = false)
        assertEquals(1, rows.size)
        assertEquals(CalendarScreenText.NOT_LOADED_ALL_EVENTS, rows[0].lead)
        // 「没拉到」与「一条也没有」是两句不同的话，这里绝不能落到后者
        assertFalse(rows[0].body.contains("一条事件也没有"))
    }

    @Test
    fun `月份标题认不出键时不编一个月份`() {
        assertEquals("2026 年 1 月 · 共 1 条事件", CalendarScreenText.monthTitle("2026-01", 1))
        assertEquals("一条也没有的月 · " + CalendarScreenText.MONTH_EMPTY, CalendarScreenText.monthTitle("一条也没有的月", 0))
        assertEquals("乱写的键 · 共 2 条事件", CalendarScreenText.monthTitle("乱写的键", 2))
    }

    @Test
    fun `月份名一律带上年份`() {
        assertEquals("2026 年 1 月", CalendarScreenText.monthNameOf("2026-01"))
        assertEquals("2025 年 12 月", CalendarScreenText.monthNameOf("2025-12"))
        assertEquals(null, CalendarScreenText.monthNameOf("2026-13"))
        assertEquals(null, CalendarScreenText.monthNameOf("2026-1"))
        assertEquals(null, CalendarScreenText.monthNameOf(""))
    }

    @Test
    fun `事件行的日期写成完整年月日`() {
        assertEquals("2026-10-13", CalendarScreenText.eventLead(three[2]))
        assertEquals(CalendarScreenText.DATE_UNKNOWN, CalendarScreenText.eventLead(ev("a", "没日期", "", "")))
    }

    // ------------------------------------------------------------ 本机缓存用的编码

    @Test
    fun `编码再解析能还原出同样的事件`() {
        val text = CalendarScreenText.encode(three)
        assertEquals(three.sortedBy { it.start }, CalendarScreenText.parseEncoded(text))
    }

    @Test
    fun `编码会丢掉会读歪的整条事件`() {
        val bad = listOf(
            ev("a", "正常事件", "2026-10-13", "2026-10-13"),
            ev("b", "带'引号", "2026-10-14", "2026-10-14"),
            ev("c", "带!one!分隔符", "2026-10-15", "2026-10-15"),
            ev("d", "带双引号\"的", "2026-10-16", "2026-10-16"),
            ev("e", "带尖括号<的>", "2026-10-17", "2026-10-17")
        )
        val back = CalendarScreenText.parseEncoded(CalendarScreenText.encode(bad))
        assertEquals(listOf("正常事件"), back.map { it.name })
    }

    @Test
    fun `一条事件都没有时编码是空串读回来还是空列表`() {
        assertEquals("", CalendarScreenText.encode(emptyList()))
        assertTrue(CalendarScreenText.parseEncoded("").isEmpty())
    }

    // ------------------------------------------------------------ 到底拉没拉到

    @Test
    fun `两种引号写法的 rcStr 都认得`() {
        assertTrue(CalendarScreenText.hasCalendar("<input id='rcStr' value='a!one!b'>"))
        assertTrue(CalendarScreenText.hasCalendar("<input id=\"rcStr\" value=\"x\">"))
        assertTrue(CalendarScreenText.hasCalendar("<INPUT ID='rcStr' VALUE=''>"))
    }

    @Test
    fun `没有 rcStr 或正文为空都算没拉到`() {
        assertFalse(CalendarScreenText.hasCalendar(""))
        assertFalse(CalendarScreenText.hasCalendar("<html><body>请先登录</body></html>"))
        assertFalse(CalendarScreenText.hasCalendar("rcStrNoId"))
        assertFalse(CalendarScreenText.hasCalendar("{\"message\":\"服务器开小差了\"}"))
    }
}
