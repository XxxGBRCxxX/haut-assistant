package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新闻与天气的解析规则（2026-11-30）。
 *
 * 这几条都是「看着对、其实错」的地方：天气码 61 是小雨不是中雨；
 * 锚文本太短的是「更多&gt;&gt;」；`/x/y.htm` 与 `x/y.htm` 拼出来的地址不一样。
 */
class CampusNewsTextTest {

    // ────────────────────────── 天气 ──────────────────────────

    @Test
    fun `常见天气码说对`() {
        assertEquals("晴", CampusNewsText.weatherText(0))
        assertEquals("多云", CampusNewsText.weatherText(2))
        assertEquals("阴", CampusNewsText.weatherText(3))
        assertEquals("小雨", CampusNewsText.weatherText(61))
        assertEquals("中雨", CampusNewsText.weatherText(63))
        assertEquals("大雨", CampusNewsText.weatherText(65))
        assertEquals("雷阵雨", CampusNewsText.weatherText(95))
    }

    @Test
    fun `认不出的天气码如实说数字`() {
        assertEquals("未知天气码 123", CampusNewsText.weatherText(123))
    }

    @Test
    fun `降水类判定`() {
        assertTrue(CampusNewsText.isWet(61))
        assertTrue(CampusNewsText.isWet(95))
        assertFalse(CampusNewsText.isWet(0))
        assertFalse(CampusNewsText.isWet(3))
    }

    @Test
    fun `穿衣建议按最高温分档`() {
        assertTrue(CampusNewsText.adviceText(20.0, 30.0, 0).contains("短袖"))
        assertTrue(CampusNewsText.adviceText(15.0, 22.0, 0).contains("长袖"))
        assertTrue(CampusNewsText.adviceText(8.0, 15.0, 0).contains("外套"))
        assertTrue(CampusNewsText.adviceText(-2.0, 4.0, 0).contains("羽绒服"))
    }

    @Test
    fun `温差大与零下会额外提醒`() {
        assertTrue(CampusNewsText.adviceText(3.0, 18.0, 0).contains("早晚温差大"))
        assertTrue(CampusNewsText.adviceText(-3.0, 4.0, 0).contains("帽子手套"))
    }

    @Test
    fun `有降水就提醒带伞`() {
        assertTrue(CampusNewsText.adviceText(18.0, 26.0, 61).contains("带伞"))
        assertFalse(CampusNewsText.adviceText(18.0, 26.0, 0).contains("带伞"))
    }

    @Test
    fun `天气那一行只写接口给了的字段`() {
        val line = CampusNewsText.weatherLine(
            "莲花街校区", 2, 21.4, 15.0, 26.0, null, null, null
        )
        assertTrue(line, line.contains("莲花街校区"))
        assertTrue(line, line.contains("多云"))
        assertTrue(line, line.contains("21.4℃"))
        // 没给的湿度/风不出现
        assertFalse(line, line.contains("湿度"))
        assertFalse(line, line.contains("风 "))
    }

    @Test
    fun `天气请求地址带两个校区坐标与上海时区`() {
        val u = CampusNewsText.weatherUrl(34.83, 113.53)
        assertTrue(u, u.contains("latitude=34.83"))
        assertTrue(u, u.contains("longitude=113.53"))
        assertTrue(u, u.contains("Asia%2FShanghai"))
        assertTrue(u, u.contains("weather_code"))
    }

    // ────────────────────────── 新闻 ──────────────────────────

    @Test
    fun `挑链接只认够长且像文章的`() {
        val html = """
            <html><body>
              <a href="/info/1001/1234.htm">关于做好2026年寒假学生工作的通知</a>
              <a href="/info/1001/1.htm">更多&gt;&gt;</a>
              <a href="/about.html">学校简介</a>
              <a href="/info/1002/999.htm">2026届毕业生就业双选会安排</a>
            </body></html>
        """.trimIndent()
        val items = CampusNewsText.pickLinks(html, "https://www.haut.edu.cn/", 10)
        assertEquals(2, items.size)
        assertTrue(items[0].first.contains("寒假"))
        assertTrue(items[1].first.contains("就业"))
        // 短锚文本（更多>>）与不含 info/、.htm 的链接都不算
        assertFalse(items.any { it.first.contains("更多") })
    }

    @Test
    fun `相对地址绝对化`() {
        assertEquals(
            "https://www.haut.edu.cn/info/1.htm",
            CampusNewsText.absolute("https://www.haut.edu.cn/", "/info/1.htm")
        )
        assertEquals(
            "https://jwc.haut.edu.cn/news/2.htm",
            CampusNewsText.absolute("https://jwc.haut.edu.cn/news/", "2.htm")
        )
        assertEquals(
            "http://other.cn/x.htm",
            CampusNewsText.absolute("https://www.haut.edu.cn/", "http://other.cn/x.htm")
        )
    }

    @Test
    fun `去标签与反转义`() {
        assertEquals("通知", CampusNewsText.stripTags("<span>通知</span>"))
        assertEquals("A & B", CampusNewsText.unescape("A &amp; B"))
        assertEquals("a b", CampusNewsText.unescape("a&nbsp;b"))
    }

    @Test
    fun `重复链接只留一条`() {
        val html = """
            <a href="/info/1.htm">关于2026年寒假放假安排的通知</a>
            <a href="/info/1.htm">关于2026年寒假放假安排的通知</a>
        """.trimIndent()
        assertEquals(1, CampusNewsText.pickLinks(html, "https://www.haut.edu.cn/", 10).size)
    }

    @Test
    fun `页面上没解析出列表时如实说`() {
        val lines = CampusNewsText.newsLines("校园新闻", emptyList())
        assertTrue(lines[0].contains("没解析出列表"))
    }

    @Test
    fun `抓取失败时把那句原因写在第一行`() {
        val lines = CampusNewsText.newsLines("校园新闻", emptyList(), "抓不到这个页面（HTTP 403）")
        assertEquals("抓不到这个页面（HTTP 403）", lines[0])
    }

    @Test
    fun `列出新闻时带序号`() {
        val lines = CampusNewsText.newsLines(
            "校园新闻",
            listOf("标题一（够长够长）" to "u1", "标题二（够长够长）" to "u2")
        )
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("1. "))
        assertTrue(lines[1].startsWith("2. "))
    }
}
