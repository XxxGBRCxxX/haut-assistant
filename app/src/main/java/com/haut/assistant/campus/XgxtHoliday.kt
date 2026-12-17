package com.haut.assistant.campus

import org.json.JSONObject

/**
 * **节假日离校（jjrlfxapp）的确定性客户端**（2026-12-14 用真账号实证后落地）。
 *
 * 与 [XgxtLeave]、[XgxtWjcf] 一样，不再走 [XgxtClient] 的「抓脚本猜接口」。
 * 这一套接口与参数都是照着学校前端自己的脚本 + 真会话打出来的：
 *
 * 1. 先切角色（[XgxtRole.ensure]）：`jjrlfxapp` 不切角色直接调业务接口一律 HTTP 403；
 * 2. 当前状态：`POST /xsxt/sys/jjrlfxapp/modules/apply/getStuIndexPage.do`，
 *    表单 `requestParamStr={}` → `{"code":"0","data":{"PAGE":"WXDJ"}}`。
 *    `PAGE` 三档：`WXDJ` 无需登记 / `WDJ` 未登记（要登记）/ `YDJ` 已登记；
 * 3. 登记历史：`POST /xsxt/sys/jjrlfxapp/modules/register/xsdjlsjlbg.do`，
 *    表单 `pageSize=10&pageNumber=1&querySetting=[]`
 *    → `{"code":"0","datas":{"xsdjlsjlbg":{"totalSize":2,"pageNumber":1,"pageSize":10,"rows":[…]}}}`。
 *    成功码是字符串 `"0"`；`rows` 为空数组表示确实没有记录，不是失败。
 *
 * ## 只显示能看懂的字段
 *
 * 一行有二十来个键，学号、手机号、家庭电话、紧急联系人、`WID` 这类敏感原文与内部 id
 * 一律不进 [Row]；只挑学校已经翻好的 `*_DISPLAY`、日期与备注。字段的中文标签按
 * 字段名含义标注（学校页面模板里的表头未逐字抄录）。
 *
 * ## 诚实边界
 *
 * - 只读：没有登记、销假、撤回这些写接口 —— 那些仍然去官方网页办。
 * - `getCurStuApply.do` / `getAuditLog.do`（详情接口）实测回
 *   `{"code":"-1","msg":"…SwException"}`，这里**不调**，也就没有「详情」页可开。
 * - 只取第一页（`pageSize=10&pageNumber=1`），不假装支持翻页。
 */
object XgxtHoliday {

    /** 应用首页（不带 `#/register` 片段，片段不会发给服务器）。 */
    const val PAGE = "https://xgxt.haut.edu.cn/xsxt/sys/jjrlfxapp/*default/index.do"

    /** 当前状态接口（相对路径）。 */
    const val INDEX_SHOW_PATH = "xsxt/sys/jjrlfxapp/modules/apply/getStuIndexPage.do"
    const val INDEX_PATH = "/" + INDEX_SHOW_PATH

    /** 状态接口的表单体（学工前端把参数 JSON 原文塞进这个字段）。 */
    const val INDEX_BODY = "requestParamStr={}"

    /** 登记历史接口（相对路径）。 */
    const val LIST_SHOW_PATH = "xsxt/sys/jjrlfxapp/modules/register/xsdjlsjlbg.do"
    const val LIST_PATH = "/" + LIST_SHOW_PATH

    /** 登记历史接口的表单体（金智 emap 表格参数）。 */
    const val LIST_BODY = "pageSize=10&pageNumber=1&querySetting=[]"

    /** 成功码（**字符串 `"0"`**）。 */
    const val OK_CODE = "0"

    /** 一页最多画这么多条。 */
    const val MAX_ROWS = 20

    /** 一条最多画这么多字段。 */
    const val MAX_FIELDS = 10

    /** 界面上的空列表说明。 */
    const val EMPTY_NOTE = "学校系统里查不到你的节假日离校登记记录（接口成功了，列表本来就是空的）。"

    /**
     * 显示顺序与中文标签。**学号 / 手机号 / 家庭电话 / 紧急联系人 / WID 这类字段故意不列**。
     * 第一项（节假日）会被拿来当卡片标题，卡片里不再重复显示。
     */
    val DISPLAY: List<Pair<String, String>> = listOf(
        "JJRDM_DISPLAY" to "节假日",
        "SHZT_DISPLAY" to "审核状态",
        "DJRQ" to "登记日期",
        "YJFXRQ" to "预计返校日期",
        "LXRQ" to "离校日期",
        "LXYYDM_DISPLAY" to "离校原因",
        "QXMDD" to "去向目的地",
        "QKSM" to "情况说明",
        "BZ" to "备注",
        "DJXN_DISPLAY" to "登记学年"
    )

    /** 一条记录：标题 + 有序的「标签 to 值」。 */
    data class Row(val title: String, val fields: List<Pair<String, String>>)

    /** 状态接口的结局。 */
    sealed class IndexResult {
        /** 读到了当前状态。[code] 是学校给的原码，[text] 是给人看的那句话。 */
        data class Ok(val code: String, val text: String) : IndexResult()

        /** 会话没了 / 落在登录页。 */
        data class NeedLogin(val why: String) : IndexResult()

        /** 真失败：空包、非 JSON、错码、缺字段。 */
        data class Failed(val why: String) : IndexResult()
    }

    /** 登记历史列表的结局。 */
    sealed class ListResult {
        data class Ok(val rows: List<Row>, val total: Int) : ListResult()
        data class Empty(val note: String = EMPTY_NOTE) : ListResult()
        data class NeedLogin(val why: String) : ListResult()
        data class Failed(val why: String) : ListResult()
    }

    /** 这一页一层的结局：状态 + 历史一起给。 */
    sealed class Result {
        /**
         * 状态与历史都读到了。
         * [rows] 可能为空（接口成功、只是没有登记记录），这时界面上要画 [EMPTY_NOTE]。
         */
        data class Ok(
            val statusCode: String,
            val statusText: String,
            val rows: List<Row>,
            val total: Int
        ) : Result()

        data class NeedLogin(val why: String) : Result()
        data class Failed(val why: String) : Result()
    }

    // ------------------------------------------------------------------ 纯逻辑

    /**
     * 当前状态的代码 → 人话。
     *
     * 三档是学校前端 `register.js` 的 `switch (pageObj.PAGE)` 里写死的；
     * 认不出来的原样说出来，不猜成「无需登记」。
     */
    fun statusText(code: String): String {
        val raw = code.trim().uppercase()
        return when (raw) {
            "WXDJ" -> "无需登记"
            "WDJ" -> "未登记（需要登记）"
            "YDJ" -> "已登记"
            else -> "学校返回了一个没认出来的状态（" + code.trim().ifEmpty { "空" } + "）"
        }
    }

    private fun whyOfCode(obj: JSONObject, code: String): String {
        val msg = obj.optString("msg").trim().ifEmpty { obj.optString("description").trim() }
        return if (msg.isNotEmpty()) msg else "学校系统回了个失败码（" + code.ifBlank { "没给码" } + "）"
    }

    /** 把状态接口的回包读成 [IndexResult]。任何形状都不抛异常。 */
    fun parseIndex(body: String?): IndexResult {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return IndexResult.Failed("学校那边回了个空包（可能没网，或者接口临时不可用）")
        if (XgxtWjcf.isLoginPage(text)) {
            return IndexResult.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读节假日离校")
        }
        if (!text.startsWith("{")) {
            return IndexResult.Failed("学校那边回的不是数据（可能接口改了，或者被拦去了别的页面）")
        }
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: return IndexResult.Failed("学校那边的回包不是完整的 JSON（可能被中途断开）")
        val code = obj.optString("code").trim()
        if (code != OK_CODE) return IndexResult.Failed(whyOfCode(obj, code))
        val page = obj.optJSONObject("data")?.optString("PAGE")?.trim().orEmpty()
        if (page.isEmpty()) {
            return IndexResult.Failed("接口说成功，但回包里没有当前登记状态（学校可能改了字段名）")
        }
        return IndexResult.Ok(page, statusText(page))
    }

    /** 把登记历史回包读成 [ListResult]。 */
    fun parseList(body: String?): ListResult {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return ListResult.Failed("学校那边回了个空包（可能没网，或者接口临时不可用）")
        if (XgxtWjcf.isLoginPage(text)) {
            return ListResult.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读节假日离校")
        }
        if (!text.startsWith("{")) {
            return ListResult.Failed("学校那边回的不是数据（可能接口改了，或者被拦去了别的页面）")
        }
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: return ListResult.Failed("学校那边的回包不是完整的 JSON（可能被中途断开）")
        val code = obj.optString("code").trim()
        if (code != OK_CODE) return ListResult.Failed(whyOfCode(obj, code))
        val table = obj.optJSONObject("datas")?.optJSONObject("xsdjlsjlbg")
            ?: return ListResult.Failed("接口说成功，但回包里没有登记记录表（学校可能改了字段名）")
        val arr = table.optJSONArray("rows")
            ?: return ListResult.Failed("接口说成功，但回包里没有登记记录列表（学校可能改了字段名）")
        val total = table.optInt("totalSize", arr.length())
        val rows = ArrayList<Row>(minOf(arr.length(), MAX_ROWS))
        for (i in 0 until minOf(arr.length(), MAX_ROWS)) {
            val o = arr.optJSONObject(i) ?: continue
            val row = rowOf(o) ?: continue
            rows += row
        }
        if (arr.length() > 0 && rows.isEmpty()) {
            return ListResult.Failed("回包里有记录，但字段名都不认识了（学校可能改了字段名）")
        }
        if (rows.isEmpty()) return ListResult.Empty()
        return ListResult.Ok(rows, total)
    }

    /**
     * 一个 JSON 对象 → 一行。
     *
     * 只取 [DISPLAY] 里列到的字段、只取有值的；学号 / 手机号 / 家庭电话 / 紧急联系人 /
     * `WID` 这些不在 [DISPLAY] 里，**一律不进结果**。
     */
    fun rowOf(o: JSONObject): Row? {
        val fields = ArrayList<Pair<String, String>>(MAX_FIELDS)
        for ((key, label) in DISPLAY) {
            if (fields.size >= MAX_FIELDS) break
            if (!o.has(key)) continue
            val v = o.opt(key)
            val raw = when (v) {
                is String -> v.trim()
                is Number, is Boolean -> v.toString()
                JSONObject.NULL -> ""
                else -> ""
            }
            if (raw.isEmpty()) continue
            fields += label to raw
        }
        if (fields.isEmpty()) return null
        val title = fields.firstOrNull { it.first == "节假日" }?.second
            ?: fields.firstOrNull { it.first == "审核状态" }?.second
            ?: fields.first().second
        // 标题那一项不在卡片正文里重复画
        val body = fields.filterNot { it.first == "节假日" && it.second == title }
        return Row(title = title, fields = body)
    }

    /** 一句总结。 */
    fun headline(r: Result): String = when (r) {
        is Result.Ok -> "当前状态：" + r.statusText + "；查到 " + r.rows.size + " 条节假日离校登记记录。"
        is Result.NeedLogin -> r.why
        is Result.Failed -> r.why
    }

    // ------------------------------------------------------------------ 网络（阻塞；调用方在 IO 线程）

    /**
     * 读一次节假日离校：切角色 → 当前状态 → 登记历史 → 解析。**只读**。
     *
     * @param cookieHeader 已经合并过的会话（教务 + 学工）
     */
    fun load(cookieHeader: String): Result {
        if (cookieHeader.isBlank()) {
            return Result.NeedLogin("本机没有学校的登录凭据：先在应用里登录一次教务，再回来读节假日离校")
        }
        val session = XgxtClient.Session(cookieHeader)
        when (XgxtRole.ensure(session, PAGE)) {
            XgxtRole.State.NEED_LOGIN ->
                return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读节假日离校")
            XgxtRole.State.FAILED ->
                return Result.Failed("学工系统没有把当前会话切到节假日离校页的学生角色（可能学校改了角色切换接口）")
            XgxtRole.State.OK -> Unit
        }
        val index = parseIndex(session.post(XgxtClient.ORIGIN + INDEX_PATH, INDEX_BODY))
        val ok = when (index) {
            is IndexResult.Ok -> index
            is IndexResult.NeedLogin -> return Result.NeedLogin(index.why)
            is IndexResult.Failed -> return Result.Failed(index.why)
        }
        val list = parseList(session.post(XgxtClient.ORIGIN + LIST_PATH, LIST_BODY))
        return when (list) {
            is ListResult.Ok -> Result.Ok(ok.code, ok.text, list.rows, list.total)
            is ListResult.Empty -> Result.Ok(ok.code, ok.text, emptyList(), 0)
            is ListResult.NeedLogin -> Result.NeedLogin(list.why)
            is ListResult.Failed -> Result.Failed(list.why)
        }
    }
}
