package com.haut.assistant.transfer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.InputStream

/**
 * 界面上挑中的一个文件：系统给的 [Uri] 与清洗过的那条名单记录。
 *
 * 两个都要留着：[Uri] 是**读字节**的唯一凭据（由 SAF 授权，页面一走就没了），
 * [ShareEntry] 是**对别人播报**的名字与大小（`Content-Disposition`、页面列表、界面上那几行都用它）。
 * 它们不一定是同一个字符串 —— 名字会被 [ShareList.sanitize] 洗过，这是故意的。
 */
data class PickedFile(val uri: Uri, val entry: ShareEntry)

/**
 * 把系统文件选择器（SAF）给回来的 `Uri` 变成名单与字节。**平台层**（要 `ContentResolver`）。
 *
 * ## 这里不问任何权限
 * `ActivityResultContracts.OpenDocument` 给回来的是一次性的读授权，用 `ContentResolver` 读它
 * 不需要存储权限、也不需要 `READ_MEDIA_*`。这一层**故意不调 `takePersistableUriPermission`**：
 * 这次会话是临时的，服务一停这些文件就跟我们无关了，把一个长期的读授权留在系统里
 * 不是一个「顺便」该做的事。
 *
 * ## 名字与大小都问不出来时不许编
 * 有的提供方（自己写的文件管理器、某些网盘）不给 `DISPLAY_NAME`，也有不给 `SIZE` 的。
 * 名字退到 `Uri` 的最后一段再清洗；大小拿不到就记 -1 ——
 * 那意味着 HTTP 那一头**不写** `Content-Length`，而不是写一个 0 骗对端说文件是空的。
 */
object SharePick {

    /**
     * 问系统要这个名字与大小。失败（提供方不理我们、游标读不动）也不抛，
     * 退成「路径尾巴 + 大小不详」。
     */
    fun describe(ctx: Context, uri: Uri): ShareEntry {
        var name = ""
        var size = -1L
        runCatching {
            ctx.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameAt = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameAt >= 0 && !cursor.isNull(nameAt)) name = cursor.getString(nameAt).orEmpty()
                    val sizeAt = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeAt >= 0 && !cursor.isNull(sizeAt)) size = cursor.getLong(sizeAt)
                }
            }
        }
        if (name.isBlank()) name = uri.lastPathSegment.orEmpty()
        return ShareEntry(ShareList.sanitize(name), size)
    }

    /**
     * 把界面上那几个挑中的文件编成 HTTP 服务要的那份名单。
     *
     * ## 名字与 `Uri` 是怎么对上的
     * [ShareList.build] 保证**条数与顺序与入参一一对应**（重名只改名、不丢条），
     * 所以这里按下标把「洗过名字的那一条」与「用户挑的那个 `Uri`」并排放，
     * 之后按名字查 `Uri` 就靠这张表。**名字永远不参与拼路径**，
     * 它只是查表用的钥匙 —— 查不到就没有这个文件。
     *
     * `Context` 只留 `applicationContext`：这个名单对象会被服务线程拿着用好一会儿，
     * 不能让它攥着一个 Activity。
     */
    fun sourceOf(ctx: Context, picked: List<PickedFile>): ShareSource {
        val app = ctx.applicationContext
        val entries = ShareList.build(picked.map { it.entry })
        val byName = HashMap<String, Uri>(entries.size)
        for (i in entries.indices) {
            byName[entries[i].name] = picked[i].uri
        }
        return object : ShareSource {
            override val entries: List<ShareEntry> = entries

            override fun sizeOf(name: String): Long {
                for (e in entries) {
                    if (e.name == name) return e.size
                }
                return -1L
            }

            override fun open(name: String): InputStream? {
                val uri = byName[name] ?: return null
                return runCatching { app.contentResolver.openInputStream(uri) }.getOrNull()
            }
        }
    }
}
