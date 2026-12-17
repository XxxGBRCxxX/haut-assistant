package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs

/**
 * **计划模式（Plan Mode）**（2026-12-14，对齐 DSH）。
 *
 * 打开后 AI 只能读、不能改：写文件的工具**根本不进名单**（不是给了再拦），
 * 万一被硬调，[AgentTools][com.haut.assistant.ai.AgentTools] 还会再挡一次并明说原因。
 *
 * 为什么这样设计：模型看到名单里没有写工具，就会老老实实先出方案；
 * 给它在名单里再靠「拦」拒绝，它会反复试同一个工具，把一轮对话耗光。
 *
 * 与 [Approval] 的分工：计划模式管「能不能动手」，审批门管「动手前问不问」。
 * 两个都开时，计划模式先生效（连问都不问，直接回只读）。
 */
object PlanMode {

    /** 偏好键。 */
    const val KEY = "ai_plan_mode"

    /**
     * 进程内的一份影子值。
     *
     * 为什么要它：工具白名单（[AgentSpec.availableTools]）在十几处被调用，
     * 每处都去拿 Context 不现实；这里是唯一真相源的一份只读缓存，
     * 由 [on] / [set] 负责刷新。
     */
    @Volatile
    private var cached = false

    /** 不拿 Context 也能问的那一份（给白名单用）。 */
    fun cached(): Boolean = cached

    fun on(ctx: Context): Boolean {
        val v = Prefs.raw(ctx).getBoolean(KEY, false)
        cached = v
        return v
    }

    fun set(ctx: Context, on: Boolean) {
        Prefs.raw(ctx).edit().putBoolean(KEY, on).apply()
        cached = on
    }

    /** 计划模式下这个工具能不能用：只读的可以。 */
    fun allows(effect: AgentSpec.Effect): Boolean = effect == AgentSpec.Effect.READ

    /** 写进提示词的那段（只在打开时加，关着一字不改）。 */
    fun suffix(on: Boolean): String =
        if (!on) "" else "\n\n【计划模式】现在只读：不要写文件、不要改设置、不要点真机。" +
            "先给出打算怎么做（步骤、要改哪些文件、风险），等我批准后再动手。"

    /** 被挡下来时回给模型的原话。 */
    fun refusal(tool: String): String =
        "现在是计划模式，只读，不能执行 $tool。先把方案说清楚，我批准后再做。"
}
