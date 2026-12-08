package com.haut.assistant.core

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * **崩溃记录**（2026-12-01）。
 *
 * ## 为什么要有它
 * 排查现场的「闪退」过去只能靠用户口述，或者 `adb logcat -b crash`（用户手上没有电脑）。
 * 这里装一个 `Thread.setDefaultUncaughtExceptionHandler`，把栈写进
 * `filesDir/crash.txt`，网络日志页的「一键导出调试包」会把它一起打进去
 * （`DebugBundle` 读的就是这个文件）。
 *
 * ## 三条约束
 *
 * 1. **只追加、不覆盖**：一个文件里按时间倒着留最近若干次，看看是不是同一个坑反复崩；
 * 2. **有上限**：超过 [MAX_BYTES] 就把它截成后半段并落一行说明 —— 崩溃循环不会把存储写满；
 * 3. **绝不吞异常**：写完照样交给原来的 handler（系统的崩溃对话框、后续处理都不受影响）。
 */
object CrashLog {

    /** 崩溃文件（调试包与「网络日志」页都读这个）。 */
    fun file(ctx: Context): File = File(ctx.filesDir, "crash.txt")

    /** 最多留多少字节。超了就截半。 */
    private const val MAX_BYTES = 256 * 1024

    /** 每次最多留几条（够看出「是不是同一个坑」就行）。 */
    private const val MAX_ENTRIES = 20

    @Volatile
    private var installed = false

    /**
     * 装一次就够（重复调用直接返回）。在 Application 里调用，越早越好。
     */
    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            // 交给原来的 handler：不改变系统的崩溃行为
            if (previous != null) previous.uncaughtException(thread, error)
            else android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    /**
     * 手动记一条（catch 到但没崩的地方也能留痕）。
     */
    fun note(ctx: Context, what: String, error: Throwable? = null) {
        runCatching {
            val sw = StringWriter()
            if (error != null) PrintWriter(sw).use { error.printStackTrace(it) }
            writeText(ctx, entry("手动记录：" + what, sw.toString()))
        }
    }

    /** 最近一次崩溃的正文；没有就回空串（界面据此说「没有」而不是编一句）。 */
    fun latest(ctx: Context): String = runCatching {
        val f = file(ctx)
        if (!f.isFile) "" else f.readText()
    }.getOrDefault("")

    // ── 按天保存 / 单独导出（2026-12-02 用户要求「崩溃日志也支持保存到今天、导出、分享」）──

    /** 按天保存的目录（`crashlogs/crashlog-20261202.txt`）。 */
    fun dailyDir(ctx: Context): File = File(ctx.filesDir, "crashlogs").apply { mkdirs() }

    /**
     * 把当前 `crash.txt` 的**快照**写进今天的文件（覆盖同一份，不追加）。
     *
     * 为什么覆盖：`crash.txt` 本身就是「最近 20 次、新的在上」，跟着再追加一份只会越滚越大；
     * 用户点「保存到今天」要的是「**今天为止**的样子」。
     *
     * @return 文件名（`crashlog-20261202.txt`）；没内容回 null
     */
    fun saveToday(ctx: Context): String? {
        val text = latest(ctx)
        if (text.isBlank()) return null
        return runCatching {
            val name = LogFiles.dailyName(LogFiles.Kind.CRASH)
            File(dailyDir(ctx), name).writeText(
                "HAUT · 崩溃日志快照（" + LogFiles.day() + "）\n" +
                    "说明：最近 20 次未捕获异常（新的在上）。\n" +
                    "=".repeat(60) + "\n\n" + text,
                Charsets.UTF_8
            )
            name
        }.getOrNull()
    }

    /** 已经保存过的按天文件：`(文件名, 字节数, 日期)`，新的在前。 */
    fun savedFiles(ctx: Context): List<Triple<String, Long, String>> {
        val d = dailyDir(ctx)
        if (!d.exists()) return emptyList()
        return (d.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith("crashlog-") }
            .sortedByDescending { it.name }
            .map {
                val day = it.name.removePrefix("crashlog-").removeSuffix(".txt")
                val pretty = if (day.length == 8) {
                    day.substring(0, 4) + "-" + day.substring(4, 6) + "-" + day.substring(6, 8)
                } else day
                Triple(it.name, it.length(), pretty)
            }
    }

    fun readSaved(ctx: Context, name: String): String? = runCatching {
        val f = File(dailyDir(ctx), File(name).name)
        if (f.isFile) f.readText() else null
    }.getOrNull()

    fun deleteSaved(ctx: Context, name: String): Boolean =
        runCatching { File(dailyDir(ctx), File(name).name).delete() }.getOrDefault(false)

    /** 导出用的一段文本（没有崩溃也要说清「本次运行没崩」，不能回空串让用户以为导坏了）。 */
    fun exportText(ctx: Context): String {
        val t = latest(ctx)
        return if (t.isBlank()) {
            "HAUT · 崩溃日志\n" +
                "本次运行与历史记录里都没有捕获到崩溃。\n" +
                "（生成于 " + LogFiles.day() + "）"
        } else t
    }

    /**
     * **最近一次崩溃的「那一句」**（异常类名 + message）。
     *
     * 2026-12-02 修：日志页过去用 `takeLast(2000)` 显示，结果只看到栈底那一串
     * `at android.os.Looper.loop(...)` —— **真正的原因被截掉了**，用户拿着截图也说不清。
     * 现在把「最近一次」的第一条异常行单独提出来放最上面。
     *
     * 结构是：
     * ```
     * ==== 时间 ====
     * 线程：main
     * 机型：...
     * java.lang.IllegalStateException: 真正的原因   ← 这一行
     *     at ...
     * ```
     */
    fun headline(text: String): String {
        if (text.isBlank()) return ""
        val first = text.substringAfter("==== ", "").let { if (it.isBlank()) text else "==== " + it }
        val lines = first.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        // 跳过「时间 / 线程 / 机型」这三行，取第一条像异常的行
        val body = lines.drop(3)
        return body.firstOrNull { ln ->
            ln.contains("Exception") || ln.contains("Error") || ln.contains(": ") ||
                ln.startsWith("java.") || ln.startsWith("android.")
        } ?: body.firstOrNull().orEmpty()
    }

    fun clear(ctx: Context) {
        runCatching { file(ctx).delete() }
    }

    // ────────────────────────── 内部 ──────────────────────────

    private fun write(ctx: Context, thread: Thread, error: Throwable) {
        val sw = StringWriter()
        PrintWriter(sw).use { error.printStackTrace(it) }
        val head = "线程：" + thread.name + "\n" + "机型：" + Build.MANUFACTURER + " " + Build.MODEL +
            " · Android " + Build.VERSION.RELEASE + "（SDK " + Build.VERSION.SDK_INT + "）"
        writeText(ctx, entry(head, sw.toString()))
    }

    private fun entry(head: String, stack: String): String = buildString {
        appendLine("==== " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()) + " ====")
        appendLine(head)
        appendLine(stack.trim())
        appendLine()
    }

    /** 追加写；超过上限就截半（保留后半段，也就是最近的）。 */
    private fun writeText(ctx: Context, text: String) {
        val f = file(ctx)
        runCatching {
            val old = if (f.isFile) f.readText() else ""
            var merged = text + old // 新的在上
            if (merged.length > MAX_BYTES) {
                merged = merged.take(MAX_BYTES / 2) +
                    "\n（更早的记录已按上限截断，只留最近的部分）\n"
            }
            // 只留最近 MAX_ENTRIES 段
            val parts = merged.split("==== ").filter { it.isNotBlank() }
            val kept = parts.take(MAX_ENTRIES)
            f.writeText(kept.joinToString("") { "==== " + it })
        }
    }
}
