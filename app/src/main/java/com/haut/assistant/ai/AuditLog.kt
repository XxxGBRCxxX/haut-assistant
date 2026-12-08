package com.haut.assistant.ai

/**
 * **操作审计日志**（2026-12-01 用户要求「操作审计日志页」）。
 *
 * 记什么：每一次**写操作**（工具名、参数摘要、结果、耗时、时间）。
 * 不记什么：凭据、cookie、页面文字内容 —— 审计日志本身不该成为泄密面。
 *
 * 存储：偏好里一行一条（`epochMs\u0001ok\u0001tool\u0001args\u0001result`），只留最近 [MAX] 条。
 * 纯逻辑（编解码/脱敏/筛选），文件与界面各自调它。
 */
object AuditLog {

    data class Entry(
        val at: Long,
        val ok: Boolean,
        val tool: String,
        val args: String,
        val result: String
    )

    const val MAX = 200

    /** 敏感参数名（值要打码）。 */
    private val SECRET_KEYS = listOf("password", "pwd", "token", "cookie", "sid", "secret", "key")

    /** 参数摘要：只留前 160 字，敏感键的值打码。 */
    fun summarizeArgs(json: String): String {
        if (json.isBlank()) return ""
        var s = json
        for (k in SECRET_KEYS) {
            s = Regex("(\"" + k + "\"\\s*:\\s*\")[^\"]*(\")", RegexOption.IGNORE_CASE)
                .replace(s) { m -> m.groupValues[1] + "***" + m.groupValues[2] }
        }
        return s.replace(Regex("\\s+"), " ").take(160)
    }

    /** 一条统计。 */
    data class Stat(val tool: String, val count: Int, val fail: Int)

    /**
     * **按工具聚合**（2026-12-02 E3）：次数与失败数，多的在前。
     *
     * 界面只用它显示「哪个工具最常失败」，不做图表（审计页是排查用的，不是仪表盘）。
     */
    fun stats(list: List<Entry>, top: Int = 8): List<Stat> {
        val map = LinkedHashMap<String, IntArray>()
        for (e in list) {
            val a = map.getOrPut(e.tool) { IntArray(2) }
            a[0]++
            if (!e.ok) a[1]++
        }
        return map.entries.map { Stat(it.key, it.value[0], it.value[1]) }
            .sortedWith(compareByDescending<Stat> { it.fail }.thenByDescending { it.count })
            .take(top)
    }

    /** **CSV 导出**（2026-12-02 H7）：时间 / 成功 / 工具 / 参数 / 结果。 */
    fun csv(list: List<Entry>): String {
        val sb = StringBuilder("时间,成功,工具,参数,结果\n")
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
        for (e in list) {
            sb.append(fmt.format(java.util.Date(e.at))).append(',')
                .append(if (e.ok) "1" else "0").append(',')
                .append(csvCell(e.tool)).append(',')
                .append(csvCell(e.args)).append(',')
                .append(csvCell(e.result)).append('\n')
        }
        return sb.toString()
    }

    /** CSV 单元格：引号转义、换行变空格。 */
    private fun csvCell(v: String): String {
        val t = v.replace("\n", " ").replace("\r", " ")
        return "\"" + t.replace("\"", "\"\"") + "\""
    }

    fun encode(list: List<Entry>): String = list.takeLast(MAX).joinToString("\n") { e ->
        listOf(
            e.at.toString(), if (e.ok) "1" else "0", e.tool.replace("\u0001", " "),
            e.args.replace("\u0001", " ").replace("\n", " "),
            e.result.replace("\u0001", " ").replace("\n", " ")
        ).joinToString("\u0001")
    }

    fun decode(raw: String): List<Entry> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Entry>()
        for (line in raw.split("\n")) {
            val f = line.split("\u0001")
            if (f.size < 5) continue
            val at = f[0].toLongOrNull() ?: continue
            out.add(Entry(at, f[1] == "1", f[2], f[3], f[4]))
        }
        return out
    }

    fun add(list: List<Entry>, e: Entry): List<Entry> = (list + e).takeLast(MAX)

    /** 一行给人看：`20:31  ✓ file.move  移动了 12 个文件`。 */
    fun line(e: Entry): String {
        val t = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(e.at))
        return t + "  " + (if (e.ok) "✓" else "✗") + " " + e.tool + "  " + e.result.replace("\n", " ").take(80)
    }

    /** 只看失败 / 只看某个工具。 */
    fun filter(list: List<Entry>, onlyFailed: Boolean = false, tool: String = ""): List<Entry> =
        list.filter { (!onlyFailed || !it.ok) && (tool.isBlank() || it.tool.contains(tool, true)) }
            .reversed()
}
