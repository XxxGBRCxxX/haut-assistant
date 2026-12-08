package com.haut.assistant.widget

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 小组件判定逻辑的单测。
 *
 * 全部用「当天 0 点起的分钟数」直接构造场景，所以不依赖当前时间，任何机器上跑都一样。
 * 参考基准（默认 TimeRule：上午 08:30 起、下午 14:30 起、晚上 19:30 起，单节 45 分钟，
 * 连堂课间 5 分钟、第 2-3 与第 6-7 节之间 20 分钟大课间、第 10-11 节之间 15 分钟）：
 *   第 1-2 节 = 08:30 到 10:05（510 到 605）
 *   第 3-4 节 = 10:25 到 12:00（625 到 720）—— 每一节的时间是固定的，与前面有没有课无关
 */
class WidgetPlanTest {

    private val rule = TimeEngine.TimeRule()

    private fun sec(day: Int, from: Int, to: Int, weeks: String = "1-16", room: String = "B203") =
        CourseSection(day = day, startPeriod = from, endPeriod = to, weeks = weeks, room = room)

    private fun course(
        id: Long,
        name: String = "高等数学",
        sections: List<CourseSection>,
        override: TimeEngine.CourseOverride = TimeEngine.CourseOverride()
    ) = Course(id = id, accountId = 1L, name = name, sections = sections, override = override)

    /** 一天只有一门第 1-2 节的课。 */
    private fun single(name: String = "高等数学", room: String = "B203") =
        listOf(course(1L, name = name, sections = listOf(sec(day = 1, from = 1, to = 2, room = room))))

    /** 一天两门：第 1-2 节 + 第 3-4 节（后者固定在 10:25 起）。 */
    private fun two() = listOf(
        course(1L, name = "高等数学", sections = listOf(sec(day = 1, from = 1, to = 2, room = "B203"))),
        course(2L, name = "大学物理", sections = listOf(sec(day = 1, from = 3, to = 4, room = "C305")))
    )

    private fun asInClass(showing: WidgetPlan.Showing): WidgetPlan.Showing.InClass {
        assertTrue("期望正在上课，实际是 " + showing, showing is WidgetPlan.Showing.InClass)
        return showing as WidgetPlan.Showing.InClass
    }

    private fun asBeforeClass(showing: WidgetPlan.Showing): WidgetPlan.Showing.BeforeClass {
        assertTrue("期望下一节课，实际是 " + showing, showing is WidgetPlan.Showing.BeforeClass)
        return showing as WidgetPlan.Showing.BeforeClass
    }

    private fun asAllDone(showing: WidgetPlan.Showing): WidgetPlan.Showing.AllDone {
        assertTrue("期望今日课已全部上完，实际是 " + showing, showing is WidgetPlan.Showing.AllDone)
        return showing as WidgetPlan.Showing.AllDone
    }

    private fun asNoCourse(showing: WidgetPlan.Showing): WidgetPlan.Showing.NoCourse {
        assertTrue("期望没有内容可显示，实际是 " + showing, showing is WidgetPlan.Showing.NoCourse)
        return showing as WidgetPlan.Showing.NoCourse
    }

    // ------------------------------------------------------------ 三种拿不到要说清是哪一种

    @Test
    fun `课表是空的时候说的是还没拉到而不是今天没课`() {
        val showing = WidgetPlan.compute(emptyList(), 1, 1, 600, rule)
        assertEquals(WidgetPlan.REASON_EMPTY_TIMETABLE, asNoCourse(showing).reason)
        assertEquals("还没拉到课表，去 App 里刷新一次就有了", asNoCourse(showing).reason)
    }

    @Test
    fun `有课但今天没排才说今天没有课`() {
        val courses = listOf(course(1L, sections = listOf(sec(day = 2, from = 1, to = 2))))
        val showing = WidgetPlan.compute(courses, 1, 1, 600, rule)
        assertEquals(WidgetPlan.REASON_NO_CLASS_TODAY, asNoCourse(showing).reason)
        assertEquals("今天没有课", asNoCourse(showing).reason)
    }

    @Test
    fun `拉不到课表和今天没课不是同一句话`() {
        assertNotEquals(WidgetPlan.REASON_EMPTY_TIMETABLE, WidgetPlan.REASON_NO_CLASS_TODAY)
        assertNotEquals(WidgetPlan.notLoggedIn(), WidgetPlan.loadFailed())
    }

    @Test
    fun `没登录有它自己的一句话`() {
        val showing = WidgetPlan.notLoggedIn()
        assertEquals(WidgetPlan.REASON_NOT_LOGGED_IN, asNoCourse(showing).reason)
        assertNotEquals(WidgetPlan.REASON_NO_CLASS_TODAY, asNoCourse(showing).reason)
    }

    @Test
    fun `课表读不出来有它自己的一句话`() {
        val showing = WidgetPlan.loadFailed()
        assertEquals(WidgetPlan.REASON_LOAD_FAILED, asNoCourse(showing).reason)
        assertNotEquals(WidgetPlan.REASON_NO_CLASS_TODAY, asNoCourse(showing).reason)
    }

    @Test
    fun `时间规则坏了就说规则坏了而不是今天没课`() {
        val broken = TimeEngine.TimeRule(baseMorning = "上午八点半")
        assertFalse(broken.sane)
        val showing = WidgetPlan.compute(single(), 1, 1, 600, broken)
        assertEquals(WidgetPlan.REASON_TIME_RULE_BAD, asNoCourse(showing).reason)
        assertNotEquals(WidgetPlan.REASON_NO_CLASS_TODAY, asNoCourse(showing).reason)
    }

    @Test
    fun `今天本来就没课时仍然说今天没课`() {
        val broken = TimeEngine.TimeRule(baseMorning = "上午八点半")
        val courses = listOf(course(1L, sections = listOf(sec(day = 3, from = 1, to = 2))))
        val showing = WidgetPlan.compute(courses, 1, 1, 600, broken)
        assertEquals(WidgetPlan.REASON_NO_CLASS_TODAY, asNoCourse(showing).reason)
    }

    @Test
    fun `默认时间规则本身是合法的`() {
        assertTrue(rule.sane)
    }

    // ------------------------------------------------------------ 周次过滤

    @Test
    fun `周次为 0 表示不按周次过滤所有分段都算`() {
        val courses = listOf(course(1L, sections = listOf(sec(day = 1, from = 1, to = 2, weeks = "1-8"))))
        val showing = WidgetPlan.compute(courses, 0, 1, 0, rule)
        assertEquals("高等数学", asBeforeClass(showing).name)
    }

    @Test
    fun `周次对不上的课不算今天有课`() {
        val courses = listOf(course(1L, sections = listOf(sec(day = 1, from = 1, to = 2, weeks = "1-8"))))
        val showing = WidgetPlan.compute(courses, 10, 1, 0, rule)
        assertEquals(WidgetPlan.REASON_NO_CLASS_TODAY, asNoCourse(showing).reason)
    }

    @Test
    fun `周次在区间里的课照常算`() {
        val courses = listOf(course(1L, sections = listOf(sec(day = 1, from = 1, to = 2, weeks = "1-8,10-16"))))
        val showing = WidgetPlan.compute(courses, 5, 1, 0, rule)
        assertEquals("高等数学", asBeforeClass(showing).name)
    }

    @Test
    fun `周次是空串时按每周都上处理`() {
        val courses = listOf(course(1L, sections = listOf(sec(day = 1, from = 1, to = 2, weeks = ""))))
        val showing = WidgetPlan.compute(courses, 10, 1, 0, rule)
        assertEquals("高等数学", asBeforeClass(showing).name)
    }

    @Test
    fun `星期对不上的分段不算`() {
        val courses = listOf(course(1L, sections = listOf(sec(day = 4, from = 1, to = 2))))
        val showing = WidgetPlan.compute(courses, 1, 1, 0, rule)
        assertEquals(WidgetPlan.REASON_NO_CLASS_TODAY, asNoCourse(showing).reason)
    }

    @Test
    fun `一门课有多段时只算今天那一段`() {
        val courses = listOf(
            course(
                1L,
                sections = listOf(
                    sec(day = 3, from = 1, to = 2, room = "周三教室"),
                    sec(day = 1, from = 5, to = 6, room = "周一教室")
                )
            )
        )
        val showing = WidgetPlan.compute(courses, 1, 1, 0, rule)
        assertEquals("周一教室", asBeforeClass(showing).room)
    }

    // ------------------------------------------------------------ 正在上课 / 下一节课 / 全部上完

    @Test
    fun `正好到上课时间就算正在上课`() {
        val inClass = asInClass(WidgetPlan.compute(single(), 1, 1, 510, rule))
        assertEquals("高等数学", inClass.name)
        assertEquals("B203", inClass.room)
        assertEquals("10:05", inClass.endText)
        assertEquals("还有 1 小时 35 分钟", inClass.remainText)
    }

    @Test
    fun `上课中段给的是距离下课的时间`() {
        val inClass = asInClass(WidgetPlan.compute(single(), 1, 1, 590, rule))
        assertEquals("10:05", inClass.endText)
        assertEquals("还有 15 分钟", inClass.remainText)
    }

    @Test
    fun `正好到下课时间就不再算正在上课`() {
        val showing = WidgetPlan.compute(single(), 1, 1, 605, rule)
        assertEquals("今日课已全部上完", asAllDone(showing).title)
    }

    @Test
    fun `还没上课时显示下一节课的开始时间`() {
        val before = asBeforeClass(WidgetPlan.compute(single(), 1, 1, 0, rule))
        assertEquals("高等数学", before.name)
        assertEquals("B203", before.room)
        assertEquals("08:30", before.startText)
        assertEquals("还有 8 小时 30 分钟", before.remainText)
    }

    @Test
    fun `下一节课取最早开始的那一个`() {
        val courses = listOf(
            course(1L, name = "下午的课", sections = listOf(sec(day = 1, from = 5, to = 6))),
            course(2L, name = "早上的课", sections = listOf(sec(day = 1, from = 1, to = 2)))
        )
        val before = asBeforeClass(WidgetPlan.compute(courses, 1, 1, 0, rule))
        assertEquals("早上的课", before.name)
        assertEquals("08:30", before.startText)
    }

    @Test
    fun `今天有课但全部结束时说今日课已全部上完`() {
        val showing = WidgetPlan.compute(two(), 1, 1, 1300, rule)
        assertEquals(WidgetPlan.ALL_DONE_TITLE, asAllDone(showing).title)
        assertEquals("今日课已全部上完", asAllDone(showing).title)
    }

    @Test
    fun `同一天的第二门课按自己的节次起算`() {
        // 第 3 节的自然起点就是 10:25（第 2→3 节之间有 20 分钟大课间），不看前一门几点下课
        val before = asBeforeClass(WidgetPlan.compute(two(), 1, 1, 620, rule))
        assertEquals("大学物理", before.name)
        assertEquals("10:25", before.startText)
        assertEquals("还有 5 分钟", before.remainText)
    }

    @Test
    fun `前一门只占第 1 节时第 2 节也不会被推后`() {
        val courses = listOf(
            course(1L, name = "大学英语（一）", sections = listOf(sec(day = 1, from = 1, to = 1))),
            course(2L, name = "高等数学B（一）", sections = listOf(sec(day = 1, from = 2, to = 2)))
        )
        // 09:16：第 1 节 09:15 已下课，第 2 节固定在 09:20 上，不是「09:15 + 20 分钟 = 09:35」
        val before = asBeforeClass(WidgetPlan.compute(courses, 1, 1, 556, rule))
        assertEquals("高等数学B（一）", before.name)
        assertEquals("09:20", before.startText)
        assertEquals("还有 4 分钟", before.remainText)
    }

    @Test
    fun `数据脏导致两段重叠时取最先开始的那一个`() {
        val courses = listOf(
            course(1L, name = "甲课", sections = listOf(sec(day = 1, from = 1, to = 2, room = "甲教室"))),
            course(
                2L,
                name = "乙课",
                sections = listOf(sec(day = 1, from = 3, to = 4, room = "乙教室")),
                override = TimeEngine.CourseOverride(startTime = "09:00")
            )
        )
        val inClass = asInClass(WidgetPlan.compute(courses, 1, 1, 560, rule))
        assertEquals("甲课", inClass.name)
        assertEquals("甲教室", inClass.room)
        assertEquals("10:05", inClass.endText)
    }

    @Test
    fun `课程自己的自定义时间说话算数`() {
        val courses = listOf(
            course(
                1L,
                sections = listOf(sec(day = 1, from = 1, to = 2)),
                override = TimeEngine.CourseOverride(startTime = "07:00")
            )
        )
        val inClass = asInClass(WidgetPlan.compute(courses, 1, 1, 430, rule))
        assertEquals("08:35", inClass.endText)
    }

    // ------------------------------------------------------------ 文字

    @Test
    fun `课名是空的时候回落到未命名课程`() {
        val inClass = asInClass(WidgetPlan.compute(single(name = "   "), 1, 1, 590, rule))
        assertEquals("未命名课程", inClass.name)
        assertEquals(WidgetPlan.NAME_FALLBACK, inClass.name)
    }

    @Test
    fun `教室拿不到时给空串不给假教室`() {
        val inClass = asInClass(WidgetPlan.compute(single(room = ""), 1, 1, 590, rule))
        assertEquals("", inClass.room)
    }

    @Test
    fun `教室可以由调用方换成别处的来源`() {
        val showing = WidgetPlan.compute(single(), 1, 1, 510, rule) { "西区 3 号楼" }
        assertEquals("西区 3 号楼", asInClass(showing).room)
    }

    @Test
    fun `剩余时间在 0 和负数时说不到 1 分钟`() {
        assertEquals("不到 1 分钟", WidgetPlan.remainText(0))
        assertEquals("不到 1 分钟", WidgetPlan.remainText(-5))
        assertFalse(WidgetPlan.remainText(-5).contains("-"))
    }

    @Test
    fun `剩余时间的分钟与小时写法`() {
        assertEquals("还有 1 分钟", WidgetPlan.remainText(1))
        assertEquals("还有 25 分钟", WidgetPlan.remainText(25))
        assertEquals("还有 59 分钟", WidgetPlan.remainText(59))
    }

    @Test
    fun `剩余时间整小时不带零分钟`() {
        assertEquals("还有 1 小时", WidgetPlan.remainText(60))
        assertEquals("还有 2 小时", WidgetPlan.remainText(120))
    }

    @Test
    fun `剩余时间超过一小时带分钟`() {
        assertEquals("还有 1 小时 5 分钟", WidgetPlan.remainText(65))
        assertEquals("还有 1 小时 1 分钟", WidgetPlan.remainText(61))
        assertEquals("还有 1 小时 59 分钟", WidgetPlan.remainText(119))
    }

    // ------------------------------------------------------------ 布局选择

    @Test
    fun `2x2 挑小布局`() {
        assertEquals(WidgetPlan.LAYOUT_SMALL, WidgetPlan.layoutFor(110, 110))
    }

    @Test
    fun `4x2 挑中布局`() {
        assertEquals(WidgetPlan.LAYOUT_MEDIUM, WidgetPlan.layoutFor(250, 110))
        assertEquals(WidgetPlan.LAYOUT_MEDIUM, WidgetPlan.layoutFor(180, 110))
    }

    @Test
    fun `4x4 挑大布局`() {
        assertEquals(WidgetPlan.LAYOUT_LARGE, WidgetPlan.layoutFor(250, 250))
        assertEquals(WidgetPlan.LAYOUT_LARGE, WidgetPlan.layoutFor(180, 180))
    }

    @Test
    fun `又窄又高还是挑小布局`() {
        assertEquals(WidgetPlan.LAYOUT_SMALL, WidgetPlan.layoutFor(110, 250))
        assertEquals(WidgetPlan.LAYOUT_SMALL, WidgetPlan.layoutFor(179, 400))
    }

    @Test
    fun `一列宽的窄卡挑窄布局`() {
        // 一列 = 40dp（Android 的换算是 70 * N - 30）；比两列还窄才落到 1x2 那张兜底布局。
        assertEquals(WidgetPlan.LAYOUT_NARROW, WidgetPlan.nowLayoutFor(40, 110))
        assertEquals(WidgetPlan.LAYOUT_NARROW, WidgetPlan.nowLayoutFor(70, 110))
        assertEquals(WidgetPlan.LAYOUT_NARROW, WidgetPlan.nowLayoutFor(109, 110))
    }

    @Test
    fun `今日课程卡缩回两列是 2x2 拉到四列是 4x2`() {
        // 两列 = 110dp → 2x2 那张；四列 = 250dp → 4x2 那张（多出教室、上课时刻与下一节）。
        assertEquals(WidgetPlan.LAYOUT_SMALL, WidgetPlan.nowLayoutFor(110, 110))
        assertEquals(WidgetPlan.LAYOUT_MEDIUM, WidgetPlan.nowLayoutFor(250, 110))
        assertEquals(WidgetPlan.LAYOUT_MEDIUM, WidgetPlan.nowLayoutFor(300, 110))
    }

    @Test
    fun `今日课程卡拉到 4x4 就换大布局`() {
        assertEquals(WidgetPlan.LAYOUT_LARGE, WidgetPlan.nowLayoutFor(250, 250))
    }

    @Test
    fun `拿不到尺寸时按最窄算`() {
        // 取不到 appWidgetOptions 的机型上组件不该撑成宽卡：宁可按 1x2 渲染，也不要出错。
        assertEquals(WidgetPlan.LAYOUT_NARROW, WidgetPlan.nowLayoutFor(0, 0))
    }

    // ------------------------------------------------------------ 下一节那一行

    @Test
    fun `正在上课时给出下一节的课名与上课时刻`() {
        // two() 里第 3-4 节被顺延到 10:25，所以 590 分（09:50）时正在上的是高等数学。
        val inClass = asInClass(WidgetPlan.compute(two(), 1, 1, 590, rule))
        assertEquals("高等数学", inClass.name)
        assertEquals("下一节 大学物理 10:25", inClass.nextText)
    }

    @Test
    fun `今天后面没有课时下一节是空串不编课名`() {
        val inClass = asInClass(WidgetPlan.compute(single(), 1, 1, 590, rule))
        assertEquals("", inClass.nextText)
        val before = asBeforeClass(WidgetPlan.compute(single(), 1, 1, 0, rule))
        assertEquals("", before.nextText)
    }

    @Test
    fun `下一节课状态里的下一节是再往后那门课`() {
        val before = asBeforeClass(WidgetPlan.compute(two(), 1, 1, 500, rule))
        assertEquals("高等数学", before.name)
        assertEquals("下一节 大学物理 10:25", before.nextText)
    }

    @Test
    fun `下一节那一行的前缀就是下一节`() {
        assertEquals("下一节 ", WidgetPlan.PREFIX_NEXT)
        // 今日课全部上完：标题是那句固定话；2026-11-30 起还会给「下次课」
        val done = WidgetPlan.compute(two(), 1, 1, 1300, rule)
        assertEquals(WidgetPlan.ALL_DONE_TITLE, (done as WidgetPlan.Showing.AllDone).title)
        // two() 里两门课都在周一，本周已全部上完 → 下次课要看后面的周次/别的天；
        // 这里只要求「要么空、要么写清时间与课名」，不许出现半截文字。
        val next = done.nextText
        assertTrue("下次课那行既空又不空很奇怪：" + next, next.isEmpty() || next.contains(" "))
    }

    // ------------------------------------------------------------ 星期与周次

    @Test
    fun `星期号周一是 1 周日是 7`() {
        assertEquals(1, WidgetPlan.dayOfWeekOf(4L))
        assertEquals(7, WidgetPlan.dayOfWeekOf(3L))
        assertEquals(4, WidgetPlan.dayOfWeekOf(0L))
        assertEquals(3, WidgetPlan.dayOfWeekOf(6L))
    }

    @Test
    fun `第一周周一当天算第 1 周`() {
        assertEquals(1, WidgetPlan.weekOf("2025-09-01", "2025-09-01"))
    }

    @Test
    fun `第一周周日还算第 1 周第二天开始第 2 周`() {
        assertEquals(1, WidgetPlan.weekOf("2025-09-01", "2025-09-07"))
        assertEquals(2, WidgetPlan.weekOf("2025-09-01", "2025-09-08"))
        assertEquals(3, WidgetPlan.weekOf("2025-09-01", "2025-09-15"))
    }

    @Test
    fun `还没开学回 0 表示不按周次过滤`() {
        assertEquals(0, WidgetPlan.weekOf("2025-09-01", "2025-08-25"))
    }

    @Test
    fun `日期解析不出来就回 0`() {
        assertEquals(0, WidgetPlan.weekOf("", "2025-09-01"))
        assertEquals(0, WidgetPlan.weekOf("2025-09-01", ""))
        assertEquals(0, WidgetPlan.weekOf("2025-09-01", "乱写的日期"))
        assertEquals(0, WidgetPlan.weekOf("2025-13-40", "2025-09-01"))
    }

    @Test
    fun `月份日期写一位数也认`() {
        assertEquals(1, WidgetPlan.weekOf("2025-9-1", "2025-9-1"))
        assertEquals(3, WidgetPlan.weekOf("2025-9-1", "2025-9-15"))
    }
}
