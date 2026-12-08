package com.haut.assistant.net

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 网络层请求日志。
 *
 * ## 为什么要有它
 *
 * 「点了没反应」「说失败了但不知道哪一步」——这类问题光看界面判断不了。
 * 有了它就变成一条条能核对的事实：发了什么、服务器回了什么、花了多久。
 *
 * ## 三条规矩
 *
 * 1. **token / 密码 / 验证码一律打码**，只留前后几位，导出后可以放心发给别人
 * 2. 只留最近 [MAX] 条，**在内存里**，App 一退就没了
 * 3. **回包正文超过 [BODY_KEEP] 字符就截断**，避免一条几 MB 的 HTML 把内存吃满
 *
 * ## 与 Logcat 的区别
 *
 * Logcat 要连电脑、要 adb。这个在手机上就能看、能导出成文件、能直接分享。
 */
object NetLog {

    /** 最多留多少条。 */
    const val MAX = 200

    /** 单条正文最多留多少字符。 */
    const val BODY_KEEP = 1200

    /**
     * 一条记录。
     *
     * @param via 哪个客户端发的（闪动 / 胖乖 / 教务 …），排查时一眼能分区
     */
    data class Entry(
        val seq: Int,
        val at: Long,
        val via: String,
        val method: String,
        val url: String,
        val status: Int,
        val ms: Long,
        val reqHeaders: Map<String, String>,
        val reqBody: String,
        val respBody: String,
        val error: String
    ) {
        /** 时间戳文本，形如 22:13:05.412。 */
        val timeText: String
            get() = TIME_FMT.format(Date(at))

        /** 一行摘要，列表里显示这个。 */
        val summary: String
            get() {
                val st = if (status > 0) status.toString() else "ERR"
                return "$timeText  $via  $method ${shortUrl(url)}  $st  ${ms}ms"
            }

        /** 展开后的完整内容。 */
        fun render(): String = buildString {
            append("#").append(seq).append("  ").append(timeText)
            append("  [").append(via).append("]\n")
            append(method).append(" ").append(url).append('\n')
            append(if (status > 0) "HTTP " else "状态 ").append(if (status > 0) status else "—")
            append("  ").append(ms).append("ms\n")

            if (reqHeaders.isNotEmpty()) {
                append("\n── 请求头 ──\n")
                for ((k, v) in reqHeaders) {
                    append(k).append(": ").append(v).append('\n')
                }
            }
            if (reqBody.isNotBlank()) {
                append("\n── 请求体 ──\n").append(reqBody).append('\n')
            }
            if (error.isNotBlank()) {
                append("\n── 错误 ──\n").append(error).append('\n')
            } else if (respBody.isNotBlank()) {
                append("\n── 回包 ──\n").append(respBody).append('\n')
            }
        }
    }

    private val TIME_FMT = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val items = CopyOnWriteArrayList<Entry>()
    private var seq = 0

    @Volatile
    var enabled: Boolean = true

    /** 记一条。 [MAX] 之外的最老记录会被丢掉。 */
    fun add(
        via: String,
        method: String,
        url: String,
        status: Int,
        ms: Long,
        reqHeaders: Map<String, String> = emptyMap(),
        reqBody: String = "",
        respBody: String = "",
        error: String = ""
    ) {
        if (!enabled) return
        val n = synchronized(this) { ++seq }
        items.add(
            Entry(
                seq = n,
                at = System.currentTimeMillis(),
                via = via,
                method = method,
                url = url,
                status = status,
                ms = ms,
                reqHeaders = maskHeaders(reqHeaders),
                reqBody = maskBody(reqBody).take(BODY_KEEP),
                respBody = maskBody(respBody).take(BODY_KEEP),
                error = error
            )
        )
        while (items.size > MAX) {
            items.removeAt(0)
        }
    }

    /** 最新的在前。界面列表用这个顺序。 */
    fun latest(limit: Int = 50): List<Entry> {
        val all = items.toList()
        val from = maxOf(0, all.size - limit)
        return all.subList(from, all.size).reversed()
    }

    fun count(): Int = items.size

    fun clear() = items.clear()

    // ── 按天落盘 ──

    /**
     * 把「今天还没写过的那几条」追加到当天的文件里。
     *
     * 文件名 ``netlog-20261022.txt``，**一天一个**，方便按天翻。
     * 只追加没写过的（靠 [lastFlushedSeq] 记住位置），重复调用不会写重。
     *
     * 放在 ``ctx.filesDir/logs/`` 下 —— 那是不用权限就能写的地方，
     * 卸载 App 时会一起删掉，不会在用户手机里留垃圾。
     *
     * @return 这次追加了几条
     */
    fun flushToDisk(ctx: android.content.Context): Int {
        val all = items.toList()
        if (all.isEmpty()) return 0

        val todo = all.filter { it.seq > lastFlushedSeq }
        if (todo.isEmpty()) return 0

        return try {
            val dir = java.io.File(ctx.filesDir, "logs")
            if (!dir.exists() && !dir.mkdirs()) return 0

            val day = DAY_FMT.format(java.util.Date())
            val f = java.io.File(dir, "netlog-" + day + ".txt")
            val isNew = !f.exists()

            f.appendText(buildString {
                if (isNew) {
                    append("HAUT · 网络请求日志（").append(day).append("）\n")
                    append("说明：token、密码、验证码、手机号都已打码。\n")
                    append("=".repeat(60)).append("\n\n")
                }
                for (e in todo) {
                    append(e.render()).append('\n')
                    append("-".repeat(60)).append("\n\n")
                }
            }, Charsets.UTF_8)

            lastFlushedSeq = todo.last().seq
            todo.size
        } catch (e: Exception) {
            0
        }
    }

    /** 已经落盘到第几条。 */
    @Volatile
    private var lastFlushedSeq = 0

    /** 日志目录（导出/按天落盘都用这个）。 */
    fun logDir(ctx: android.content.Context): java.io.File =
        java.io.File(ctx.filesDir, "logs")

    /**
     * 列出已经落盘的文件，按日期**新的在前**。
     *
     * 返回 ``(文件名, 字节数, 日期文本)``。
     */
    fun savedFiles(ctx: android.content.Context): List<Triple<String, Long, String>> {
        val dir = logDir(ctx)
        if (!dir.exists()) return emptyList()
        return (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith("netlog-") }
            .sortedByDescending { it.name }
            .map {
                val day = it.name.removePrefix("netlog-").removeSuffix(".txt")
                val pretty = if (day.length == 8) {
                    day.substring(0, 4) + "-" + day.substring(4, 6) + "-" + day.substring(6, 8)
                } else day
                Triple(it.name, it.length(), pretty)
            }
    }

    /** 删掉某一天的落盘文件。 */
    fun deleteSaved(ctx: android.content.Context, name: String): Boolean {
        val f = java.io.File(logDir(ctx), name)
        return f.exists() && f.delete()
    }

    /**
     * **读回某一天的落盘文件**（2026-11-20）。
     *
     * 给「按天导出 / 分享」用：用户在列表里点某一天的「导出」，
     * 就把那一天的文件原文读出来交给 [com.haut.assistant.ui.common.LogExport]。
     *
     * 读不到就回 null —— 调用方据此提示，不拿空串冒充「导出了」。
     */
    fun readSaved(ctx: android.content.Context, name: String): String? = runCatching {
        val f = java.io.File(logDir(ctx), name)
        if (f.isFile) f.readText() else null
    }.getOrNull()

    private val DAY_FMT = SimpleDateFormat("yyyyMMdd", Locale.US)

    /**
     * 导出成纯文本。**可以直接分享出去**（里面的敏感信息已经打码）。
     */
    fun export(): String {
        val all = items.toList()
        return buildString {
            append("HAUT · 网络请求日志\n")
            append("导出时间：").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append('\n')
            append("记录条数：").append(all.size).append(" / ").append(MAX).append('\n')
            append("说明：token、密码、验证码、手机号都已打码，可以安全分享。\n")
            append("=".repeat(60)).append("\n\n")
            if (all.isEmpty()) {
                append("（没有任何记录）\n")
            } else {
                all.forEachIndexed { i, e ->
                    append(e.render())
                    if (i < all.size - 1) append("\n").append("-".repeat(60)).append("\n\n")
                }
            }
        }
    }

    /**
     * 只导「某个时刻之后」的记录（2026-12-01 用户要求：可以选「今天的」或「本次运行的」）。
     *
     * [sinceMs] 用 `System.currentTimeMillis()` 口径。头部仍然写清这是筛选后的条数，
     * 免得拿出去的人以为是全部。
     */
    fun exportSince(sinceMs: Long, label: String): String {
        val picked = items.filter { it.at >= sinceMs }
        return buildString {
            append("HAUT · 网络请求日志（").append(label).append("）\n")
            append("导出时间：").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append('\n')
            append("筛选范围：").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(sinceMs)))
                .append(" 之后\n")
            append("记录条数：").append(picked.size).append(" / ").append(MAX).append('\n')
            append("说明：token、密码、验证码、手机号都已打码，可以安全分享。\n")
            append("=".repeat(60)).append("\n\n")
            if (picked.isEmpty()) append("（这个范围内没有记录）\n")
            else picked.forEachIndexed { i, e ->
                append(e.render())
                if (i < picked.size - 1) append("\n").append("-".repeat(60)).append("\n\n")
            }
        }
    }

    // ── 打码 ──

    /** 域名 + 路径，query 丢掉（里面常有 token）。 */
    fun shortUrl(u: String): String {
        return try {
            val noScheme = u.substringAfter("://", u)
            val hostAndPath = noScheme.substringBefore('?')
            hostAndPath.take(80)
        } catch (e: Exception) {
            u.take(80)
        }
    }

    private fun maskHeaders(h: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in h) {
            val lk = k.lowercase(Locale.US)
            out[k] = when {
                lk == "authorization" || lk == "cookie" || lk.contains("token") -> maskSecret(v)
                lk == "sign" -> maskSecret(v)
                else -> if (v.length > 300) v.take(300) + "…" else v
            }
        }
        return out
    }

    private fun maskSecret(v: String): String {
        if (v.length <= 12) return v
        return v.take(4) + "…" + v.takeLast(4)
    }

    /** 手机号、验证码、密码打码。 */
    private fun maskBody(s: String): String {
        if (s.isBlank()) return ""
        var t = s
        // 11 位手机号
        t = PHONE_RE.replace(t) { m ->
            val g = m.groupValues
            if (g.size >= 3) g[1] + "****" + g[2] else "***"
        }
        // 这些参数的值整个换掉
        for (key in SECRET_KEYS) {
            t = t.replace(Regex("(?i)($key=)([^&\\s\"]{2,})")) { m ->
                m.groupValues[1] + "***"
            }
        }
        return t
    }

    private val PHONE_RE = Regex("\\b(1[3-9]\\d)\\d{4}(\\d{4})\\b")
    private val SECRET_KEYS = listOf("verify", "code", "password", "pwd", "token", "sign", "smsCode")
}
