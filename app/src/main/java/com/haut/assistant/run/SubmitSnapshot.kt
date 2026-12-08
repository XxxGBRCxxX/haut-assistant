package com.haut.assistant.run

/**
 * 提交快照：把这一次提交**每一步真实发出的请求体**攒起来，失败时可落盘回放。
 *
 * ## 为什么要它（2026-10-28）
 * 用户要求「用日志的请求模拟一次，找出问题」。但网络日志页只显示最近若干条，
 * 而且 pois 那种几百点的大包根本翻不动、也复制不出来 —— 没有完整快照就没法在电脑上逐字节重放。
 *
 * 这里只做两件事：
 * 1. 记录每个阶段（pois 首批/末批、steps、pace、stride、passPoint、finish）的 **body 原文**；
 * 2. 统计信息（点数、批数、耗时），以及 `finish` 的原始 JSON —— 那是排查的关键。
 *
 * 纯逻辑、可单测：不碰文件、不碰网络，落盘由界面层决定。
 */
class SubmitSnapshot {

    /** 一条记录：阶段名 + 该阶段第一条请求体的原文（大包只留第一条，避免几百 KB）。 */
    data class Step(val name: String, val body: String)

    private val steps = ArrayList<Step>()

    fun add(name: String, body: String) {
        // 同一个阶段只留第一条（pois 会分成十几批，全存下来没意义）
        if (steps.any { it.name == name }) return
        steps.add(Step(name, body.take(MAX_BODY_CHARS)))
    }

    fun steps(): List<Step> = steps.toList()

    fun isEmpty(): Boolean = steps.isEmpty()

    /** 生成可以直接发给人看的文本（也是回放脚本读的格式）。 */
    fun render(code: String, note: String = ""): String {
        val sb = StringBuilder()
        sb.append("runRecordCode=").append(code).append('\n')
        if (note.isNotBlank()) sb.append("note=").append(note).append('\n')
        sb.append("steps=").append(steps.size).append('\n')
        for (s in steps) {
            sb.append("\n--- ").append(s.name).append(" ---\n")
            sb.append(s.body).append('\n')
        }
        return sb.toString()
    }

    companion object {
        /** 单条 body 最多留多少字符（pois 首批 100 点约 12KB，留 24KB 够看） */
        const val MAX_BODY_CHARS = 24_000

        /** 快照文件名（落在应用私有 filesDir 下） */
        const val FILE_NAME = "submit-snapshot.txt"
    }
}
