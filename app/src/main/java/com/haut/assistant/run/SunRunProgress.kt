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
            val summary = summaryDone(root)
            var counted = 0
            val arr = records ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = intValue(o, "sunRunRecordStatus") ?: -1
                val dist = doubleValue(o, "validDistance")
                    ?: doubleValue(o, "distance")
                    ?: 0.0
                if (status == 1 && dist > 0.0) counted++
            }
            // 服务端汇总与顶层字段偶尔不一致，或汇总还是 0；取较大值，0 时用记录兜底。
            val done = maxOf(summary ?: 0, counted).coerceAtLeast(0)
            return SunRunProgress(target, done, weekMin, weekMax)
        }

        /**
         * 汇总完成次数：兼容 [studentDoneRuleInfo] 内与顶层两份字段。
         * 两边都在时取较大值，避免旧嵌套值 0 把顶层的真实次数盖掉；都缺失才返回 null。
         */
        fun summaryDone(root: JSONObject): Int? {
            val nested = intValue(root.optJSONObject("studentDoneRuleInfo"), "doneTargetTimes")
            val top = intValue(root, "doneTargetTimes")
            return listOfNotNull(nested, top).maxOrNull()?.coerceAtLeast(0)
        }

        private fun intValue(o: JSONObject?, key: String): Int? {
            if (o == null || !o.has(key) || o.isNull(key)) return null
            return when (val v = o.opt(key)) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            }
        }

        private fun doubleValue(o: JSONObject, key: String): Double? {
            if (!o.has(key) || o.isNull(key)) return null
            return when (val v = o.opt(key)) {
                is Number -> v.toDouble()
                is String -> v.trim().toDoubleOrNull()
                else -> null
            }
        }
    }
}
