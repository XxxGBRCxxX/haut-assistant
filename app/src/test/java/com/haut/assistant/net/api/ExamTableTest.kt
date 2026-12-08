package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「考试安排」这一页的取数方式与读表（不联网）。
 *
 * 这里钉的是 2026-10-15 真账号上踩出来的那两件事：
 * 直接 GET 回来的是查询表单（认不出就要说认不出，**不许当成空表**），
 * 真数据在 `doType=query` 的 JSON 上（`items` 空数组才是「还没排考」）。
 */
class ExamTableTest {

    private val real = "/jwglxt/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105"

    @Test
    fun `取数地址一定带 doType=query`() {
        val url = ExamTable.dataUrl(real)
        assertEquals("$real&${ExamTable.QUERY_FLAG}", url)
        // 路径里本来就有 ?gnmkdm=：再加参数只能用 &
        assertEquals(1, url.count { it == '?' })
    }

    @Test
    fun `学年学期拼在取数地址末尾`() {
        val url = ExamTable.dataUrl(real, "xnm=2026&xqm=3")
        assertTrue(url.endsWith("&${ExamTable.QUERY_FLAG}&xnm=2026&xqm=3"))
        // 调用方多写一个 & 也不该出现两个 &&
        assertTrue(!ExamTable.dataUrl(real, "&xnm=2026").contains("&&"))
        // 没有学期时不留尾巴
        assertTrue(!ExamTable.dataUrl(real, "  ").endsWith("&"))
    }

    @Test
    fun `items 空数组就是教务还没排考`() {
        val t = ExamTable.parse("""{"currentPage":1,"currentResult":0,"items":[],"total":0}""")
        assertEquals(0, t?.rows?.size ?: -1)
        assertEquals(0, t?.headers?.size ?: -1)
        assertTrue(ExamTable.noteOf(0).contains("还没排"))
    }

    /**
     * 说明句里不许带冒号。
     *
     * 信息页详情那一层把「短词：内容」的段落当成栏目渲染（`InfoDetailScreen.splitField`），
     * 带上冒号就会在页面上多出一个叫「教务回的考试表是空的」的假栏目 —— 2026-10-15
     * 在模拟器上真看到了这一幕，所以在这里钉住。
     */
    @Test
    fun `说明句里不带冒号免得被当成栏目`() {
        for (n in listOf(0, 1, 7)) {
            val note = ExamTable.noteOf(n)
            assertTrue("说明句不许带冒号：$note", !note.contains("："))
            // 说到几条时得真把数字说出来
            if (n > 0) assertTrue("说明句要说清几条：$note", note.contains(n.toString()))
        }
    }

    @Test
    fun `读得出一行考试并换成中文栏目名`() {
        val json = """
            {"items":[
              {"kcmc":"高等数学B（一）","ksrq":"2027-01-12","kssj":"10:25","cdmc":"莲4-136","zwh":"18"},
              {"kcmc":"大学物理","ksrq":"2027-01-15","kssj":"08:30","cdmc":"莲5-201","zwh":"07"}
            ],"total":2}
        """.trimIndent()
        val t = ExamTable.parse(json)!!
        assertEquals(listOf("课程", "考试日期", "开考时间", "考场", "座位号"), t.headers)
        assertEquals(2, t.rows.size)
        assertEquals(listOf("高等数学B（一）", "2027-01-12", "10:25", "莲4-136", "18"), t.rows[0])
        assertEquals(listOf("大学物理", "2027-01-15", "08:30", "莲5-201", "07"), t.rows[1])
        assertTrue(ExamTable.noteOf(2).contains("2 条"))
    }

    @Test
    fun `整列都是空的字段不占一列`() {
        val json = """{"items":[{"kcmc":"高等数学","ksdd":"","bzxx":""},{"kcmc":"大学物理","ksdd":"","bzxx":""}]}"""
        val t = ExamTable.parse(json)!!
        assertEquals(listOf("课程"), t.headers)
    }

    @Test
    fun `嵌套对象与数组不摊进格子里`() {
        val json = """{"items":[{"kcmc":"高等数学","detail":{"a":1},"list":[1,2],"zwh":"3"}]}"""
        val t = ExamTable.parse(json)!!
        assertEquals(listOf("课程", "座位号"), t.headers)
        assertEquals(listOf("高等数学", "3"), t.rows[0])
    }

    @Test
    fun `认不出的字段原样显示教务给的键名`() {
        val json = """{"items":[{"kcmc":"高等数学","xskszh":"1"}]}"""
        val t = ExamTable.parse(json)!!
        assertEquals(listOf("课程", "xskszh"), t.headers)
        assertEquals("xskszh", ExamTable.labelOf("xskszh"))
    }

    /**
     * 最要紧的一条：教务回的**查询表单 HTML** 必须被认成「认不出」。
     *
     * 老实现把表单里的 option 当成表格行，于是 0 条考试被报成 4 条 ——
     * 这条测试就是钉住那个 bug 不许回来。
     */
    @Test
    fun `查询表单的 HTML 不许被当成表格`() {
        val html = """
            <html><head><title></title></head><body>
            <form id="searchForm" name="form" action="/jwglxt/kwgl/kscx_cxXsksxxIndex.html" method="post">
              <select name="cx_xnm"><option value="2026" selected>2026-2027</option></select>
              <select name="cx_xqm"><option value="3" selected>1</option><option value="12">2</option></select>
            </form>
            <table id="tabGrid"><tr><td>这里没有考试</td></tr></table>
            </body></html>
        """.trimIndent()
        assertNull(ExamTable.parse(html))
        assertNull(ExamTable.parse(""))
        assertNull(ExamTable.parse("""{"success":false,"message":"没有权限"}"""))
        assertTrue(ExamTable.NOT_A_TABLE_HINT.contains("不是考试表"))
        // 这句话里不许把它说成「没有考试」
        assertTrue(!ExamTable.NOT_A_TABLE_HINT.contains("还没排考"))
    }
}
