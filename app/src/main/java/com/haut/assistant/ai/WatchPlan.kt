package com.haut.assistant.ai

/**
 * **主动感知 / 后台值守**（2026-12-02 用户要求「增加主动感知 后台值守」）。
 *
 * 已有的 [com.haut.assistant.schedule.EventRules] 是**一次性事件**（电量低 / 通知来了 → 响一下），
 * 这一层是**值守**：在一段时间里盯着某几个应用、某几个关键词，命中的都记下来，
 * 用户回头问「刚才有谁找我」「有什么值得看的」能一次说完。
 *
 * ## 落在哪儿
 * - 规则与本机存储走 `Prefs.watchRules` / `Prefs.watchLog`；
 * - **触发点在通知监听**（`EventRunner.fireNotify`）—— 手机没被 root、也不常驻前台服务；
 * - 没有「通知使用权」就什么也收不到，工具会直说这一句，不假装在盯。
 *
 * ## 三条边界
 * 1. **只记文字**：应用名 + 标题 + 正文前 120 字，不记图、不点开应用；
 * 2. **时段外不记**：`fromMin`/`toMin`（当天分钟数）就是「值守时段」，跨零点由 [inWindow] 处理；
 * 3. **上限**：规则 20 条、日志 60 条，超了丢最旧的 —— 偏好不是数据库。
 *
 * 纯逻辑、零 android 依赖。
 */
object WatchPlan {

    /** 一条值守规则。 */
    data class Rule(
        val id: Int,
        /** 应用名关键词（空 = 所有应用）。 */
        val app: String = "",
        /** 正文/标题里要出现的关键词，逗号分隔（空 = 所有通知）。 */
        val keywords: String = "",
        /** 值守开始（当天第几分钟，0–1439）。 */
        val fromMin: Int = 0,
        /** 值守结束（当天第几分钟；小于开始时间表示跨零点）。 */
        val toMin: Int = 1439,
        /** 命中之后要不要弹通知（false = 只记下来）。 */
        val notify: Boolean = true,
        val enabled: Boolean = true,
        /** 累计命中次数。 */
        val hits: Int = 0
    )

    /** 日志里的一条。 */
    data class Hit(val atMs: Long, val app: String, val text: String)

    const val MAX_RULES = 20
    const val MAX_LOG = 60

    /** 一条命中最多留多少字（再长就截，偏好放不下）。 */
    const val MAX_TEXT = 120

    fun minuteOfDay(hour: Int, minute: Int): Int =
        (hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59))

    /** 现在在不在值守时段里。 */
    fun inWindow(rule: Rule, nowMin: Int): Boolean {
        val from = rule.fromMin.coerceIn(0, 1439)
        val to = rule.toMin.coerceIn(0, 1439)
        val now = nowMin.coerceIn(0, 1439)
        return if (from <= to) now in from..to else (now >= from || now <= to)
    }

    /** 关键词表（逗号 / 空格 / 竖线都能分隔；空串 = 空表）。 */
    fun keywordList(raw: String): List<String> =
        raw.split(',', '，', '|', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * 一条通知命中这条规则吗（纯判定，单测钉住）。
     *
     * 应用名与关键词都按**包含**比（大小写不敏感）；规则关着 / 不在时段里直接 false。
     */
    fun match(rule: Rule, appName: String, text: String, nowMin: Int): Boolean {
        if (!rule.enabled) return false
        if (!inWindow(rule, nowMin)) return false
        if (rule.app.isNotBlank() && !appName.contains(rule.app.trim(), true)) return false
        val keys = keywordList(rule.keywords)
        if (keys.isEmpty()) return true
        val body = text.lowercase()
        return keys.any { body.contains(it.lowercase()) }
    }

    fun nextId(list: List<Rule>): Int = (list.maxOfOrNull { it.id } ?: 0) + 1

    /** 同一条规则（应用 + 时段 + 关键词都一样）视为覆盖。 */
    fun add(list: List<Rule>, rule: Rule): List<Rule> {
        val without = list.filter {
            !(it.app == rule.app && it.fromMin == rule.fromMin && it.toMin == rule.toMin &&
                it.keywords == rule.keywords)
        }
        return (without + rule).takeLast(MAX_RULES)
    }

    fun remove(list: List<Rule>, id: Int): List<Rule> = list.filter { it.id != id }

    /** 命中 +1（写回时用）。 */
    fun bump(list: List<Rule>, ids: Set<Int>): List<Rule> =
        list.map { if (it.id in ids) it.copy(hits = it.hits + 1) else it }

    /** 时段的人类说法：`08:00–22:00`。 */
    fun windowText(rule: Rule): String {
        fun two(v: Int) = (if (v < 10) "0" else "") + v
        return two(rule.fromMin / 60) + ":" + two(rule.fromMin % 60) + "–" +
            two(rule.toMin / 60) + ":" + two(rule.toMin % 60)
    }

    fun describe(rule: Rule): String {
        val sb = StringBuilder()
        sb.append(if (rule.app.isBlank()) "所有应用" else rule.app)
        sb.append(" · ").append(windowText(rule))
        val keys = keywordList(rule.keywords)
        sb.append(if (keys.isEmpty()) " · 任何通知" else " · 含「" + keys.joinToString("/") + "」")
        if (!rule.notify) sb.append(" · 只记不响")
        if (!rule.enabled) sb.append(" · 已暂停")
        if (rule.hits > 0) sb.append(" · 命中 ").append(rule.hits).append(" 次")
        return sb.toString()
    }

    /** 编码规则：一条一行，`\u0001` 分隔字段。 */
    fun encodeRules(list: List<Rule>): String = list.joinToString("\n") { r ->
        listOf(
            r.id.toString(), r.app.replace("\u0001", " "), r.keywords.replace("\u0001", " "),
            r.fromMin.toString(), r.toMin.toString(),
            if (r.notify) "1" else "0", if (r.enabled) "1" else "0", r.hits.toString()
        ).joinToString("\u0001")
    }

    fun decodeRules(raw: String): List<Rule> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Rule>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val f = line.split("\u0001")
            if (f.size < 8) continue
            val id = f[0].toIntOrNull() ?: continue
            out.add(
                Rule(
                    id = id, app = f[1].trim(), keywords = f[2].trim(),
                    fromMin = f[3].toIntOrNull() ?: 0, toMin = f[4].toIntOrNull() ?: 1439,
                    notify = f[5] == "1", enabled = f[6] == "1", hits = f[7].toIntOrNull() ?: 0
                )
            )
        }
        return out.takeLast(MAX_RULES)
    }

    /** 编码日志：`atMs\u0001app\u0001text`。 */
    fun encodeLog(list: List<Hit>): String = list.joinToString("\n") { h ->
        h.atMs.toString() + "\u0001" + h.app.replace("\u0001", " ").replace("\n", " ") + "\u0001" +
            h.text.replace("\u0001", " ").replace("\n", " ").take(MAX_TEXT)
    }

    fun decodeLog(raw: String): List<Hit> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Hit>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val f = line.split("\u0001")
            if (f.size < 3) continue
            val at = f[0].toLongOrNull() ?: continue
            if (f[2].isBlank()) continue
            out.add(Hit(at, f[1].trim(), f[2].trim()))
        }
        return out.takeLast(MAX_LOG)
    }

    /** 追加一条命中（自动去重：同一条通知重复投递时别记两遍）。 */
    fun record(log: List<Hit>, hit: Hit): List<Hit> {
        val text = hit.text.trim().take(MAX_TEXT)
        if (text.isEmpty()) return log
        if (log.lastOrNull()?.let { it.app == hit.app && it.text == text } == true) return log
        return (log + hit.copy(text = text)).takeLast(MAX_LOG)
    }

    /** 值守报告：最近命中的一句话清单。 */
    fun report(log: List<Hit>, nowMs: Long = System.currentTimeMillis()): String {
        if (log.isEmpty()) return "值守期间没记到什么（也可能还没开「通知使用权」）。"
        val sb = StringBuilder("值守记到 ").append(log.size).append(" 条，最近的：\n")
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        for (h in log.takeLast(15).reversed()) {
            sb.append("· ").append(fmt.format(java.util.Date(h.atMs))).append(" ")
            if (h.app.isNotBlank()) sb.append("[").append(h.app).append("] ")
            sb.append(h.text).append("\n")
        }
        if (nowMs - (log.lastOrNull()?.atMs ?: 0L) > 6L * 3600 * 1000) {
            sb.append("（最后一条是好几小时前的了）")
        }
        return sb.toString().trim()
    }
}
