package com.haut.assistant.data

import android.content.Context
import java.io.File
import java.security.MessageDigest

/** 简单落盘缓存：每类数据每小时最多更新一次，失败时可回退到旧数据。 */
object HourlyCache {
    const val TTL_MS = 60 * 60 * 1000L

    data class Entry(val text: String, val at: Long, val fresh: Boolean)

    private fun file(ctx: Context, key: String): File {
        val dir = File(ctx.filesDir, "hourly").apply { mkdirs() }
        val id = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)
        return File(dir, id + ".txt")
    }

    /** [at] 为 0 表示从未缓存。 */
    fun read(ctx: Context, key: String, ttlMs: Long = TTL_MS): Entry? {
        val f = file(ctx, key)
        if (!f.isFile) return null
        val text = runCatching { f.readText() }.getOrNull() ?: return null
        val at = f.lastModified()
        return Entry(text, at, System.currentTimeMillis() - at < ttlMs)
    }

    fun write(ctx: Context, key: String, text: String) {
        val f = file(ctx, key)
        runCatching { f.writeText(text); f.setLastModified(System.currentTimeMillis()) }
    }

    fun timeText(at: Long): String =
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date(at))
}
