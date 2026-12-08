package com.haut.assistant.ai

/**
 * **按「轮」折叠历史**（2026-12-02，F4）。
 *
 * 长会话里往上翻很费劲，而人回头看通常只想看最近几轮。这里只做一件事：
 * 给定消息列表（`who` 序列）与保留轮数，算出**从那一条开始显示**。
 *
 * 轮 = 一条「你」。所以「保留最近 2 轮」= 从倒数第二个「你」开始显示。
 * 不够 2 轮就全显示。纯逻辑，零 android 依赖。
 */
object TurnFold {

    /** 保留最近 [keep] 轮时，第一条要显示的消息下标（0 = 全显示）。 */
    fun cutIndex(whoList: List<String>, keep: Int = 2): Int {
        if (keep <= 0) return whoList.size
        val asks = ArrayList<Int>()
        for ((i, w) in whoList.withIndex()) if (w == "你") asks.add(i)
        if (asks.size <= keep) return 0
        return asks[asks.size - keep]
    }

    /** 折叠后要显示的那些（保持原顺序）。 */
    fun visible(whoList: List<String>, keep: Int = 2): IntRange? {
        val cut = cutIndex(whoList, keep)
        if (cut <= 0) return null
        return cut until whoList.size
    }
}
