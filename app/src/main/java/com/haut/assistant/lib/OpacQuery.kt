package com.haut.assistant.lib

import org.json.JSONArray
import org.json.JSONObject

/**
 * 图书馆书目检索（汇文 Space）的**请求体构造**（纯逻辑，零 Android import）。
 *
 * ## 这些值是实测出来的，不是猜的
 * 2026-10-15 匿名打真接口验过：
 *   · 检索配置 `GET /meta-local/opac/search/search_confs` 给出可检索字段、操作符、
 *     排序字段与默认每页条数（存 `_work/lib/search_confs.json`）；
 *   · `POST /meta-local/opac/search/` 的 body 就是前端那套 `searchParam`，回
 *     `{code:0,data:{total,actualTotal,dataList,facetList}}`；
 *   · **筛选（`filterFieldList`）的值必须用 `facetList` 里那一项的 `code`**：
 *     实测 `field=pubYearFacet, values=[2023]` 把「数学」从 15215 条收到 924 条、
 *     `field=docType, values=[doc.01]` 收到 14648 条；而拿**显示名**去筛
 *     （`values=[总馆]`）会回 **total=0**（不是报错，是筛不到 → 界面上会显示「没有结果」，
 *     这种错法最难查，所以值一律从 facet 的 code 取，不许拿 name 拼）。
 *
 * ## 为什么 body 用 org.json 拼
 * 与工程其它地方一致：解析用 `ZfJson`，拼装用 `org.json`（Android 自带，
 * 单测里有 `testImplementation 'org.json:json:20231013'`）——手写字符串拼接
 * 遇到书名里的引号就会拼出坏 JSON。
 */
object OpacQuery {

    /** 检索用的索引名，来自 search_confs 的 `baseConfs.indexName` */
    const val INDEX_NAME = "idx.opac"

    /** 默认每页条数，来自 search_confs 的 `baseConfs.pageSize` */
    const val DEFAULT_PAGE_SIZE = 20

    /**
     * 同一种书的不同版本会挂在同一个 groupId 上，`collapseField=groupId` 让结果按书目聚合
     * （前端也是这么带的，去掉之后同一本书会出现十几条）。
     */
    const val COLLAPSE_FIELD = "groupId"

    /** 一个可检索字段（图书馆那边管它叫「检索项」） */
    data class Field(val key: String, val label: String)

    /**
     * 可检索字段（key 一律来自 search_confs 的 `searchFields`，label 是界面上的中文）。
     *
     * **顺序就是界面上「高级检索」下拉框的顺序**：最常用的关键词排第一，
     * 其余按「用户问得多的」排（题名、责任者、主题、分类号、索书号、出版社、丛书、摘要、ISBN）。
     */
    val FIELDS: List<Field> = listOf(
        Field("all", "关键词"),
        Field("titles", "题名"),
        Field("authors", "责任者"),
        Field("subjects", "主题"),
        Field("classnoes", "分类号"),
        Field("callno", "索书号"),
        Field("publisher", "出版社"),
        Field("series", "丛书"),
        Field("abstract", "摘要"),
        Field("isbns", "ISBN")
    )

    /** 字段 key → 中文名；认不出就原样回（与 `ExamTable.labelOf` 同一口径：不猜） */
    fun fieldLabel(key: String): String = FIELDS.firstOrNull { it.key == key }?.label ?: key

    /** 一个匹配方式 */
    data class Operator(val key: String, val label: String)

    /**
     * 匹配方式，实测自 search_confs 的操作符表。
     *
     * 默认用 `*`（任意匹配）：它是前端检索框的默认值，也是唯一在真接口上大量验证过的
     * —— 「数学」15215 条、「高等数学」按题名 1884 条都是拿 `*` 打的。
     */
    val OPERATORS: List<Operator> = listOf(
        Operator("*", "任意匹配"),
        Operator("=", "完全匹配"),
        Operator("<=", "前方匹配"),
        Operator("~", "包含")
    )

    /** 排序方式，来自 search_confs 的 `sortFields['idx.opac']` */
    data class Sort(val key: String, val label: String)

    val SORTS: List<Sort> = listOf(
        Sort("relevance", "综合推荐"),
        Sort("callno", "索书号"),
        Sort("pub_year", "出版年")
    )

    /** 一条检索条件（高级检索里一人一行） */
    data class Term(
        val field: String,
        val value: String,
        val operator: String = "*",
        /** 0 = 并且（前端第一行固定是 0）。其它取值前端另有含义，这里只暴露 0/1，见 [LOGICS] */
        val logic: Int = 0
    ) {
        val isBlank: Boolean get() = value.isBlank()
    }

    /** 行与行之间怎么连（实测只验过 0；1 是「或者」，界面上第二行起才给选） */
    val LOGICS: List<Pair<Int, String>> = listOf(0 to "并且", 1 to "或者")

    /** 一条筛选：`field` 是 facet 的 code（如 pubYearFacet / docType / locations），`values` 是 facet 项的 code */
    data class Filter(val field: String, val values: List<String>) {
        // 注意 `this.field`：光写 `field` 会被当成这个属性的「幕后字段」（Kotlin 的软关键字），
        // 于是报「Property must be initialized」——别把它当成数据类那个同名字段。
        val isEmpty: Boolean get() = this.field.isBlank() || values.isEmpty()
    }

    /**
     * 拼检索请求体。
     *
     * @param terms   至少一条非空；空条件会被丢掉（前端也要求至少填一项才发请求）
     * @param filters 从 `facetList` 点出来的筛选，值必须是 facet 项的 code
     */
    fun body(
        terms: List<Term>,
        filters: List<Filter> = emptyList(),
        page: Int = 1,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        sortField: String = "relevance"
    ): String {
        val used = terms.filter { !it.isBlank }
        val q = JSONArray()
        used.forEachIndexed { i, t ->
            q.put(
                JSONObject()
                    .put("logic", if (i == 0) 0 else t.logic)
                    .put("field", t.field)
                    .put("values", JSONArray().put(t.value.trim()))
                    .put("operator", t.operator)
            )
        }
        val f = JSONArray()
        filters.filter { !it.isEmpty }.forEach { fl ->
            val vs = JSONArray()
            fl.values.forEach { vs.put(it) }
            f.put(
                JSONObject()
                    .put("logic", 0)
                    .put("field", fl.field)
                    .put("values", vs)
                    .put("operator", "=")
            )
        }
        return JSONObject()
            .put("page", if (page < 1) 1 else page)
            .put("pageSize", if (pageSize < 1) DEFAULT_PAGE_SIZE else pageSize)
            .put("indexName", INDEX_NAME)
            .put("sortField", sortField)
            .put("sortType", "desc")
            .put("collapseField", COLLAPSE_FIELD)
            .put("queryFieldList", q)
            .put("filterFieldList", f)
            .toString()
    }

    /** 最常见的那一种：一个关键词走「关键词」字段 */
    fun simpleBody(keyword: String, page: Int = 1, pageSize: Int = DEFAULT_PAGE_SIZE, sortField: String = "relevance"): String =
        body(listOf(Term("all", keyword)), emptyList(), page, pageSize, sortField)

    /**
     * 界面上的筛选状态 → 请求体里的筛选列表。
     *
     * 同一个 facet 可以多选（图书馆那页是复选框），**多选时用同一个 field 的多条 Filter**：
     * 实测单条可用，多条的语义由对面按 OR 处理（未逐条实证，所以界面上把同一组的多个值
     * 放在一条 Filter 的 values 里，语义最保守）。
     */
    fun filtersOf(selected: Map<String, List<String>>): List<Filter> =
        selected.entries.filter { it.value.isNotEmpty() }.map { Filter(it.key, it.value) }

    /**
     * 相关资源那个接口带的 title 参数：实测必须原样给题名，空串也能回。
     *
     * ⚠️ **前缀不能少**：这条路要写成 `/meta-local/opac/search/search_related/…`。
     * 少了 `/meta-local` 由 nginx 直接回 404（设备上「相关资源」那一块就这么白过一次，
     * 见 `_work/lib/probe_prefix.js` 的四条对照：带前缀 200 / 36 条，不带前缀 404）。
     */
    fun relatedUrl(bibId: String, title: String, isJournal: Boolean = false): String {
        val t = java.net.URLEncoder.encode(title, "UTF-8")
        return "/meta-local/opac/search/search_related/$bibId?title=$t&isJournal=$isJournal"
    }

    /**
     * 电子版资源的查询（按 ISBN）。
     *
     * 同样**必须带 `/meta-local`**（不带就是 nginx 404）；没有电子版时对面回
     * `{"code":0,"msg":null,"data":[]}` —— 那是「这本书没有电子版」，不是出错。
     */
    fun linkResUrl(isbn: String): String =
        "/meta-local/link/res/search?isbn=" + java.net.URLEncoder.encode(isbn, "UTF-8")

    /**
     * 馆藏导航（3D 找书）地址。
     *
     * 模板来自 `search_confs.extConfs['space.reading.certificate.content.ext']`：
     * `https://rflib.haut.edu.cn/tsdw/GotoFlash.aspx?szBarCode=$[barCode]` ——
     * 把 `$[barCode]` 换成那一条馆藏的**条码**（`holdings[].barCode`，如 `111877940`）。
     * 没有条码就回空串，**不许拿索书号去凑**（那个页面只认条码）。
     */
    fun navUrl(barCode: String): String {
        val b = barCode.trim()
        if (b.isEmpty()) return ""
        return "https://rflib.haut.edu.cn/tsdw/GotoFlash.aspx?szBarCode=" + java.net.URLEncoder.encode(b, "UTF-8")
    }
}
