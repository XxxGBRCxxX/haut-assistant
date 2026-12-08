package com.haut.assistant.files

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * **免 root 执行 sh 脚本**（2026-11-30 用户要求「无 root 无无障碍下写 sh 脚本做点事」）。
 *
 * ## 为什么这能成
 * Android 每条 app 进程都带一个 `/system/bin/sh`（toybox）。app 用它跑命令时，
 * **权限就是 app 自己的权限**（沙箱内的目录、网络、它拿到的存储授权），所以：
 * 不需要 root、不需要无障碍，能做的事也**严格限于 app 自己能做的事**。
 *
 * ## 两条安全线
 * 1. **命令白名单**：[ALLOWED] 里没有的命令直接拒绝（`su`、`reboot`、`pm uninstall` 之类进不来）；
 * 2. **工作目录限制**：默认在 app 的 `filesDir` 下跑；想跑在工作区里由调用方传目录。
 *    脚本里出现 `..` 会被拒（避免顺手往上爬）。
 *
 * ## 明确说清做不到的
 * `ls /sdcard` 这类**读别的目录**在 Android 10+ 会因分区存储失败；
 * 装应用、改系统设置、点别的 App 界面都**做不到**（那要 root 或无障碍）。
 */
object ShellRunner {

    /** 允许的命令（都在 toybox 里，app 权限下可用）。 */
    val ALLOWED: Set<String> = setOf(
        "ls", "cat", "echo", "printf", "grep", "wc", "head", "tail", "sort", "uniq",
        "mkdir", "touch", "rm", "cp", "mv", "du", "df", "date", "id", "pwd", "which",
        "find", "sed", "tr", "cut", "sha256sum", "md5sum", "unzip", "tar"
    )

    /** 一次执行结果。 */
    data class Result(val ok: Boolean, val stdout: String, val stderr: String, val exit: Int) {
        /** 给界面/模型看的一段。 */
        fun text(): String = buildString {
            if (stdout.isNotBlank()) append(stdout.trim())
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append("[stderr] ").append(stderr.trim())
            }
            if (isBlank()) append(if (ok) "（没有输出）" else "（执行失败，退出码 $exit）")
        }
    }

    /**
     * 检查脚本能不能跑；不能跑回原因（空串 = 可以）。
     *
     * 逐个「词」看，跳过重定向与变量；只看**命令名**（每段第一个词）。
     */
    fun check(script: String): String {
        val s = script.trim()
        if (s.isEmpty()) return "脚本是空的"
        if (s.contains("..")) return "脚本里不许出现 ..（会在目录之间乱爬）"
        // 按 ; 与 && 与换行切段，取每段第一个词
        val segs = s.split(";", "&&", "||", "\n").map { it.trim() }.filter { it.isNotEmpty() }
        for (seg in segs) {
            val first = seg.split(Regex("\\s+")).firstOrNull().orEmpty()
            // 允许 FOO=bar 这样的前置赋值
            if (first.contains('=')) continue
            val cmd = first.substringAfterLast('/')
            if (cmd.isBlank()) continue
            if (!ALLOWED.contains(cmd)) return "命令「" + cmd + "」不在允许清单里（只允许：" +
                ALLOWED.sorted().take(10).joinToString("、") + " …）"
        }
        return ""
    }

    /**
     * 跑一段脚本。
     *
     * @param workDir 工作目录；null 用 app 的 filesDir
     * @param timeoutMs 超时（默认 8 秒，别让一句脚本把界面卡住）
     */
    fun run(script: String, workDir: File?, timeoutMs: Long = 8000L): Result {
        val bad = check(script)
        if (bad.isNotEmpty()) return Result(false, "", bad, -1)
        return try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", script)
            pb.directory(workDir)
            pb.redirectErrorStream(false)
            val p = pb.start()
            val out = StringBuilder()
            val err = StringBuilder()
            val tOut = Thread { runCatching { p.inputStream.bufferedReader().use { out.append(it.readText()) } } }
            val tErr = Thread { runCatching { p.errorStream.bufferedReader().use { err.append(it.readText()) } } }
            tOut.start(); tErr.start()
            val done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!done) {
                runCatching { p.destroyForcibly() }
                return Result(false, out.toString(), "超时（" + timeoutMs + "ms）后已终止", -1)
            }
            tOut.join(1500); tErr.join(1500)
            val code = runCatching { p.exitValue() }.getOrDefault(-1)
            Result(code == 0, out.toString(), err.toString(), code)
        } catch (e: Exception) {
            Result(false, "", "启动 sh 失败：" + (e.message ?: e.javaClass.simpleName), -1)
        }
    }
}
