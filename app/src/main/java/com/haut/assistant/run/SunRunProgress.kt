package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject

/**
 * 校园跑学期进度（只读）：目标次数来自学校规则，已完成次数来自平台记录。
 * 只有“状态=1 且有效距离>0”的记录才算跑完一次；与 [SunRecord] 的解析口径一致。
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
    val targetText: String get() = if (target > 0) "共 $target 次" else "学校未公布总次数"
    val progressText: String get() = if (target > 0) "$done / $target 次" else "已跑 $done 次"

    companion object {
        /** 从学校要求和记录列表算进度；字段缺失时不猜数字，目标为 0。 */
        fun parse(rule: JSONObject?, records: JSONArray?): SunRunProgress {
            val r = rule ?: JSONObject()
            val target = r.optInt("totalTimes", 0).coerceAtLeast(0)
            val weekMin = r.optInt("weekMinTimes", 0).coerceAtLeast(0)
            val weekMax = r.optInt("weekMaxTimes", 0).coerceAtLeast(0)
            var done = 0
            val arr = records ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = o.optInt("sunRunRecordStatus", -1)
                val dist = o.optString("validDistance", "").toDoubleOrNull()
                    ?: o.optDouble("validDistance", 0.0)
                if (status == 1 && dist > 0.0) done++
            }
            return SunRunProgress(target, done, weekMin, weekMax)
        }
    }
}
