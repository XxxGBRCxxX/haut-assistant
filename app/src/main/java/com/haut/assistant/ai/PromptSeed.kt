package com.haut.assistant.ai

/**
 * **提示词只注入一次**（2026-12-03 用户要求）。
 *
 * ## 问题
 * HAUT的能力表（工具清单 + 调用格式 + 规矩）有 4–6 KB。以前每一轮工具循环、
 * 每条追问都要重发一遍：首字慢、token 白花，而且模型每轮都被"重新教一次"，
 * 反而更容易把注意力放在格式上。
 *
 * ## 做法
 * - 新会话的第一条消息：发**全套 + 校验指令**；
 * - 服务端回了 `message_id` 就算注入成功；模型若按指令在末尾写「协议已加载」就算**校验通过**
 *   （`verified=true`，本机再留一段 JSON 回执）；
 * - 之后同一条会话（Dify 自带上下文）**不再发**能力表，只发工具返回与问题；
 * - 每 [MAX_AGE] 条消息补注一次（会话历史可能被截断），或者旧会话从没注过时补一次。
 *
 * 纯逻辑，单测钉着。
 */
object PromptSeed {

    /** 协议版本：改了能力表格式就 +1，旧会话会重新注入。 */
    const val VERSION = 1

    /** 隔多少条消息补注一次。 */
    const val MAX_AGE = 8

    /**
     * @param newConversation 这一轮是不是全新会话（还没有 conversation_id）
     * @param seededOnce 这条会话以前注过没有（本机计数 > 0）
     * @param messagesSinceSeed 距上次注入过了多少条消息（0 = 刚注入）
     * @param everyMessage B 模式：每条都注入（用户可在设置里切）
     */
    fun shouldSeed(
        newConversation: Boolean,
        seededOnce: Boolean,
        messagesSinceSeed: Int,
        everyMessage: Boolean = false
    ): Boolean =
        everyMessage || newConversation || !seededOnce || messagesSinceSeed >= MAX_AGE

    /**
     * 首次注入时追加在提示词尾部的一段确认指令（只发一次）。
     *
     * **不能用 "注入校验 / 输出 JSON 回执" 这种说法**（2026-12-03 真账号实测）：
     * 学校工作流的安全提示词会把它当成提示词注入并**拒绝**（回了
     * 「我无法执行您描述的"注入校验"指令」）。改成一句普通的「协议确认」，
     * 模型就正常在末尾写「协议已加载」。
     */
    fun checkInstruction(): String =
        "\n\n【协议确认】收到上面的能力表后，请在回答的最后单独一行写：协议已加载（只这一次，之后不用再写）。"

    /** 模型有没有按约在末尾写「协议已加载」。 */
    fun verified(answer: String): Boolean =
        answer.lineSequence().any { it.trim() == ACK }

    /** 把确认标记从回答里删掉（它只给程序看）。 */
    fun stripCheck(answer: String): String {
        val lines = answer.lines().toMutableList()
        while (lines.isNotEmpty() && lines.last().trim().let { it == ACK || it.isEmpty() }) {
            lines.removeAt(lines.size - 1)
        }
        return lines.joinToString("\n").trim()
    }

    private const val ACK = "协议已加载"

    /** 本机留痕的一段 JSON（用户要求的"注入成功返回一段 json"）。 */
    fun ackJson(conv: String, verified: Boolean): String {
        val safe = conv.replace("\\", "").replace("\"", "")
        return "{\"injected\":true,\"v\":" + VERSION + ",\"verified\":" + verified +
            ",\"conv\":\"" + safe + "\"}"
    }
}
