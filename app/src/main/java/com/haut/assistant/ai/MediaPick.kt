package com.haut.assistant.ai

import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/**
 * **相册清理的「挑哪几张」**（2026-11-30 用户要求：「相册删除让 AI 说删，我来点允许」）。
 *
 * ## 为什么要有这一层
 * 删照片这件事只能这样收尾：
 * 1. AI 说「这 12 张看起来是重复的截图，删掉？」；
 * 2. **界面弹出系统的删除确认框**（`MediaStore.createDeleteRequest`）；
 * 3. 你点「删除」，系统才真删。
 *
 * AI 永远拿不到「直接删」的权力 —— 它只能挑、只能说，最后一下必须是你点。
 *
 * ## 挑什么
 * 三种口径（[Mode]）：
 * - `SHOT`：截图（名字或路径里带 screenshot / 截图 / ScreenShot）；
 * - `OLD`：最早的一批（按添加时间升序）；
 * - `BIG`：最大的几张（按 size 降序）。
 * 每种都能带 `limit`（默认 20，上限 100）。
 */
object MediaPick {

    /** 挑的口径。 */
    enum class Mode(val key: String, val label: String) {
        SHOT("shot", "截图"),
        OLD("old", "最早的"),
        BIG("big", "最大的")
    }

    /** 一次挑的结果。 */
    data class Pick(
        val uris: List<Uri> = emptyList(),
        val names: List<String> = emptyList(),
        val totalBytes: Long = 0L,
        val scanned: Int = 0,
        /** 认不出的口径 / 读不到相册时的一句实话。 */
        val why: String = ""
    ) {
        val empty: Boolean get() = uris.isEmpty()
    }

    /** `shot` / `old` / `big`；认不出回 [Mode.SHOT]（说清楚用哪个口径比瞎选好，界面上有提示）。 */
    fun modeOf(raw: String): Mode =
        Mode.values().firstOrNull { it.key == raw.trim().lowercase() } ?: Mode.SHOT

    /**
     * 挑一批。
     *
     * 查询用 `MediaStore.Images.Media.EXTERNAL_CONTENT_URI`；**没有读媒体权限时回空**
     * 并在 [Pick.why] 里说清楚「是没权限，不是没有照片」——这两件事对用户不一样。
     */
    fun pick(ctx: Context, modeKey: String, limit: Int = 20): Pick {
        val mode = modeOf(modeKey)
        val max = limit.coerceIn(1, 100)
        val cols = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED
        )
        val order = when (mode) {
            Mode.SHOT -> MediaStore.Images.Media.DATE_ADDED + " DESC"
            Mode.OLD -> MediaStore.Images.Media.DATE_ADDED + " ASC"
            Mode.BIG -> MediaStore.Images.Media.SIZE + " DESC"
        }
        val uris = ArrayList<Uri>()
        val names = ArrayList<String>()
        var bytes = 0L
        var scanned = 0
        val fail = StringBuilder()
        runCatching {
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, null, null, order
            )?.use { c ->
                val iId = c.getColumnIndex(MediaStore.Images.Media._ID)
                val iName = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val iSize = c.getColumnIndex(MediaStore.Images.Media.SIZE)
                while (c.moveToNext()) {
                    scanned++
                    val id = if (iId >= 0) c.getLong(iId) else -1L
                    val name = if (iName >= 0) c.getString(iName).orEmpty() else ""
                    val size = if (iSize >= 0) c.getLong(iSize) else 0L
                    if (id < 0) continue
                    if (mode == Mode.SHOT && !looksLikeScreenshot(name)) continue
                    if (uris.size >= max) break
                    uris.add(android.content.ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id
                    ))
                    names.add(name.ifBlank { "id=" + id })
                    bytes += size
                }
            }
        }.onFailure { fail.append(it.message ?: it.javaClass.simpleName) }

        if (scanned == 0) {
            return Pick(why = if (fail.isNotEmpty()) "读相册出错：" + fail
            else "相册里一张图都没读到（多半是没给「照片和视频」权限，不是相册空了）")
        }
        if (uris.isEmpty()) {
            return Pick(scanned = scanned, why = "按「" + mode.label + "」这一档没挑到照片（相册里共 " + scanned + " 张）")
        }
        return Pick(uris, names, bytes, scanned)
    }

    /** 名字里带这些就当截图（大小写不敏感）。 */
    fun looksLikeScreenshot(name: String): Boolean {
        val n = name.lowercase()
        return n.contains("screenshot") || n.contains("screen_shot") || n.contains("截屏") ||
            n.contains("截图") || n.contains("screen-shot") || n.startsWith("img_") &&
            n.contains("screenshot")
    }

    /** 字节数说成人话。 */
    fun sizeText(bytes: Long): String = when {
        bytes < 1024 -> bytes.toString() + " B"
        bytes < 1024 * 1024 -> (bytes / 1024).toString() + " KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }
}
