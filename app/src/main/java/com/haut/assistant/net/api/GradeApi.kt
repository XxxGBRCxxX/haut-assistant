package com.haut.assistant.net.api

import com.haut.assistant.data.model.Grade
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import com.haut.assistant.net.ZfHttp
import com.haut.assistant.net.mapOk
import com.haut.assistant.net.netForm
import org.json.JSONObject

/**
 * 成绩查询接口（需求文档第 5 节）。
 *
 * `POST /jwglxt/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005`
 *
 * ## 字段名为什么这么难对
 * 正方 cjcx 接口的返回里，**同一门课的成绩可能落在 `cj`、`zcj`、`zhcj` 三个字段中的任意一个**
 * （平时成绩 / 总评 / 综合成绩），而且绩点有时是 `jd` 有时是 `xfjd`。
 * 所以这里按「总评优先」的顺序挨个试：
 * `zcj → cj → zhcj → zcjfs`，试到第一个非空就停。
 * **不要**把三个都加起来，也不要把 `xfjd`（学分绩点 = 学分×绩点）当成绩点。
 */
class GradeApi(private val session: SessionStore.Session) {

    private val http = ZfHttp(session)

    companion object {
        const val PATH = "/jwglxt/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005"
    }

    /**
     * 查成绩。[xnm]/[xqm] 为空表示「全部学年学期」，这时教务返回的是在校以来的所有成绩。
     */
    fun query(xnm: String = "", xqm: String = "", page: Int = 1, pageSize: Int = 100): NetResult<List<Grade>> {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, PATH)
        val form = linkedMapOf(
            "xnm" to xnm,
            "xqm" to xqm,
            "kzlx" to "ck",
            "_search" to "false",
            "queryModel.showCount" to pageSize.toString(),
            "queryModel.currentPage" to page.toString(),
            "queryModel.sortName" to "",
            "queryModel.sortOrder" to "asc",
            "time" to "1"
        )
        // 见 net/NetMap.kt：netForm + mapOk 是唯一稳的写法
        return http.netForm(
            url = url,
            form = form,
            referer = "${session.baseUrl}/jwglxt/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005"
        ).mapOk { parse(it) }
    }

    /** 把接口返回的 JSON 解析成成绩列表。public 便于单测直接喂字符串。 */
    fun parse(body: String): NetResult<List<Grade>> {
        val root = ZfJson.parse(body)
            ?: return NetResult.Failed("成绩接口回的不是 JSON，可能需要重新登录或学校换版了")
        val items = ZfJson.arr(root, "items", "list", "rows")
        if (items.length() == 0) {
            val msg = ZfJson.message(root)
            // 「查到了但一条都没有」和「出错了」必须分开：前者是好消息，后者要报错
            if (msg.isNotBlank() && !ZfJson.success(root)) return NetResult.reject(200, msg)
            return NetResult.ok(emptyList())
        }
        return NetResult.ok(ZfJson.rows(items).map { toGrade(it) })
    }

    private fun toGrade(o: JSONObject): Grade = Grade(
        kch = ZfJson.str(o, "kch", "kch_id"),
        kcmc = ZfJson.str(o, "kcmc", "courseName"),
        xf = ZfJson.str(o, "xf", "xfinfo"),
        cj = ZfJson.str(o, "zcj", "cj", "zhcj", "zcjfs", "cjfs"),
        jd = ZfJson.str(o, "jd", "jidian"),
        xfjd = ZfJson.str(o, "xfjd"),
        kcxz = ZfJson.str(o, "kcxz", "kcxzmc"),
        kclb = ZfJson.str(o, "kclb", "kclbmc"),
        xnm = ZfJson.str(o, "xnm", "xnmmc"),
        xqm = ZfJson.str(o, "xqm", "xqmmc"),
        kslx = ZfJson.str(o, "kslx", "kslxmc"),
        details = detailMap(o)
    )

    /**
     * 明细成绩：正方把「平时 / 期中 / 期末」放在 `details` 子对象里，
     * 键名每学期都可能不一样，所以整份摊平存下来（见需求文档「课程点击后看明细」）。
     */
    private fun detailMap(o: JSONObject): Map<String, String> {
        val detail = ZfJson.obj(o, "details", "detailList")
        if (detail == null) return emptyMap()
        // 有的是 {"平时成绩":"90"}，有的是 [{"xmmc":"平时成绩","cj":"90"}]
        return if (detail.length() > 0) {
            ZfJson.flatten(detail)
        } else {
            emptyMap()
        }
    }

    /**
     * 成绩总览（学分 / 平均绩点 / 挂科数）。端上自己算，不额外请求接口 ——
     * 教务的「成绩统计」页面经常需要另开一个 gnmkdm，不值得为它多一次登录风险。
     */
    fun summarize(list: List<Grade>): Summary {
        var credit = 0.0
        var weighted = 0.0
        var failed = 0
        for (g in list) {
            val c = g.xf.toDoubleOrNull() ?: 0.0
            credit += c
            if (g.failed) failed++
            if (g.countsInGpa) {
                val point = g.jd.toDoubleOrNull() ?: pointOf(g.score ?: 0.0)
                weighted += point * c
            }
        }
        val gpaCredit = list.filter { it.countsInGpa }.sumOf { it.xf.toDoubleOrNull() ?: 0.0 }
        return Summary(
            count = list.size,
            totalCredit = credit,
            gpa = if (gpaCredit > 0) weighted / gpaCredit else 0.0,
            failedCount = failed
        )
    }

    /**
     * 本地绩点换算：**只在教务没给绩点时才用**。
     * 河工大的换算与多数学校一样是「(分数-50)/10 除以 10」那种五分制，
     * 但各学院有差异，所以界面上必须标注「本地估算」。
     */
    fun pointOf(score: Double): Double = when {
        score >= 90 -> 4.0
        score >= 85 -> 3.7
        score >= 82 -> 3.3
        score >= 78 -> 3.0
        score >= 75 -> 2.7
        score >= 72 -> 2.3
        score >= 68 -> 2.0
        score >= 64 -> 1.5
        score >= 60 -> 1.0
        else -> 0.0
    }

    data class Summary(
        val count: Int,
        val totalCredit: Double,
        val gpa: Double,
        val failedCount: Int
    ) {
        val gpaText: String get() = if (gpa <= 0) "—" else String.format("%.2f", gpa)
        val creditText: String get() = if (totalCredit <= 0) "—" else trimZero(totalCredit)

        private fun trimZero(d: Double): String =
            if (d == Math.floor(d)) d.toInt().toString() else String.format("%.1f", d)
    }
}
