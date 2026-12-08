package com.haut.assistant.campusnet

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * **校园网状态取数**（2026-11-30 实测）。
 *
 * 只打一条**只读**接口 `rad_user_info`：不带账号密码、不改任何状态、不发 logout
 * （工作区 `08-campus-net` 的铁律：随手 logout 会把自己踢下线，客户端的自动重连还会和你抢会话）。
 *
 * 这台服务器在校园网内（`172.16.154.130`），所以**只能在校园网下用**；
 * 走流量或校外会连不上 —— 那时界面说「连不上（可能不在校园网）」，不当成故障。
 */
object CampusNetApi {

    private val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    /** 查一次。任何异常都换成 [CampusNetText.Info] 里的 `why`，不抛。 */
    fun info(): CampusNetText.Info {
        val url = CampusNetText.infoUrl()
        val body = try {
            val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return CampusNetText.Info(
                        why = "认证服务器回了 HTTP " + res.code + "（不在校园网时常见）"
                    )
                }
                res.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            return CampusNetText.Info(
                why = "连不上校园网认证服务器（" + (e.message ?: e.javaClass.simpleName) +
                    "）；可能不在校园网里"
            )
        }
        if (body.isBlank()) return CampusNetText.Info(why = "认证服务器回了空内容")
        if (CampusNetText.looksLikeCsv(body)) return CampusNetText.parseCsv(body)

        val json = CampusNetText.stripJsonp(body)
        val o = runCatching { JSONObject(json) }.getOrNull()
            ?: return CampusNetText.Info(
                why = "回包既不是 JSON 也不是 CSV（开头：" + body.take(50).replace("\n", " ") + "）"
            )
        // 未登录时这条接口也会回 200，但字段基本是空的/0 —— 所以 online 看 online_ip
        return CampusNetText.Info(
            username = o.optString("user_name").ifBlank { o.optString("username") },
            onlineIp = o.optString("online_ip"),
            mac = o.optString("user_mac").ifBlank { o.optString("mac") },
            addTime = o.optLongOrNull("add_time"),
            keepalive = o.optLongOrNull("keepalive_time") ?: o.optLongOrNull("keepalive"),
            bytesIn = o.optLongOrNull("bytes_in"),
            bytesOut = o.optLongOrNull("bytes_out"),
            allBytes = o.optLongOrNull("all_bytes"),
            sumBytes = o.optLongOrNull("sum_bytes"),
            sumSeconds = o.optLongOrNull("sum_seconds")
        )
    }

    /** 缺字段时 `optLong` 会给 0，这里换成 null（「没给」不是「0」）。 */
    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val v = optLong(key, Long.MIN_VALUE)
        return if (v == Long.MIN_VALUE) null else v
    }
}
