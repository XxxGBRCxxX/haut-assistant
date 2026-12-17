package com.haut.assistant.campus

import org.json.JSONObject

/**
 * **请假记录（xsqjapp）的确定性客户端**（2026-12-14 用真账号实证后落地）。
 *
 * ## 为什么不再走 [XgxtClient] 的「猜接口」
 *
 * 请假页带的脚本是金智那套通用壳（`commonlib.js` / `appcore.js` / `emap`），
 * 业务接口不在页面 HTML 的直引脚本里，[XgxtClient.load] 的「抓脚本 → 认 `.do`」
 * 永远认不出来，只能停在没有可读接口的那一页。接口名与参数已经实证：
 *
 * 1. **先切角色**（见 [XgxtRole]）：`xsqjapp` 不切角色直接调业务接口一律 HTTP 403；
 * 2. 列表接口：`POST /xsxt/sys/xsqjapp/modules/wdqj/wdqjbg.do`
 * 3. 表单体：`pageSize=10&pageNumber=1&querySetting=[]`（金智 emap 表格那套参数，
 *    `pageNumber` 从 1 起，`querySetting=[]` 表示不加筛选条件）；
 * 4. 回包：`{"code":"0","datas":{"wdqjbg":{"totalSize":1,"pageNumber":1,"pageSize":10,"rows":[…]}}}`。
 *    **成功码是字符串 `"0"`**（与违纪接口的 `returnCode` 不是同一套）。
 *
 * ## 只显示能看懂的字段
 *
 * 回包每行有四十来个键，其中一半是学号、姓名、手机号、住址、紧急联系人这类
 * 敏感原文与内部代码。这里只挑**学校已经翻好的 `*_DISPLAY` 与时间/天数**来画，
 * 学号姓名手机号住址一个都不进 [Row]。
 *
 * ## 诚实边界
 *
 * - 只读：没有提交、撤回、删除、销假这些写接口。
 * - 实测这个学号只有 1 条记录；分页 / 筛选参数未逐一验证，所以只取第一页前 50 条。
 * - 销假状态与审批状态都按学校给的 `*_DISPLAY` 原文显示，不自己翻译代码。
 */
object XgxtLeave {

    /** 应用首页（不带 `#/wdqj` 片段，片段不会发给服务器）。 */
    const val PAGE = "https://xgxt.haut.edu.cn/xsxt/sys/xsqjapp/*default/index.do"

    /** 列表接口相对路径。 */
    const val PATH = "/xsxt/sys/xsqjapp/modules/wdqj/wdqjbg.do"

    /** 界面上显示的那半截路径（去掉前导斜杠，与 [XgxtClient] 的写法一致）。 */
    const val SHOW_PATH = "xsxt/sys/xsqjapp/modules/wdqj/wdqjbg.do"

    /** 学校前端发的表单体原文（参数名与取值都照实证回放）。 */
    const val BODY = "pageSize=10&pageNumber=1&querySetting=[]"

    /** 成功码（**字符串 `"0"`**）。 */
    const val OK_CODE = "0"

    /** 一页最多画这么多条。 */
    const val MAX_ROWS = 50

    /** 一条最多画这么多字段。 */
    const val MAX_FIELDS = 10

    /** 界面上那句「空列表」的说明（不能说成「读不到」）。 */
    const val EMPTY_NOTE = "学校系统里查不到你的请假记录（接口成功了，列表本来就是空的）。"
    val DISPLAY: List<Pair<String, String>> = listOf(
        "QJLX_DISPLAY" to "请假类型",
        "SHZT_DISPLAY" to "审批状态",
        "XJZT_DISPLAY" to "销假状态",
        "QJKSRQ" to "开始时间",
        "QJJSRQ" to "结束时间",
        "QJTS" to "请假天数",
        "SQRQ" to "申请时间",
        "XN_DISPLAY" to "学年",
        "XQ_DISPLAY" to "学期"
    )

    /** 一条记录：标题 + 有序的「标签 to 值」。 */
    data class Row(val title: String, val fields: List<Pair<String, String>>) {
        fun toRecord(): XgxtClient.Record = XgxtClient.Record(fields)
    }

    /** 这一层的结果类型（与 [XgxtWjcf.Result] 同一套语义）。 */
    sealed class Result {
        /** 读到了 N 条（N ≥ 1）。 */
        data class Ok(val rows: List<Row>) : Result()

        /** 接口成功、但列表是空的。 */
        data class Empty(val note: String = EMPTY_NOTE) : Result()

        /** 会话没了 / 落在登录页。 */
        data class NeedLogin(val why: String) : Result()

        /** 真失败：没网、对面改接口、或者学校回了错码。 */
        data class Failed(val why: String) : Result()
    }

    // ------------------------------------------------------------------ 纯逻辑

    /**
     * 把回包正文读成结果。**任何形状都只回四种之一，不抛异常。**
     */
    fun parse(body: String?): Result {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return Result.Failed("学校那边回了个空包（可能没网，或者接口临时不可用）")
        if (XgxtWjcf.isLoginPage(text)) {
            return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读请假记录")
        }
        if (!text.startsWith("{")) {
            return Result.Failed("学校那边回的不是数据（可能接口改了，或者被拦去了别的页面）")
        }
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: return Result.Failed("学校那边的回包不是完整的 JSON（可能被中途断开）")
        val code = obj.optString("code").trim()
        if (code != OK_CODE) {
            val msg = obj.optString("msg").trim().ifEmpty { obj.optString("description").trim() }
            val why = if (msg.isNotEmpty()) msg
            else "学校系统回了个失败码（" + code.ifBlank { "没给码" } + "）"
            return Result.Failed(why)
        }
        val table = obj.optJSONObject("datas")?.optJSONObject("wdqjbg")
            ?: return Result.Failed("接口说成功，但回包里没有请假记录表（学校可能改了字段名）")
        val arr = table.optJSONArray("rows")
            ?: return Result.Failed("接口说成功，但回包里没有请假记录列表（学校可能改了字段名）")
        val rows = ArrayList<Row>(minOf(arr.length(), MAX_ROWS))
        for (i in 0 until minOf(arr.length(), MAX_ROWS)) {
            val o = arr.optJSONObject(i) ?: continue
            val row = rowOf(o) ?: continue
            rows += row
        }
        if (arr.length() > 0 && rows.isEmpty()) {
            return Result.Failed("回包里有记录，但字段名都不认识了（学校可能改了字段名）")
        }
        if (rows.isEmpty()) return Result.Empty()
        return Result.Ok(rows)
    }

    /**
     * 一个 JSON 对象 → 一行。
     *
     * 只取 [DISPLAY] 里列到的字段、只取**有值**的（空串 / null / JSONObject.NULL 都跳过）。
     * 学号、姓名、手机号、住址、紧急联系人这些字段不在 [DISPLAY] 里，**一律不进结果**。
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
            val text = if (key == "QJTS" && !raw.endsWith("天")) raw + " 天" else raw
            fields += label to text
        }
        if (fields.isEmpty()) return null
        return Row(title = titleOf(fields), fields = fields)
    }

    /** 标题：请假类型 → 审批状态 → 第一条的值。 */
    fun titleOf(fields: List<Pair<String, String>>): String {
        for (want in listOf("请假类型", "审批状态")) {
            fields.firstOrNull { it.first == want }?.let { return it.second }
        }
        return fields.firstOrNull()?.second ?: "请假记录"
    }

    /** 一句总结。 */
    fun headline(r: Result): String = when (r) {
        is Result.Ok -> "学校系统里查到 " + r.rows.size + " 条请假记录。"
        is Result.Empty -> EMPTY_NOTE
        is Result.NeedLogin -> r.why
        is Result.Failed -> r.why
    }

    // ------------------------------------------------------------------ 网络（阻塞；调用方在 IO 线程）

    /**
     * 读一次请假记录。**只读**。
     *
     * 顺序：空白检查 → [XgxtRole.ensure] 切到 xsqjapp 的学生角色 → POST 列表接口 → 解析。
     *
     * @param cookieHeader 已经合并过的会话（教务 + 学工）
     */
    fun load(cookieHeader: String): Result {
        if (cookieHeader.isBlank()) {
            return Result.NeedLogin("本机没有学校的登录凭据：先在应用里登录一次教务，再回来读请假记录")
        }
        val session = XgxtClient.Session(cookieHeader)
        when (XgxtRole.ensure(session, PAGE)) {
            XgxtRole.State.NEED_LOGIN ->
                return Result.NeedLogin("统一身份认证的会话过期了：在应用里重新登录一次教务，再回来读请假记录")
            XgxtRole.State.FAILED ->
                return Result.Failed("学工系统没有把当前会话切到请假页的学生角色（可能学校改了角色切换接口）")
            XgxtRole.State.OK -> Unit
        }
        return parse(session.post(XgxtClient.ORIGIN + PATH, BODY))
    }
}
