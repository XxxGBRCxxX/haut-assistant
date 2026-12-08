package com.haut.assistant.ui

import com.haut.assistant.data.db.CourseEntity
import com.haut.assistant.data.db.SectionEntity
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AllCoursesText] 的纯逻辑单测。
 *
 * 这里不碰 Room、不碰 SharedPreferences、不碰任何 android 类，只喂自己造的
 * [Course] 与 [CourseSection]。教务的课表数据形态很多（同一天两段、单双周、
 * 没填教室、脏分段），这些在真机上很难凑齐，只能靠一条条用例钉住。
 *
 * 测试名一律用反引号包起来写中文描述，不写半角冒号与斜杠
 * （JVM 的测试名里 `:`、`/`、`[` 这些是非法字符）。
 */
class AllCoursesTextTest {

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
        note: String = ""
    ): Course = Course(
        id = id,
        name = name,
        code = code,
        teacher = teacher,
        credit = credit,
        sections = sections.toList(),
        note = note
    )

    // ------------------------------------------------------------ rowsOf

    @Test
    fun `rowsOf 按第一段的星期与开始节次排序`() {
        val a = course(1L, "甲课", sec(3, 1, 2, weeks = "1-16"))
        val b = course(2L, "乙课", sec(1, 5, 6, weeks = "1-16"))
        val c = course(3L, "丙课", sec(1, 1, 2, weeks = "1-16"))
        val rows = AllCoursesText.rowsOf(listOf(a, b, c))
        assertEquals(listOf("丙课", "乙课", "甲课"), rows.map { it.name })
    }

    @Test
    fun `rowsOf 把排不出第一段的课排在最后`() {
        val withSection = course(1L, "有排课的课", sec(5, 3, 4, weeks = "1-16"))
        val noSection = course(2L, "没排课的课")
        val dirtySection = course(3L, "分段是脏数据的课", sec(9, 1, 2))
        val rows = AllCoursesText.rowsOf(listOf(noSection, dirtySection, withSection))
        // 没分段的两门课之间按课程名的字符序排（Kotlin 用的是 UTF-16 码位，分 在 没 前面）
        assertEquals(listOf("有排课的课", "分段是脏数据的课", "没排课的课"), rows.map { it.name })
        assertTrue(rows[0].sections.isNotEmpty())
        assertTrue(rows[1].sections.isEmpty())
        assertTrue(rows[2].sections.isEmpty())
    }

    @Test
    fun `rowsOf 课程名只有空白时写成未命名课程`() {
        val rows = AllCoursesText.rowsOf(listOf(course(1L, "   ", sec(1, 1, 2, weeks = "1-16"))))
        assertEquals("未命名课程", rows[0].name)
    }

    @Test
    fun `rowsOf 把课程上的代码教师学分与备注原样带上`() {
        val rows = AllCoursesText.rowsOf(
            listOf(
                course(
                    7L,
                    "数据结构",
                    sec(1, 1, 2, weeks = "1-16"),
                    code = "CS101",
                    teacher = "张老师",
                    credit = "3",
                    note = "自带教材"
                )
            )
        )
        assertEquals(7L, rows[0].courseId)
        assertEquals("CS101", rows[0].code)
        assertEquals("张老师", rows[0].teacher)
        assertEquals("3", rows[0].credit)
        assertEquals("自带教材", rows[0].note)
    }

    @Test
    fun `rowsOf 的周次是各分段的合并`() {
        val two = AllCoursesText.rowsOf(
            listOf(course(1L, "甲课", sec(1, 1, 2, weeks = "1-8"), sec(3, 3, 4, weeks = "10-16")))
        )[0]
        assertEquals("1-8,10-16 周", two.weeks)

        val overlap = AllCoursesText.rowsOf(
            listOf(course(2L, "乙课", sec(1, 1, 2, weeks = "1-8"), sec(2, 3, 4, weeks = "5-12")))
        )[0]
        assertEquals("1-12 周", overlap.weeks)
    }

    @Test
    fun `rowsOf 里没写周次的分段不把别的分段带偏`() {
        val row = AllCoursesText.rowsOf(
            listOf(course(1L, "甲课", sec(1, 1, 2, weeks = ""), sec(2, 3, 4, weeks = "1-8")))
        )[0]
        assertEquals("1-8 周", row.weeks)
    }

    @Test
    fun `rowsOf 完全没有分段时周次照实写成每周`() {
        val row = AllCoursesText.rowsOf(listOf(course(1L, "甲课")))[0]
        assertEquals("每周", row.weeks)
        assertTrue(row.sections.isEmpty())
    }

    // ------------------------------------------------------------ sectionsOf

    @Test
    fun `sectionsOf 丢掉非法分段`() {
        val c = course(
            1L,
            "甲课",
            sec(0, 1, 2),
            sec(8, 1, 2),
            sec(2, 3, 1),
            sec(4, 1, 2, room = "教三楼305")
        )
        val lines = AllCoursesText.sectionsOf(c)
        assertEquals(1, lines.size)
        assertEquals(4, lines[0].day)
        assertEquals("教三楼305", lines[0].room)
    }

    @Test
    fun `sectionsOf 按星期与节次升序`() {
        val c = course(
            1L,
            "甲课",
            sec(2, 3, 4),
            sec(1, 3, 4),
            sec(1, 1, 2),
            sec(1, 1, 4)
        )
        val lines = AllCoursesText.sectionsOf(c)
        assertEquals(listOf(1 to 1, 1 to 1, 1 to 3, 2 to 3), lines.map { it.day to it.startPeriod })
        assertEquals(listOf(2, 4, 4, 4), lines.map { it.endPeriod })
    }

    // ------------------------------------------------------------ weeksHuman

    @Test
    fun `weeksHuman 空串回每周`() {
        assertEquals("每周", AllCoursesText.weeksHuman(""))
        assertEquals("每周", AllCoursesText.weeksHuman("   "))
    }

    @Test
    fun `weeksHuman 认不出的写法回每周而不是猜几周`() {
        assertEquals("每周", AllCoursesText.weeksHuman("未安排"))
        assertEquals("每周", AllCoursesText.weeksHuman("乱码abc"))
    }

    @Test
    fun `weeksHuman 连续周带周字后缀`() {
        assertEquals("1-16 周", AllCoursesText.weeksHuman("1-16"))
        assertEquals("1-16 周", AllCoursesText.weeksHuman("1-16周"))
        assertEquals("1-16 周", AllCoursesText.weeksHuman("第1-16周"))
    }

    @Test
    fun `weeksHuman 分段周不合并成一段`() {
        assertEquals("1-8,10-16 周", AllCoursesText.weeksHuman("1-8,10-16"))
    }

    @Test
    fun `weeksHuman 单周带括号`() {
        assertEquals("1-8 周（单）", AllCoursesText.weeksHuman("1-8周(单)"))
        assertEquals("1-16 周（单）", AllCoursesText.weeksHuman("第1-16周（单）"))
    }

    @Test
    fun `weeksHuman 双周带括号`() {
        assertEquals("1-16 周（双）", AllCoursesText.weeksHuman("1-16周(双)"))
        assertEquals("2-16 周（双）", AllCoursesText.weeksHuman("2-16(双)"))
    }

    @Test
    fun `weeksHuman 重复的周号先去重`() {
        assertEquals("1-6 周", AllCoursesText.weeksHuman("1-4,3-6"))
        assertEquals("1,3,5,7 周", AllCoursesText.weeksHuman("1,3,5,7"))
    }

    @Test
    fun `weeksHuman 只有一周时不写成区间`() {
        assertEquals("3 周", AllCoursesText.weeksHuman("3"))
    }

    // ------------------------------------------------------------ dayName

    @Test
    fun `dayName 一到七与越界`() {
        assertEquals("周一", AllCoursesText.dayName(1))
        assertEquals("周三", AllCoursesText.dayName(3))
        assertEquals("周日", AllCoursesText.dayName(7))
        assertEquals("星期未知", AllCoursesText.dayName(0))
        assertEquals("星期未知", AllCoursesText.dayName(8))
        assertEquals("星期未知", AllCoursesText.dayName(-1))
    }

    // ------------------------------------------------------------ periodText

    @Test
    fun `periodText 一节的写法`() {
        assertEquals("第 3 节", AllCoursesText.periodText(3, 3))
    }

    @Test
    fun `periodText 多节的写法`() {
        assertEquals("第 3-4 节", AllCoursesText.periodText(3, 4))
        assertEquals("第 1-2 节", AllCoursesText.periodText(1, 2))
    }

    @Test
    fun `periodText 数据不成立时回空串`() {
        assertEquals("", AllCoursesText.periodText(0, 0))
        assertEquals("", AllCoursesText.periodText(-1, 4))
        assertEquals("", AllCoursesText.periodText(3, 2))
    }

    // ------------------------------------------------------------ sectionLineText

    @Test
    fun `sectionLineText 完整一段`() {
        val line = AllCoursesText.SectionLine(1, 1, 2, "教三楼305", "张老师", "1-16 周")
        assertEquals("周一 第 1-2 节 · 教三楼305 · 张老师 · 1-16 周", AllCoursesText.sectionLineText(line))
    }

    @Test
    fun `sectionLineText 教室与教师都为空时不留多余分隔符`() {
        val line = AllCoursesText.SectionLine(1, 1, 2, "", "", "1-16 周")
        val text = AllCoursesText.sectionLineText(line)
        assertEquals("周一 第 1-2 节 · 1-16 周", text)
        assertFalse(text.contains("  ·  "))
        assertFalse(text.endsWith(" · "))
    }

    @Test
    fun `sectionLineText 只有教师为空时也跳过那一段`() {
        val line = AllCoursesText.SectionLine(1, 1, 2, "教三楼305", "", "1-16 周")
        assertEquals("周一 第 1-2 节 · 教三楼305 · 1-16 周", AllCoursesText.sectionLineText(line))
    }

    @Test
    fun `sectionLineText 只有教室为空时也跳过那一段`() {
        val line = AllCoursesText.SectionLine(1, 1, 2, "", "张老师", "1-16 周")
        assertEquals("周一 第 1-2 节 · 张老师 · 1-16 周", AllCoursesText.sectionLineText(line))
    }

    // ------------------------------------------------------------ creditSum

    @Test
    fun `creditSum 整数不带小数点`() {
        val list = listOf(
            course(1L, "甲课", credit = "3"),
            course(2L, "乙课", credit = "4"),
            course(3L, "丙课", credit = "3.0")
        )
        assertEquals("10", AllCoursesText.creditSum(list))
    }

    @Test
    fun `creditSum 非整数保留一位`() {
        val list = listOf(
            course(1L, "甲课", credit = "3.5"),
            course(2L, "乙课", credit = "2")
        )
        assertEquals("5.5", AllCoursesText.creditSum(list))
    }

    @Test
    fun `creditSum 非数字当零忽略`() {
        val list = listOf(
            course(1L, "甲课", credit = "abc"),
            course(2L, "乙课", credit = "  "),
            course(3L, "丙课", credit = "4")
        )
        assertEquals("4", AllCoursesText.creditSum(list))
    }

    @Test
    fun `creditSum 一门都没学分时回空串`() {
        assertEquals("", AllCoursesText.creditSum(emptyList()))
        assertEquals("", AllCoursesText.creditSum(listOf(course(1L, "甲课", credit = "0"))))
        assertEquals("", AllCoursesText.creditSum(listOf(course(1L, "甲课", credit = "待定"))))
    }

    // ------------------------------------------------------------ summaryText

    @Test
    fun `summaryText 有课时写门数与段数`() {
        val rows = AllCoursesText.rowsOf(
            listOf(
                course(1L, "甲课", sec(1, 1, 2, weeks = "1-16"), sec(3, 3, 4, weeks = "1-16")),
                course(2L, "乙课", sec(2, 1, 2, weeks = "1-16"))
            )
        )
        assertEquals("共 2 门课 / 3 段排课", AllCoursesText.summaryText(rows))
    }

    @Test
    fun `summaryText 没有课时说这个学期还没有课`() {
        assertEquals("这个学期还没有课", AllCoursesText.summaryText(emptyList()))
    }

    // ------------------------------------------------------------ match 与 filter

    @Test
    fun `match 忽略大小写与首尾空白`() {
        val row = AllCoursesText.rowsOf(
            listOf(course(1L, "Data Structure", sec(1, 1, 2, weeks = "1-16"), code = "CS101", teacher = "张老师"))
        )[0]
        assertTrue(AllCoursesText.match(row, "  data structure  "))
        assertTrue(AllCoursesText.match(row, "DATA"))
        assertTrue(AllCoursesText.match(row, "cs101"))
        assertTrue(AllCoursesText.match(row, "   "))
        assertFalse(AllCoursesText.match(row, "操作系统"))
    }

    @Test
    fun `match 教室与教师也能命中`() {
        val row = AllCoursesText.rowsOf(
            listOf(course(1L, "甲课", sec(1, 1, 2, weeks = "1-16", room = "教三楼305", teacher = "张老师")))
        )[0]
        assertTrue(AllCoursesText.match(row, "教三楼"))
        assertTrue(AllCoursesText.match(row, "张老师"))
        assertFalse(AllCoursesText.match(row, "教四楼"))
    }

    @Test
    fun `filter 空关键词回全部并按关键词挑课`() {
        val rows = AllCoursesText.rowsOf(
            listOf(
                course(1L, "甲课", sec(1, 1, 2, weeks = "1-16")),
                course(2L, "乙课", sec(2, 1, 2, weeks = "1-16"))
            )
        )
        assertEquals(2, AllCoursesText.filter(rows, "").size)
        assertEquals(2, AllCoursesText.filter(rows, "   ").size)
        val hit = AllCoursesText.filter(rows, "乙")
        assertEquals(1, hit.size)
        assertEquals("乙课", hit[0].name)
        assertEquals(0, AllCoursesText.filter(rows, "丙").size)
    }

    // ------------------------------------------------------------ detailLines

    @Test
    fun `detailLines 有分段时每段一行`() {
        val row = AllCoursesText.rowsOf(
            listOf(
                course(
                    1L,
                    "甲课",
                    sec(1, 1, 2, weeks = "1-16", room = "教三楼305", teacher = "张老师"),
                    sec(3, 3, 4, weeks = "1-8", room = "实验楼201")
                )
            )
        )[0]
        assertEquals(
            listOf(
                "周一 第 1-2 节 · 教三楼305 · 张老师 · 1-16 周",
                "周三 第 3-4 节 · 实验楼201 · 1-8 周"
            ),
            AllCoursesText.detailLines(row)
        )
    }

    @Test
    fun `detailLines 没有分段时如实说没排课`() {
        val row = AllCoursesText.rowsOf(listOf(course(1L, "甲课")))[0]
        assertEquals(listOf("这门课还没有排课"), AllCoursesText.detailLines(row))
    }

    // ------------------------------------------------------------ 理论课 / 特殊课

    /** 造一门课的实体行。判据读的是实体（自定义时间与原始节次串），所以要单独造一份。 */
    private fun entity(
        id: Long,
        name: String = "甲课",
        customStart: String? = null,
        customEnd: String? = null,
        customDuration: Int? = null
    ): CourseEntity = CourseEntity(
        id = id,
        accountId = 1L,
        name = name,
        customStart = customStart,
        customEnd = customEnd,
        customDuration = customDuration
    )

    /** 造一段排课的实体行。 */
    private fun secEntity(
        courseId: Long,
        day: Int,
        start: Int,
        end: Int,
        periodsRaw: String = ""
    ): SectionEntity = SectionEntity(
        courseId = courseId,
        accountId = 1L,
        day = day,
        startPeriod = start,
        endPeriod = end,
        periodsRaw = periodsRaw
    )

    @Test
    fun `tagsOf 把单独设过时间的课标出来`() {
        val tags = AllCoursesText.tagsOf(
            listOf(
                entity(1L, customStart = "08:00"),
                entity(2L, customEnd = "21:00"),
                entity(3L, customDuration = 45),
                entity(4L)
            ),
            emptyList()
        )
        assertEquals(setOf(1L, 2L, 3L), tags.customTime)
        assertFalse(tags.customTime.contains(4L))
    }

    @Test
    fun `tagsOf 把没写节次的分段标出来`() {
        val tags = AllCoursesText.tagsOf(
            listOf(entity(1L), entity(2L)),
            listOf(
                secEntity(1L, day = 1, start = 1, end = 2, periodsRaw = "1-2"),
                secEntity(2L, day = 3, start = 3, end = 4)
            )
        )
        assertEquals(setOf(2L), tags.noPeriods)
        assertFalse(tags.noPeriods.contains(1L))
    }

    @Test
    fun `tagsOf 对同一天两段正常的课不判跳号`() {
        // 周三 3-4 节 + 周三 9-10 节：只有两段，段数没到下限，宁可不判。
        val tags = AllCoursesText.tagsOf(
            listOf(entity(1L)),
            listOf(
                secEntity(1L, 3, 3, 4, periodsRaw = "3-4"),
                secEntity(1L, 3, 9, 10, periodsRaw = "9-10")
            )
        )
        assertTrue(tags.holePeriods.isEmpty())
    }

    @Test
    fun `tagsOf 段数够多且节次跳着时判跳号`() {
        // 1-2 节、3 节、4 节拼起来仍是 1..4（齐）；改成 1-2、3、7 就缺了 4-6。
        val clean = AllCoursesText.tagsOf(
            listOf(entity(1L)),
            listOf(
                secEntity(1L, 1, 1, 2, periodsRaw = "1-2"),
                secEntity(1L, 2, 3, 3, periodsRaw = "3"),
                secEntity(1L, 3, 4, 4, periodsRaw = "4")
            )
        )
        assertTrue(clean.holePeriods.isEmpty())

        val hole = AllCoursesText.tagsOf(
            listOf(entity(2L)),
            listOf(
                secEntity(2L, 1, 1, 2, periodsRaw = "1-2"),
                secEntity(2L, 2, 3, 3, periodsRaw = "3"),
                secEntity(2L, 3, 7, 7, periodsRaw = "7")
            )
        )
        assertEquals(setOf(2L), hole.holePeriods)
    }

    @Test
    fun `tagsOf 一门课都没有分段时不进任何标记`() {
        val tags = AllCoursesText.tagsOf(listOf(entity(1L)), emptyList())
        assertTrue(tags.customTime.isEmpty())
        assertTrue(tags.noPeriods.isEmpty())
        assertTrue(tags.holePeriods.isEmpty())
    }

    @Test
    fun `flagOf 三种判据各有一句话`() {
        assertTrue(AllCoursesText.flagOf(1L, AllCoursesText.CourseTags()).isEmpty())
        assertTrue(
            AllCoursesText.flagOf(1L, AllCoursesText.CourseTags(customTime = setOf(1L)))
                .contains("单独设")
        )
        assertTrue(
            AllCoursesText.flagOf(1L, AllCoursesText.CourseTags(noPeriods = setOf(1L)))
                .contains("第几节")
        )
        assertTrue(
            AllCoursesText.flagOf(1L, AllCoursesText.CourseTags(holePeriods = setOf(1L)))
                .contains("跳着")
        )
    }

    @Test
    fun `flagOf 只认自己这门课的 id`() {
        val tags = AllCoursesText.CourseTags(customTime = setOf(9L))
        assertTrue(AllCoursesText.flagOf(1L, tags).isEmpty())
    }

    @Test
    fun `rowsOf 把标记写进每一行`() {
        val courses = listOf(
            course(1L, "理论课甲", sec(1, 1, 2, weeks = "1-16")),
            course(2L, "特殊课乙", sec(2, 3, 4, weeks = "1-16"))
        )
        val tags = AllCoursesText.CourseTags(customTime = setOf(2L))
        val rows = AllCoursesText.rowsOf(courses, tags)
        assertEquals("", rows.first { it.courseId == 1L }.specialReason)
        assertTrue(rows.first { it.courseId == 2L }.specialReason.isNotBlank())
    }

    @Test
    fun `不给证据时谁都不标特殊课`() {
        val rows = AllCoursesText.rowsOf(listOf(course(1L, "甲课", sec(1, 1, 2, weeks = "1-16"))))
        assertTrue(rows.all { it.specialReason.isEmpty() })
    }

    @Test
    fun `printRows 与 specialRows 按理由分两块`() {
        val rows = AllCoursesText.rowsOf(
            listOf(
                course(1L, "甲课", sec(1, 1, 2, weeks = "1-16")),
                course(2L, "乙课", sec(2, 3, 4, weeks = "1-16"))
            ),
            AllCoursesText.CourseTags(noPeriods = setOf(2L))
        )
        assertEquals(listOf(1L), AllCoursesText.printRows(rows).map { it.courseId })
        assertEquals(listOf(2L), AllCoursesText.specialRows(rows).map { it.courseId })
    }

    @Test
    fun `listLine 写课名与老师地点节次周次学分`() {
        val row = AllCoursesText.rowsOf(
            listOf(
                course(
                    1L,
                    "甲课",
                    sec(1, 3, 4, weeks = "1-16", room = "教三楼305"),
                    teacher = "张老师",
                    credit = "3"
                )
            )
        )[0]
        val line = AllCoursesText.listLine(row)
        assertTrue(line.startsWith("甲课："))
        assertTrue(line.contains("张老师"))
        assertTrue(line.contains("教三楼305"))
        assertTrue(line.contains("周一 第 3-4 节"))
        assertTrue(line.contains("1-16 周"))
        assertTrue(line.contains("3 学分"))
    }

    @Test
    fun `listLine 只有多段时才报段数`() {
        val one = AllCoursesText.rowsOf(listOf(course(1L, "甲课", sec(1, 1, 2))))[0]
        assertFalse(AllCoursesText.listLine(one).contains("段排课"))
        val two = AllCoursesText.rowsOf(
            listOf(course(2L, "乙课", sec(1, 1, 2), sec(3, 3, 4)))
        )[0]
        assertTrue(AllCoursesText.listLine(two).contains("共 2 段排课"))
    }

    @Test
    fun `listLine 什么都没填时只剩课名`() {
        val row = AllCoursesText.rowsOf(listOf(course(1L, "甲课")))[0]
        assertEquals("甲课", AllCoursesText.listLine(row))
    }

    @Test
    fun `periodTimeText 把节次与时刻拼在一起`() {
        assertEquals(
            "第 3-4 节　08:30—10:00",
            AllCoursesText.periodTimeText(3, 4, "08:30", "10:00")
        )
    }

    @Test
    fun `periodTimeText 没有时刻时只写节次`() {
        assertEquals("第 3 节", AllCoursesText.periodTimeText(3, 3, "", ""))
    }

    @Test
    fun `periodTimeText 节次也没给时如实说没给`() {
        assertEquals("节次没给", AllCoursesText.periodTimeText(0, 0, "", ""))
    }

    @Test
    fun `sectionCountText 报段数节数与天数`() {
        val row = AllCoursesText.rowsOf(
            listOf(course(1L, "甲课", sec(1, 1, 2), sec(3, 3, 4), sec(3, 5, 6)))
        )[0]
        assertEquals("共 3 段排课 / 每周 6 节 / 每周上 2 天", AllCoursesText.sectionCountText(row))
    }

    @Test
    fun `sectionCountText 一段都没有时如实说没排课`() {
        val row = AllCoursesText.rowsOf(listOf(course(1L, "甲课")))[0]
        assertEquals("这门课还没有排课", AllCoursesText.sectionCountText(row))
    }

    @Test
    fun `periodsOf 读纯数字与区间`() {
        assertEquals(listOf(3), AllCoursesText.periodsOf("3"))
        assertEquals(listOf(3, 4), AllCoursesText.periodsOf("3-4"))
        assertEquals(listOf(3, 4), AllCoursesText.periodsOf("3–4"))
        assertEquals(listOf(1, 2, 5, 6), AllCoursesText.periodsOf("1-2,5-6"))
        assertEquals(listOf(1, 2, 3), AllCoursesText.periodsOf("1-2;3"))
    }

    @Test
    fun `periodsOf 认不出来的碎片直接丢掉`() {
        assertTrue(AllCoursesText.periodsOf("").isEmpty())
        assertTrue(AllCoursesText.periodsOf("上午").isEmpty())
        assertEquals(listOf(3), AllCoursesText.periodsOf("上午3"))
        assertTrue(AllCoursesText.periodsOf("4-2").isEmpty())
    }

    @Test
    fun `periodsOf 节次裹着文字时挑出数字`() {
        // 教务的 periodsRaw 真有「上午3-4节」这种写法，整串判非数字就把节次丢了
        assertEquals(listOf(3, 4), AllCoursesText.periodsOf("上午3-4节"))
        assertEquals(listOf(3, 4), AllCoursesText.periodsOf("第3-4节"))
        assertEquals(listOf(1), AllCoursesText.periodsOf("第1节"))
        // 周号排在节号前面时只取靠前的那个数，别把「周」读成节次
        assertEquals(listOf(3), AllCoursesText.periodsOf("第一周第3节"))
        // 起止写反的脏数据不猜方向
        assertTrue(AllCoursesText.periodsOf("上午7-3节").isEmpty())
    }
}
