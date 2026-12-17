package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject

/**
 * 校园跑学期进度（只读）：目标次数优先取学期规则里的 totalTimes，缺省才用 60；
 * 已完成次数优先取 querySunRunAbstractInfoV2 的 studentDoneRuleInfo.doneTargetTimes，
 * 没有汇总字段时才逐条统计“状态=1 且有效距离>0”的记录。
 */
data class SunRunProgress(
    val target: Int,
    val done: Int,
    val weekMin: Int,
    val weekMax: Int
) {
    val percent: Int
        get() = if (target <= 0) 0 else (done * 100 / target).coerceIn(0, 100)
    val finished: Boolean get() = target > 0 && done >= target
    val targetText: String get() = "每学期 $target 次"
    val progressText: String get() = if (target > 0) "$done / $target 次" else "已跑 $done 次"

    companion object {
        /** 规则里没给 totalTimes 时的兜底目标次数。 */
        const val TARGET_PER_TERM = 60

        /**
         * 从 querySunRunAbstractInfoV2 的 data 和可选记录列表算进度。
         * `schoolDemandRule` 是嵌套对象（也兼容直接传规则对象）；
         * `studentDoneRuleInfo.doneTargetTimes` 是服务端已算好的完成次数，优先用它。
         */
        fun parse(rule: JSONObject?, records: JSONArray?): SunRunProgress {
            val root = rule ?: JSONObject()
            val r = root.optJSONObject("schoolDemandRule") ?: root
            val target = r.optInt("totalTimes", 0).takeIf { it > 0 } ?: TARGET_PER_TERM
            val weekMin = r.optInt("weekMinTimes", 0).coerceAtLeast(0)
            val weekMax = r.optInt("weekMaxTimes", 0).coerceAtLeast(0)
            val doneInfo = root.optJSONObject("studentDoneRuleInfo")
            val summaryDone = when {
                doneInfo != null && doneInfo.has("doneTargetTimes") ->
                    doneInfo.optInt("doneTargetTimes", 0).coerceAtLeast(0)
                root.has("doneTargetTimes") -> root.optInt("doneTargetTimes", 0).coerceAtLeast(0)
                else -> null
            }
            var counted = 0
            val arr = records ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = o.optInt("sunRunRecordStatus", -1)
                val dist = o.optString("validDistance", "").toDoubleOrNull()
                    ?: o.optDouble("validDistance", 0.0)
                if (status == 1 && dist > 0.0) counted++
            }
            return SunRunProgress(target, summaryDone ?: counted, weekMin, weekMax)
        }
    }
}
