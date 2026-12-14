package com.haut.assistant.ai

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * **Python 代码工具的执行**（2026-12-03，用户要求「新建工具支持直接写 Python 代码」）。
 *
 * ## 为什么不去塞一个解释器
 * Android 系统**不自带** Python；把 CPython 打进 APK（Chaquopy / Pyodide）要加十几兆到几十兆，
 * 还要为四个 ABI 各带一份 .so —— 这个应用是给同学装在自己手机上用的，不值得。
 * 所以这里的做法是：**代码原样存下来、写到应用私有目录，找到解释器就跑**。
 *
 * ## 找不到解释器时说什么
 * 如实说三句：这台手机没有 Python 解释器 / 代码已经存到哪个文件 / 现在能用的两条替代路
 * （提示词工具、或者 `shell.run`）。**不许**回「执行成功」这种假话，
 * 也不许把 `python3: not found` 当结果糊过去。
 *
 * ## 参数怎么传
 * 环境变量 `HAUT_ARGS` = 一个 JSON 对象（工具调用给的参数），Python 里 `json.loads(os.environ["HAUT_ARGS"])`。
 * 这样不用拼命令行，中文、空格、引号都不会出事。
 */
object PyTool {

    /**
     * 常见位置（termux 用户装过 python 的话在第三个）。
     *
     * termux 的 python 在**它自己的包目录**里，那个路径跟我们自己的 Context 无关，
     * 没法用 `filesDir` 之类算出来，只能写死（lint SdCardPath 就地豁免）。
     */
    @SuppressLint("SdCardPath")
    private val CANDIDATES = listOf(
        "/system/bin/python3",
        "/system/bin/python",
        "/data/data/com.termux/files/usr/bin/python3",
        "/data/data/com.termux/files/usr/bin/python"
    )

    /** 找到的第一个可执行解释器；没有就 null（不猜、不谎报）。 */
    fun interpreter(): String? = CANDIDATES.firstOrNull { p ->
        runCatching { File(p).canExecute() }.getOrDefault(false)
    }

    /** 代码文件的落点（先把名字洗干净，别让它带 `../`）。 */
    fun fileFor(ctx: Context, toolName: String): File {
        val dir = File(ctx.filesDir, "py").apply { mkdirs() }
        val safe = toolName.removePrefix("my.")
            .map { if (it.isLetterOrDigit() || it == '_' || it == '-') it else '_' }
            .joinToString("").ifBlank { "tool" }
        return File(dir, safe + ".py")
    }

    fun run(
        ctx: Context,
        toolName: String,
        code: String,
        args: Map<String, String>
    ): AgentTools.Result {
        val f = fileFor(ctx, toolName)
        val body = buildString {
            append("# 由HAUT生成：参数在环境变量 HAUT_ARGS（JSON）里\n")
            append("import os, json\n")
            append("ARGS = json.loads(os.environ.get('HAUT_ARGS') or '{}')\n")
            append(code)
            append("\n")
        }
        val wrote = runCatching { f.writeText(body) }.isSuccess
        // 给代码工具准备的 `haut.py`（2026-12-03 用户要求「Python 库」）：
        // 脚本所在目录会自动进 sys.path，所以 `from haut import arg, say` 就能用。
        runCatching { File(f.parentFile, "haut.py").writeText(PyLib.PRELUDE) }
        if (!wrote) return AgentTools.Result(false, "代码写不进应用目录（" + f.absolutePath + "）")
        val exe = interpreter()
        if (exe == null) {
            return AgentTools.Result(
                false,
                "这台手机没有 Python 解释器（Android 不自带），代码没跑。\n" +
                    "代码已经存到：" + f.absolutePath + "\n" +
                    "能用的两条路：①改成「提示词」工具（不碰系统）；②用 shell.run 跑 sh 能做的事。\n" +
                    "（装了 Termux 并且 `pkg install python` 之后，这里会自动找到它。）"
            )
        }
        return runCatching {
            val pb = ProcessBuilder(exe, f.absolutePath)
            pb.directory(File(ctx.filesDir, "py"))
            val jo = JSONObject()
            for ((k, v) in args) jo.put(k, v)
            pb.environment()["HAUT_ARGS"] = jo.toString()
            pb.environment()["HAUT_HOME"] = ctx.filesDir.absolutePath
            pb.redirectErrorStream(true)
            val p = pb.start()
            val out = StringBuilder()
            val t = Thread { runCatching { p.inputStream.bufferedReader().use { out.append(it.readText()) } } }
            t.start()
            val done = p.waitFor(20, TimeUnit.SECONDS)
            if (!done) {
                runCatching { p.destroyForcibly() }
                return@runCatching AgentTools.Result(false, "Python 跑超时（20 秒）已终止。输出：\n" + out.take(800))
            }
            t.join(1200)
            val code2 = runCatching { p.exitValue() }.getOrDefault(-1)
            val text = out.toString().trim().ifBlank { "（没有输出）" }
            AgentTools.Result(code2 == 0, "Python 退出码 " + code2 + "\n" + text.take(2000))
        }.getOrElse { AgentTools.Result(false, "启动 Python 失败：" + (it.message ?: it.javaClass.simpleName)) }
    }
}
