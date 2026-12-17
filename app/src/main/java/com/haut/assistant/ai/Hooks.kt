package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs

/**
 * **生命周期钩子（Hooks）**（2026-12-14，对齐 DSH）。
 *
 * 一条钩子 = 「在某个工具执行前 / 后，做一件事」。这里是纯逻辑，
 * 界面与设置只负责把规则存成几行文字（[KEY]），执行层在 [AgentTools] 里读。
 *
 * ## 规则写法（一行一条，竖线分隔，跟界面上看到的一样）
 * ```
 * before|file.*|block|别删工作区里的东西
 * before|phone.*|note|点之前先告诉我你要点哪
 * after|xxt.*|log|
 * ```
 * - 第一段：`before` / `after`
 * - 第二段：工具名，支持 `*` 通配（`file.*`、`*`）
 * - 第三段：`block`（拦下）/ `note`（给模型加一句）/ `log`（只记一条）
 * - 第四段：文案（`log` 可以留空）
 *
 * ## 约定
 * - **`block` 只对 `before` 有意义**：事后拦已经来不及了，写了也不当拦截用（[isBlocking] 会回 false）。
 * - 认不出的行**整条丢掉**，不当成 `*` 放行（宁可少一条钩子，也不误伤全部工具）。
 * - 同一条工具命中多条时：`block` 取第一条；`note` 全拼上；`log` 全记。
 */
object Hooks {

    /** 偏好键：存这些规则（换行分隔）。 */
    const val KEY = "ai_hooks"

    enum class Phase { BEFORE, AFTER }

    enum class Action { BLOCK, NOTE, LOG }

    /**
     * 一条规则。
     *
     * @param pattern 工具名或通配（`file.*`）
     * @param text 文案（note 是加给模型的，block 是回绝原因）
     */
    data class Rule(val phase: Phase, val pattern: String, val action: Action, val text: String)

    private fun phaseOf(s: String): Phase? = when (s.trim().lowercase()) {
        "before", "前", "执行前" -> Phase.BEFORE
        "after", "后", "执行后" -> Phase.AFTER
        else -> null
    }

    private fun actionOf(s: String): Action? = when (s.trim().lowercase()) {
        "block", "拦", "拦截" -> Action.BLOCK
        "note", "提示", "加一句话" -> Action.NOTE
        "log", "记录" -> Action.LOG
        else -> null
    }

    /** 解析多行规则；坏行丢掉。 */
    fun parseLines(raw: String): List<Rule> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) return@mapNotNull null
            val parts = t.split('|')
            if (parts.size < 3) return@mapNotNull null
            val phase = phaseOf(parts[0]) ?: return@mapNotNull null
            val action = actionOf(parts[2]) ?: return@mapNotNull null
            val pattern = parts[1].trim()
            if (pattern.isEmpty()) return@mapNotNull null
            val text = if (parts.size >= 4) parts.drop(3).joinToString("|").trim() else ""
            Rule(phase, pattern, action, text)
        }.toList()
    }

    /** 规则写回偏好用的文本。 */
    fun encode(rules: List<Rule>): String = rules.joinToString("\n") { r ->
        val p = when (r.phase) { Phase.BEFORE -> "before"; Phase.AFTER -> "after" }
        val a = when (r.action) { Action.BLOCK -> "block"; Action.NOTE -> "note"; Action.LOG -> "log" }
        "$p|${r.pattern}|$a|${r.text}"
    }

    /** 工具名匹配：`*` 后缀通配或全字匹配（`file.*` 只吃 `file.` 打头的）。 */
    fun matches(pattern: String, tool: String): Boolean {
        val p = pattern.trim()
        if (p == "*") return true
        return when {
            p.endsWith("*") -> tool.startsWith(p.dropLast(1))
            else -> p == tool
        }
    }

    fun rulesOf(ctx: Context): List<Rule> = parseLines(Prefs.raw(ctx).getString(KEY, "") ?: "")

    fun setRules(ctx: Context, rules: List<Rule>) {
        Prefs.raw(ctx).edit().putString(KEY, encode(rules)).apply()
    }

    /** 执行前要拦的话，返回那条规则（只看 before + block）。 */
    fun blocking(rules: List<Rule>, tool: String): Rule? =
        rules.firstOrNull { it.phase == Phase.BEFORE && it.action == Action.BLOCK && matches(it.pattern, tool) }

    /** 执行前要加给模型的提示（before + note），多条用换行拼。 */
    fun preNotes(rules: List<Rule>, tool: String): String =
        rules.filter { it.phase == Phase.BEFORE && it.action == Action.NOTE && matches(it.pattern, tool) }
            .map { it.text }.filter { it.isNotBlank() }
            .joinToString("\n")

    /** 执行后要加给模型的提示（after + note）。 */
    fun postNotes(rules: List<Rule>, tool: String): String =
        rules.filter { it.phase == Phase.AFTER && it.action == Action.NOTE && matches(it.pattern, tool) }
            .map { it.text }.filter { it.isNotBlank() }
            .joinToString("\n")

    /** 这一调用要不要记日志（before/after 都算）。 */
    fun wantsLog(rules: List<Rule>, tool: String, phase: Phase): Boolean =
        rules.any { it.phase == phase && it.action == Action.LOG && matches(it.pattern, tool) }

    /** `block` 写在 after 上是没意义的，界面据此给一句提醒。 */
    fun isBlocking(rule: Rule): Boolean = rule.phase == Phase.BEFORE && rule.action == Action.BLOCK && rule.text.isNotBlank()
}
