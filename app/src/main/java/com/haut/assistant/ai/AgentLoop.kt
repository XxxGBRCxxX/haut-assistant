package com.haut.assistant.ai

/**
 * **多步任务的循环账本**（纯逻辑，可单测，2026-11-30 第三批）。
 *
 * ## 为什么要有这一层
 * 「查到成绩 → 算出还差多少绩点 → 给你一份补考计划」这种活，一步工具问不完。
 * 原来的实现每轮把上一条工具结果**覆盖**掉（`carry = res.text`），模型第二步就忘了第一步查到了什么；
 * 而带确认的写操作会把循环**直接打断**，用户点了「允许」之后那一步的结果也回不到模型手里。
 *
 * 这一层只回答三件事：还能不能继续、上一步的结果怎么带、步数用完怎么说实话。
 */
object AgentLoop {

    /**
     * 一次提问最多调几步工具（再多就是模型在原地打转，用户也等不起）。
     *
     * 2026-11-30 用户要求「操作一步、决策一步、截图确认」那种长流程（打开微信→找人→发消息，
     * 打开 B 站→挑视频→播放），6 步明显不够，提到 12 步；步数用完仍然如实说没做完。
     */
    const val MAX_ROUNDS = 12

    /** 带给模型的历史工具结果上限（字符）。超了保留**最近**的那部分。 */
    const val CARRY_MAX = 4500

    /**
     * 累积上一步的工具结果。
     *
     * @param prev 之前已经攒下的（可能为空）
     * @param latest 这一步刚拿到的
     * @param max 超过就从**开头**截掉，并写明「较早的已省略」——
     *            模型最需要的是刚刚那一步，而不是第一步。
     */
    fun carryOf(prev: String, latest: String, max: Int = CARRY_MAX): String {
        val add = latest.trim()
        if (add.isEmpty()) return prev.trim()
        val base = prev.trim()
        val merged = if (base.isEmpty()) add else base + "\n---\n" + add
        if (merged.length <= max) return merged
        // 2026-12-02 修：`takeLast(max - 提示语长度)` 在 max 很小时会是负数（IllegalArgumentException）。
        // CARRY_MAX 是 4500 不会踩到，但单测/以后的调用方传小值就炸 —— 夹到 0。
        val keepCount = (max - OMITTED_HINT.length).coerceAtLeast(0)
        val keep = if (keepCount == 0) "" else merged.takeLast(keepCount)
        return OMITTED_HINT + keep
    }

    /** 截断时写在最前面的一句（**不许假装完整**）。 */
    const val OMITTED_HINT = "（较早的工具结果已省略）\n"

    /** 还能不能再走一步。 */
    fun canContinue(round: Int, max: Int = MAX_ROUNDS): Boolean = round < max

    /** 这一步是第几步（给轨迹显示用）。 */
    fun stepHead(round: Int, max: Int = MAX_ROUNDS): String = "第 " + round + "/" + max + " 步"

    /**
     * 步数用完时说的话。
     *
     * 不装「我这就做完」：直接把原因说清，并把已经拿到的结果留给用户。
     */
    fun exhausted(max: Int = MAX_ROUNDS): String =
        "这一步我没做完：连着调了 " + max + " 步工具还没收尾。上面每一步的结果都在轨迹里，" +
            "你可以让我接着做（再说一句「继续」），或者把它拆成两件事分两次问。"

    /** 确认被拒绝时说的话（这条也算一次「结果」，要让模型知道）。 */
    fun rejected(tool: String): String = "用户没有同意这一步（" + tool + "），不要重试，改用别的办法或者直接问用户。"

    /**
     * 等用户点「允许/拒绝」期间要留住的东西。
     *
     * @param question 这一轮用户的问题（续跑时原样再发一遍）
     * @param carry 已经攒下的工具结果
     * @param round 已经走到第几步
     * @param tools 这一轮允不允许调工具（普通模式就是 false）
     */
    data class Continuation(
        val question: String,
        val carry: String,
        val round: Int,
        val tools: Boolean = true
    )
}
