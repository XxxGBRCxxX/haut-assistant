package com.haut.assistant.campus

import org.json.JSONObject

/**
 * **违纪处分（wjcf）的确定性客户端**（2026-12-14 用真账号实证后落地）。
 *
 * ## 为什么另起一个文件，而不是继续走 [XgxtClient] 的「猜接口」
 *
 * [XgxtClient.load] 那一套是「抓脚本 → 认 `.do` → 一个个试」，用在**不知道接口名**的页面上。
 * 违纪这一页的接口名已经实证出来了（见下），再猜只会白打六次请求，
 * 而且猜的那六个里没有一个是**带参数**发的 —— 违纪接口不带参数直接回 `参数字符串解析失败`。
 *
 * ## 实证过的协议（2026-12-14，真账号）
 *
 * 1. 会话：统一身份认证（CAS）那一套 Cookie 在 `.haut.edu.cn` 下共用，
 *    带它请求 `…/xsxt/sys/wjcf/＊default/index.do` 就是 200（页面是前端壳）。
 *    **每次调列表接口前先切到 wjcf 的学生角色**（见 [XgxtRole]）—— 角色是
 *    按应用存的，切到别的应用（比如请假页）之后这里又会 403（2026-12-14 实测）。
 * 2. 列表接口：`POST /xsxt/sys/wjcf/modules/violateExamine/getViolateExamine.do`
 * 3. **请求体（关键）**：`requestParamStr={}` —— 学校前端把参数 JSON 原文塞进
 *    这个字段，而不是 `data=`/`param=`。写成别的键回 `参数字符串解析失败`。
 * 4. 回包：`{"returnCode":"#E000000000000","description":"成功","data":[…]}`。
 *    成功码是 `#E000000000000`；`data` 是记录数组，没有记录时是 `[]`（不是 null）。
 * 5. 字段名是学校的模型字典（`xswjcfck` 那张表），值是**原文照抄**：
 *    代码型字段（如 `CFLXDM`）没有对照表，这里不猜它的中文名。
 *
 * ## 诚实边界
 *
 * - 只读。这一层**没有**任何提交/申诉入口（`submitJcApply` / `backJcApply` 那两个写接口故意不接）。
 * - 这个学号实测回的是空列表，所以「有记录时长什么样」只有字段字典、没有回包样例；
 *   因此这里对**认不出的字段一律不显示**，也不把空值补成「无」。
 */
object XgxtWjcf {

    /** 违纪应用首页（不带 `#/violate_examine` 片段）。 */
    const val PAGE = "https://xgxt.haut.edu.cn/xsxt/sys/wjcf/*default/index.do"

    /** 列表接口的相对路径（不带域名，也不带上那个 `xsxt` 前缀以外的任何东西）。 */
    const val PATH = "/xsxt/sys/wjcf/modules/violateExamine/getViolateExamine.do"

    /** 界面上要显示的那半截路径（去掉前导斜杠，与 [XgxtClient] 的写法一致）。 */
    const val SHOW_PATH = "xsxt/sys/wjcf/modules/violateExamine/getViolateExamine.do"

    /** 学校前端发的表单体原文。参数为空对象就是全部记录（按下拉菜单的默认范围）。 */
    const val BODY = "requestParamStr={}"

    /** 成功码。别的码一律当失败，并把对面那句 `description` 原样给用户。 */
    const val OK_CODE = "#E000000000000"

    /** 一页最多画这么多条（这个学号一辈子也不会有这么多，兜住脏数据而已）。 */
    const val MAX_ROWS = 20

    /** 一条最多画这么多字段：只把上面 DISPLAY 认得的字段画出来，不再截掉处分原因/申诉结果。 */
    const val MAX_FIELDS = 22

    /**
     * 显示顺序与中文标签。**只放能读懂的字段**：
     * 学号 / 姓名 / 院系代码（`DWDM` 之类）全是内部代码，画出来对用户没有信息量，故意不列。
     * `WJQKMS`（违纪情况描述）与 `CFYY`（处分原因）是长文本，排在日期后面但一定要留。
     */
    val DISPLAY: List<Pair<String, String>> = listOf(
        "CFLXDM" to "处分类型",
        "WJLXDM" to "违纪类型",
        "WJRQ" to "违纪日期",
        "CFRQ" to "处分日期",
        "CFWH" to "处分文号",
        "CFXN" to "处分学年",
        "CFXQ" to "处分学期",
        "WJQKMS" to "违纪情况",
        "CFYJ" to "处分依据",
        "CFYY" to "处分原因",
        "CKQ" to "察看期（月）",
        "CKJZRQ" to "察看截止",
        "SFJC" to "是否解除",
        "JCRQ" to "解除日期",
        "JCWH" to "解除文号",
        "JCSHZT" to "解除审核状态",
        "SFKSQJC" to "可申请解除",
        "CXWH" to "撤销文号",
        "CXRQ" to "撤销日期",
        "CXYY" to "撤销原因",
        "SSRQ" to "申诉日期",
        "SSJG" to "申诉结果"
    )

    /** 界面上那句「空列表」的说明（不能说成「读不到」—— 读到了，就是没有）。 */
    const val EMPTY_NOTE = "学校系统里查不到你的违纪处分记录（接口成功了，列表本来就是空的）。"

    /** 代码型字段的提醒（界面上必须一起显示，免得把 `01` 当成正经中文）。 */
    const val CODE_NOTE = "字段名与取值都按学校系统的原文照抄：带代码的字段（例如处分类型）学校没有给对照表，这里不猜它的中文名。"

    /** 一条记录：标题 + 有序的「标签 to 值」。 */
    data class Row(val title: String, val fields: List<Pair<String, String>>) {
        fun toRecord(): XgxtClient.Record = XgxtClient.Record(fields)
    }

    /** 这一层自己的结果类型（不借用 [XgxtClient.Outcome]，因为它带的是「猜」的语义）。 */
    sealed class Result {
        /** 读到了 N 条（N 可能为 0，那种情况是 [Empty]）。 */
        data class Ok(val rows: List<Row>) : Result()

        /** 接口成功、但列表是空的。这与 [Failed] 是两件事，界面文案也必须分开。 */
        data class Empty(val note: String = EMPTY_NOTE) : Result()

        /** 会话没了 / 落在登录页。 */
        data class NeedLogin(val why: String) : Result()

        /** 真失败：没网、对面改接口、或者学校回了错码。 */
        data class Failed(val why: String) : Result()
    }

    // ------------------------------------------------------------------ 纯逻辑

    /**
     * 把回包正文读成结果。**任何形状都只回四种之一，不抛异常。**
     *
     * 认得出「这是登录页」是因为学工的会话一失效就 302 到 CAS：
     * 那种情况下拿到的是一整页 HTML，而 OkHttp 跟着跳转之后是 200，
     * 光看状态码会当成成功 —— 所以必须看正文。
     */
    fun parse(body: String?): Result {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return Result.Failed("学校那边回了个空包（可能没网，或者接口临时不可用）")
        if (isLoginPage(text)) {
            return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读违纪记录")
        }
        if (!text.startsWith("{")) {
            return Result.Failed("学校那边回的不是数据（可能接口改了，或者被拦去了别的页面）")
        }
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: return Result.Failed("学校那边的回包不是完整的 JSON（可能被中途断开）")
        val code = obj.optString("returnCode")
        val desc = obj.optString("description").trim()
        if (code != OK_CODE) {
            // 对面自己那句话最准，原样转述；它没写就如实说没写
            val why = if (desc.isEmpty()) "学校系统回了个失败码（" + code.ifBlank { "没给码" } + "）" else desc
            return Result.Failed(why)
        }
        val arr = dataArrayOf(obj.opt("data"))
            ?: return Result.Failed("接口说成功，但回包里没有记录列表（可能学校改了字段名）")
        val rows = ArrayList<Row>(minOf(arr.length(), MAX_ROWS))
        for (i in 0 until minOf(arr.length(), MAX_ROWS)) {
            val o = arr.optJSONObject(i) ?: continue
            val row = rowOf(o) ?: continue
            rows += row
        }
        // 学校回的是「有记录」，但每一条的字段都认不出来 —— 不能报成「没有违纪记录」。
        // 空数组才是真的空：那次学号实测回的就是 []。
        if (arr.length() > 0 && rows.isEmpty()) {
            return Result.Failed("学校系统说成功，回了 " + arr.length() + " 条记录，但字段名全认不出来（可能学校改了字段）")
        }
        if (rows.isEmpty()) return Result.Empty()
        return Result.Ok(rows)
    }

    /**
     * 学校回包的记录列表：目前实证是数组；也容忍包在 rows/list 里的对象。
     * 认不出来就回 null，让调用方照实说没有列表，不猜。
     */
    private fun dataArrayOf(node: Any?): org.json.JSONArray? {
        when (node) {
            is org.json.JSONArray -> return node
            is JSONObject -> {
                for (key in listOf("rows", "list", "records", "data")) {
                    val a = node.optJSONArray(key)
                    if (a != null) return a
                }
            }
        }
        return null
    }

    /** 正文看起来是统一身份认证那一页。 */
    fun isLoginPage(text: String): Boolean =
        text.contains("cas/login", ignoreCase = true) ||
            (text.startsWith("<") && (text.contains("fm1") || text.contains("统一身份认证")))

    /**
     * 一个 JSON 对象 → 一行。
     *
     * 只取 [DISPLAY] 里列到的字段、只取**有值**的（空串 / null / JSONObject.NULL 都跳过），
     * 一条字段都没有就回 null（那种记录画出来只有一个空标题，不如不画）。
     */
    fun rowOf(o: JSONObject): Row? {
        val fields = ArrayList<Pair<String, String>>(MAX_FIELDS)
        for ((key, label) in DISPLAY) {
            if (fields.size >= MAX_FIELDS) break
            if (!o.has(key)) continue
            val v = o.opt(key)
            val text = when (v) {
                is String -> v.trim()
                is Number, is Boolean -> v.toString()
                JSONObject.NULL -> ""
                else -> ""
            }
            if (text.isEmpty()) continue
            fields += label to text
        }
        if (fields.isEmpty()) return null
        return Row(title = titleOf(fields), fields = fields)
    }

    /** 标题：处分类型 → 违纪类型 → 违纪日期 → 第一条的值。 */
    fun titleOf(fields: List<Pair<String, String>>): String {
        for (want in listOf("处分类型", "违纪类型", "违纪日期")) {
            fields.firstOrNull { it.first == want }?.let { return it.second }
        }
        return fields.firstOrNull()?.second ?: "违纪记录"
    }

    /**
     * 一句总结。
     *
     * 说「一条也没有」的时候必须带上「查的是学校系统」——
     * 这一页最怕的不是没记录，而是让人以为**没查**。
     */
    fun headline(r: Result): String = when (r) {
        is Result.Ok -> "学校系统里查到 " + r.rows.size + " 条违纪处分记录。"
        is Result.Empty -> EMPTY_NOTE
        is Result.NeedLogin -> r.why
        is Result.Failed -> r.why
    }

    // ------------------------------------------------------------------ 网络（挂起）

    /**
     * 读一次违纪记录。**只读**：参数里没有可以改成写操作的开关。
     *
     * @param cookieHeader 已经合并过的会话（教务 + 学工）
     */
    fun load(cookieHeader: String): Result {
        if (cookieHeader.isBlank()) {
            return Result.NeedLogin("本机没有学校的登录凭据：先在应用里登录一次教务，再回来读违纪记录")
        }
        val session = XgxtClient.Session(cookieHeader)
        when (XgxtRole.ensure(session, PAGE)) {
            XgxtRole.State.NEED_LOGIN ->
                return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读违纪记录")
            XgxtRole.State.FAILED ->
                return Result.Failed("学工系统没有把当前会话切到违纪页的学生角色（可能学校改了角色切换接口）")
            XgxtRole.State.OK -> Unit
        }
        var body = session.post(XgxtClient.ORIGIN + PATH, BODY)
        if (body.isNullOrBlank()) {
            val again = XgxtClient.Session(cookieHeader)
            when (XgxtRole.ensure(again, PAGE)) {
                XgxtRole.State.NEED_LOGIN ->
                    return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读违纪记录")
                XgxtRole.State.FAILED ->
                    return Result.Failed("学工系统没有把当前会话切到违纪页的学生角色（可能学校改了角色切换接口）")
                XgxtRole.State.OK -> Unit
            }
            body = again.post(XgxtClient.ORIGIN + PATH, BODY)
        }
        return parse(body)
    }
}
