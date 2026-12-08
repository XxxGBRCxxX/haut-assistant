package com.haut.assistant.net

import android.content.Context
import android.os.Build
import com.haut.assistant.BuildConfig
import com.haut.assistant.data.prefs.Prefs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * **一键调试包**（2026-12-01 用户要求）。
 *
 * ## 为什么要有它
 * 排查「登录不上 / 发不出去」这类问题，需要的东西散在好几处：网络日志、两张票、
 * 崩溃记录、版本与机型、还有几项关键偏好。过去是让用户一条条截图，
 * 现在一次打成 zip，导出到「下载」或者直接分享。
 *
 * ## 里面有什么
 *
 * | 文件 | 内容 |
 * |---|---|
 * | `版本与机型.txt` | 版本名/版本码、机型、Android 版本、关键偏好快照 |
 * | `网络日志.txt` | [NetLog.export] 的全文（token / 密码 / 手机号已打码） |
 * | `票.txt` | 工大 AI 的 Console 票与 Web 票（**原样**，见下面的警告） |
 * | `崩溃.txt` | 最近一次崩溃（没有就写「本次运行没有捕获到崩溃」） |
 * | `AI 请求.txt` | 只挑 `via = 工大AI` 的那几条，单独一份便于对着看 |
 * | `按天日志/` | [NetLog.savedFiles] 里已经落盘的那几份 |
 *
 * ## ⚠️ 票是原文
 * 用户明确要求包里带 token。这让包**不能随便发给别人** —— 票还有效时等于把账号借出去。
 * 所以文件名与分享文案里都直说这件事，不做静默处理。
 */
object DebugBundle {

    /** 打好的包放在这里（FileProvider 只借出 `files/exports/`）。 */
    fun dir(ctx: Context): File =
        File(ctx.filesDir, "exports").apply { mkdirs() }

    /**
     * 打一个调试包，成功回文件、失败回 null（调用方据此提示，不假装成功）。
     */
    fun build(ctx: Context): File? = runCatching {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date())
        val out = File(dir(ctx), "debug-$stamp.zip")
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            // **清单**（2026-12-02）：先攒条目，最后写一份「包里有什么、各多少字节」，
            // 用户拿到 zip 不用逐个点开猜。
            val manifest = ArrayList<Pair<String, Int>>()
            fun mark(name: String, size: Int) {
                manifest.add(name to size)
            }

            fun put(name: String, text: String) {
                val bytes = text.toByteArray(Charsets.UTF_8)
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
                mark(name, bytes.size)
            }

            fun putFile(entry: String, src: File) {
                if (!src.isFile) return
                runCatching {
                    zip.putNextEntry(ZipEntry(entry))
                    val bytes = src.readBytes()
                    zip.write(bytes)
                    zip.closeEntry()
                    mark(entry, bytes.size)
                }
            }

            put("版本与机型.txt", deviceInfo(ctx))
            put("网络日志.txt", NetLog.export())
            put("票.txt", tokens(ctx))
            put("崩溃日志.txt", com.haut.assistant.core.CrashLog.exportText(ctx))
            put("AI 请求.txt", aiOnly())
            // 软件日志（2026-12-01）：App 自己的事件，排查「卡在哪一步」比网络日志直观
            put("软件日志.txt", com.haut.assistant.core.AppLog.export(ctx))

            // 已经按天落盘的日志一起带上（网络 / 软件 / 崩溃三类都收，2026-12-02）
            for ((name, _, _) in NetLog.savedFiles(ctx)) {
                putFile("按天日志/网络/" + name, File(NetLog.logDir(ctx), name))
            }
            for ((name, _, _) in com.haut.assistant.core.AppLog.savedFiles(ctx)) {
                putFile("按天日志/软件/" + name, File(com.haut.assistant.core.AppLog.dirOf(ctx), name))
            }
            for ((name, _, _) in com.haut.assistant.core.CrashLog.savedFiles(ctx)) {
                putFile("按天日志/崩溃/" + name, File(com.haut.assistant.core.CrashLog.dailyDir(ctx), name))
            }

            // 清单最后写（这时才知道每个文件多大）
            put("清单.txt", manifestText(manifest))
            put("说明.txt", readme())
        }
        out
    }.getOrNull()

    /** 清单正文：文件名 + 字节数 + 合计。 */
    private fun manifestText(entries: List<Pair<String, Int>>): String = buildString {
        appendLine("HAUT · 调试包清单")
        appendLine("生成时间：" + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()))
        appendLine("文件数：" + entries.size + "，合计 " + entries.sumOf { it.second } + " 字节")
        appendLine("=".repeat(60))
        var cur = ""
        for ((name, size) in entries.sortedBy { it.first }) {
            val group = name.substringBefore('/', "")
            if (group != cur && name.contains('/')) {
                cur = group
                appendLine()
                appendLine("[" + group + "]")
            }
            appendLine(name.padEnd(38) + " " + size + " 字节")
        }
    }

    private fun readme(): String = """
        HAUT · 调试包
        生成时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())}

        里面有什么：
        - 版本与机型.txt   版本号、机型、系统版本、几项关键偏好
        - 网络日志.txt     最近的请求（token / 密码 / 手机号已打码）
        - 票.txt           工大 AI 的 Console 票与 Web 票（原文）
        - 崩溃日志.txt     未捕获异常（没有就写「本次没有捕获到崩溃」）
        - 软件日志.txt     App 自己的事件（登录到哪一步、AI 走了几步）
        - AI 请求.txt      只挑工大 AI 的请求
        - 按天日志/网络/   每天一份的网络日志
        - 按天日志/软件/   每天一份的软件日志
        - 按天日志/崩溃/   每天一份的崩溃快照
        - 清单.txt         包里每个文件的名字与字节数

        ⚠️ 「票.txt」里的票是原文：票还有效时，拿到这个包的人可以直接用你的账号。
           发给别人之前先想一下；只想给别人看请求的话，发「网络日志.txt」就够了。
    """.trimIndent()

    private fun deviceInfo(ctx: Context): String = buildString {
        appendLine("版本：" + BuildConfig.VERSION_NAME + "（" + BuildConfig.VERSION_CODE + "）")
        appendLine("包名：" + ctx.packageName)
        appendLine("机型：" + Build.MANUFACTURER + " " + Build.MODEL)
        appendLine("系统：Android " + Build.VERSION.RELEASE + "（SDK " + Build.VERSION.SDK_INT + "）")
        appendLine("ABI：" + Build.SUPPORTED_ABIS.joinToString("、"))
        appendLine()
        appendLine("— 关键偏好 —")
        appendLine("学号：" + Prefs.studentNo(ctx).ifBlank { "(空)" })
        appendLine("模式：" + Prefs.agentMode(ctx))
        appendLine("执行档位：" + Prefs.agentTier(ctx))
        appendLine("授权：" + Prefs.agentPermission(ctx))
        appendLine("悬浮球：" + (if (Prefs.floatingBallOn(ctx)) "开" else "关") +
            "，范围=" + Prefs.ballScope(ctx) +
            "，输入=" + Prefs.ballInputMode(ctx))
        appendLine("联网搜索：" + (if (Prefs.agentWebSearch(ctx)) "开" else "关"))
        appendLine("工大 AI 有票：" + (Prefs.aiWebToken(ctx).isNotBlank()))
        appendLine("网络日志开关：" + (if (NetLog.enabled) "开" else "关") + "，现有 " + NetLog.count() + " 条")
    }

    /**
     * 两张票原文（用户明确要求带 token）。
     *
     * 同时给出长度与「看起来像不像 JWT」，方便一眼判断是「没拿到」还是「拿到了但过期」。
     */
    private fun tokens(ctx: Context): String = buildString {
        val console = Prefs.aiConsoleToken(ctx)
        val web = Prefs.aiWebToken(ctx)
        appendLine("— 工大 AI —")
        appendLine("Console 票长度：" + console.length + if (console.startsWith("eyJ")) "（JWT）" else "")
        appendLine(console.ifBlank { "(空：CAS 那一步没换成票)" })
        appendLine()
        appendLine("Web 票长度：" + web.length + if (web.startsWith("eyJ")) "（JWT）" else "")
        appendLine(web.ifBlank { "(空：passport 那一步没换成票)" })
        appendLine()
        appendLine("⚠️ 上面是原文，票有效期内等于账号凭据。")
    }

    /** 崩溃记录：目前没有单独的崩溃文件，先如实说明（不编内容）。 */
    private fun crash(ctx: Context): String {
        val f = File(ctx.filesDir, "crash.txt")
        return if (f.isFile) f.readText() else "本次运行没有捕获到崩溃（App 没崩过，或者崩溃记录还没落盘）。"
    }

    private fun aiOnly(): String =
        NetLog.latest(200).filter { it.via.contains("工大AI") || it.via.contains("工大 AI") }
            .joinToString("\n\n") { e ->
                buildString {
                    appendLine("#" + e.seq + "  " + e.method + " " + e.url)
                    appendLine("状态 " + e.status + " · " + e.ms + "ms")
                    if (e.reqBody.isNotBlank()) appendLine("请求体：" + e.reqBody.take(400))
                    if (e.respBody.isNotBlank()) appendLine("回包：" + e.respBody.take(400))
                    if (e.error.isNotBlank()) appendLine("错误：" + e.error)
                }
            }.ifBlank { "没有工大 AI 的请求记录。" }
}
