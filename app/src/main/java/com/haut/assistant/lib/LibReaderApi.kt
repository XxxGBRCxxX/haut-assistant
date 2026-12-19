package com.haut.assistant.lib

import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.ZfJson
import org.json.JSONArray
import org.json.JSONObject

/**
 * 读者服务（libspace.haut.edu.cn/space/reader 页面）背后的 `/meta-local/opac/users` 接口。
 *
 * 前端在点击「读者服务」时才走这些接口，全部需要图书馆会话 Cookie（与 [OpacApi] 共用
 * 同一个 [LibHttp]，所以这里直接传入 `opac.http`，不另建会话）。接口形状来自
 * `_work/libspace_chunk-common.9691a5ef.js`（模块 `00ce`）：
 *  - GET `/info` 用户信息
 *  - GET `/circrules` 适用借阅规则
 *  - GET `/loans?page=&pageSize=` 当前在借
 *  - GET `/overdue_soon_page?page=&pageSize=` 即将到期
 *  - GET `/loan_hists?page=&pageSize=` 历史借阅
 *  - GET `/volts?page=&pageSize=` 违约 / 罚款
 *
 * 空结果（`{items:[],total:0}`）是合法的 Ok，不冒充失败；格式不对一律说清楚。
 */
class LibReaderApi(private val http: LibHttp) {

    data class Loan(
        val title: String,
        val author: String,
        val barCode: String,
        val callNo: String,
        val bibId: String,
        val loanDate: String,
        val dueDate: String,
        val returnDate: String,
        val renewTimes: String,
        val canRenewTimes: String,
        val loanType: String,
        val requestStatus: String
    )

    data class Debt(
        val title: String,
        val author: String,
        val barCode: String,
        val callNo: String,
        val loanDate: String,
        val dueDate: String,
        val location: String,
        val amount: String,
        val paidAmount: String,
        val fineStatus: String,
        val voltStatus: String,
        val date: String,
        val note: String
    )

    data class Page<T>(val items: List<T>, val total: Int)

    data class UserInfo(val fields: List<Pair<String, String>>)

    data class CircRule(
        val code: String,
        val name: String,
        val desc: String,
        val limitLendCount: String,
        val lendDay: String
    )

    fun info(): NetResult<UserInfo> = get("/meta-local/opac/users/info") { text ->
        val root = ZfJson.parse(text) ?: return@get null
        val o = root.optJSONObject("data")?.takeIf { it.has("displayName") } ?: root
        val labels = listOf(
            "displayName" to "姓名", "birthday" to "出生日期", "mobile" to "手机",
            "userClass" to "班级", "regDate" to "注册日期", "userId" to "读者证号",
            "genderDesc" to "性别", "department" to "院系", "jobPost" to "岗位",
            "idActivationDate" to "生效日期", "idCode" to "证件号", "dept" to "单位",
            "duty" to "职务", "expireDate" to "有效期", "idCard" to "身份证号",
            "phone" to "电话", "grade" to "年级", "occupation" to "职业",
            "userGroupDesc" to "读者类型", "email" to "邮箱"
        )
        val fields = labels.mapNotNull { (k, label) ->
            val v = o.optString(k, "").trim()
            if (v.isNotEmpty()) label to v else null
        }
        if (fields.isEmpty()) null else UserInfo(fields)
    }

    fun circRules(): NetResult<List<CircRule>> = get("/meta-local/opac/users/circrules") { text ->
        val arr = rulesArray(text) ?: return@get null
        val out = ArrayList<CircRule>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                CircRule(
                    code = o.optString("circRuleCode"),
                    name = o.optString("circRuleCodeDesc"),
                    desc = o.optString("circRuleDesc"),
                    limitLendCount = o.optString("limitLendCount"),
                    lendDay = o.optString("lendDay")
                )
            )
        }
        out
    }

    fun loans(page: Int = 1, pageSize: Int = 20): NetResult<Page<Loan>> =
        page("/meta-local/opac/users/loans?page=$page&pageSize=$pageSize", ::loan)

    fun history(page: Int = 1, pageSize: Int = 20): NetResult<Page<Loan>> =
        page("/meta-local/opac/users/loan_hists?page=$page&pageSize=$pageSize", ::loan)

    fun expiring(page: Int = 1, pageSize: Int = 20): NetResult<Page<Loan>> =
        page("/meta-local/opac/users/overdue_soon_page?page=$page&pageSize=$pageSize", ::loan)

    fun violations(page: Int = 1, pageSize: Int = 20): NetResult<Page<Debt>> =
        page("/meta-local/opac/users/volts?page=$page&pageSize=$pageSize", ::debt)

    private fun loan(o: JSONObject): Loan {
        val bib = o.optJSONObject("bibAttrs")
        val item = o.optJSONObject("item")
        val title = bib?.optString("title").orEmpty().ifBlank { o.optString("title") }
        val author = bib?.optString("author").orEmpty().ifBlank { o.optString("author") }
        return Loan(
            title = title,
            author = author,
            barCode = item?.optString("barCode").orEmpty().ifBlank { o.optString("barCode") },
            callNo = item?.optString("callNo").orEmpty().ifBlank { o.optString("callNo") },
            bibId = o.optString("bibId"),
            loanDate = o.optString("loanDate"),
            dueDate = o.optString("dueDate"),
            returnDate = o.optString("returnDate"),
            renewTimes = o.optString("renewTimes"),
            canRenewTimes = o.optString("canRenewTimes"),
            loanType = o.optString("loanType"),
            requestStatus = o.optString("requestStatus")
        )
    }

    private fun debt(o: JSONObject): Debt = Debt(
        title = o.optString("title"),
        author = o.optString("author"),
        barCode = o.optString("barCode"),
        callNo = o.optString("callNo"),
        loanDate = o.optString("loanDate"),
        dueDate = o.optString("dueDate"),
        location = o.optString("location"),
        amount = o.optString("amount"),
        paidAmount = o.optString("paidAmount"),
        fineStatus = o.optString("fineStatus"),
        voltStatus = o.optString("voltStatus"),
        date = o.optString("fineDate").ifBlank { o.optString("createDate") },
        note = o.optString("note")
    )

    private fun <T> page(path: String, parse: (JSONObject) -> T): NetResult<Page<T>> =
        get(path) { text ->
            val root = ZfJson.parse(text) ?: return@get null
            val body = root.optJSONObject("data")?.takeIf { it.has("items") } ?: root
            val arr = body.optJSONArray("items") ?: return@get null
            val list = ArrayList<T>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(parse(o))
            }
            val total = body.optInt("total", list.size)
            Page(list, total)
        }

    private fun rulesArray(text: String): JSONArray? {
        val root = ZfJson.parse(text) ?: return null
        if (root.has("circRules")) return root.optJSONArray("circRules")
        if (root.has("items")) return root.optJSONArray("items")
        val data = root.optJSONObject("data")
        if (data != null) {
            if (data.has("circRules")) return data.optJSONArray("circRules")
            if (data.has("items")) return data.optJSONArray("items")
        }
        // 接口也可能直接回数组（ZfJson.parse 只接受对象，这里兜底再试一次）
        return runCatching {
            val t = text.trim()
            if (t.startsWith("[")) JSONArray(t) else null
        }.getOrNull()
    }

    private fun <T> get(path: String, parse: (String) -> T?): NetResult<T> {
        val headers = mapOf("X-Hw-Lang" to "chi", "X-Requested-With" to "XMLHttpRequest")
        val raw = http.get(path, headers)
        if (raw !is NetResult.Ok) return raw.castFailure()
        val text = raw.data
        val v = runCatching { parse(text) }.getOrNull()
        if (v != null) return NetResult.Ok(v)
        return when {
            OpacJson.looksLikeLoginPage(text) ->
                NetResult.NeedLogin(OpacJson.loginExpiredText(text) + http.lastProxyNote())
            OpacJson.looksLikeHtmlShell(text) ->
                NetResult.Rejected(OpacApi.BAD_FORMAT, OpacJson.htmlShellText(text) + http.lastProxyNote())
            else -> NetResult.Rejected(OpacApi.BAD_FORMAT, OpacJson.whyUnreadable(text) + http.lastProxyNote())
        }
    }
}
