package com.haut.assistant.ai

/**
 * **读屏播报文案**（2026-12-02，F7）。
 *
 * TalkBack 在对话页最容易犯两个毛病：
 * 1. 把「执行步骤」里的十几行节点逐个念一遍 —— 那些是内部噪音，用户要的是答案；
 * 2. 念一大段时不告诉用户「这是谁说的、大概多长」。
 *
 * 这里统一给两样东西：
 * - `bubble(...)`：整条气泡一句话（谁说的 + 正文前 N 字 + 有多少步）；
 * - `steps(...)`：展开时把步骤压成**一段**（用分号连），而不是逐条抢读。
 *
 * 纯逻辑，单测钉着截断与步骤合并。
 */
object A11yText {

    /** 气泡正文最多念多少字（再多就「后面还有」）。 */
    const val MAX_BODY = 240

    fun bubble(who: String, text: String, stepCount: Int = 0): String {
        val prefix = if (who == "你") "我说：" else if (who == "AI") "AI 回答：" else who + "："
        val body = text.trim().replace("\n", " ")
        val cut = if (body.length <= MAX_BODY) body else body.take(MAX_BODY) + "，后面还有"
        val tail = if (stepCount > 0) "。共 " + stepCount + " 步执行步骤，可在下方展开" else ""
        return prefix + cut + tail
    }

    /** 展开步骤时的一段话（最多 [MAX_STEPS] 条，免得一次念五分钟）。 */
    fun steps(lines: List<String>): String {
        if (lines.isEmpty()) return "没有执行步骤"
        val head = lines.take(MAX_STEPS).joinToString("；") { it.trim().replace("\n", " ") }
        val more = if (lines.size > MAX_STEPS) "；还有 " + (lines.size - MAX_STEPS) + " 条" else ""
        return "执行步骤：" + head + more
    }

    const val MAX_STEPS = 8
}
