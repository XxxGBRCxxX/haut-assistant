package com.haut.assistant.run

import org.json.JSONObject

/**
 * 跑步日志（**纯逻辑**，可单测）——2026-11-19 用户要求：
 *
 * > 底部导航增加日志模块，显示跑步日志（区分阳光跑 自由跑 活动跑），
 * > 支持设置跑步目标次数和显示进度
 *
 * ## 存什么
 * 每条 = 一次刷跑的结果：**类型**（sun/free/activity）、**时刻**、距离、时长、步数、**成败**、一句话说明。
 * 成败必须记 —— 只记成功的话，用户看到「3 条」却不知道第四条为什么没进去。
 *
 * ## 存哪
 * `filesDir/run_log.jsonl`，**一行一条 JSON**。选它而不是 Prefs：
 * - 一学期可能几百条，Prefs 存不下（它是 XML，越大越慢）；
 * - 追加写不会重写整个文件；坏行跳过，不影响其它行。
 *
 * ## 为什么类型用英文码
 * `sun` / `free` / `activity` 是**稳定的键**，界面上的中文由 [label] 现算。
 * 存中文的话，哪天改文案就得迁移数据。
 */
object RunLog {

    /** 类型码：阳光跑。 */
    const val KIND_SUN = "sun"

    /** 类型码：自由跑。 */
    const val KIND_FREE = "free"

    /** 类型码：活动跑。 */
    const val KIND_ACTIVITY = "activity"

    /** 一条记录。 */
    data class Entry(
        /** 类型码（见 `KIND_*`）。 */
        val kind: String,
        /** 提交时刻（毫秒）。 */
        val atMs: Long,
        /** 目标距离（米）。 */
        val distM: Int,
        /** 时长（秒）。 */
        val durationS: Int,
        /** 步数。 */
        val steps: Int,
        /** 成没成。 */
        val ok: Boolean,
        /** 一句话：成功写服务端给的成功提示，失败写服务器原话。 */
        val note: String = ""
    )

    /** 类型码 → 人话。认不出的原样显示（**不猜**）。 */
    fun label(kind: String): String = when (kind) {
        KIND_SUN -> "阳光跑"
        KIND_FREE -> "自由跑"
        KIND_ACTIVITY -> "活动跑"
        else -> kind.ifBlank { "未知" }
    }

    /** 一行 JSON。字段名短的，一学期几百行省一点体积。 */
    fun encode(e: Entry): String = JSONObject().apply {
        put("k", e.kind)
        put("t", e.atMs)
        put("d", e.distM)
        put("s", e.durationS)
        put("n", e.steps)
        put("ok", if (e.ok) 1 else 0)
        put("m", e.note.take(200))
    }.toString()

    /** 解析一行；坏行回 null（**跳过而不是崩**）。 */
    fun parse(line: String): Entry? {
        val s = line.trim()
        if (s.isEmpty() || !s.startsWith("{")) return null
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return null
        val kind = o.optString("k")
        val at = o.optLong("t", 0L)
        if (kind.isBlank() || at <= 0L) return null
        return Entry(
            kind = kind,
            atMs = at,
            distM = o.optInt("d", 0),
            durationS = o.optInt("s", 0),
            steps = o.optInt("n", 0),
            ok = o.optInt("ok", 0) == 1,
            note = o.optString("m")
        )
    }

    /** 分批解析（整文件一次读进来后按行切）。坏行全跳过。 */
    fun parseAll(text: String): List<Entry> =
        text.split('\n').mapNotNull { parse(it) }

    /** 按类型分组统计（成功几条）。 */
    fun countByKind(list: List<Entry>): Map<String, Int> =
        list.filter { it.ok }.groupingBy { it.kind }.eachCount()

    /**
     * 本周成功次数（周一 00:00 起算）。
     *
     * 用本地时区的周一 —— 学校按周算次数，周一是共识。
     */
    fun thisWeekCount(list: List<Entry>, nowMs: Long = System.currentTimeMillis()): Int {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = nowMs
        // 退到本周一 00:00
        while (cal.get(java.util.Calendar.DAY_OF_WEEK) != java.util.Calendar.MONDAY) {
            cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
        }
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val weekStart = cal.timeInMillis
        return list.count { it.ok && it.atMs >= weekStart }
    }

    /**
     * 目标进度那句话。
     *
     * **达成时不吹**（「本周 5/5」而不是「太棒了」），**没设目标就明说**（不假装 0/0 是达成）。
     */
    fun progressText(done: Int, target: Int): String = when {
        target <= 0 -> "还没设目标次数（去下面设一个，比如每周 3 次）"
        done >= target -> "本周已跑 " + done + "/" + target + " 次，目标达成"
        else -> "本周已跑 " + done + "/" + target + " 次，还差 " + (target - done) + " 次"
    }

    /** 进度比例（0f..1f），给进度条用。目标 <= 0 时回 0。 */
    fun progressFraction(done: Int, target: Int): Float =
        if (target <= 0) 0f else (done.toFloat() / target).coerceIn(0f, 1f)

    /** 一条记录在列表里的标题：`11-19 18:29 · 自由跑 · 2.01 公里`。 */
    fun title(e: Entry): String {
        val whenText = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT)
            .format(java.util.Date(e.atMs))
        val km = String.format(java.util.Locale.ROOT, "%.2f", e.distM / 1000.0)
        return whenText + " · " + label(e.kind) + " · " + km + " 公里"
    }

    /** 副标题：成败 + 时长 + 步数（失败时把服务器原话接在后面）。 */
    fun subtitle(e: Entry): String = buildString {
        append(if (e.ok) "已提交" else "没成功")
        if (e.durationS > 0) {
            append(" · ")
            append(e.durationS / 60)
            append(" 分 ")
            append(e.durationS % 60)
            append(" 秒")
        }
        if (e.steps > 0) {
            append(" · ")
            append(e.steps)
            append(" 步")
        }
        if (e.note.isNotBlank()) {
            append(" · ")
            append(e.note.take(60))
        }
    }
}
