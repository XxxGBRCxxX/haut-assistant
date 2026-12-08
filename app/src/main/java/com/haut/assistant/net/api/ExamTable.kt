package com.haut.assistant.net.api

/**
 * 「考试安排」这一页的取数与读表（纯逻辑，零 Android import，JVM 单测直接钉）。
 *
 * ## 为什么不能像别的信息页那样直接拉页面
 * 2026-10-15 用真账号在机器外验过：`/jwglxt/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105`
 * 直接 GET 回来的是**那张查询表单**（13,449 字节，`<form id="searchForm">` 加学年、学期、
 * 考试名称三个下拉框），里面一条考试都没有。表单里那些 option 列表（21 个学年、3 个学期）
 * 被当成表格行之后，0 条考试会被报成 4 条，界面上显示的也只是三个下拉框。
 *
 * 真数据在**同一路径带 `doType=query` 的 GET** 上（教务自己那页脚本
 * `cxXsksxxIndex.js` 里就写着 `url: _path + '/kwgl/kscx_cxXsksxxIndex.html?doType=query'`）：
 * 回的是 jqGrid 的 JSON `{"items":[…],"total":n,…}`。实测这个账号 `items` 是**空数组**
 * ⇒ 真实状态是「这一学期教务还没排考」，不是「拉不到」，两件事在这一层就分开。
 *
 * 页面脚本里那张表挂在 `POST` 上会回 901（这一页当前身份打不开），所以只能用 GET。
 */
object ExamTable {

    /** 只有带上它，教务才回 JSON；不带就回那张表单 */
    const val QUERY_FLAG = "doType=query"

    /**
     * 教务回的不是考试表时说的话。
     *
     * **绝不能把它说成「没有考试」**：前者要用户等我们修（或去教务网站看），
     * 后者是教务真的还没排考。这一层的 [parse] 对这两种情况分得很清（回 null / 回空表）。
     */
    const val NOT_A_TABLE_HINT = "这一页教务这次回的不是考试表（可能改版了），先不敢把这些内容当成考试安排"

    /**
     * 教务那页脚本 `colModel` 里的字段名 → 中文栏目名。
     *
     * 认不出的字段**原样显示教务给的键名**，不猜也不丢 —— 猜错栏目名比显示一个生词更糟：
     * 用户会把「主监考教师」当成「考场」。
     */
    private val LABELS: List<Pair<String, String>> = listOf(
        "kcmc" to "课程",
        "kcmcShow" to "课程",
        "kc" to "课程",
        "kch" to "课程号",
        "ksrq" to "考试日期",
        "kssj" to "开考时间",
        "sjsj" to "预计考试时间",
        "kssc" to "考试时长",
        "ksdd" to "考试地点",
        "jsmc" to "考场",
        "cdmc" to "考场",
        "zwh" to "座位号",
        "ksyq" to "考试要求",
        "kccc" to "课程层次",
        "ksfs" to "考试方式",
        "ksrs" to "考试人数",
        "bzxx" to "备注",
        "tkbzxx" to "提醒内容",
        "tsqksm" to "特殊情况说明",
        "ksmcdmb_id" to "考试名称",
        "ksmc" to "考试名称",
        "pycc" to "培养层次",
        "zjkjs" to "主监考教师",
        "fjkjs" to "副监考教师",
        "ksfzrjgh_id" to "主考教师",
        "sftyp" to "是否统一排考",
        "xh" to "学号",
        "xm" to "姓名",
        "xzb" to "行政班",
        "ksbj" to "考试班级"
    )

    /** 字段名 → 中文栏目名；认不出就原样回 */
    fun labelOf(key: String): String = LABELS.firstOrNull { it.first == key }?.second ?: key

    /**
     * 拼取数地址。
     *
     * @param real  教务那边的真路径（已经过菜单别名解析），如
     *              `/jwglxt/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105`
     * @param extra 额外查询参数（如 `xnm=2026&xqm=3`），没有就空串 ——
     *              实测不带学年学期时教务按默认学期回，带上是把话说明白
     */
    fun dataUrl(real: String, extra: String = ""): String {
        val sep = if (real.contains("?")) "&" else "?"
        val tail = if (extra.isBlank()) "" else "&" + extra.trim().removePrefix("&")
        return real + sep + QUERY_FLAG + tail
    }

    /** 一张表：栏目名与逐行内容一一对应（列数与每行的格数一样） */
    data class Table(val headers: List<String>, val rows: List<List<String>>)

    /**
     * 读 jqGrid 的 `{items:[…]}`。
     *
     * - 不是 JSON、或 JSON 里没有 `items` ⇒ **回 null**（调用方要说「认不出」，不许当成空表）
     * - `items` 是空数组 ⇒ 回 `Table(空, 空)`，那才是「教务还没排考」
     * - 列取「所有行里出现过非空值的键」，顺序见 [columnOrder]；嵌套对象/数组不参与
     *   （[ZfJson.flatten] 只摊平标量），免得把一整棵子树塞进一格
     */
    fun parse(text: String): Table? {
        val obj = ZfJson.parse(text) ?: return null
        val items = obj.optJSONArray("items") ?: return null
        val cells = ZfJson.rows(items).map { ZfJson.flatten(it) }
        val seen = LinkedHashMap<String, Boolean>()
        for (c in cells) {
            for ((k, v) in c) if (v.isNotBlank()) seen[k] = true
        }
        val keys = columnOrder(seen.keys)
        val rows = cells.map { c -> keys.map { c[it].orEmpty() } }
        return Table(keys.map { labelOf(it) }, rows)
    }

    /**
     * 列的先后**不看 JSON 里键的顺序**。
     *
     * 这一点是 2026-10-15 的 JVM 单测逼出来的：Android 自带的 org.json 用 LinkedHashMap
     * （顺序就是服务器给的那个），而 JVM 上的参考实现用 HashMap —— 同一次解析在两边给出
     * 两种列序，同一份数据在单测里与手机上排版不同。所以顺序一律由这里的常量决定：
     * 认得出的字段按 [LABELS] 的顺序（与教务自己那页表格一致），认不出的排后面并按字母序，
     * 至少保证「同样的数据每次都是同一个排版」。
     */
    private fun columnOrder(keys: Set<String>): List<String> {
        val known = LABELS.map { it.first }.filter { it in keys }
        val unknown = keys.filter { k -> LABELS.none { it.first == k } }.sorted()
        return known + unknown
    }

    /**
     * 考试条数 → 界面上那句实话（0 条与认不出是两件事，见 [NOT_A_TABLE_HINT]）。
     *
     * **句子里不许出现「：」**：信息页详情那一层会把「短词：内容」的段落当成「教务写了栏目名的项」
     * 渲染成一行字段（见 `ui/InfoDetailScreen.kt` 的 `splitField`），而这一句是**说明**、
     * 不是栏目 —— 带上冒号就会在页面上凭空多出一个叫「教务回的考试表是空的」的栏目。
     */
    fun noteOf(count: Int): String =
        if (count == 0) "教务回的考试表是空的，这一学期的考试还没排出来。" else "教务这一学期的考试安排一共 $count 条。"
}
