package com.haut.assistant.express

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 快递查询的执行层（2026-12-08）。
 *
 * ## 「五平台合一」的语义是**接力**，不是投票
 *
 * 用户只有一串单号。这里按「上次用的 → 已配好的其它家」顺序**逐个试**，第一家成功就返回：
 * 五家查的是同一张运单，投票没有意义，而接力能让「这家没配额了」自动落到下一家。
 * 全失败时把**每一家的原因按顺序**带回界面 —— 只说「查询失败」等于没说话。
 *
 * ## 只有真正拿到轨迹才算成功
 *
 * 平台回 `Success=true` 但轨迹为空（还没揽收）也算成功，[ExpressResult.tracks] 为空、
 * 界面显示「已下单，等快递员揽收」。但**回包解析不出东西**（字段换了）当失败处理，
 * 因为那说明协议变了，静默显示「没有轨迹」会让用户以为件丢了。
 */
object ExpressClient {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    /** 一次查询的结果；`tried` 是「按顺序试了哪几家」，界面拿它解释为什么慢。 */
    data class Outcome(
        val result: ExpressResult?,
        val tried: List<String>,
        val errors: List<String>
    ) {
        val ok: Boolean get() = result != null

        /** 全失败时的一句话（界面直接显示）。 */
        val failureLine: String
            get() = when {
                errors.isEmpty() -> "没有可用的快递平台，先在下方填一家的 key"
                errors.size == 1 -> errors.first()
                else -> errors.joinToString("；") { it }
            }
    }

    /**
     * 查一张单。
     *
     * [preferred] 为空时用 [ExpressStore.lastPlatform]；两家都没配就回一条「先去配 key」的错，
     * 不发任何请求（省得用户以为在转圈）。
     */
    suspend fun query(
        ctx: Context,
        number: String,
        carrier: Carrier,
        preferred: ExpressPlatform? = null
    ): Outcome = withContext(Dispatchers.IO) {
        val ready = ExpressStore.ready(ctx)
        if (ready.isEmpty()) {
            return@withContext Outcome(null, emptyList(), listOf("还没有配好任何一家快递平台的 key（右下角「平台设置」）"))
        }
        val order = buildList {
            val last = preferred ?: ExpressStore.lastPlatform(ctx)
            if (last != null && last in ready) add(last)
            addAll(ready.filter { it != last })
        }
        val tried = ArrayList<String>()
        val errors = ArrayList<String>()
        for (p in order) {
            tried += p.label
            val cfg = ExpressStore.config(ctx, p)
            val req = try {
                ExpressProtocol.build(p, number, carrier, cfg)
            } catch (e: IllegalArgumentException) {
                errors += "${p.label}：${e.message}"
                continue
            }
            try {
                val body = execute(req)
                val r = ExpressProtocol.parse(p, body, number, carrier)
                ExpressStore.setLastPlatform(ctx, p)
                return@withContext Outcome(r, tried, errors)
            } catch (e: ExpressParseException) {
                errors += "${p.label}：${e.message}"
            } catch (e: Exception) {
                errors += "${p.label}：${e.javaClass.simpleName} ${e.message.orEmpty().take(60)}"
            }
        }
        Outcome(null, tried, errors)
    }

    private fun execute(r: ExpressRequest): String {
        val b = Request.Builder().url(r.url)
        for ((k, v) in r.headers) b.header(k, v)
        if (r.form.isEmpty()) {
            b.get()
        } else {
            val fb = FormBody.Builder()
            for ((k, v) in r.form) fb.add(k, v)
            b.post(fb.build())
        }
        client.newCall(b.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                // 4xx/5xx 的正文里通常就是对方的原因，原样带出去比只报状态码有用
                throw ExpressParseException("HTTP ${resp.code} ${text.take(120)}")
            }
            return text
        }
    }
}
