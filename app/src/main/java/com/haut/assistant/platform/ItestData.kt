package com.haut.assistant.platform

import com.haut.assistant.net.NetResult
import org.json.JSONObject

/**
 * iTEST 学生汇总（2026-12-17 实测端点）。
 *
 * 平台对未参加的项目会给 `null`，所以全部用可空数字；界面不把 `null` 说成 0。
 */
/** 一场 iTEST 考试（接口 `student/exam/list` 的只读字段）。 */
data class ItestExam(
    val ksId: Long = 0L,
    val name: String = "",
    val finished: Boolean = false,
    val beginAt: Long? = null,
    val endAt: Long? = null,
    val limitMinutes: Int? = null,
    val examType: Int? = null,
    val score: String? = null
)

/** 考试列表的一页。 */
data class ItestExamPage(
    val total: Int = 0,
    val page: Int = 1,
    val totalPages: Int = 1,
    val exams: List<ItestExam> = emptyList()
)

data class ItestSummary(
    val examTodo: Int? = null,
    val examDone: Int? = null,
    val examTotal: Int? = null,
    val trainAfterDiagnosis: Int? = null,
    val diagnosisTrain: Int? = null,
    val classTrain: Int? = null,
    val mock: Int? = null,
    val basisFinish: Int? = null,
    val classes: List<String> = emptyList()
) {
    /** 一行结论：只有确实拿到数字才下结论，空值照实说没给。 */
    fun headline(): String = when {
        examTodo != null && examTodo > 0 -> "$examTodo 场考试待完成"
        examTodo == 0 -> "目前没有待完成考试"
        else -> "平台没有给出考试待办数"
    }

    fun lines(): List<String> {
        val out = ArrayList<String>()
        val total = examTotal
        val done = examDone
        if (total != null || done != null) {
            out.add("考试 " + (done?.toString() ?: "?") + " / " + (total?.toString() ?: "?") + " 已完成")
        }
        if (classTrain != null) out.add("班级训练待完成 " + classTrain)
        if (trainAfterDiagnosis != null) out.add("诊断后训练待完成 " + trainAfterDiagnosis)
        if (diagnosisTrain != null) out.add("诊断训练待完成 " + diagnosisTrain)
        if (mock != null) out.add("模拟练习待完成 " + mock)
        if (basisFinish != null) out.add("基础练习完成度 " + basisFinish + "%")
        if (classes.isNotEmpty()) out.add("班级：" + classes.joinToString("、"))
        if (out.isEmpty()) out.add("平台这几种待办都返回了空值，没有可确认的数字。")
        return out
    }
}

object ItestParse {
    private fun intOrNull(o: JSONObject, key: String): Int? {
        if (!o.has(key) || o.isNull(key)) return null
        return when (val v = o.opt(key)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        }
    }

    private fun boolOrNull(o: JSONObject, key: String): Boolean? {
        if (!o.has(key) || o.isNull(key)) return null
        return when (val v = o.opt(key)) {
            is Boolean -> v
            is String -> when (v.lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }
            is Number -> v.toInt() != 0
            else -> null
        }
    }

    /** 解析 `student/summary`。`code` 实测是数字 0，也兼容字符串 `"0"`。 */
    fun parseSummary(body: String): NetResult<ItestSummary> {
        val text = body.trimStart()
        if (!text.startsWith("{")) return NetResult.NeedLogin("iTEST 返回了登录页而不是数据，请重新登录")
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("iTEST 汇总不是合法 JSON，接口可能变了")
        val code = root.optString("code").trim()
        if (code != "0") {
            val msg = root.optString("msg").ifBlank { "平台没有说明原因" }
            return if (code == "100" || code == "401") NetResult.NeedLogin("iTEST 登录已失效（$msg），请重新登录")
            else NetResult.Rejected(code.toIntOrNull() ?: -1, "iTEST 拒绝了汇总请求：$msg（code $code）")
        }
        val rs = root.optJSONObject("rs") ?: return NetResult.Failed("iTEST 回包里没有 rs，汇总结构可能变了")
        val classes = ArrayList<String>()
        val arr = rs.optJSONArray("clsNames")
        if (arr != null) for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotEmpty()) classes.add(s)
        }
        return NetResult.Ok(
            ItestSummary(
                examTodo = intOrNull(rs, "examTodoCount"),
                examDone = intOrNull(rs, "examDoneCount"),
                examTotal = intOrNull(rs, "examTotalCount"),
                trainAfterDiagnosis = intOrNull(rs, "trainAfterDiagnosisUnFinishCount"),
                diagnosisTrain = intOrNull(rs, "diagnosisTrainUnfinishCount"),
                classTrain = intOrNull(rs, "classTrainUnfinishCount"),
                mock = intOrNull(rs, "mockUnfinishCount"),
                basisFinish = intOrNull(rs, "basisFinishPercentage"),
                classes = classes
            )
        )
    }
}


/** 解析 `student/exam/list` 的分页响应；字段缺失不补 0，也不编时间。 */
object ItestExamParse {
    private fun longOrNull(o: JSONObject, key: String): Long? {
        if (!o.has(key) || o.isNull(key)) return null
        return when (val v = o.opt(key)) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull()
            else -> null
        }
    }

    fun parse(body: String): NetResult<ItestExamPage> {
        val text = body.trimStart()
        if (!text.startsWith("{")) return NetResult.NeedLogin("iTEST 返回了登录页而不是考试列表，请重新登录")
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("iTEST 考试列表不是合法 JSON，接口可能变了")
        val code = root.optString("code").trim()
        if (code != "0") {
            val msg = root.optString("msg").ifBlank { "平台没有说明原因" }
            return if (code == "100" || code == "401") NetResult.NeedLogin("iTEST 登录已失效（$msg），请重新登录")
            else NetResult.Rejected(code.toIntOrNull() ?: -1, "iTEST 拒绝了考试列表请求：$msg（code $code）")
        }
        val rs = root.optJSONObject("rs") ?: return NetResult.Failed("iTEST 回包里没有 rs，考试列表结构可能变了")
        val arr = rs.optJSONArray("data") ?: org.json.JSONArray()
        val exams = ArrayList<ItestExam>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("ksName").trim()
            if (name.isEmpty()) continue
            val fin = o.opt("finish")
            val finished = when (fin) {
                is Number -> fin.toInt() != 0
                is Boolean -> fin
                is String -> fin.trim() == "1" || fin.trim().equals("true", true)
                else -> false
            }
            val start = longOrNull(o, "beginTime") ?: longOrNull(o, "restrictBeginTime")
            val end = longOrNull(o, "restrictEndTime")
            val score = if (!o.has("score") || o.isNull("score")) null else o.opt("score")?.toString()
            exams.add(
                ItestExam(
                    ksId = longOrNull(o, "ksId") ?: 0L,
                    name = name,
                    finished = finished,
                    beginAt = start,
                    endAt = end,
                    limitMinutes = longOrNull(o, "ksLimit")?.toInt(),
                    examType = longOrNull(o, "examType")?.toInt(),
                    score = score
                )
            )
        }
        return NetResult.Ok(
            ItestExamPage(
                total = longOrNull(rs, "totalNum")?.toInt() ?: exams.size,
                page = longOrNull(rs, "currentPage")?.toInt() ?: 1,
                totalPages = longOrNull(rs, "totalPage")?.toInt() ?: 1,
                exams = exams
            )
        )
    }
}
