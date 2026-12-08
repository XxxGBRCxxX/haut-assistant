package com.haut.assistant.ai

/**
 * **上下文预算与压缩**（2026-12-02，A1/A2）。
 *
 * 工大 AI 接的是**本地部署的 DeepSeek**，不算钱，但**照样有窗口上限**：
 * 超了不是「多花钱」，而是报错或把开头悄悄截掉。所以这里做两件事：
 *
 * 1. [budget]：按 prompt + 已累积工具结果估算占用，给出百分比与是否该压；
 * 2. [compress]：把累积结果压成「关键行 + 最近一段」——**保留结论、错误、写过的文件名，
 *    丢掉重复的节点与寒暄**。压缩是规则式的（不调用模型），所以可单测、也不会再多一轮延迟。
 *
 * 纯逻辑，零 android 依赖。
 */
object ContextPlan {

    /** 本地模型的窗口（字符）。默认给一个保守值，设置里可改。 */
    const val DEFAULT_MAX_CHARS = 48_000

    /** 用到这个比例就该压了。 */
    const val COMPRESS_AT = 70

    data class Budget(val maxChars: Int, val usedChars: Int) {
        val percent: Int get() = if (maxChars <= 0) 0 else (usedChars * 100 / maxChars).coerceIn(0, 999)
        val shouldCompress: Boolean get() = percent >= COMPRESS_AT
        /** 一句话：`上下文 38%（18k / 48k 字）`。 */
        fun text(): String = "上下文 " + percent + "%（" + (usedChars / 1000) + "k / " + (maxChars / 1000) + "k 字）"
    }

    fun budget(promptChars: Int, carryChars: Int, maxChars: Int = DEFAULT_MAX_CHARS): Budget {
        val max = if (maxChars <= 0) DEFAULT_MAX_CHARS else maxChars
        return Budget(max, (promptChars.coerceAtLeast(0) + carryChars.coerceAtLeast(0)).coerceAtLeast(0))
    }

    /** 这些行是「值得留」的：结论、失败、写过的文件、用户选择。 */
    private val KEEP_WORDS = listOf(
        "结论", "结果", "失败", "错误", "报错", "已保存", "已写入", "已删除", "已移动", "已复制",
        "用户选择", "用户取消", "计划", "不能", "没有", "缺少", "需要登录", "签到", "提交", "保存到"
    )

    fun keyLine(line: String): Boolean {
        val t = line.trim()
        if (t.length < 4) return false
        return KEEP_WORDS.any { t.contains(it) }
    }

    /**
     * 压缩一段累积结果。
     *
     * 结构：`（较早结果摘要）` + 关键行（去重，最多 [MAX_KEY_LINES] 条） + 末尾 [tailChars] 字原文。
     * **不删「最近这一段」**：模型最需要的永远是刚刚发生了什么。
     */
    fun compress(text: String, maxChars: Int = DEFAULT_MAX_CHARS / 3, tailChars: Int = 1200): String {
        val src = text.trim()
        if (src.length <= maxChars) return src
        val tail = src.takeLast(tailChars.coerceAtMost(maxChars / 2).coerceAtLeast(200))
        val head = src.dropLast(tail.length)
        val keys = LinkedHashSet<String>()
        for (line in head.split("\n")) {
            if (!keyLine(line)) continue
            val one = line.trim().take(160)
            if (one.isNotEmpty()) keys.add(one)
            if (keys.size >= MAX_KEY_LINES) break
        }
        val sb = StringBuilder("（较早的工具结果已压缩，保留关键行与最近一段）\n")
        for (k in keys) sb.append("· ").append(k).append("\n")
        sb.append("--- 最近 ---\n").append(tail)
        return if (sb.length <= maxChars) sb.toString() else sb.toString().take(maxChars)
    }

    /** 关键行最多留几条。 */
    const val MAX_KEY_LINES = 12
}
