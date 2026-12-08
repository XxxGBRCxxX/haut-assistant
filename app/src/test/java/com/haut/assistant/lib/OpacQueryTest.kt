package com.haut.assistant.lib

import java.net.URLEncoder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图书馆检索请求体（[OpacQuery]）的钉子。
 *
 * 这里的值是 2026-10-15 匿名打真接口实测出来的（记录 `_work/lib/API_NOTES.md`，
 * 原始配置 `_work/lib/search_confs.json`），所以三张表的**内容与顺序**照实现钉住：
 * 顺序就是界面上「高级检索」下拉框的顺序，不是随手排的。
 *
 * **不许断言 JSON 的键顺序**：JVM 上的参考实现 org.json 底层是 HashMap，
 * 键顺序随机（与手机上 Android 自带的实现不同），只按键取值。
 *
 * 另一条实测规矩也钉在这里：筛选的值必须是 `facetList` 里那一项的 **code**
 * （如 `pubYearFacet` + `2023`），拿显示名（如「总馆」）去筛会回 total=0。
 */
class OpacQueryTest {

    /** 把实现拼出来的字符串再解回对象，按键取值 —— 绝不断言键顺序 */
    private fun jsonOf(
        terms: List<OpacQuery.Term>,
        filters: List<OpacQuery.Filter> = emptyList(),
        page: Int = 1,
        pageSize: Int = OpacQuery.DEFAULT_PAGE_SIZE,
        sortField: String = "relevance"
    ): JSONObject = JSONObject(OpacQuery.body(terms, filters, page, pageSize, sortField))

    private fun keyword(text: String) = listOf(OpacQuery.Term("all", text))

    // ------------------------------------------------------------ 三张表

    @Test
    fun `三张表的键与顺序按实测配置`() {
        // 可检索字段：最常用的关键词排第一，其余照 search_confs 定的界面顺序
        assertEquals(
            listOf("all", "titles", "authors", "subjects", "classnoes", "callno", "publisher", "series", "abstract", "isbns"),
            OpacQuery.FIELDS.map { it.key }
        )
        assertEquals(
            listOf("关键词", "题名", "责任者", "主题", "分类号", "索书号", "出版社", "丛书", "摘要", "ISBN"),
            OpacQuery.FIELDS.map { it.label }
        )
        // 匹配方式：任意匹配是默认
        assertEquals(listOf("*", "=", "<=", "~"), OpacQuery.OPERATORS.map { it.key })
        assertEquals(listOf("任意匹配", "完全匹配", "前方匹配", "包含"), OpacQuery.OPERATORS.map { it.label })
        // 排序字段（search_confs 的 sortFields['idx.opac']）
        assertEquals(listOf("relevance", "callno", "pub_year"), OpacQuery.SORTS.map { it.key })
        assertEquals(listOf("综合推荐", "索书号", "出版年"), OpacQuery.SORTS.map { it.label })
        // 行与行之间的连接词：0 并且 / 1 或者
        assertEquals(listOf(0 to "并且", 1 to "或者"), OpacQuery.LOGICS)
        // 实测常量的值
        assertEquals("idx.opac", OpacQuery.INDEX_NAME)
        assertEquals(20, OpacQuery.DEFAULT_PAGE_SIZE)
        assertEquals("groupId", OpacQuery.COLLAPSE_FIELD)
    }

    @Test
    fun `认不出的字段名原样回`() {
        assertEquals("关键词", OpacQuery.fieldLabel("all"))
        assertEquals("题名", OpacQuery.fieldLabel("titles"))
        assertEquals("ISBN", OpacQuery.fieldLabel("isbns"))
        // 认不出不猜（与 ExamTable.labelOf 同一口径）
        assertEquals("xskszh", OpacQuery.fieldLabel("xskszh"))
        assertEquals("", OpacQuery.fieldLabel(""))
    }

    // ------------------------------------------------------------ 请求体

    @Test
    fun `请求体的固定栏目一个都不能少`() {
        val o = jsonOf(keyword("数学"))
        assertEquals(1, o.getInt("page"))
        assertEquals(20, o.getInt("pageSize"))
        assertEquals("idx.opac", o.getString("indexName"))
        assertEquals("relevance", o.getString("sortField"))
        assertEquals("desc", o.getString("sortType"))
        assertEquals("groupId", o.getString("collapseField"))
        val q = o.getJSONArray("queryFieldList")
        assertEquals(1, q.length())
        val t = q.getJSONObject(0)
        assertEquals(0, t.getInt("logic"))
        assertEquals("all", t.getString("field"))
        assertEquals("*", t.getString("operator"))
        assertEquals(1, t.getJSONArray("values").length())
        assertEquals("数学", t.getJSONArray("values").getString(0))
        assertEquals(0, o.getJSONArray("filterFieldList").length())
    }

    @Test
    fun `请求体就是前端那八个栏目`() {
        val o = jsonOf(keyword("数学"))
        val keys = o.keys().asSequence().toSet()
        assertEquals(
            setOf("page", "pageSize", "indexName", "sortField", "sortType", "collapseField", "queryFieldList", "filterFieldList"),
            keys
        )
    }

    @Test
    fun `第一行固定并且 后面的行保留所选逻辑`() {
        val o = jsonOf(
            listOf(
                OpacQuery.Term("all", "数学", logic = 1),
                OpacQuery.Term("titles", "高等数学", "*", 1)
            )
        )
        val q = o.getJSONArray("queryFieldList")
        assertEquals(2, q.length())
        // 第一行不管调用方写什么都是 0（并且）—— 实现里是写死的
        assertEquals(0, q.getJSONObject(0).getInt("logic"))
        assertEquals(1, q.getJSONObject(1).getInt("logic"))
        assertEquals("all", q.getJSONObject(0).getString("field"))
        assertEquals("titles", q.getJSONObject(1).getString("field"))
        assertEquals("*", q.getJSONObject(1).getString("operator"))
        assertEquals("高等数学", q.getJSONObject(1).getJSONArray("values").getString(0))
    }

    @Test
    fun `空条件被丢掉 值去掉首尾空格`() {
        val o = jsonOf(
            listOf(
                OpacQuery.Term("all", "   "),
                OpacQuery.Term("titles", " 高等数学 "),
                OpacQuery.Term("subjects", "")
            )
        )
        val q = o.getJSONArray("queryFieldList")
        assertEquals(1, q.length())
        assertEquals("titles", q.getJSONObject(0).getString("field"))
        assertEquals("高等数学", q.getJSONObject(0).getJSONArray("values").getString(0))
        // 剩下这一条成了第一行，逻辑照样是 0
        assertEquals(0, q.getJSONObject(0).getInt("logic"))
        // 一条都没剩也还是合法请求体（发不发由调用方定）
        val bare = jsonOf(emptyList())
        assertEquals(0, bare.getJSONArray("queryFieldList").length())
        assertEquals(0, bare.getJSONArray("filterFieldList").length())
        assertEquals("idx.opac", bare.getString("indexName"))
    }

    @Test
    fun `页码每页条数越界回到默认`() {
        assertEquals(1, jsonOf(keyword("数学"), page = 0).getInt("page"))
        assertEquals(1, jsonOf(keyword("数学"), page = -3).getInt("page"))
        assertEquals(5, jsonOf(keyword("数学"), page = 5).getInt("page"))
        assertEquals(20, jsonOf(keyword("数学"), pageSize = 0).getInt("pageSize"))
        assertEquals(20, jsonOf(keyword("数学"), pageSize = -1).getInt("pageSize"))
        assertEquals(50, jsonOf(keyword("数学"), pageSize = 50).getInt("pageSize"))
        // 排序字段照传，方向恒为 desc（实测前端就是这个口径）
        val o = jsonOf(keyword("数学"), sortField = "pub_year")
        assertEquals("pub_year", o.getString("sortField"))
        assertEquals("desc", o.getString("sortType"))
    }

    @Test
    fun `筛选用 facet 的 code 空筛选不占位`() {
        val o = jsonOf(
            keyword("数学"),
            filters = listOf(
                OpacQuery.Filter("pubYearFacet", listOf("2023")),
                OpacQuery.Filter("locations", listOf("01", "02")),
                OpacQuery.Filter("", listOf("x")),
                OpacQuery.Filter("docType", emptyList())
            )
        )
        val f = o.getJSONArray("filterFieldList")
        assertEquals(2, f.length())
        assertEquals("pubYearFacet", f.getJSONObject(0).getString("field"))
        assertEquals(0, f.getJSONObject(0).getInt("logic"))
        assertEquals("=", f.getJSONObject(0).getString("operator"))
        assertEquals(1, f.getJSONObject(0).getJSONArray("values").length())
        assertEquals("2023", f.getJSONObject(0).getJSONArray("values").getString(0))
        assertEquals("locations", f.getJSONObject(1).getString("field"))
        assertEquals(2, f.getJSONObject(1).getJSONArray("values").length())
        assertEquals("02", f.getJSONObject(1).getJSONArray("values").getString(1))
    }

    @Test
    fun `filtersOf 只把 code 原样搬过去`() {
        val f = OpacQuery.filtersOf(
            mapOf(
                "libs" to listOf("00000"),
                "holdingTypes" to listOf("print"),
                "docType" to emptyList()
            )
        )
        // 空的一组直接不占位
        assertEquals(2, f.size)
        // 顺序按 map 的遍历顺序（LinkedHashMap 保住插入序）
        assertEquals(listOf("libs", "holdingTypes"), f.map { it.field })
        assertEquals(listOf("00000"), f.first { it.field == "libs" }.values)
        // facet 里显示的「总馆」不能替掉 code（拿显示名筛会回 total=0）
        assertFalse(f.toString(), f.toString().contains("总馆"))
    }

    @Test
    fun `空筛选与空字段判空`() {
        assertTrue(OpacQuery.Filter("", listOf("a")).isEmpty)
        assertTrue(OpacQuery.Filter("docType", emptyList()).isEmpty)
        assertFalse(OpacQuery.Filter("docType", listOf("doc.01")).isEmpty)
    }

    @Test
    fun `simpleBody 就是关键词走 all 字段`() {
        assertEquals(OpacQuery.body(keyword("数学")), OpacQuery.simpleBody("数学"))
        val o = JSONObject(OpacQuery.simpleBody("数学", page = 2, pageSize = 5, sortField = "callno"))
        val t = o.getJSONArray("queryFieldList").getJSONObject(0)
        assertEquals("all", t.getString("field"))
        assertEquals("*", t.getString("operator"))
        assertEquals("数学", t.getJSONArray("values").getString(0))
        assertEquals(2, o.getInt("page"))
        assertEquals(5, o.getInt("pageSize"))
        assertEquals("callno", o.getString("sortField"))
        assertEquals("groupId", o.getString("collapseField"))
        assertEquals(0, o.getJSONArray("filterFieldList").length())
    }

    // ------------------------------------------------------------ 几个 URL

    @Test
    fun `相关资源地址把题名编码了`() {
        val bibId = "ma6594ecd45572a7dcdc7c39873eb4801"
        val url = OpacQuery.relatedUrl(bibId, "高等数学.上册")
        // 前缀 /meta-local 不能少：少了它由 nginx 直接回 404（实测对照见 OpacQuery.kt:176-178）
        assertTrue(url, url.startsWith("/meta-local/opac/search/search_related/$bibId?title="))
        assertTrue(url, url.contains("title=" + URLEncoder.encode("高等数学.上册", "UTF-8")))
        // 中文不许原样进地址（不编码就是坏地址）
        assertFalse(url, url.contains("高等数学"))
        assertTrue(url, url.endsWith("&isJournal=false"))
        // 期刊那条路
        assertTrue(OpacQuery.relatedUrl("m1", "数学学报", isJournal = true).endsWith("&isJournal=true"))
        // 空格与斜杠都必须编码
        assertTrue(OpacQuery.relatedUrl("m1", "a b").contains("title=a+b"))
        assertTrue(OpacQuery.relatedUrl("m1", "O13/2").contains("title=O13%2F2"))
        // 空题名也照样给（实测空串也能回）
        assertEquals("/meta-local/opac/search/search_related/m1?title=&isJournal=false", OpacQuery.relatedUrl("m1", ""))
    }

    @Test
    fun `电子版地址把 ISBN 编码了`() {
        // 横线是 URLEncoder 的安全字符，真 ISBN 原样过
        // 前缀 /meta-local 同样不能少（OpacQuery.kt:188-189）
        assertEquals("/meta-local/link/res/search?isbn=978-7-04-058981-8", OpacQuery.linkResUrl("978-7-04-058981-8"))
        assertTrue(OpacQuery.linkResUrl("978 7").endsWith("isbn=978+7"))
        val chinese = OpacQuery.linkResUrl("高等数学")
        assertTrue(chinese, chinese.contains("isbn=" + URLEncoder.encode("高等数学", "UTF-8")))
        assertFalse(chinese, chinese.contains("高等数学"))
    }

    @Test
    fun `馆藏导航按真模板替条码`() {
        // 模板来自 search_confs 的 extConfs：
        // https://rflib.haut.edu.cn/tsdw/GotoFlash.aspx?szBarCode=$[barCode]
        val url = OpacQuery.navUrl("111877940")
        assertEquals("https://rflib.haut.edu.cn/tsdw/GotoFlash.aspx?szBarCode=111877940", url)
        // 占位符一个字符都不许剩
        assertFalse(url, url.contains("\$[barCode]"))
        assertFalse(url, url.contains("["))
        assertFalse(url, url.contains("]"))
        assertTrue(url, url.startsWith("https://rflib.haut.edu.cn/tsdw/GotoFlash.aspx?"))
        // 前后空格先削掉
        assertEquals(url, OpacQuery.navUrl("  111877940  "))
        // 没有条码就回空串（那个页面只认条码，不许拿索书号去凑）
        assertEquals("", OpacQuery.navUrl(""))
        assertEquals("", OpacQuery.navUrl("   "))
        // 条码里真有空格之类也得编码
        assertTrue(OpacQuery.navUrl("11 88").endsWith("szBarCode=11+88"))
    }
}
