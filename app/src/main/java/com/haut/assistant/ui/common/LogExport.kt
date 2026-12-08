package com.haut.assistant.ui.common

import android.content.ContentValues
import android.content.Intent
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * 把日志/快照写到用户能看见的 **Download** 目录（2026-11-20）。
 *
 * ## 为什么不用 `filesDir`
 * `filesDir/logs` 是应用私有目录 —— 文件管理器里根本看不到，用户要发日志给开发者
 * 得先 root 或者连电脑 `adb pull`。三条日志（网络 / 跑步 / 学习通）以前都埋在那儿，
 * 等于「有日志但拿不出来」。
 *
 * ## 两条路
 * - **Android 10（API 29）及以上**：走 `MediaStore.Downloads`，**不需要任何权限**，
 *   文件直接出现在系统「下载」里，别的 App 也能读。
 * - **Android 9 及以下**：写 `getExternalFilesDir(DIRECTORY_DOWNLOADS)` —— 同样不需要权限，
 *   路径是 `Android/data/<包名>/files/Download/`，文件管理器能进去（虽然深一层）。
 *   不写公共 Download 是因为那要 `WRITE_EXTERNAL_STORAGE`，为一个导出功能申请存储权限
 *   不值得，用户看到权限提示反而会犹豫。
 *
 * ## 返回什么
 * 成功回「相对 Download 的展示名」，失败回 null —— 调用方据此提示，不假装成功。
 */
object LogExport {

    /**
     * 写一份文本到 Download。
     *
     * @param name 文件名（重名会自动加序号，不覆盖用户已有的）
     * @return 成功回展示路径（如 `Download/haut-netlog-2026-11-20.txt`），失败 null
     */
    fun writeText(ctx: Context, name: String, content: String): String? = runCatching {
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Download/" + name
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
            if (!dir.exists() && !dir.mkdirs()) return null
            var f = File(dir, name)
            // 重名不覆盖：加 -1、-2 后缀
            if (f.exists()) {
                val base = name.substringBeforeLast('.', name)
                val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
                var i = 1
                while (f.exists() && i < 100) {
                    f = File(dir, base + "-" + i + ext)
                    i++
                }
            }
            f.writeText(content)
            "Android/data/" + ctx.packageName + "/files/Download/" + f.name
        }
    }.getOrNull()

    /**
     * 写一份**二进制**文件到 Download（调试包 zip 用，2026-12-02）。
     *
     * 与 [writeText] 同一套落点：Q+ 走 MediaStore，老系统走应用外部目录。
     * 返回展示路径，失败 null。
     */
    fun writeBytes(ctx: Context, name: String, mime: String, bytes: ByteArray): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Download/" + name
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
            if (!dir.exists() && !dir.mkdirs()) return null
            var f = File(dir, name)
            if (f.exists()) {
                val base = name.substringBeforeLast('.', name)
                val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
                var i = 1
                while (f.exists() && i < 100) {
                    f = File(dir, base + "-" + i + ext)
                    i++
                }
            }
            f.writeBytes(bytes)
            "Android/data/" + ctx.packageName + "/files/Download/" + f.name
        }
    }.getOrNull()

    /**
     * **把一个文件分享出去**（2026-12-02 从日志页的私有函数提上来，三类日志与调试包共用）。
     *
     * 走 `FileProvider`（authority = `<包名>.files`，与调试包一直用的是同一个），
     * 接收方拿到的是一次性读权限，不会把整个私有目录暴露出去。
     */
    fun shareFile(ctx: Context, file: File, mime: String, title: String): Boolean = runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
        true
    }.getOrDefault(false)

    /** 今天日期串（`2026-11-20`），文件名用。 */
    fun today(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
    /**
     * 把**三条日志一次性导出到 Download**（2026-11-20）。
     *
     * 三条各存一个文件，别揉成一个 —— 用户排查「跑不上去」时只需要跑步那条，
     * 而「签不上到」只需要学习通那条；打包成一个巨大的 txt 反而不好挑。
     *
     * @return 成功写出的展示路径（可能 0~3 条；哪条空了就少一条，不编个空文件）
     */
    fun exportAll(ctx: Context): List<String> {
        val out = ArrayList<String>(3)
        val day = today()

        // ① 网络日志（内存里那批，含请求头/请求体/回包）
        runCatching {
            val txt = com.haut.assistant.net.NetLog.export()
            if (txt.isNotBlank()) writeText(ctx, "haut-netlog-" + day + ".txt", txt)?.let { out.add(it) }
        }

        // ② 跑步日志（每次刷跑的结果）
        runCatching {
            val list = com.haut.assistant.run.RunLogStore.all(ctx)
            if (list.isNotEmpty()) {
                val txt = buildString {
                    appendLine("HAUT · 跑步日志")
                    appendLine("导出时间：" + nowText())
                    appendLine("条数：" + list.size)
                    appendLine("=".repeat(48))
                    for (e in list) appendLine(com.haut.assistant.run.RunLog.encode(e))
                }
                writeText(ctx, "haut-runlog-" + day + ".txt", txt)?.let { out.add(it) }
            }
        }

        // ③ 学习通签到日志（每次批量签到的结果）
        runCatching {
            val list = com.haut.assistant.xxt.XxtLog.all(ctx)
            if (list.isNotEmpty()) {
                val txt = buildString {
                    appendLine("HAUT · 学习通签到日志")
                    appendLine("导出时间：" + nowText())
                    appendLine("条数：" + list.size)
                    appendLine("=".repeat(48))
                    for (e in list) appendLine(com.haut.assistant.xxt.XxtLog.encode(e))
                }
                writeText(ctx, "haut-xxtlog-" + day + ".txt", txt)?.let { out.add(it) }
            }
        }
        return out
    }

    /** 时间串（`2026-11-20 13:50:00`），写进文件头。 */
    private fun nowText(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
            .format(java.util.Date())

    /**
     * **分享一段文本**（2026-11-20 用户要求「每天的日志支持分享」）。
     *
     * 走系统分享面板：微信、QQ、邮件、备忘录都行，用户在哪儿发自己挑。
     * 文本走 `EXTRA_TEXT` 直接给，**不落临时文件** —— 落文件还得处理
     * `FileProvider` 的授权，而日志本身不大（一天几 MB 已经很多了），
     * 塞进 Intent 里没风险。
     *
     * @return 是否成功拉起分享面板（false = 这台设备没有能接的应用）
     */
    fun shareText(ctx: Context, title: String, fileName: String, content: String): Boolean {
        return runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TITLE, fileName)
                putExtra(Intent.EXTRA_TEXT, content)
            }
            val chooser = Intent.createChooser(send, title).apply {
                // 从非 Activity 上下文拉起时必须给这个 flag，否则崩
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
