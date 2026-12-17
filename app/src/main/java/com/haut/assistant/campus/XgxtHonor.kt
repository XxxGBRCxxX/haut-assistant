package com.haut.assistant.campus

import org.json.JSONObject

/**
 * **荣誉称号（rychapp）的确定性客户端**（2026-12-14 用真账号实证后落地）。
 *
 * 接口、表单体与成功码都是照着学校前端自己的脚本 + 真会话打出来的：
 *
 * 1. 先切角色（[XgxtRole.ensure]）：`rychapp` 不切角色直接调业务接口一律 HTTP 403；
 * 2. 我的申请：`POST /xsxt/sys/rychapp/modules/apply/xsdcxysqrychxx.do`，
 *    表单 `pageSize=10&pageNumber=1&querySetting=[]`
 *    → `{"code":"0","datas":{"xsdcxysqrychxx":{"totalSize":0,…,"rows":[]}}}`；
 * 3. 可申请的个人荣誉：`POST /xsxt/sys/rychapp/modules/apply/xsdcxgrrychjxxx.do`，
 *    表单在金智表格参数之外还要 `TJ1/TJ2/TJ3/FHTJ`（见 [Filter] 与 [bodyOf]）；
 * 4. 可申请的集体荣誉：`POST /xsxt/sys/rychapp/modules/apply/cxksqjtrych.do`，表单同 2。
 *
 * 成功码是字符串 `"0"`；`rows` 为空数组表示确实没有记录，不是失败。
 *
 * ## 认不出字段名怎么办
 *
 * 这个学号实测三个接口都是 0 条，所以「有记录时长什么样」没有真回包样例。这里对每条记录
 * 照原样显示**所有标量字段**（键名原样当标签，认得的几个键翻成中文），但**敏感字段一律剔除**：
 * 键按 `_` 等分隔后出现学号 / 姓名 / 手机号 / 电话 / 证件号 / 地址 / 邮箱 / 用户 id / 内部 `WID`
 * 这类记号的一律跳过，嵌套对象与数组也不显示。空表、错码、登录页都各有确定的结果类型。
 *
 * ## 诚实边界
 *
 * - 只读：申报、撤回、删除这些写接口一个都不调。
 * - 公示（`hqgsxxkp` / `hqgsxxkp2`）需要额外参数，实测只回了错码与缺参提示，
 *   没有实证通过，这里**不接**。
 * - 只取第一页（`pageSize=10&pageNumber=1`），不假装支持翻页。
 */
object XgxtHonor {

    /** 应用首页（不带 `#/apply` 片段）。 */
    const val PAGE = "https://xgxt.haut.edu.cn/xsxt/sys/rychapp/*default/index.do"

    /** 金智 emap 表格分页参数。 */
    const val TABLE_BODY = "pageSize=10&pageNumber=1&querySetting=[]"

    /** 成功码（**字符串 `"0"`**）。 */
    const val OK_CODE = "0"

    /** 一页最多画这么多条。 */
    const val MAX_ROWS = 30

    /** 一条最多画这么多字段。 */
    const val MAX_FIELDS = 10

    /** 三类列表：各自的地址、表格名与空列表说明。 */
    enum class Kind(
        val title: String,
        val showPath: String,
        val path: String,
        val table: String,
        val emptyNote: String
    ) {
        MY(
            "我的申请",
            "xsxt/sys/rychapp/modules/apply/xsdcxysqrychxx.do",
            "/xsxt/sys/rychapp/modules/apply/xsdcxysqrychxx.do",
            "xsdcxysqrychxx",
            "学校系统里查不到你的荣誉称号申请记录（接口成功了，列表本来就是空的）。"
        ),
        INDIVIDUAL(
            "可申请个人荣誉",
            "xsxt/sys/rychapp/modules/apply/xsdcxgrrychjxxx.do",
            "/xsxt/sys/rychapp/modules/apply/xsdcxgrrychjxxx.do",
            "xsdcxgrrychjxxx",
            "学校系统里当前没有可申请的个人荣誉称号（接口成功了，列表本来就是空的）。"
        ),
        COLLECTIVE(
            "可申请集体荣誉",
            "xsxt/sys/rychapp/modules/apply/cxksqjtrych.do",
            "/xsxt/sys/rychapp/modules/apply/cxksqjtrych.do",
            "cxksqjtrych",
            "学校系统里当前没有可申请的集体荣誉称号（接口成功了，列表本来就是空的）。"
        )
    }

    /**
     * 个人荣誉那三档筛选（学校前端 `getParamFunc(tag)` 拼出来的就是这三组）。
     * `TJ1/TJ2/TJ3` 取同一个档位值；`FHTJ` 只在「不符合条件」那档给 1，其余给空串。
     */
    enum class Filter(val label: String, val tj: String, val fhtj: String) {
        ALL("全部", "3", ""),
        MEET("符合", "1", ""),
        UNMET("不符合", "2", "1")
    }

    /** 个人荣誉列表的表单体（[Filter] → `TJ1/TJ2/TJ3/FHTJ`）。 */
    fun individualBody(filter: Filter): String =
        TABLE_BODY + "&TJ1=" + filter.tj + "&TJ2=" + filter.tj + "&TJ3=" + filter.tj +
            "&FHTJ=" + filter.fhtj

    /** 键名里出现这些记号就当敏感字段丢掉（按 `_` / `-` 等切开后整词比较）。 */
    private val SENSITIVE_TOKENS = setOf(
        "XM", "XH", "XSBH", "SJH", "LXDH", "JTDH", "DH", "JJLXR", "JJLXRDH",
        "JTZZ", "XXDZ", "YXDZ", "EMAIL", "SFZ", "SFZH", "SFZJH", "ZJHM",
        "WID", "USERID", "UID", "ID"
    )

    /** 认得几个常见键就翻一下，认不出原样显示键名。 */
    private val LABELS: Map<String, String> = mapOf(
        "RYCHMC" to "荣誉称号",
        "RYCHMC_DISPLAY" to "荣誉称号",
        "RYCHDM_DISPLAY" to "荣誉称号",
        "SQZT_DISPLAY" to "申请状态",
        "SHZT_DISPLAY" to "审核状态",
        "SQRQ" to "申请日期",
        "XN_DISPLAY" to "学年",
        "XQ_DISPLAY" to "学期",
        "BZ" to "备注"
    )

    /** 用来当标题的键（按顺序找第一个有值的）。 */
    private val TITLE_KEYS = listOf("RYCHMC", "RYCHMC_DISPLAY", "RYCHDM_DISPLAY", "RYCH_NAME")

    /** 一条记录：标题 + 有序的「标签 to 值」。 */
    data class Row(val title: String, val fields: List<Pair<String, String>>)

    /** 这一类列表的结局。 */
    sealed class Result {
        data class Ok(val kind: Kind, val rows: List<Row>, val total: Int) : Result()
        data class Empty(val kind: Kind, val note: String = kind.emptyNote) : Result()
        data class NeedLogin(val why: String) : Result()
        data class Failed(val why: String) : Result()
    }

    // ------------------------------------------------------------------ 纯逻辑

    /** 这个键是不是敏感字段（学号 / 姓名 / 电话 / 证件 / 地址 / 邮箱 / 用户 id / WID）。 */
    fun isSensitiveKey(key: String): Boolean {
        val tokens = key.trim().uppercase().split('_', '-', ' ', '.')
        return tokens.any { it in SENSITIVE_TOKENS }
    }

    /** 键名 → 中文标签（认不出原样回键名）。 */
    fun labelOf(key: String): String = LABELS[key] ?: key

    private fun scalarOf(v: Any?): String = when (v) {
        is String -> v.trim()
        is Number, is Boolean -> v.toString()
        else -> ""
    }

    private fun whyOfCode(obj: JSONObject, code: String): String {
        val msg = obj.optString("msg").trim().ifEmpty { obj.optString("description").trim() }
        return if (msg.isNotEmpty()) msg else "学校系统回了个失败码（" + code.ifBlank { "没给码" } + "）"
    }

    /** 把回包正文读成 [Result]。任何形状都不抛异常。 */
    fun parse(body: String?, kind: Kind): Result {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return Result.Failed("学校那边回了个空包（可能没网，或者接口临时不可用）")
        if (XgxtWjcf.isLoginPage(text)) {
            return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读荣誉称号")
        }
        if (!text.startsWith("{")) {
            return Result.Failed("学校那边回的不是数据（可能接口改了，或者被拦去了别的页面）")
        }
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: return Result.Failed("学校那边的回包不是完整的 JSON（可能被中途断开）")
        val code = obj.optString("code").trim()
        if (code != OK_CODE) return Result.Failed(whyOfCode(obj, code))
        val table = obj.optJSONObject("datas")?.optJSONObject(kind.table)
            ?: return Result.Failed("接口说成功，但回包里没有对应的记录表（学校可能改了字段名）")
        val arr = table.optJSONArray("rows")
            ?: return Result.Failed("接口说成功，但回包里没有记录列表（学校可能改了字段名）")
        val total = table.optInt("totalSize", arr.length())
        val rows = ArrayList<Row>(minOf(arr.length(), MAX_ROWS))
        for (i in 0 until minOf(arr.length(), MAX_ROWS)) {
            val o = arr.optJSONObject(i) ?: continue
            val row = rowOf(o) ?: continue
            rows += row
        }
        if (arr.length() > 0 && rows.isEmpty()) {
            return Result.Failed("回包里有记录，但字段名都不认识了（学校可能改了字段名）")
        }
        if (rows.isEmpty()) return Result.Empty(kind)
        return Result.Ok(kind, rows, total)
    }

    /**
     * 一个 JSON 对象 → 一行。
     *
     * 照原样显示所有标量字段（敏感键剔除、嵌套对象/数组跳过、空值跳过）；
     * 一个字段都不剩就回 null。
     */
    fun rowOf(o: JSONObject): Row? {
        val fields = ArrayList<Pair<String, String>>(MAX_FIELDS)
        val keys = o.keys()
        while (keys.hasNext() && fields.size < MAX_FIELDS) {
            val key = keys.next()
            if (isSensitiveKey(key)) continue
            val raw = scalarOf(o.opt(key))
            if (raw.isEmpty()) continue
            fields += labelOf(key) to raw
        }
        if (fields.isEmpty()) return null
        return Row(title = titleOf(o, fields), fields = fields)
    }

    /** 标题：认识的荣誉称号键 → 第一条字段的值 → 「荣誉称号」。 */
    fun titleOf(o: JSONObject, fields: List<Pair<String, String>>): String {
        for (k in TITLE_KEYS) {
            val v = scalarOf(o.opt(k))
            if (v.isNotEmpty()) return v
        }
        return fields.firstOrNull()?.second ?: "荣誉称号"
    }

    /** 一句总结。 */
    fun headline(r: Result): String = when (r) {
        is Result.Ok -> "「" + r.kind.title + "」查到 " + r.rows.size + " 条荣誉称号记录。"
        is Result.Empty -> r.note
        is Result.NeedLogin -> r.why
        is Result.Failed -> r.why
    }

    // ------------------------------------------------------------------ 网络（阻塞；调用方在 IO 线程）

    /**
     * 读一类荣誉称号列表。**只读**。
     *
     * @param kind 哪一类列表；[Kind.INDIVIDUAL] 时才用 [filter]
     * @param cookieHeader 已经合并过的会话（教务 + 学工）
     */
    fun load(kind: Kind, cookieHeader: String, filter: Filter = Filter.ALL): Result {
        if (cookieHeader.isBlank()) {
            return Result.NeedLogin("本机没有学校的登录凭据：先在应用里登录一次教务，再回来读荣誉称号")
        }
        val session = XgxtClient.Session(cookieHeader)
        when (XgxtRole.ensure(session, PAGE)) {
            XgxtRole.State.NEED_LOGIN ->
                return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读荣誉称号")
            XgxtRole.State.FAILED ->
                return Result.Failed("学工系统没有把当前会话切到荣誉称号页的学生角色（可能学校改了角色切换接口）")
            XgxtRole.State.OK -> Unit
        }
        val body = if (kind == Kind.INDIVIDUAL) individualBody(filter) else TABLE_BODY
        return parse(session.post(XgxtClient.ORIGIN + kind.path, body), kind)
    }
}
