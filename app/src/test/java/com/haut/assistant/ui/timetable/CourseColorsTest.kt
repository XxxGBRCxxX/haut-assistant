package com.haut.assistant.ui.timetable

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表配色的几条判据：同名同色、并排时降字号、用户手选优先。
 */
class CourseColorsTest {

    @Test
    fun 同一门课永远同一个颜色() {
        assertEquals(CourseColors.base("高等数学 A", 0, false), CourseColors.base("高等数学 A", 0, false))
        assertEquals(CourseColors.base("高等数学 A", 0, true), CourseColors.base("高等数学 A", 0, true))
    }

    @Test
    fun 课名前后的空格不影响颜色() {
        assertEquals(CourseColors.base("数据结构", 0, false), CourseColors.base("  数据结构 ", 0, false))
    }

    @Test
    fun 深色下底色会被压暗() {
        val light = CourseColors.base("大学物理", 0, false)
        val dark = CourseColors.base("大学物理", 0, true)
        assertNotEquals(light, dark)
        assertTrue(dark.luminance() < light.luminance())
    }

    @Test
    fun 用户手选的颜色优先于哈希() {
        val picked = Color(0xFF123456)
        assertEquals(picked, CourseColors.base("大学物理", picked.toArgb(), false))
        // 全透明（alpha = 0）不算手选，仍然走哈希
        assertEquals(
            CourseColors.base("大学物理", 0, false),
            CourseColors.base("大学物理", 0x00123456, false)
        )
    }

    @Test
    fun 并排时字号降一档且不低于九() {
        assertEquals(11f, CourseColors.shareSizeSp(13f))
        assertEquals(9f, CourseColors.shareSizeSp(10f))
        assertEquals(9f, CourseColors.shareSizeSp(9f))
    }

    @Test
    fun 并排后的字号小于原字号() {
        val name = "大学英语"
        assertTrue(CourseColors.shareSizeSp(CourseColors.titleSizeSp(name)) < CourseColors.titleSizeSp(name))
    }

    @Test
    fun 长课名的字号更小() {
        assertTrue(CourseColors.titleSizeSp("体育") > CourseColors.titleSizeSp("毛泽东思想和中国特色社会主义理论体系概论"))
        assertEquals(9f, CourseColors.titleSizeSp("毛泽东思想和中国特色社会主义理论体系概论"))
    }

    @Test
    fun 文字色按底色亮度选() {
        assertEquals(Color(0xFF10202E), CourseColors.on(Color(0xFFFFF8E1)))
        assertEquals(Color(0xFFFFFFFF), CourseColors.on(Color(0xFF1B3A57)))
    }
}
