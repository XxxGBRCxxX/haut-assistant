package com.haut.assistant.ui

import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CourseDetailText] 的纯逻辑单测（零 Android、零 Compose、零 Room）。
 *
 * 这一层管的是「详情页上每一句话到底怎么写」，所以每条用例问的都是同一件事：
 * 信息缺了的时候它说的是不是实话 —— 缺教室、缺老师、缺周次、缺班级、只有一段的
 * 时刻算不出来，这些在真机上很难凑齐，只能一条条钉住。
 *
 * 时间一律由调用方算好传进来（[CourseDetailText.linesOf] 只按
 * `课程 id#分段 key` 取），所以这里自己造 [TimeEngine.Slot]，不碰作息表。
 *
 * 测试名一律用反引号包起来写中文描述，不写半角冒号与斜杠
 * （JVM 的测试名里 `:`、`/`、`[` 这些是非法字符）。
 */
class CourseDetailTextTest {

    /** 造一段排课。只填与取值有关的字段，其余留默认。 */
    private fun sec(
        day: Int,
        start: Int,
        end: Int,
        weeks: String = "",
        room: String = "",
        teacher: String = ""
    ): CourseSection = CourseSection(
        day = day,
        startPeriod = start,
        endPeriod = end,
        weeks = weeks,
        room = room,
        teacher = teacher
    )

    /** 造一门课。 */
    private fun course(
        id: Long,
        name: String,
        vararg sections: CourseSection,
        code: String = "",
        teacher: String = "",
        credit: String = "",
        note: String = "",
        override: TimeEngine.CourseOverride = TimeEngine.CourseOverride()
    ): Course = Course(
        id = id,
        name = name,
        code = code,
        teacher = teacher,
        credit = credit,
        sections = sections.toList(),
        note = note,
        override = override
    )

    /** 造一个已经算好的时刻，key 必须与 `课程 id#分段 slotKey` 对得上。 */
    private fun slot(
        courseId: Long,
        section: CourseSection,
        start: String,
        end: String
    ): TimeEngine.Slot = TimeEngine.Slot(
        key = courseId.toString() + "#" + section.slotKey,
        name = "甲课",
        startPeriod = section.startPeriod,
        endPeriod = section.endPeriod,
        start = start,
        end = end,
        custom = false
    )

    /** 造一行页首栏用的分段（不必走 [CourseDetailText.linesOf] 时用）。 */
    private fun line(
        day: Int = 1,
        startPeriod: Int = 1,
        endPeriod: Int = 2,
        start: String = "",
        end: String = "",
        room: String = ""
    ): CourseDetailText.SlotLine = CourseDetailText.SlotLine(
        day = day,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        start = start,
        end = end,
        room = room
    )

    // ------------------------------------------------------------ factsOf

    @Test
    fun `factsOf 课程名只有空白时给一个能看出是缺的名字`() {
        val facts = CourseDetailText.factsOf(course(1L, "   "))
        assertEquals("教务没给课程名", facts.name)
    }

    @Test
    fun `factsOf 把教师与课程代码去空白`() {
        val facts = CourseDetailText.factsOf(
            course(1L, "甲课", code = "  B03001  ", teacher = "  张老师 ")
        )
        assertEquals("甲课", facts.name)
        assertEquals("张老师", facts.teacher)
        assertEquals("B03001", facts.code)
    }

    @Test
    fun `factsOf 没单独设过时间时 overrideEmpty 为真`() {
        assertTrue(CourseDetailText.factsOf(course(1L, "甲课")).overrideEmpty)
        val custom = CourseDetailText.factsOf(
            course(1L, "甲课", override = TimeEngine.CourseOverride(startTime = "08:00"))
        )
        assertFalse(custom.overrideEmpty)
    }

    // ------------------------------------------------------------ linesOf

    @Test
    fun `linesOf 按 课程 id 加分段 key 取到时刻`() {
        val s = sec(3, 3, 4, room = "教三楼305")
        val lines = CourseDetailText.linesOf(
            course(7L, "甲课", s),
            listOf(slot(7L, s, "08:30", "10:00"))
        )
        assertEquals(1, lines.size)
        assertEquals("08:30", lines[0].start)
        assertEquals("10:00", lines[0].end)
        assertEquals("教三楼305", lines[0].room)
    }

    @Test
    fun `linesOf 取不到时刻时只留节次不编时刻`() {
        val s = sec(1, 1, 2)
        val lines = CourseDetailText.linesOf(course(7L, "甲课", s), emptyList())
        assertEquals("", lines[0].start)
        assertEquals("", lines[0].end)
    }

    @Test
    fun `linesOf 不认别的课的槽位`() {
        val s = sec(1, 1, 2)
        // 槽位 key 里是 8 号课，这门课是 7 号 —— 不能串课。
        val lines = CourseDetailText.linesOf(course(7L, "甲课", s), listOf(slot(8L, s, "08:30", "10:00")))
        assertEquals("", lines[0].start)
    }

    @Test
    fun `linesOf 一段都没有时回空表`() {
        assertTrue(CourseDetailText.linesOf(course(7L, "甲课"), emptyList()).isEmpty())
    }

    // ------------------------------------------------------------ countText

    @Test
    fun `countText 报段数节数与天数`() {
        val text = CourseDetailText.countText(
            listOf(line(1, 1, 2), line(3, 3, 4), line(3, 5, 6))
        )
        assertEquals("共 3 段排课 / 每周 6 节 / 每周上 2 天", text)
    }

    @Test
    fun `countText 一段都没有时如实说没排课`() {
        assertEquals("这门课还没有排课", CourseDetailText.countText(emptyList()))
    }

    // ------------------------------------------------------------ 时刻的落款

    @Test
    fun `missingTimeCount 只数真的缺时刻的那些段`() {
        val lines = listOf(
            line(start = "08:30", end = "10:00"),
            line(start = "", end = ""),
            line(start = "14:30", end = "")
        )
        assertEquals(2, CourseDetailText.missingTimeCount(lines))
    }

    @Test
    fun `ruleNote 没单独设过时说是按全局规则算的`() {
        val note = CourseDetailText.ruleNote(overrideEmpty = true, missing = 0)
        assertEquals(CourseDetailText.GLOBAL_RULE, note)
    }

    @Test
    fun `ruleNote 单独设过时说这门课不跟全局作息`() {
        val note = CourseDetailText.ruleNote(overrideEmpty = false, missing = 0)
        assertEquals(CourseDetailText.CUSTOM_RULE, note)
    }

    @Test
    fun `ruleNote 有段落算不出时刻时也不把段数重复一遍`() {
        // 这件事在页首那一栏用 missingTimeCount 说过了，落款只说作息从哪来。
        // 同一件事说两遍与「精简客户端文案」的要求相抵。
        assertEquals(CourseDetailText.GLOBAL_RULE, CourseDetailText.ruleNote(overrideEmpty = true, missing = 2))
        assertEquals(CourseDetailText.CUSTOM_RULE, CourseDetailText.ruleNote(overrideEmpty = false, missing = 2))
    }

    // ------------------------------------------------------------ 一行时刻

    @Test
    fun `slotLineText 星期节次时刻三样齐全`() {
        val text = CourseDetailText.slotLineText(
            line(3, 3, 4, start = "08:30", end = "10:00")
        )
        assertEquals("周三　第 3-4 节　08:30—10:00", text)
    }

    @Test
    fun `slotLineText 认不出的星期号照实说认不出`() {
        val text = CourseDetailText.slotLineText(line(8, 1, 2, start = "08:30", end = "09:15"))
        assertTrue(text.startsWith("第 8 天（教务给的星期号认不出）"))
    }

    @Test
    fun `slotLineText 节次时刻都没有时不留空破折号`() {
        val text = CourseDetailText.slotLineText(line(1, 0, 0))
        assertTrue(text.endsWith(CourseDetailText.NOT_GIVEN))
    }

    @Test
    fun `periodsText 三种写法`() {
        assertEquals("第 3 节", CourseDetailText.periodsText(3, 3))
        assertEquals("第 3-4 节", CourseDetailText.periodsText(3, 4))
        assertEquals("第 3 节", CourseDetailText.periodsText(3, 2))
        assertEquals("", CourseDetailText.periodsText(0, 4))
    }

    @Test
    fun `spanText 只有一头时说清只有一头`() {
        assertEquals("08:30—10:00", CourseDetailText.spanText("08:30", "10:00"))
        assertEquals("上到 10:00", CourseDetailText.spanText("", "10:00"))
        assertEquals("08:30 开始", CourseDetailText.spanText("08:30", ""))
        assertEquals("", CourseDetailText.spanText("  ", " "))
    }

    // ------------------------------------------------------------ 地点

    @Test
    fun `roomText 所有分段同一间教室时只回那一间`() {
        val text = CourseDetailText.roomText(
            listOf(line(1, 1, 2, room = "教三楼305"), line(3, 3, 4, room = "教三楼305"))
        )
        assertEquals("教三楼305", text)
    }

    @Test
    fun `roomText 分段各有教室时全列出来并带节次`() {
        val text = CourseDetailText.roomText(
            listOf(
                line(1, 1, 2, start = "08:30", end = "10:00", room = "教三楼305"),
                line(3, 3, 4, start = "10:25", end = "11:55", room = "实验楼201")
            )
        )
        assertTrue(text.contains("教三楼305"))
        assertTrue(text.contains("实验楼201"))
        assertTrue(text.contains("周三"))
    }

    @Test
    fun `roomText 一段教室都没填时回空串`() {
        assertEquals("", CourseDetailText.roomText(listOf(line(1, 1, 2))))
        assertEquals("", CourseDetailText.roomText(emptyList()))
    }

    @Test
    fun `missingRoomCount 数的是没写教室的段`() {
        val lines = listOf(line(room = "教三楼305"), line(), line())
        assertEquals(2, CourseDetailText.missingRoomCount(lines))
    }

    // ------------------------------------------------------------ 周次

    @Test
    fun `weeksHuman 认得出来的写成周次`() {
        assertEquals("1-16 周", CourseDetailText.weeksHuman("1-16"))
        assertEquals("1-8 周（单）", CourseDetailText.weeksHuman("1-8(单)"))
    }

    @Test
    fun `weeksHuman 空串与认不出的都按每周都上`() {
        assertEquals("每周都上", CourseDetailText.weeksHuman(""))
        assertEquals("每周都上", CourseDetailText.weeksHuman("   "))
        assertEquals("每周都上", CourseDetailText.weeksHuman("第一周"))
    }

    @Test
    fun `weeksDetail 认不出时把原文摆出来并说明按每周处理`() {
        val text = CourseDetailText.weeksDetail("第一周")
        assertTrue(text.contains("第一周"))
        assertTrue(text.contains("没认出周次"))
    }

    @Test
    fun `weeksDetail 认得出来时与 weeksHuman 一致`() {
        assertEquals(CourseDetailText.weeksHuman("1-16"), CourseDetailText.weeksDetail("1-16"))
        assertEquals("每周都上", CourseDetailText.weeksDetail("  "))
    }

    @Test
    fun `weeksRaw 把各段周次原文接起来`() {
        val c = course(1L, "甲课", sec(1, 1, 2, weeks = "1-8"), sec(3, 3, 4, weeks = "9-16"))
        assertEquals("1-8,9-16", CourseDetailText.weeksRaw(c))
    }

    @Test
    fun `weeksRaw 各段都没写周次时回空串`() {
        val c = course(1L, "甲课", sec(1, 1, 2), sec(3, 3, 4, weeks = "  "))
        assertEquals("", CourseDetailText.weeksRaw(c))
    }

    @Test
    fun `weekSetOf 认不出周次时回空集合不硬说十六周`() {
        assertTrue(CourseDetailText.weekSetOf(course(1L, "甲课", sec(1, 1, 2))).isEmpty())
        assertTrue(CourseDetailText.weekSetOf(course(1L, "甲课", sec(1, 1, 2, weeks = "第一周"))).isEmpty())
        assertEquals(setOf(1, 2, 3), CourseDetailText.weekSetOf(course(1L, "甲课", sec(1, 1, 2, weeks = "1-3"))))
    }

    // ------------------------------------------------------------ 老师

    @Test
    fun `teachersOf 只回分段上真写了老师的段`() {
        val c = course(
            1L,
            "甲课",
            sec(1, 1, 2, teacher = "张老师"),
            sec(3, 3, 4),
            sec(5, 5, 6, teacher = "张老师")
        )
        assertEquals(listOf("张老师"), CourseDetailText.teachersOf(c))
    }

    @Test
    fun `teacherText 课程老师与分段老师两处都列`() {
        val c = course(1L, "甲课", sec(1, 1, 2, teacher = "李老师"), teacher = "张老师")
        assertEquals("张老师 / 李老师", CourseDetailText.teacherText(c, CourseDetailText.teachersOf(c)))
    }

    @Test
    fun `teacherText 两处一样时不写两遍`() {
        val c = course(1L, "甲课", sec(1, 1, 2, teacher = "张老师"), teacher = "张老师")
        assertEquals("张老师", CourseDetailText.teacherText(c, CourseDetailText.teachersOf(c)))
    }

    @Test
    fun `teacherText 一处都没有时如实说没给`() {
        val c = course(1L, "甲课", sec(1, 1, 2))
        assertEquals(CourseDetailText.NOT_GIVEN, CourseDetailText.teacherText(c, CourseDetailText.teachersOf(c)))
    }

    // ------------------------------------------------------------ 课程性质与班级

    @Test
    fun `natureText 两样都有时用斜杠连起来`() {
        assertEquals("必修 / 专业课", CourseDetailText.natureText("必修", "专业课"))
    }

    @Test
    fun `natureText 只有一样时只写那一样`() {
        assertEquals("必修", CourseDetailText.natureText("必修", "   "))
    }

    @Test
    fun `natureText 一样都没有时如实说教务没给`() {
        assertEquals(CourseDetailText.NOT_GIVEN, CourseDetailText.natureText("", ""))
    }

    @Test
    fun `natureField 查不到时回 null 让界面整行去掉`() {
        assertNull(CourseDetailText.natureField("", ""))
        assertNull(CourseDetailText.natureField("  ", " "))
        val field = CourseDetailText.natureField("必修", "")
        assertEquals("课程性质", field?.label)
        assertEquals("必修", field?.value)
    }

    @Test
    fun `natureSource 带上学年学期，空时只写成绩表`() {
        assertEquals("成绩表", CourseDetailText.natureSource("", ""))
        val text = CourseDetailText.natureSource("2026", "3")
        assertTrue(text.startsWith("成绩表："))
        assertTrue(text.length > "成绩表：".length)
    }

    @Test
    fun `classText 一律如实说教务没给`() {
        assertEquals(CourseDetailText.NOT_GIVEN, CourseDetailText.classText())
    }

    @Test
    fun `classFromNote 备注里有班级时按原样挑出来`() {
        assertEquals("计科2201班", CourseDetailText.classFromNote("计科2201班"))
        assertEquals("计科2201班", CourseDetailText.classFromNote("教材自备；计科2201班；周三交作业"))
        assertEquals("计科2201班", CourseDetailText.classFromNote("第一行\n计科2201班"))
    }

    @Test
    fun `classFromNote 备注里没有班字时回空串`() {
        assertEquals("", CourseDetailText.classFromNote(""))
        assertEquals("", CourseDetailText.classFromNote("   "))
        assertEquals("", CourseDetailText.classFromNote("教材自备，周三交作业"))
    }

    // ------------------------------------------------------------ 栏目表

    @Test
    fun `fieldRows 只放本机真的有的东西`() {
        val c = course(1L, "甲课", sec(1, 1, 2, weeks = "1-16"), code = "B03001", credit = "3")
        val rows = CourseDetailText.fieldRows(c, setOf(1, 2, 3))
        val labels = rows.map { it.label }
        // 2026-11-08：学分不再进「完整信息」（详情页顶部条目卡已有），这里少一项
        assertEquals(listOf("课程代码", "每周学时", "上课周次", "一共几周有课", "上课班级"), labels)
        assertEquals("B03001", rows[0].value)
        assertEquals("1-16 周", rows[2].value)
        assertEquals("3 周", rows[3].value)
        assertEquals(CourseDetailText.NOT_GIVEN, rows[4].value)
    }

    @Test
    fun `fieldRows 没有课程代码与学分时那两行根本不出现`() {
        val c = course(1L, "甲课", sec(1, 1, 2, weeks = "1-16"))
        val labels = CourseDetailText.fieldRows(c, emptySet()).map { it.label }
        assertFalse(labels.contains("课程代码"))
        assertFalse(labels.contains("学分"))
        // 周次与班级是「必须说清」的两栏，认不出也要留着。
        assertTrue(labels.contains("上课周次"))
        assertTrue(labels.contains("上课班级"))
    }

    @Test
    fun `FORM_FIELDS 的顺序与 fieldRows 一致`() {
        assertEquals(
            listOf("课程性质", "课程代码", "学分", "每周学时", "上课周次", "一共几周有课", "上课班级"),
            CourseDetailText.FORM_FIELDS
        )
    }

    // ------------------------------------------------------------ detailOf

    @Test
    fun `detailOf 把课程性质那一行插在最前面`() {
        val c = course(1L, "甲课", sec(1, 1, 2, weeks = "1-16"), code = "B03001")
        val field = CourseDetailText.Field("课程性质", "必修")
        val detail = CourseDetailText.detailOf(c, emptyList(), field, setOf(1, 2), true)
        assertEquals("课程性质", detail.fields.first().label)
        assertEquals("课程代码", detail.fields[1].label)
    }

    @Test
    fun `detailOf 没查到课程性质时不插那一行`() {
        val c = course(1L, "甲课", sec(1, 1, 2, weeks = "1-16"))
        val detail = CourseDetailText.detailOf(c, emptyList(), null, emptySet(), true)
        assertFalse(detail.fields.any { it.label == "课程性质" })
    }

    @Test
    fun `detailOf 汇总段数天数与周次`() {
        val a = sec(1, 1, 2, weeks = "1-16")
        val b = sec(3, 3, 4, weeks = "1-16")
        val c = course(9L, "甲课", a, b)
        val detail = CourseDetailText.detailOf(
            c,
            listOf(slot(9L, a, "08:30", "10:00"), slot(9L, b, "10:25", "11:55")),
            null,
            setOf(1, 2, 3),
            true
        )
        assertEquals(2, detail.weekdayCount)
        assertEquals(setOf(1, 2, 3), detail.weekSet)
        assertEquals("共 2 段排课 / 每周 4 节 / 每周上 2 天", detail.countText)
        assertEquals(2, detail.lines.size)
        assertEquals("08:30", detail.lines[0].start)
    }

    @Test
    fun `detailOf 单独设过时间时落款是那一句`() {
        val c = course(1L, "甲课", sec(1, 1, 2), override = TimeEngine.CourseOverride(startTime = "08:00"))
        val detail = CourseDetailText.detailOf(c, emptyList(), null, emptySet(), false)
        assertEquals(CourseDetailText.CUSTOM_RULE, detail.ruleNote)
    }

    // ------------------------------------------------------------ 分段节次原文

    @Test
    fun `periodsTextOf 用分段自己的节次`() {
        assertEquals("第 3-4 节", CourseDetailText.periodsTextOf(sec(1, 3, 4)))
    }
}
