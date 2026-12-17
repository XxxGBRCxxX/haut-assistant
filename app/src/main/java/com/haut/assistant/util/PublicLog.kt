package com.haut.assistant.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * 把日志写到**用户能直接翻到的地方**（`/sdcard/haut_assistant/`）。
 *
 * ## 为什么要有它（2026-10-29 用户要求）
 * 「帮我把日志放到 /sdcard/haut_assistant 目录中，其他日志同样」——
 * 以前快照与网络日志都落在应用私有目录（`/data/user/0/<包名>/files/`），
 * 用户拿手机翻不到，只能用 adb 或被引导去点分享。
 *
 * ## 三条落地路径（按顺序试，返回**真正写成的那个路径**）
 * 1. **`/sdcard/haut_assistant/`**（= `/storage/emulated/0/haut_assistant/`）——
 *    Android 9 及以下带 `WRITE_EXTERNAL_STORAGE` 就能直写；10 起分区存储会拒，
 *    但**若用户给过「所有文件访问」或目录已存在且可写**，这里也会成功。
 * 2. **`Download/haut_assistant/`**（走 [MediaStore]，不需要任何危险权限）——
 *    Android 10 起的常规落点，文件管理器「下载」里就能看到。
 * 3. 都失败 → 应用私有 `filesDir`（至少不丢，界面会把路径念出来）。
 *
 * 纯文件操作 + 一条 MediaStore 插入，没有网络与线程语义，调用方自己放到 IO 线程。
 */
object PublicLog {

    /** 目录名。用户点名要的就是这个。 */
    const val DIR_NAME = "haut_assistant"

    /** `/sdcard/haut_assistant/` 这个「理想位置」。 */
    private fun rootDir(): File = File(Environment.getExternalStorageDirectory(), DIR_NAME)

    /**
     * 写一份文本日志。
     *
     * @return 真正落盘的路径（**给用户看的那个**）；都失败时返回私有目录里的路径。
     */
    fun save(ctx: Context, fileName: String, text: String): String {
        // ① 理想位置：/sdcard/haut_assistant/
        val direct = rootDir()
        if (runCatching {
                if (!direct.exists()) direct.mkdirs()
                val f = File(direct, fileName)
                f.writeText(text)
                f.isFile && f.length() > 0
            }.getOrDefault(false)
        ) {
            return File(direct, fileName).absolutePath
        }

        // ② 分区存储：Download/haut_assistant/
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val viaStore = runCatching { saveToDownloads(ctx, fileName, text) }.getOrNull()
            if (viaStore != null) return viaStore
        }

        // ③ 兜底：应用私有目录
        val private = File(ctx.filesDir, fileName)
        runCatching { private.writeText(text) }
        return private.absolutePath
    }

    /** 走 MediaStore 落到 `Download/haut_assistant/`；成功返回「下载/haut_assistant/xxx」。 */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToDownloads(ctx: Context, fileName: String, text: String): String? {
        val rel = Environment.DIRECTORY_DOWNLOADS + "/" + DIR_NAME + "/"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, rel)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: return null
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return rel + fileName
    }

    /** 给界面用的一句话：这个路径该怎么找。 */
    fun hintOf(path: String): String = when {
        path.isBlank() -> "（没写成功）"
        path.startsWith("/storage/emulated/0/" + DIR_NAME) || path.contains("/" + DIR_NAME + "/") ->
            path
        path.contains("/files/") -> path + "（应用私有目录，需要 adb 或分享才能取出）"
        else -> path
    }
}
