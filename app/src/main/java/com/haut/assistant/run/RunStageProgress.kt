package com.haut.assistant.run

/**
 * 单次刷跑的进度（**纯逻辑**，可单测）——2026-11-19 用户要求：
 *
 * > 单次刷取时显示单次刷取进度（文字说明 + UI + 进度条）
 *
 * ## 进度从哪来
 * `RunScreen` 里 `stageText` 本来就有文字（`SdApi` 每步 `onStage` 回调），形如：
 * ```
 * 正在上传轨迹点 120/338（第 30 秒处）
 * 正在上传步数分段…
 * 正在完赛结算…
 * ```
 * 所以**不新增回调**，直接从文字里**解析出 `已完成/总数`**。
 *
 * ## 解析不出来时回 null
 * 「正在完赛结算…」这种没有数字的阶段，回 null —— 界面上就不画进度条，
 * 而不是拿 0% 或 100% 假装。**进度条撒谎比没有进度条更糟**。
 */
object RunStageProgress {

    /** `a/b` 的形状（`120/338`、`15/40`）。 */
    private val RATIO = Regex("""(\d{1,6})\s*/\s*(\d{1,6})""")

    /**
     * 从阶段文字里取进度（0f..1f）；取不到回 null。
     *
     * 只认**第一个** `a/b`，且要求 `b > 0`、`a <= b`（`338/120` 这种写反的不认）。
     */
    fun fractionOf(text: String): Float? {
        if (text.isBlank()) return null
        val m = RATIO.find(text) ?: return null
        val done = m.groupValues[1].toIntOrNull() ?: return null
        val total = m.groupValues[2].toIntOrNull() ?: return null
        if (total <= 0 || done < 0 || done > total) return null
        return (done.toFloat() / total).coerceIn(0f, 1f)
    }

    /**
     * 把数字剥掉后的阶段名，给进度条旁边那行小字用。
     *
     * `正在上传轨迹点 120/338（第 30 秒处）` → `正在上传轨迹点`
     */
    fun labelOf(text: String): String {
        if (text.isBlank()) return ""
        var s = text
        RATIO.findAll(s).forEach { s = s.replace(it.value, "") }
        // 去掉括号里剩下的「第 N 秒处」这类尾巴
        s = s.replace(Regex("""[（(]\s*第\s*\d+\s*秒处\s*[）)]"""), "")
        s = s.replace(Regex("""\s{2,}"""), " ")
        return s.trim()
    }

    /**
     * 完整的进度说明：`正在上传轨迹点 120/338（36%）`。
     *
     * 没有比例时原样返回文字 —— 不硬塞一个 0%。
     */
    fun describe(text: String): String {
        val f = fractionOf(text) ?: return text.trim()
        return labelOf(text) + "（" + Math.round(f * 100) + "%）"
    }
}
