package com.haut.assistant.core

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * **软件日志**（2026-12-01，用户要求「增加软件日志」）。
 *
 * ## 它和网络日志、崩溃日志的分工
 *
 * | 日志 | 记什么 |
 * |---|---|
 * | 网络日志（[com.haut.assistant.net.NetLog]） | 每一次 HTTP：URL、状态码、耗时、头与正文（已打码） |
 * | **软件日志（本文件）** | App 自己的事件：登录到哪一步了、AI 走了几步、哪个开关被改了、哪次操作失败 |
 * | 崩溃日志（[CrashLog]） | 未捕获异常的栈 |
 *
 * ## 只留最近 500 条
 * 内存里留一份（界面直接读），超过 500 条丢最旧的；同时按天追加到
 * `filesDir/app-YYYYMMDD.txt`，App 被杀也不会丢。卸载时一起删。
 */
object AppLog {

    /** 一条软件日志。 */
    data class Item(val at: Long, val tag: String, val text: String) {
        /** 界面上的一行：`09:14:07  [AI登录] 正在 POST CAS`。 */
        val line: String
            get() = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(at)) +
                "  [" + tag + "] " + text
    }

    /** 本次运行开始的时刻（导出「本次运行」用）。 */
    val sessionStartMs: Long = System.currentTimeMillis()

    private const val MAX = 500
    private val items = CopyOnWriteArrayList<Item>()

    /** 记一条。`tag` 用来分组（AI登录 / AI 对话 / 设置 / 工具 …）。 */
    fun event(tag: String, text: String) {
        items.add(Item(System.currentTimeMillis(), tag, text))
        while (items.size > MAX) items.removeAt(0)
    }

    fun count(): Int = items.size

    fun latest(limit: Int = 200): List<Item> {
        val all = items.toList()
        val from = maxOf(0, all.size - limit)
        return all.subList(from, all.size).reversed()
    }

    fun clear() = items.clear()

    // ── 落盘（按天一个文件，与网络日志同一套规矩） ──

    private fun dir(ctx: Context): File = File(ctx.filesDir, "applogs").apply { mkdirs() }

    /** 按天文件的目录（调试包与「按天保存」共用；2026-12-02 提成公开）。 */
    fun dirOf(ctx: Context): File = dir(ctx)

    private fun todayFile(ctx: Context): File =
        File(dir(ctx), LogFiles.dailyName(LogFiles.Kind.APP))

    /**
     * 把**还没写过**的记录追加到今天的文件。
     *
     * 2026-12-02 修：以前每次调用都把内存里整批再追加一遍 —— 在日志页点三次
     * 「保存软件日志」，同一个文件里就有三份重复。现在按「最后一条的时间戳」增量写。
     *
     * @return 这次写了几条（0 = 没有新的）
     */
    fun flushToDisk(ctx: Context): Int {
        if (items.isEmpty()) return 0
        val todo = items.filter { it.at > lastFlushedAt }
        if (todo.isEmpty()) return 0
        return runCatching {
            val f = todayFile(ctx)
            val isNew = !f.exists()
            f.appendText(buildString {
                if (isNew) {
                    appendLine("HAUT · 软件日志（" + LogFiles.day() + "）")
                    appendLine("说明：App 自己的事件（登录到哪一步、AI 走了几步、开关改动）。")
                    appendLine("=".repeat(60))
                    appendLine()
                }
                for (it in todo) appendLine(it.line)
            }, Charsets.UTF_8)
            lastFlushedAt = todo.last().at
            todo.size
        }.getOrDefault(0)
    }

    /** 已经落盘到哪一条（按时间戳，避免重复追加）。 */
    @Volatile
    private var lastFlushedAt = 0L

    /** 导出成一段文本（分享 / 调试包用）。 */
    fun export(ctx: Context): String = buildString {
        appendLine("HAUT · 软件日志")
        appendLine("共 " + items.size + " 条（内存里最近 500 条）")
        appendLine("=".repeat(60))
        appendLine()
        for (it in items) appendLine(it.line)
    }

    /** 只导「某个时刻之后」的记录（与网络日志同一套筛选口径）。 */
    fun exportSince(sinceMs: Long, label: String): String = buildString {
        val picked = items.filter { it.at >= sinceMs }
        appendLine("HAUT · 软件日志（" + label + "）")
        appendLine("共 " + picked.size + " 条")
        appendLine("=".repeat(60))
        appendLine()
        if (picked.isEmpty()) appendLine("（这个范围内没有记录）")
        else for (it in picked) appendLine(it.line)
    }

    /** 已经落盘的文件：`(文件名, 字节数, 日期)`。 */
    fun savedFiles(ctx: Context): List<Triple<String, Long, String>> {
        val d = dir(ctx)
        if (!d.exists()) return emptyList()
        return (d.listFiles() ?: emptyArray())
            .filter { it.isFile && (it.name.startsWith("applog-") || it.name.startsWith("app-")) }
            .sortedByDescending { it.name }
            .map {
                val day = it.name.removePrefix("applog-").removePrefix("app-").removeSuffix(".txt")
                val pretty = if (day.length == 8) {
                    day.substring(0, 4) + "-" + day.substring(4, 6) + "-" + day.substring(6, 8)
                } else day
                Triple(it.name, it.length(), pretty)
            }
    }
}
