package com.haut.assistant.schedule

import java.util.Calendar

/**
 * **定时任务**（2026-12-01 用户要求「支持定时任务 + 定时任务管理器」）。
 *
 * ## 为什么不用 WorkManager
 * 这里的任务是「到点给用户一句话」或者「到点替我跑一句提问」，精度要求到分钟，
 * 而且要在**锁屏、省电**下也准 ⇒ 用 `AlarmManager.setExactAndAllowWhileIdle` 最直接。
 * 代价是要 `SCHEDULE_EXACT_ALARM` 权限（清单里已有），没授就退化成不精确闹钟并如实说明。
 *
 * ## 本文件只有纯逻辑
 * 编解码、算下一次触发时刻、人话描述，全部零 android 依赖 —— 单测能钉住。
 * 真正的排闹钟在 [TaskAlarm]，接闹钟在 [TaskReceiver]。
 */
object ScheduleTasks {

    /** 任务种类：提醒（只发通知）/ 提问（到点把 [Task.text] 当问题发给 AI）。 */
    const val KIND_REMIND = "remind"
    const val KIND_ASK = "ask"

    /** 到点直接跑一个工具（C9）。 */
    const val KIND_AGENT = "agent"

    /**
     * 一个任务。
     *
     * @param at 形如 `07:50`（本地时间）
     * @param days 星期几（1=周一 … 7=周日），空表 = 每天
     * @param enabled 关掉的任务不排闹钟（保留在列表里）
     */
    data class Task(
        val id: Long,
        val at: String,
        val days: List<Int> = emptyList(),
        val text: String = "",
        val kind: String = KIND_REMIND,
        val enabled: Boolean = true,
        val lastRunAt: Long = 0L,
        /** 定时跑 Agent（C9）：到点直接调这个工具。 */
        val tool: String = "",
        val args: String = "{}"
    )

    /** 一行一条：`id\u0001hh:mm\u0001days\u0001kind\u0001enabled\u0001lastRun\u0001text\u0001tool\u0001args`。 */
    fun encode(list: List<Task>): String = list.joinToString("\n") { t ->
        listOf(
            t.id.toString(), t.at, t.days.joinToString(","), t.kind,
            if (t.enabled) "1" else "0", t.lastRunAt.toString(), t.text.replace("\n", " "),
            t.tool.replace("\u0001", " "), t.args.replace("\u0001", " ").replace("\n", " ")
        ).joinToString("\u0001")
    }

    fun decode(raw: String): List<Task> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val f = line.split("\u0001")
            if (f.size < 7) return@mapNotNull null
            val id = f[0].toLongOrNull() ?: return@mapNotNull null
            Task(
                id = id,
                at = f[1],
                days = f[2].split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 },
                kind = f[3].ifBlank { KIND_REMIND },
                enabled = f[4] == "1",
                lastRunAt = f[5].toLongOrNull() ?: 0L,
                text = f[6],
                // 老格式只有 7 列：tool/args 缺省，不影响已有任务
                tool = f.getOrElse(7) { "" },
                args = f.getOrElse(8) { "{}" }
            )
        }
    }

    /** `HH:mm` 解析成 (时, 分)；认不出回 null（**不猜成 0 点**）。 */
    fun parseAt(at: String): Pair<Int, Int>? {
        val m = Regex("^\\s*(\\d{1,2})[:：](\\d{2})\\s*$").find(at) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val mi = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || mi !in 0..59) return null
        return h to mi
    }

    /**
     * 算下一次该响的时刻（毫秒）。
     *
     * 规则：从 [from] 的下一分钟开始往后找，第一个「星期在 [Task.days] 里（空=每天）且 时:分 匹配」的时刻。
     * 最多找 8 天；8 天都没有就回 null（说明 days 是空的或时间非法）。
     */
    fun nextRunOf(task: Task, from: Long = System.currentTimeMillis()): Long? {
        val hm = parseAt(task.at) ?: return null
        val c = Calendar.getInstance().apply {
            timeInMillis = from
            add(Calendar.MINUTE, 1)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        for (i in 0 until 8 * 24 * 60) {
            val dow = isoDow(c)
            if ((task.days.isEmpty() || task.days.contains(dow)) &&
                c.get(Calendar.HOUR_OF_DAY) == hm.first && c.get(Calendar.MINUTE) == hm.second
            ) {
                return c.timeInMillis
            }
            c.add(Calendar.MINUTE, 1)
        }
        return null
    }

    /** java 的 1=周日 … 7=周六 → ISO 的 1=周一 … 7=周日。 */
    fun isoDow(c: Calendar): Int {
        val j = c.get(Calendar.DAY_OF_WEEK)   // 1=Sun … 7=Sat
        return if (j == Calendar.SUNDAY) 7 else j - 1
    }

    /** 人话：「每天 07:50 提醒：该上课了」/「周一、周三 21:00 提问：明天有什么课」。 */
    fun describe(t: Task): String {
        val whenText = if (t.days.isEmpty()) "每天" else t.days.sorted().joinToString("、") { "周" + "一二三四五六日"[it - 1] }
        val what = if (t.kind == KIND_ASK) "提问" else "提醒"
        val state = if (t.enabled) "" else "（已暂停）"
        return whenText + " " + t.at + " " + what + "：" + t.text + state
    }

    /** 找一个新 id（当前最大 +1，最小 1）。 */
    fun nextId(list: List<Task>): Long = (list.maxOfOrNull { it.id } ?: 0L) + 1L

    fun add(list: List<Task>, task: Task, max: Int = 30): List<Task> {
        val out = list + task
        return if (out.size <= max) out else out.takeLast(max)
    }

    fun remove(list: List<Task>, id: Long): List<Task> = list.filterNot { it.id == id }

    fun toggle(list: List<Task>, id: Long, enabled: Boolean): List<Task> =
        list.map { if (it.id == id) it.copy(enabled = enabled) else it }
}
