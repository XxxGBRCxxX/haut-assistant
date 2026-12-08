package com.haut.assistant.ui.timetable

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.84.0：白天亮块 / 夜里暗块 + 色板扩容。 */
class CourseColorsDayNightTest {

    @Test
    fun `白天与夜里的界限`() {
        assertFalse(CourseColors.isNight(6))
        assertFalse(CourseColors.isNight(12))
        assertFalse(CourseColors.isNight(17))
        assertTrue(CourseColors.isNight(18))
        assertTrue(CourseColors.isNight(23))
        assertTrue(CourseColors.isNight(3))
    }

    @Test
    fun `同一门课夜里比白天暗`() {
        val day = CourseColors.base("高等数学", 0, dark = false, night = false)
        val night = CourseColors.base("高等数学", 0, dark = false, night = true)
        assertTrue(night.luminance() < day.luminance())
        // 深色主题在两者之上再压一层
        val darkNight = CourseColors.base("高等数学", 0, dark = true, night = true)
        assertTrue(darkNight.luminance() <= night.luminance())
    }

    @Test
    fun `色板扩容但老课的颜色不变`() {
        // 前 12 个是 8.83.0 及以前就有的，追加只能在末尾
        assertEquals(Color(0xFF2E6BA8), CourseColors.PALETTE[0])
        assertEquals(Color(0xFF2F8C8C), CourseColors.PALETTE[11])
        assertTrue(CourseColors.PALETTE.size >= 20)
        // 同一门课在同一时段取色是稳定的
        assertEquals(
            CourseColors.base("大学物理", 0, false, false),
            CourseColors.base("大学物理", 0, false, false)
        )
    }

    @Test
    fun `手选颜色优先于白天夜里`() {
        val custom = 0xFF123456.toInt()
        assertEquals(Color(custom), CourseColors.base("高等数学", custom, false, true))
        // 手选色不受主题压暗影响（用户既然指定了，就照他说的）
        assertEquals(Color(custom), CourseColors.base("高等数学", custom, true, true))
    }
}
