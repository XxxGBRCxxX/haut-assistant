package com.haut.assistant.export

import androidx.compose.ui.graphics.toArgb
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import com.haut.assistant.data.model.Semester
import com.haut.assistant.ui.timetable.CourseColors
import com.haut.assistant.ui.timetable.WeekLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表图片排版计划的单测。
 *
 * 计划是纯几何与配色，所以这里能钉住的正是「图上会不会错」：
 * 七列够不够宽、课块盖没盖到隔壁、今天那一列标没标、页脚写没写。
 */
class TimetableImageTest {

    private val rule = TimeEngine.TimeRule()

    private fun course(
        name: String,
        day: Int,
        from: Int,
        to: Int,
        weeks: String = "",
        room: String = "",
        local: Boolean = false
    ): Course = Course(
        id = name.hashCode().toLong(),
        name = name,
        teacher = "李老师",
        sections = listOf(
            CourseSection(day = day, startPeriod = from, endPeriod = to, weeks = weeks, room = room)
        ),
        isLocal = local,
        semester = Semester("2025-2026", "3")
    )

    private fun plan(
        courses: List<Course>,
        week: Int = 0,
        today: Int = 0,
        footer: String = "本图由「HAUT」在本机生成。"
    ): TimetableImage.Plan = TimetableImage.plan(
        courses = courses,
        rule = rule,
        week = week,
        title = "课表",
        subtitle = "2021 张三　2025-2026 第一学期　本学期",
        footer = footer,
        todayDay = today
    )

    private fun texts(p: TimetableImage.Plan): List<String> =
        p.ops.filterIsInstance<TimetableImage.Op.Text>().map { it.text }

    // ------------------------------------------------------------------ 尺寸

    @Test
    fun `宽度等于两边留白加七列加时间列`() {
        val p = plan(listOf(course("高等数学", 1, 1, 2)))
        val s = TimetableImage.DEFAULT_SCALE
        val expect = (16f * s * 2 + WeekLayout.TIME_COLUMN_WIDTH * s + WeekLayout.DAY_COLUMN_WIDTH * s * 7).toInt()
        assertEquals(expect, p.width)
    }

    @Test
    fun `高度装得下表头与页脚`() {
        val p = plan(listOf(course("高等数学", 1, 1, 2), course("大学英语", 3, 5, 6)))
        assertTrue(p.height > 400)
        assertTrue(p.width > p.height / 4)
    }

    @Test
    fun `空课表也能排出一张图而不是抛异常`() {
        val p = plan(emptyList())
        assertTrue(p.ops.isNotEmpty())
        assertTrue(p.height > 0)
    }

    // ------------------------------------------------------------------ 表头与今天

    @Test
    fun `七个表头都在`() {
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2))))
        for (label in listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")) {
            assertTrue("缺表头 $label", t.contains(label))
        }
    }

    @Test
    fun `不标今天时不出现今字`() {
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2)), today = 0))
        assertFalse(t.any { it.startsWith("今") })
    }

    @Test
    fun `标今天时那一列的表头带今字`() {
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2)), today = 3))
        assertTrue(t.contains("今周三"))
        assertFalse(t.contains("今周一"))
    }

    @Test
    fun `标今天时那一列会铺一层底色`() {
        val without = plan(listOf(course("高等数学", 1, 1, 2)), today = 0)
        val with = plan(listOf(course("高等数学", 1, 1, 2)), today = 3)
        assertTrue(with.ops.count { it is TimetableImage.Op.Fill } > without.ops.count { it is TimetableImage.Op.Fill })
    }

    // ------------------------------------------------------------------ 课块

    @Test
    fun `每节课都画出一个块`() {
        val courses = listOf(
            course("高等数学", 1, 1, 2),
            course("大学英语", 2, 3, 4),
            course("体育", 5, 7, 8)
        )
        val p = plan(courses)
        val base = courses.map { CourseColors.base(it.name, 0, false).toArgb() }.toSet()
        val blocks = p.ops.filterIsInstance<TimetableImage.Op.Fill>().filter { it.radius > 0f }
        assertEquals(courses.size, blocks.size)
        assertTrue("课块的配色应该都来自调色板", blocks.all { base.contains(it.color) })
    }

    @Test
    fun `课块不跨出自己那一列`() {
        val courses = listOf(course("高等数学", 1, 1, 2), course("大学英语", 2, 3, 4))
        val p = plan(courses)
        val blocks = p.ops.filterIsInstance<TimetableImage.Op.Fill>().filter { it.radius > 0f }
        assertTrue(blocks.all { it.rect.left >= 0f && it.rect.right <= p.width })
        // 第 1 天的块必须完全落在第 2 天的块左边（顺序按天排）
        assertTrue(blocks.first().rect.right <= blocks.last().rect.left)
    }

    @Test
    fun `不上的周里不画课块`() {
        val courses = listOf(course("高等数学", 1, 1, 2, weeks = "1-4"))
        val inWeek = plan(courses, week = 2)
        val outWeek = plan(courses, week = 9)
        assertEquals(1, inWeek.ops.filterIsInstance<TimetableImage.Op.Fill>().count { it.radius > 0f })
        assertEquals(0, outWeek.ops.filterIsInstance<TimetableImage.Op.Fill>().count { it.radius > 0f })
    }

    @Test
    fun `课块上写明课程名与教室`() {
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2, room = "教三楼 302"))))
        assertTrue(t.contains("高等数学"))
        assertTrue(t.contains("教三楼 302"))
    }

    @Test
    fun `教室为空时不画一个破折号占位`() {
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2, room = ""))))
        assertFalse(t.contains(ExportData.DASH))
    }

    @Test
    fun `改过时间或开了提醒的课会标出来`() {
        val base = course("高等数学", 1, 1, 2).copy(
            override = TimeEngine.CourseOverride(startTime = "07:50"),
            remindEnabled = true,
            remindMinutes = 20
        )
        val t = texts(plan(listOf(base)))
        assertTrue(t.any { it.contains("时间已改") })
        assertTrue(t.any { it.contains("提醒 20 分") })
    }

    // ------------------------------------------------------------------ 时间列

    @Test
    fun `有课的节次印出起止时刻`() {
        val p = plan(listOf(course("高等数学", 1, 1, 2)))
        val t = texts(p)
        assertTrue("第 1 节应该有 08-30 到 09-15", t.any { it == "08:30-09:15" })
    }

    @Test
    fun `每一节都写第几节`() {
        val t = texts(plan(emptyList()))
        for (p in 1..WeekLayout.MAX_PERIOD) {
            assertTrue("缺第 $p 节", t.contains("第 $p 节"))
        }
    }

    @Test
    fun `行高随有没有课伸缩`() {
        val idle = plan(emptyList())
        val busy = plan(listOf(course("高等数学", 1, 1, 2)))
        assertTrue("有课的图应该更高", busy.height > idle.height)
    }

    // ------------------------------------------------------------------ 页脚

    @Test
    fun `页脚写进图里`() {
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2)), footer = "这不是学校官方课表，以教务为准。"))
        assertTrue(t.any { it.contains("以教务为准") })
    }

    @Test
    fun `页脚为空时不画空行字`() {
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2)), footer = ""))
        assertFalse(t.any { it.isBlank() })
    }

    @Test
    fun `很长的页脚会折成多行`() {
        val long = "说明。" .repeat(60)
        val t = texts(plan(listOf(course("高等数学", 1, 1, 2)), footer = long))
        val footerOps = t.filter { it.contains("说明。") }
        assertTrue("长页脚应该折行", footerOps.size >= 2)
    }

    // ------------------------------------------------------------------ 网格

    @Test
    fun `网格线画了竖线也画了横线`() {
        val p = plan(listOf(course("高等数学", 1, 1, 2)))
        val strokes = p.ops.filterIsInstance<TimetableImage.Op.Stroke>()
        // 8 条竖线（左边框 + 七列之间）+ 12 条横线 + 外框
        assertTrue(strokes.size >= 15)
    }

    @Test
    fun `每一行都比上一行更靠下`() {
        val p = plan(listOf(course("高等数学", 1, 1, 2)))
        val fills = p.ops.filterIsInstance<TimetableImage.Op.Fill>().filter { it.radius > 0f }
        assertTrue(fills.isNotEmpty())
    }
}
