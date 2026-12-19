package com.haut.assistant.campus

import org.json.JSONObject

/**
 * U校园学习进度与任务点（只读）。
 *
 * 数据来源（实测 2026-12-19）：
 * - 课程树：GET https://ucontent.unipus.cn/course/api/course/{instanceId}/default
 *   回包 `course` 是 JSON 字符串，里面有 `units[]`，叶子就是任务点。
 * - 单单元进度：GET https://ucontent.unipus.cn/course/api/v2/course_progress/{instanceId}/{unitId}/{openId}/default/
 *   回包 `rt.leafs` 是 `leafId -> {duration, state:{pass,pass2,perm}, tab_type}`。
 *
 * 实测账号的 288 个叶子与页面上的 249/288 完全一致，`state.pass==1` 就是已完成。
 */
data class UnipusTaskPoint(
    val id: String,
    val title: String,
    val kind: String,
    val done: Boolean,
    val durationSeconds: Long = 0L
)

data class UnipusUnitProgress(
    val id: String,
    val title: String,
    val points: List<UnipusTaskPoint>
) {
    val total: Int get() = points.size
    val done: Int get() = points.count { it.done }
    val percent: Int get() = if (total <= 0) 0 else done * 100 / total
}

data class UnipusCourseProgress(
    val units: List<UnipusUnitProgress>
) {
    val total: Int get() = units.sumOf { it.total }
    val done: Int get() = units.sumOf { it.done }
    /** 截到小数点后一位（249/288 显示 86.4%，与官方页面一致，不四舍五入）。 */
    val percentOneDecimal: String
        get() = if (total <= 0) "0.0" else ((done.toLong() * 1000L / total) / 10.0).toString()
}

object UnipusProgressParse {
    /** 课程树里的一个单元（含压平后的叶子任务点）。 */
    data class Unit(val id: String, val title: String, val points: List<Pair<String, String>>)

    /** 解析课程树；回包异常时回 null（调用方按失败处理，不冒充空课程）。 */
    fun tree(body: String): List<Unit>? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (root.optInt("code", -1) != 0) return null
        val raw = root.opt("course") ?: return null
        val course = when (raw) {
            is JSONObject -> raw
            is String -> runCatching { JSONObject(raw) }.getOrNull()
            else -> null
        } ?: return null
        val units = course.optJSONArray("units") ?: return emptyList()
        val out = ArrayList<Unit>()
        for (i in 0 until units.length()) {
            val u = units.optJSONObject(i) ?: continue
            val id = u.optString("id")
            if (id.isBlank()) continue
            val title = u.optString("name").ifBlank { u.optString("caption") }.ifBlank { "未命名单元" }
            val leaves = ArrayList<Pair<String, String>>()
            collectLeaves(u, leaves)
            out.add(Unit(id, title, leaves))
        }
        return out
    }

    private fun collectLeaves(node: JSONObject, out: MutableList<Pair<String, String>>) {
        val children = node.optJSONArray("children")
        if (children == null || children.length() == 0) {
            val id = node.optString("id")
            val title = node.optString("name").ifBlank { node.optString("caption") }.ifBlank { id }
            if (id.isNotBlank()) out.add(id to title)
            return
        }
        for (i in 0 until children.length()) {
            children.optJSONObject(i)?.let { collectLeaves(it, out) }
        }
    }

    data class LeafState(val done: Boolean, val kind: String, val durationSeconds: Long)

    /** 解析单单元进度；回包无 rt.leafs 时回空表（单元里全未完成）。 */
    fun progress(body: String): Map<String, LeafState> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyMap()
        val rt = root.optJSONObject("rt") ?: return emptyMap()
        val leafs = rt.optJSONObject("leafs") ?: return emptyMap()
        val out = HashMap<String, LeafState>()
        val it = leafs.keys()
        while (it.hasNext()) {
            val id = it.next()
            val o = leafs.optJSONObject(id) ?: continue
            val st = o.optJSONObject("state")
            val done = st != null && (st.optInt("pass", 0) == 1 || st.optInt("pass2", 0) == 1)
            out[id] = LeafState(
                done = done,
                kind = o.optString("tab_type"),
                durationSeconds = o.optLong("duration", 0L)
            )
        }
        return out
    }

    fun merge(units: List<Unit>, states: Map<String, Map<String, LeafState>>): UnipusCourseProgress {
        return UnipusCourseProgress(
            units.map { u ->
                val st = states[u.id].orEmpty()
                UnipusUnitProgress(
                    id = u.id,
                    title = u.title,
                    points = u.points.map { (id, title) ->
                        val s = st[id]
                        UnipusTaskPoint(
                            id = id,
                            title = title,
                            kind = s?.kind.orEmpty(),
                            done = s?.done == true,
                            durationSeconds = s?.durationSeconds ?: 0L
                        )
                    }
                )
            }
        )
    }

    /** 任务类型文案（进度接口的 tab_type）。 */
    fun kindText(kind: String): String = when (kind.lowercase()) {
        "video" -> "视频"
        "text" -> "阅读"
        "task" -> "作业"
        "audio" -> "音频"
        "quiz", "test", "exam" -> "测验"
        "discussion" -> "讨论"
        else -> kind.ifBlank { "任务点" }
    }
}
