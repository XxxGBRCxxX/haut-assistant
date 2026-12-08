package com.haut.assistant.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/**
 * **相册读取（只读）与删除请求**（2026-11-30）。
 *
 * 只查 `MediaStore` 的图片表；删除**不自己删**，而是构造
 * `MediaStore.createDeleteRequest` 交给系统弹确认（Android 11+ 的唯一合规路径）。
 */
object PhotoStore {

    data class Photo(val id: Long, val name: String, val size: Long, val addedAt: Long) {
        val uri: Uri get() = ContentUris.withAppendedId(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id
        )
    }

    fun recent(ctx: Context, limit: Int = 200): List<Photo> {
        val out = ArrayList<Photo>()
        runCatching {
            val proj = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_ADDED
            )
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                MediaStore.Images.Media.DATE_ADDED + " DESC"
            )?.use { c ->
                val iId = c.getColumnIndex(MediaStore.Images.Media._ID)
                val iName = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val iSize = c.getColumnIndex(MediaStore.Images.Media.SIZE)
                val iAt = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                while (c.moveToNext() && out.size < limit) {
                    out.add(
                        Photo(
                            id = if (iId >= 0) c.getLong(iId) else 0L,
                            name = if (iName >= 0) c.getString(iName) ?: "" else "",
                            size = if (iSize >= 0) c.getLong(iSize) else 0L,
                            addedAt = if (iAt >= 0) c.getLong(iAt) * 1000L else 0L
                        )
                    )
                }
            }
        }
        return out
    }

    /** 系统删除请求；版本不够或构造失败回 null。 */
    fun deleteRequest(ctx: Context, photos: List<Photo>): android.app.PendingIntent? {
        if (photos.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            MediaStore.createDeleteRequest(ctx.contentResolver, photos.map { it.uri })
        }.getOrNull()
    }

    fun sizeText(bytes: Long): String = when {
        bytes <= 0 -> "—"
        bytes < 1024 -> bytes.toString() + " B"
        bytes < 1024 * 1024 -> (bytes / 1024).toString() + " KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }

    fun timeText(ms: Long): String =
        if (ms <= 0) "—"
        else java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date(ms))
}
