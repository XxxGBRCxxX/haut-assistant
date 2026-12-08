package com.haut.assistant.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * **文件卡片的四个动作**（2026-12-01 用户要求：分享 / 用推荐软件打开 / 另存为 / 复制路径）。
 *
 * ## 为什么分享与打开都要先拷一份
 * `res/xml/file_paths.xml` 那份白名单**只借出 `filesDir/exports`、`cache/exports`、
 * `external-files/downloads`** —— 直接拿 `/sdcard/Download/a.mp3` 去 `FileProvider.getUriForFile`
 * 会被拒（`IllegalArgumentException: Failed to find configured root`）。
 * 所以分享/打开前先拷进 `filesDir/exports/share/`，拷完再借 `content://`。
 * 那个目录每次覆盖同名文件，不会越攒越多。
 *
 * ## MIME 认不出时不硬猜
 * 认不出就 `application/octet-stream` —— 系统会给「选择应用」列表，用户自己挑；不谎报成图片/音频。
 */
object FileActions {

    private fun authorityOf(ctx: Context): String = ctx.packageName + ".files"

    /** 按扩展名给 MIME；认不出回 `application/octet-stream`。 */
    fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "txt", "md", "log", "json", "xml", "csv", "yml", "yaml" -> "text/plain"
        "html", "htm" -> "text/html"
        "js", "mjs" -> "application/javascript"
        "kt", "java", "py", "c", "cpp", "h", "sh" -> "text/plain"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "apk" -> "application/vnd.android.package-archive"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        else -> "application/octet-stream"
    }

    /** 拷进 FileProvider 能借出的目录，返回可分享的 `content://`。 */
    private fun stage(ctx: Context, path: String): Uri? {
        val src = File(path)
        if (!src.isFile || src.length() <= 0L) return null
        val dir = File(ctx.filesDir, "exports/share").apply { mkdirs() }
        val copy = File(dir, src.name)
        val ok = runCatching {
            src.inputStream().use { ins -> copy.outputStream().use { ins.copyTo(it) } }
            copy.length() > 0
        }.getOrDefault(false)
        if (!ok) return null
        return runCatching { FileProvider.getUriForFile(ctx, authorityOf(ctx), copy) }.getOrNull()
    }

    /** 分享（微信 / QQ / 邮箱…）。 */
    fun share(ctx: Context, path: String): Boolean {
        val uri = stage(ctx, path) ?: return false
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(path)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            ctx.startActivity(
                Intent.createChooser(send, "分享这个文件").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    /** 用推荐软件打开（系统会列出能处理这个 MIME 的应用，只勾了「推荐」那一档由系统决定）。 */
    fun openWith(ctx: Context, path: String): Boolean {
        val uri = stage(ctx, path) ?: return false
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeOf(path))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            ctx.startActivity(
                Intent.createChooser(view, "用哪个应用打开").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    /** 文件在不在（不在就别弹一堆注定失败的选择器）。 */
    /**
     * **删除 = 挪进回收站**（2026-12-01）：真删不可逆，先放进应用内的 `filesDir/trash/`，
     * 名字带上时间戳防止撞名；返回 true 表示"已经安全移走"。
     *
     * 为什么不做"系统回收站"：Android 没有统一的回收站 API，各厂商实现不一样；
     * 我们自己的目录反而更可靠，也便于以后做"恢复/自动清理"。
     */
    fun trash(ctx: Context, path: String): Boolean = runCatching {
        val src = File(path)
        if (!src.isFile) return false
        val dir = File(ctx.filesDir, "trash").apply { mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA)
            .format(java.util.Date())
        val dst = File(dir, stamp + "-" + src.name)
        // 先复制再删：复制失败时原文件还在（与 ZipCore 那条教训同一条规矩）
        src.inputStream().use { ins -> dst.outputStream().use { ins.copyTo(it) } }
        if (dst.isFile && dst.length() == src.length()) {
            src.delete()
            true
        } else {
            dst.delete()
            false
        }
    }.getOrDefault(false)

    /** 回收站里有多少个、占多大（设置页或审计页显示）。 */
    fun trashSummary(ctx: Context): String {
        val dir = File(ctx.filesDir, "trash")
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        val bytes = files.sumOf { it.length() }
        val size = if (bytes >= 1048576L) (bytes / 1048576L).toString() + " MB"
        else (bytes / 1024L).toString() + " KB"
        return files.size.toString() + " 个文件，" + size
    }

    fun exists(path: String): Boolean = runCatching { File(path).isFile }.getOrDefault(false)
}
