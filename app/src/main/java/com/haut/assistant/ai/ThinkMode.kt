package com.haut.assistant.ai

/**
 * **极速模式**（2026-12-02 用户要求「缩短思考时间，或直接用上游自带的思考」）。
 *
 * 做法不是"不思考"，而是：
 * 1. 让上游**少写推理过程**（它自己的 thinking 照旧走 Dify 的 agent_thought，我们不额外加戏）；
 * 2. 工具能一次做完就一次做完；
 * 3. 极速模式下不解析「执行计划」卡片（那要多一次文本扫描，收益低）。
 *
 * 纯逻辑，单测钉着文案与轮数上限。
 */
object ThinkMode {

    /** 极速模式的提示词尾巴；普通模式为空串（提示词一个字不变）。 */
    fun suffix(fast: Boolean): String =
        if (!fast) "" else "\n\n【极速模式】先给结论和下一步动作，不写长篇推理；" +
            "能一次调用完成的工具就一次做完；拿不准时直接问一句，不要反复自证。"

    /** 极速模式允许的步数上限（比常规少，避免长任务磨时间）。 */
    fun maxRounds(fast: Boolean): Int = if (fast) 8 else AgentLoop.MAX_ROUNDS

    /** 极速模式下是否跳过计划卡解析。 */
    fun skipPlanCard(fast: Boolean): Boolean = fast
}
