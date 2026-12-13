package com.haut.assistant.campus

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 「校内检索」与「刷题宝典」两个静态站的**取数与缓存**（2026-12-13）。
 *
 * 两个页面都挂在个人站的 Pages 上，不需要登录、没有 Cookie：
 *   · `hs/docs.json` —— 全校 70 个站的检索索引（5000 多条，约 2MB）
 *   · `tiku/app/assets/builtin/manifest.json` + `<id>.json` —— 题库清单与题目
 *
 * ## 为什么缓存落盘
 * 索引一次 2MB，按「输入一个字就请求一次」的用法，一天能把 Pages 的流量打爆；
 * 而且地铁里没信号时，上次的索引仍然好用。缓存 12 小时（站点的抓取是每天一次，
 * 12 小时足够新），过期后先请求，**请求失败就继续用旧的那份**并把 `offline` 标出来，
 * 界面照实说「这是上次的数据」。
 *
 * 纯逻辑（解析、判分、排序）在 [SearchIndex] / [TikuBank] 里，这一层只负责 IO。
 */
object StudyWeb {

    const val HOST = "https://XxxGBRCxxX.github.io"

    const val DOCS = "$HOST/hs/docs.json"
    const val MANIFEST = "$HOST/tiku/assets/builtin/manifest.json"

    fun bankUrl(file: String): String = "$HOST/tiku/assets/builtin/$file"

    /** 缓存有效期：12 小时。 */
    const val TTL_MS = 12 * 3600_000L

    data class Fetched(val text: String, val at: Long, val offline: Boolean)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()
    }

    private fun cacheFile(ctx: Context, url: String): File {
        val dir = File(ctx.filesDir, "study").apply { mkdirs() }
        val name = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(dir, "$name.json")
    }

    /**
     * 取一份 JSON。**必须在 IO 线程调用**（界面用 `withContext(Dispatchers.IO)`）。
     *
     * 回 null 表示「没有网络、也没有旧缓存」—— 界面必须如实说加载失败，不许画空列表冒充「没有结果」。
     */
    fun load(ctx: Context, url: String, ttlMs: Long = TTL_MS): Fetched? {
        val f = cacheFile(ctx, url)
        val cached = if (f.isFile) runCatching { f.readText() }.getOrNull() else null
        val fresh = cached != null && System.currentTimeMillis() - f.lastModified() < ttlMs
        if (fresh) return Fetched(cached!!, f.lastModified(), false)
        val text = runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", "HautAssistant/Android")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
        if (!text.isNullOrBlank()) {
            runCatching { f.writeText(text) }
            return Fetched(text, System.currentTimeMillis(), false)
        }
        return cached?.let { Fetched(it, f.lastModified(), true) }
    }
}
