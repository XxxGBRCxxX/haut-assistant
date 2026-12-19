package com.haut.assistant.xxt

import org.json.JSONObject

/** 课程详情里单独拉到的签到任务。只列签到活动，问卷/通知/作业等不混进来。 */
object XxtSignActivities {

    data class Act(
        val id: String,
        val title: String,
        val status: String,
        val startMs: Long,
        val type: Int,
        val typeLabel: String
    )

    /** 解析活动列表（兼容 student/activelist 与 ppt/activeAPI/taskactivelist）。 */
    fun parse(root: JSONObject?): List<Act> {
        if (root == null) return emptyList()
        val data = root.optJSONObject("data")
        val arr = data?.optJSONArray("activeList")
            ?: data?.optJSONArray("list")
            ?: root.optJSONArray("activeList")
            ?: root.optJSONArray("list")
            ?: return emptyList()
        val out = ArrayList<Act>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("activeId") }.trim()
            if (id.isBlank()) continue
            val title = o.optString("nameOne").ifBlank { o.optString("name") }
                .ifBlank { o.optString("title") }.trim()
            val rawType = o.optString("activeType").ifBlank { o.optString("type") }
            val type = rawType.toIntOrNull() ?: 0
            val label = typeLabel(type, rawType)
            if (type != 2 && label != "签到" && !title.contains("签到")) continue
            var start = o.optLong("starttime", 0L)
            if (start <= 0L) start = o.optLong("startTime", 0L)
            if (start <= 0L) start = o.optLong("time", 0L)
            val status = o.optString("status").ifBlank { o.optString("state") }.trim()
            out.add(Act(id, title.ifBlank { "（未命名签到）" }, status, start, type, label))
        }
        return out
    }

    fun typeLabel(type: Int, raw: String = ""): String = when (type) {
        2 -> "签到"
        14 -> "问卷"
        42 -> "随堂练习"
        45 -> "通知"
        1 -> "测验"
        3 -> "作业"
        5 -> "讨论"
        35 -> "分组"
        57 -> "课堂活动"
        else -> if (raw.isNotBlank()) "类型 $raw" else "类型未知"
    }

    fun summary(list: List<Act>): String =
        if (list.isEmpty()) "这门课当前没有拉取到签到任务。" else "共 ${list.size} 条签到："
}
