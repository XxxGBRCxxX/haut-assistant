package com.haut.assistant.timetable

import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自习找空教室（2026-11-30）。
 *
 * 判据只有三条：**同一天 + 节次交叠 + 这一周上**。
 * 周次错开的两门课在同一节不算占用 —— 那正是能自习的时候。
 */
class FreeRoomTest {

    private fun c(name: String, vararg sec: CourseSection) =
        Course(name = name, sections = sec.toList())

    private fun sec(day: Int, s: Int, e: Int, room: String, weeks: String = "") =
        CourseSection(day = day, startPeriod = s, endPeriod = e, room = room, weeks = weeks)

    private val courses = listOf(
        c("高等数学", sec(1, 1, 2, "A101"), sec(3, 3, 4, "B202")),
        c("大学英语", sec(1, 3, 4, "A101")),
        c("物理", sec(1, 1, 2, "C303", weeks = "1-8")),
        c("没有教室的课", sec(1, 5, 6, ""))
    )

    @Test
    fun `教室清单去空去重排序`() {
        assertEquals(listOf("A101", "B202", "C303"), FreeRoom.knownRooms(courses))
    }

    @Test
    fun `周一下午 3-4 节哪些教室空着`() {
        val list = FreeRoom.statusAt(courses, day = 1, startPeriod = 3, endPeriod = 4, week = 12)
        // A101 被大学英语占；B202 的课在周三；C303 的课是 1-2 节
        val free = list.filter { it.free }.map { it.room }
        assertTrue(free.contains("B202"))
        assertTrue(free.contains("C303"))
        assertFalse("A101 这时有课", free.contains("A101"))
    }

    @Test
    fun `占用的那条写清是哪门课`() {
        val list = FreeRoom.statusAt(courses, 1, 3, 4, 12)
        val a = list.first { it.room == "A101" }
        assertFalse(a.free)
        assertTrue(FreeRoom.lineOf(a).contains("大学英语"))
        assertTrue(FreeRoom.lineOf(a).contains("3-4 节"))
    }

    @Test
    fun `周次错开不算占用`() {
        // 第 12 周，物理只上 1-8 周 → C303 在 1-2 节是空的
        val list = FreeRoom.statusAt(courses, 1, 1, 2, week = 12)
        val c303 = list.first { it.room == "C303" }
        assertTrue(c303.free)
        // 第 5 周它就占着
        val list5 = FreeRoom.statusAt(courses, 1, 1, 2, week = 5)
        assertFalse(list5.first { it.room == "C303" }.free)
    }

    @Test
    fun `部分交叠也算占用`() {
        val list = FreeRoom.statusAt(courses, 1, 2, 3, week = 12)
        // A101 的大学英语占 3-4，与 2-3 在 3 交叠
        assertFalse(list.first { it.room == "A101" }.free)
    }

    @Test
    fun `不同天互不影响`() {
        val list = FreeRoom.statusAt(courses, 2, 1, 2, week = 12)
        assertTrue("周二这些教室都没课", list.all { it.free })
    }

    @Test
    fun `空教室清单`() {
        val free = FreeRoom.freeRooms(courses, 2, 1, 2, week = 12)
        assertEquals(listOf("A101", "B202", "C303"), free)
    }

    @Test
    fun `没写教室的课不出现`() {
        assertTrue(FreeRoom.knownRooms(courses).none { it.isBlank() })
    }

    @Test
    fun `节次非法回空`() {
        assertTrue(FreeRoom.statusAt(courses, 0, 1, 2, 12).isEmpty())
        assertTrue(FreeRoom.statusAt(courses, 8, 1, 2, 12).isEmpty())
        assertTrue(FreeRoom.statusAt(courses, 1, 3, 2, 12).isEmpty())
    }

    @Test
    fun `总结数清几间空`() {
        val list = FreeRoom.statusAt(courses, 1, 3, 4, 12)
        assertTrue(FreeRoom.summary(list), FreeRoom.summary(list).contains("间空着"))
    }

    @Test
    fun `没有教室信息时说清原因`() {
        assertTrue(FreeRoom.summary(emptyList()).contains("没有教室信息"))
    }

    @Test
    fun `口径说明写明它不知道别的班`() {
        assertTrue(FreeRoom.SCOPE_WHY.contains("别的班"))
        assertTrue(FreeRoom.SCOPE_WHY.contains("空教室查询接口"))
    }

    // ---------- 周次认不出的那几间（2026-12-14） ----------

    @Test
    fun `周次认不出不许说成空着`() {
        // 旧实现把「见通知」当成「这一周不上」，于是 D404 被说成空着
        val list = listOf(c("形势与政策", sec(4, 1, 2, "D404", weeks = "见通知")))
        val st = FreeRoom.statusAt(list, day = 4, startPeriod = 1, endPeriod = 2, week = 6)
        val d404 = st.first { it.room == "D404" }
        assertFalse("周次认不出时不能算空", d404.free)
        assertTrue(d404.unsure)
        // 并且不许说成「确实有课」——它是「不敢说空」
        assertTrue(FreeRoom.lineOf(d404).contains("周次认不出"))
        assertFalse(FreeRoom.freeRooms(list, 4, 1, 2, 6).contains("D404"))
    }

    @Test
    fun `周次写得清楚就不算 unsure`() {
        val list = listOf(c("高数", sec(4, 1, 2, "D404", weeks = "1-8")))
        val busy = FreeRoom.statusAt(list, 4, 1, 2, week = 6).first { it.room == "D404" }
        assertFalse(busy.free)
        assertFalse("1-8 第 6 周确实有课，这是确定的占用", busy.unsure)
        // 第 12 周就真不上
        val later = FreeRoom.statusAt(list, 4, 1, 2, week = 12).first { it.room == "D404" }
        assertTrue(later.free)
    }

    @Test
    fun `总结里把说不清的那几间单独说一句`() {
        val list = listOf(
            c("A 课", sec(4, 1, 2, "E101")),
            c("B 课", sec(4, 1, 2, "E102", weeks = "见通知")),
            c("C 课", sec(4, 5, 6, "E103"))
        )
        val st = FreeRoom.statusAt(list, 4, 1, 2, week = 6)
        val text = FreeRoom.summary(st)
        assertTrue(text, text.contains("间空着"))
        assertTrue(text, text.contains("周次认不出"))
        assertTrue(text, text.contains("不敢说"))
        // 只有 E103 是真空，E101 确实有课，E102 说不清
        assertTrue(text, text.startsWith("3 间里 1 间空着"))
    }

    @Test
    fun `没有说不清的就不多那句尾巴`() {
        val list = listOf(c("A 课", sec(4, 1, 2, "E101", weeks = "1-8")))
        val text = FreeRoom.summary(FreeRoom.statusAt(list, 4, 1, 2, week = 12))
        assertFalse(text.contains("周次认不出"))
    }
}
