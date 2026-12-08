package com.haut.assistant.timetable

import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.CourseSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表二维码分享（2026-11-30）。
 *
 * 两件事必须钉住：**往返不走样**（同学扫到的是同一份课表）、
 * **装不下就直说**（不偷偷砍几门课）。
 */
class QrShareTest {

    private fun c(name: String, vararg sec: CourseSection) =
        Course(id = 5, name = name, teacher = "张三", sections = sec.toList())

    private fun sec(day: Int, s: Int, e: Int, weeks: String = "1-16", room: String = "A101") =
        CourseSection(day = day, startPeriod = s, endPeriod = e, weeks = weeks, room = room)

    private fun sample(n: Int): List<Course> = (1..n).map { i ->
        c(
            "课程$i",
            sec(1, 1, 2), sec(3, 3, 4), sec(5, 5, 6)
        )
    }

    @Test
    fun `单个二维码文本以标记开头`() {
        val p = QrShare.pack(sample(1))
        assertTrue(p.text.startsWith(QrShare.MARK + ":"))
        assertEquals(1, p.courses)
    }

    @Test
    fun `往返不走样`() {
        val src = sample(3)
        val back = QrShare.unpack(QrShare.pack(src).text)
        assertNotNull(back)
        assertEquals(3, back!!.size)
        assertEquals("课程1", back[0].name)
        assertEquals("张三", back[0].teacher)
        assertEquals(3, back[0].sections.size)
        assertEquals(1, back[0].sections[0].day)
        assertEquals(1, back[0].sections[0].startPeriod)
        assertEquals(2, back[0].sections[0].endPeriod)
        assertEquals("1-16", back[0].sections[0].weeks)
        assertEquals("A101", back[0].sections[0].room)
    }

    @Test
    fun `导入的是本地课`() {
        val back = QrShare.unpack(QrShare.pack(sample(1)).text)!!
        assertTrue("扫码导入的必须按本地课存，否则教务重拉就没了", back[0].isLocal)
        assertEquals(0L, back[0].id)
    }

    @Test
    fun `压缩后能装进二维码`() {
        // 18 门课、每门 3 段：这是典型一学期的量
        val p = QrShare.pack(sample(18))
        assertFalse("18 门课压完 " + p.text.length + " 字符，超过上限", p.tooLong)
        assertTrue(p.text.length < QrShare.MAX_CHARS)
    }

    @Test
    fun `课多到装不下时如实说`() {
        // gzip 对「课程1…课程60」这种高度重复的内容压得很狠，所以造有区分度的名字
        val big = (1..200).map { i ->
            c(
                "课程" + i + "-" + (1000 + i * 37),
                sec(1, 1, 2, weeks = "1-8,10-16", room = "教三楼" + (300 + i)),
                sec(3, 3, 4, weeks = "1-16", room = "B" + (200 + i)),
                sec(5, 5, 6, weeks = "2-18", room = "实验楼" + (400 + i))
            )
        }
        val p = QrShare.pack(big)
        assertTrue(p.tooLong)
        assertTrue(QrShare.hint(p).contains("超过二维码能装的上限"))
        assertTrue(QrShare.hint(p).contains("JSON"))
    }

    @Test
    fun `装得下时提示里写清门数`() {
        val p = QrShare.pack(sample(2))
        assertTrue(QrShare.hint(p).contains("2 门课"))
        assertTrue(QrShare.hint(p).contains("装得下"))
    }

    @Test
    fun `没有分段的课不进二维码`() {
        val p = QrShare.pack(listOf(Course(name = "空课", sections = emptyList())))
        assertEquals(0, p.courses)
    }

    @Test
    fun `非法分段被丢掉`() {
        val bad = Course(
            name = "坏课",
            sections = listOf(
                CourseSection(day = 9, startPeriod = 1, endPeriod = 2),
                CourseSection(day = 1, startPeriod = 3, endPeriod = 2)
            )
        )
        assertEquals(0, QrShare.pack(listOf(bad)).courses)
    }

    @Test
    fun `不是我们的字符串回 null`() {
        assertNull(QrShare.unpack("hello"))
        assertNull(QrShare.unpack(""))
        assertNull(QrShare.unpack("htq1:@@@"))
    }

    @Test
    fun `被截断的字符串回 null 而不是半份课表`() {
        val text = QrShare.pack(sample(3)).text
        assertNull(QrShare.unpack(text.substring(0, text.length / 2)))
    }

    @Test
    fun `空课表也能打包成空`() {
        val p = QrShare.pack(emptyList())
        assertEquals(0, p.courses)
        assertEquals(emptyList<Course>(), QrShare.unpack(p.text))
    }
}
