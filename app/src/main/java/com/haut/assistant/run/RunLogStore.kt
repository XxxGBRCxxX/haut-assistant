package com.haut.assistant.run

import android.content.Context
import java.io.File

/**
 * 跑步日志的落盘（2026-11-19）。
 *
 * `filesDir/run_log.jsonl`，**一行一条**：
 * - 追加写（`appendText`）不会重写整个文件 —— 一学期几百条也不怕；
 * - 读的时候坏行跳过（`RunLog.parseAll` 自己会滤）；
 * - **上限 2000 行**：超过就整份重写、只留最近的（避免无限长）。
 */
object RunLogStore {

    const val FILE_NAME = "run_log.jsonl"

    /** 最多留多少条（一学期一天两次也就 300 条上下，2000 足够）。 */
    private const val MAX_ENTRIES = 2000

    private fun fileOf(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    /** 读全部（新的在前）。文件不存在或全坏就回空表。 */
    fun all(ctx: Context): List<RunLog.Entry> {
        val f = fileOf(ctx)
        if (!f.isFile) return emptyList()
        val text = runCatching { f.readText() }.getOrDefault("")
        return RunLog.parseAll(text).sortedByDescending { it.atMs }
    }

    /** 追加一条。写失败**不抛**（日志不值得让跑步失败）。 */
    fun append(ctx: Context, e: RunLog.Entry) {
        runCatching {
            val f = fileOf(ctx)
            f.appendText(RunLog.encode(e) + "\n")
            // 超长就重写（保留最近的 MAX_ENTRIES 条）
            if (f.length() > 400_000L) {
                val keep = all(ctx).take(MAX_ENTRIES).sortedBy { it.atMs }
                f.writeText(keep.joinToString("") { RunLog.encode(it) + "\n" })
            }
        }
    }

    /** 清空（给「想重来」用）。 */
    fun clear(ctx: Context) {
        runCatching { fileOf(ctx).delete() }
    }
}
