package com.haut.assistant.net.api

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HtmlPage] 解析的单测。
 *
 * 钉的是这一批改掉的三处：
 *   · **表格与散段是两路内容，不能二选一** —— 真账号的学籍卡只有一张打印表头（姓名 | 拼音），
 *     真内容全在没标签的散段里；以前「表格非空就不读散段」把 48 段全丢了；
 *   · **散段的上限不能把后面的段切掉**（以前的 40 段不够真账号的 48 段）；
 *   · **一行里全是 `<td>` 时不配对** —— 否则数据表会被配出「2021001 → 张三」这种编出来的栏目名。
 */
class HtmlPageParseTest {

    @Test
    fun `表格只有打印表头时散段里的真内容照样读出来`() {
        val html = """
            <table><tr><td>姓名</td><td>拼音</td></tr></table>
            <div class="panel-body"><p>202600000000</p><p>王晗宁</p><p>Wang Hanning</p></div>
        """.trimIndent()
        val p = HtmlPage.parse(html)
        assertEquals(listOf(listOf("姓名", "拼音")), p.rows)
        assertEquals(listOf("202600000000", "王晗宁", "Wang Hanning"), p.paragraphs)
    }

    @Test
    fun `只有一行表被当成一行数据`() {
        val p = HtmlPage.parse("<table><tr><td>姓名</td><td>拼音</td></tr></table>")
        assertEquals(emptyList<String>(), p.headers)
        assertEquals(listOf(listOf("姓名", "拼音")), p.rows)
    }

    @Test
    fun `th 加 td 的一行认成栏目与值`() {
        val html = "<table><tr><th>学号</th><td>2021001</td></tr></table>"
        assertEquals(
            listOf("学号" to "2021001"),
            HtmlPage.readPairs(Jsoup.parse(html))
        )
    }

    @Test
    fun `label 加相邻的 span 也认成栏目与值`() {
        val html = "<div><label>学号：</label><span>2021001</span></div>"
        assertEquals(
            listOf("学号" to "2021001"),
            HtmlPage.readPairs(Jsoup.parse(html))
        )
    }

    @Test
    fun `全是 td 的一行不会配出编出来的栏目名`() {
        // 同一行里两两配对会得到「2021001 → 张三」：那不是教务写的栏目名
        val html = "<table><tr><td>2021001</td><td>张三</td></tr></table>"
        assertEquals(emptyList<Pair<String, String>>(), HtmlPage.readPairs(Jsoup.parse(html)))
    }

    @Test
    fun `同样的散段只留一条`() {
        val html = "<div class=\"panel-body\"><p>在读</p><p>在读</p><p>本科</p></div>"
        assertEquals(listOf("在读", "本科"), HtmlPage.parse(html).paragraphs)
    }

    @Test
    fun `散段很多时读到两百条为止 前面的顺序不变`() {
        val sb = StringBuilder("<div class=\"panel-body\">")
        for (i in 1..250) sb.append("<p>s").append(i).append("</p>")
        sb.append("</div>")
        val p = HtmlPage.parse(sb.toString())
        assertEquals(200, p.paragraphs.size)
        assertEquals("s1", p.paragraphs.first())
        assertEquals("s200", p.paragraphs.last())
    }

    @Test
    fun `空白页什么都不给也不报错`() {
        val p = HtmlPage.parse("")
        assertTrue(p.rows.isEmpty())
        assertTrue(p.paragraphs.isEmpty())
        assertTrue(p.pairs.isEmpty())
    }
}
