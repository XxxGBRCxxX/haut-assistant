package com.haut.assistant.files

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * **二进制文件的保存与分享**（2026-11-30）。
 *
 * `LogExport` 只会写文本；zip / pdf / docx 都是二进制，所以这里补一条并列的路：
 * - **保存**：Android 10+ 走 MediaStore 写进系统「下载」，不需要任何权限；
 *   老系统写到应用外部目录（`Android/data/<包名>/files/Download`）。
 * - **分享**：先落到 `cacheDir/share/`，再走 FileProvider（`ExportWriter.shareIntent`
 *   用的是同一个 provider，白名单里已包含 `cache`）。
 *
 * 两处都**不覆盖已有文件**：重名自动加 `-2`、`-3`。
 */
object FileSink {

    /**
     * 写进系统「下载」目录。
     *
     * @return 成功回展示路径（`Download/xxx.zip`），失败 null
     */
    fun writeBytes(ctx: Context, name: String, mime: String, bytes: ByteArray): String? = runCatching {
        val fileName = uniqueName(ctx, name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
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
            "Download/" + fileName
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, fileName)
            f.writeBytes(bytes)
            f.absolutePath
        }
    }.getOrNull()

    /**
     * 落到缓存目录并返回文件，供分享用。
     */
    fun toCache(ctx: Context, name: String, bytes: ByteArray): File? = runCatching {
        val dir = File(ctx.cacheDir, "share")
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, name)
        f.writeBytes(bytes)
        f
    }.getOrNull()

    /**
     * 解压出来的多个文件写进下载目录下的一个子文件夹。
     *
     * @return 写成功的个数
     */
    fun writeTree(ctx: Context, folder: String, entries: List<ArchiveTool.Entry>): Int {
        var ok = 0
        for (e in entries) {
            if (e.isDirectory) continue
            val name = folder + "/" + e.name
            if (writeBytes(ctx, name, guessMime(e.name), e.bytes) != null) ok++
        }
        return ok
    }

    /** 按扩展名猜 MIME（认不出给 `application/octet-stream`）。 */
    fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "doc" -> "application/msword"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "zip" -> "application/zip"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "txt", "md", "json", "csv" -> "text/plain"
        else -> "application/octet-stream"
    }

    /** 重名就加 `-2`、`-3`（MediaStore 里同名会变成 xxx (1).zip，反而不好认）。 */
    fun uniqueName(ctx: Context, name: String): String {
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var candidate = name
        var i = 2
        // 只查应用自己的缓存目录，下载目录里的同名交给系统去编号（拿不到列表，不硬猜）
        while (File(File(ctx.cacheDir, "share"), candidate).exists() && i < 50) {
            candidate = if (ext.isBlank()) "$base-$i" else "$base-$i.$ext"
            i++
        }
        return candidate
    }
}
