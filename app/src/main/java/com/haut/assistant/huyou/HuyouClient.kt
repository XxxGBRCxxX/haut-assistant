package com.haut.assistant.huyou

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 「狐友刷浏览」的请求层（2026-12-10）。
 *
 * 两条请求：
 *  1. `GET /v7/feeds/show?feed_id=…&…&sig=…` —— 只读，拿曝光数与正文首行；
 *  2. `POST h5Report` —— 匿名埋点，**每次请求记 batch 次浏览**（batch>1 时 feedIdList 是数组）。
 *
 * 与 qqbot 那版（adb 反复开深链）的区别：这里不需要 adb、不需要 root，也不需要装狐友，
 * 直接打埋点接口；代价是**看不到平台侧的风控**，所以默认只给「标准」档、
 * 目标上限 [HuyouBrush.MAX_TARGET]，并且把「落账有延迟」写进界面，不拿跳出数冒充成功。
 */
class HuyouClient {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /** 读一次曝光数；读不到回 -1（界面照实说，不拿 0 顶）。 */
    suspend fun exposure(feedId: String): Int = withContext(Dispatchers.IO) {
        val flyer = System.currentTimeMillis().toString()
        val url = HuyouBrush.BASE + HuyouBrush.SHOW_PATH + "?" + HuyouBrush.showQuery(feedId, flyer)
        val req = Request.Builder()
            .url(url)
            .header("S-VS", HuyouBrush.APP_VERSION)
            .header("P-APPID", "110510")
            .header("User-Agent", "Mozilla/5.0")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                HuyouBrush.exposureOf(text)
            }
        }.getOrDefault(-1)
    }

    /** 读帖子正文首行；读不到回空串。 */
    suspend fun title(feedId: String): String = withContext(Dispatchers.IO) {
        val flyer = System.currentTimeMillis().toString()
        val url = HuyouBrush.BASE + HuyouBrush.SHOW_PATH + "?" + HuyouBrush.showQuery(feedId, flyer)
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").get().build()
        runCatching {
            http.newCall(req).execute().use { r -> HuyouBrush.titleOf(r.body?.string().orEmpty()) }
        }.getOrDefault("")
    }

    private fun reportOnce(feedId: String, batch: Int, sessionId: String): Boolean {
        val body = HuyouBrush.body(feedId, batch, sessionId, System.currentTimeMillis())
            .toRequestBody(jsonType)
        val req = Request.Builder()
            .url(HuyouBrush.REPORT_URL)
            .header("User-Agent", HuyouBrush.UA)
            .header("Content-Type", "application/json")
            .header("Origin", "https://h5-ol.sns.sohu.com")
            .header("Referer", "https://h5-ol.sns.sohu.com/")
            .post(body)
            .build()
        return runCatching {
            http.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /**
     * 跑一轮：发够 [need] 条（按 batch 折算请求数）就停。
     *
     * @param cancelled 界面上的「停止」按这个；每发一条前检查一次，停了立刻退。
     * @param onSent 已发条数（不是请求数）回调，用来刷进度。
     * @return 实际发出去多少条（**只统计返回 2xx 的请求**，失败不吹成成功）。
     */
    suspend fun sweep(
        feedId: String,
        need: Int,
        speed: HuyouBrush.Speed,
        cancelled: AtomicBoolean,
        onSent: (Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val target = need.coerceIn(0, HuyouBrush.MAX_TARGET)
        val batch = speed.batch
        val totalReq = HuyouBrush.requests(target, batch)
        val sent = AtomicInteger(0)
        var req = 0
        while (req < totalReq && !cancelled.get()) {
            req++
            val ok = reportOnce(feedId, batch, "")
            if (ok) {
                val n = sent.addAndGet(batch).coerceAtMost(target)
                sent.set(n)
                onSent(n)
            }
            if (req < totalReq) delay(speed.intervalMs)
        }
        sent.get()
    }

    private fun signedGet(path: String, params: Map<String, String>): String {
        val p = linkedMapOf(
            "appid" to HuyouBrush.APPID,
            "app_key_vs" to HuyouBrush.APP_VERSION,
            "flyer" to System.currentTimeMillis().toString()
        )
        p.putAll(params)
        p["sig"] = HuyouBrush.sign(p)
        val q = p.entries.joinToString("&") { "${it.key}=${java.net.URLEncoder.encode(it.value, "UTF-8")}" }
        val req = Request.Builder().url(HuyouBrush.BASE + path + "?" + q)
            .header("User-Agent", "Mozilla/5.0")
            .header("S-VS", HuyouBrush.APP_VERSION)
            .header("P-APPID", "110510")
            .get().build()
        return runCatching {
            http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        }.getOrDefault("")
    }

    /** 免登录读取热门圈子（category_type=2 热门聚合）。 */
    suspend fun hotCircles(): List<HuyouHot.Circle> = withContext(Dispatchers.IO) {
        HuyouHot.circles(signedGet("/v9/category/circle/list", mapOf("category_type" to "2", "category_id" to "0")))
    }

    /** 免登录读取单条帖子详情（含头像与图片）；失败回 null。 */
    suspend fun feedDetail(feedId: String): HuyouHot.Feed? = withContext(Dispatchers.IO) {
        HuyouHot.detail(signedGet("/v7/feeds/show", mapOf("feed_id" to feedId)))
    }

    /** 免登录读取某个圈子的热门动态；失败回空表，界面照实说没读到。 */
    suspend fun hotFeeds(circleId: String, count: Int = 10): List<HuyouHot.Feed> = withContext(Dispatchers.IO) {
        val params = mapOf(
            "circle_id" to circleId,
            "count" to count.coerceIn(1, 60).toString(),
            "exposed_circle_pos_feed_id" to "",
            "exposed_hot_feed_ids" to "",
            "extras" to "1",
            "list_type" to "2",
            "score" to "-1.759066143423E12",
            "stpl" to "1,2,3,4,7,9,11,12",
            "tpl" to "1,3,24,26,27,29",
            "withTop" to "1"
        )
        HuyouHot.feeds(signedGet("/v8/circle/feed/list", params))
    }
}
