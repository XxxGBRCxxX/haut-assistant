package com.haut.assistant.download

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor

/**
 * **下载管理器**（2026-11-30 用户要求「网络下载右上角增加下载管理器，显示进度/速度」）。
 *
 * 数据全部来自系统 `DownloadManager` 的登记表：本应用发起的下载、以及别的应用发起的，
 * 只要系统记着就能看到。**速度**是两次采样之差算出来的（系统不直接给速度）——
 * 第一次一定显示「—」，因为没有前一秒可以比。
 */
object DownloadWatch {

    /** 一条下载。 */
    data class Item(
        val id: Long,
        val title: String,
        val soFar: Long,
        val total: Long,
        /** 0..100；total 未知时是 -1（不拿 0 冒充 0%）。 */
        val percent: Int,
        val status: Int,
        /** 字节/秒；第一次采样为 null。 */
        val speed: Long? = null
    ) {
        val running: Boolean get() = status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING
        val done: Boolean get() = status == DownloadManager.STATUS_SUCCESSFUL
    }

    /** 全部下载（新的在前）。 */
    fun list(ctx: Context): List<Item> {
        val mgr = ctx.getSystemService(DownloadManager::class.java) ?: return emptyList()
        val out = ArrayList<Item>()
        val q = DownloadManager.Query()
        runCatching {
            mgr.query(q)?.use { c ->
                val iId = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val iTitle = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val iSoFar = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val iTotal = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val iStatus = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                while (c.moveToNext()) {
                    val soFar = if (iSoFar >= 0) c.getLong(iSoFar) else 0L
                    val total = if (iTotal >= 0) c.getLong(iTotal) else -1L
                    val pct = if (total > 0) ((soFar * 100) / total).toInt() else -1
                    out.add(
                        Item(
                            id = c.getLong(iId),
                            title = if (iTitle >= 0) c.getString(iTitle) ?: "" else "",
                            soFar = soFar,
                            total = total,
                            percent = pct,
                            status = if (iStatus >= 0) c.getInt(iStatus) else 0
                        )
                    )
                }
            }
        }
        // 系统不给排序参数，按 id 倒序在这里做（新的在前）
        return out.sortedByDescending { it.id }
    }

    /** 用两次采样算速度：返回 id → 字节/秒。 */
    fun speeds(prev: Map<Long, Long>, now: List<Item>, elapsedMs: Long): Map<Long, Long> {
        if (elapsedMs <= 0) return emptyMap()
        val out = LinkedHashMap<Long, Long>()
        for (it in now) {
            val before = prev[it.id] ?: continue
            val delta = it.soFar - before
            if (delta >= 0) out[it.id] = (delta * 1000L) / elapsedMs
        }
        return out
    }

    /** 大小文本。 */
    fun sizeText(bytes: Long): String = when {
        bytes <= 0 -> "—"
        bytes < 1024 -> bytes.toString() + " B"
        bytes < 1024 * 1024 -> (bytes / 1024).toString() + " KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }

    /** 速度文本：`1.2 MB/s`。 */
    fun speedText(bps: Long?): String =
        if (bps == null || bps <= 0) "—" else sizeText(bps) + "/s"

    /** 状态文本。 */
    fun statusText(it: Item): String = when {
        it.done -> "已完成"
        it.status == DownloadManager.STATUS_FAILED -> "失败"
        it.status == DownloadManager.STATUS_PAUSED -> "暂停"
        it.running && it.percent >= 0 -> it.percent.toString() + "%"
        it.running -> "下载中（大小未知）"
        else -> "等待"
    }

    /** 删掉一条下载记录（连文件一起，系统行为）。 */
    fun remove(ctx: Context, id: Long): Boolean =
        runCatching { ctx.getSystemService(DownloadManager::class.java)?.remove(id) ?: -1 } .getOrDefault(-1) > 0
}
