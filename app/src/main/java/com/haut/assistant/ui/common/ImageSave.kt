package com.haut.assistant.ui.common

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.provider.MediaStore
import java.io.InputStream

/**
 * **图片查看器的解码与保存**（2026-12-02，D4）。
 *
 * 两条约束：
 * 1. 手机相册里的图动辄 4000×3000，直接 `decodeStream` 会 OOM —— 这里**先读尺寸再采样**，
 *    长边压到 [MAX_SIDE]；
 * 2. 保存走 MediaStore（`Pictures/HAUT`），不需要存储权限，文件管理器与相册都能看到。
 */
object ImageSave {

    const val MAX_SIDE = 1600
    const val MAX_BYTES = 24 * 1024 * 1024

    /** 从流里解一张「长边 ≤ MAX_SIDE」的位图；失败回 null。 */
    fun decode(ins: InputStream, maxSide: Int = MAX_SIDE): Bitmap? {
        val bytes = runCatching {
            val buf = java.io.ByteArrayOutputStream()
            val tmp = ByteArray(64 * 1024)
            var total = 0
            while (total < MAX_BYTES) {
                val n = ins.read(tmp)
                if (n <= 0) break
                buf.write(tmp, 0, n)
                total += n
            }
            buf.toByteArray()
        }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
    }

    /**
     * 保存到相册：`Pictures/HAUT/<name>`。
     *
     * @return 保存后的显示路径；失败回 null
     */
    fun saveToGallery(ctx: Context, bmp: Bitmap, name: String): String? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/HAUT")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: return null
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        "Pictures/HAUT/" + name
    }.getOrNull()
}
