package com.haut.assistant.ai

/**
 * **流式增量的合并器**（2026-12-01 用户反馈：回答「一卡一卡、半天出来一段」）。
 *
 * ## 为什么需要它
 * Dify 的 SSE 常常一次只吐几个字（一条 `data:` 一个 delta）。原来是**每来一个 delta 就往
 * Compose 状态里加一次字符串**，而且是在 OkHttp 的读线程上写的：
 * - 每秒几十次状态写 → 每秒几十次重组；
 * - 每次重组还会把「自动滚到底部」的动画重启一遍 → 看起来就是一顿一顿。
 *
 * 现在把增量先攒在缓冲里，**最多每 [intervalMs] 毫秒（或攒够 [minChars] 字）放一次**，
 * 界面按这个节奏更新 —— 视觉上仍是"一个字一个字冒出来"，但重组次数降了一个数量级。
 *
 * ## 纯逻辑
 * 不碰 Android、不碰协程：`push()` 只回答「现在要不要吐一段给界面、吐什么」，好写单测。
 */
class StreamSink(
    private val intervalMs: Long = 60,
    private val minChars: Int = 12
) {
    private val buf = StringBuilder()
    private var lastEmit = 0L

    /** 已经吐给界面的全部文本（不含还没攒够的部分）。 */
    private var emitted = StringBuilder()

    /** 收到一段增量；返回「现在可以拿去显示」的全文，或 null（还在攒）。 */
    @Synchronized
    fun push(delta: String, nowMs: Long): String? {
        if (delta.isEmpty()) return null
        buf.append(delta)
        val due = nowMs - lastEmit >= intervalMs || buf.length >= minChars
        if (!due) return null
        emitted.append(buf)
        buf.setLength(0)
        lastEmit = nowMs
        return emitted.toString()
    }

    /** 收尾：把缓冲里剩下的也吐出来（可能回 null，表示没有新内容）。 */
    @Synchronized
    fun finish(): String {
        if (buf.isNotEmpty()) {
            emitted.append(buf)
            buf.setLength(0)
        }
        return emitted.toString()
    }

    /** 当前完整文本（含未吐部分）—— 给「一轮结束时把答案落库」用。 */
    @Synchronized
    fun fullText(): String = emitted.toString() + buf.toString()

    @Synchronized
    fun reset() {
        buf.setLength(0)
        emitted.setLength(0)
        lastEmit = 0L
    }
}
