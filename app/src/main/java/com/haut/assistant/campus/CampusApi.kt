package com.haut.assistant.campus

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * **工大新闻与天气的取数**（2026-11-30）。
 *
 * ## 两个来源都不需要账号
 * - 天气：`api.open-meteo.com`（公开接口，无 key）
 * - 新闻：学校官网与教务处的**公开列表页**（不登录、不带 cookie）
 *
 * 所以这里自己建一个 OkHttpClient，不碰任何登录态 —— 与 `WanxiaoApi` 同一条规矩。
 *
 * ## 失败要分清是哪一种
 * 连不上 / 对面回 4xx / 回了 HTML 而不是 JSON / 字段读不懂 ——
 * 四种在界面上说的话完全不同（前两种等一会儿再试，后两种重试也没用）。
 * 所以 [Weather] 里带着 `why`，界面照抄，不统一糊成「网络错误」。
 */
object CampusApi {

    /** 一次天气读数。字段为 null = 接口没给这一项（不补 0）。 */
    data class Weather(
        val code: Int = -1,
        val temp: Double? = null,
        val humidity: Double? = null,
        val wind: Double? = null,
        val tMin: Double? = null,
        val tMax: Double? = null,
        val rainProb: Double? = null,
        /** 失败原因（成功时为空串）。 */
        val why: String = ""
    ) {
        val ok: Boolean get() = why.isBlank() && code >= 0
    }

    private val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    /** 拉一次天气。 */
    fun weather(lat: Double, lon: Double): Weather {
        val url = CampusNewsText.weatherUrl(lat, lon)
        val text = try {
            get(url)
        } catch (e: Exception) {
            return Weather(why = "天气接口连不上（" + (e.message ?: e.javaClass.simpleName) + "）")
        }
        val j = runCatching { JSONObject(text) }.getOrNull()
            ?: return Weather(why = "天气接口回的不是 JSON（开头：" + text.take(60).replace("\n", " ") + "）")
        return runCatching {
            val cur = j.optJSONObject("current")
                ?: return Weather(why = "天气回包里没有 current 这一项")
            val daily = j.optJSONObject("daily")
            Weather(
                code = cur.optInt("weather_code", -1),
                temp = cur.optDoubleOrNull("temperature_2m"),
                humidity = cur.optDoubleOrNull("relative_humidity_2m"),
                wind = cur.optDoubleOrNull("wind_speed_10m"),
                tMin = daily?.optJSONArray("temperature_2m_min")?.let { if (it.length() > 0) it.optDouble(0) else null },
                tMax = daily?.optJSONArray("temperature_2m_max")?.let { if (it.length() > 0) it.optDouble(0) else null },
                rainProb = daily?.optJSONArray("precipitation_probability_max")
                    ?.let { if (it.length() > 0) it.optDouble(0) else null }
            )
        }.getOrElse { e ->
            Weather(why = "天气回包读不懂（" + (e.message ?: "字段缺失") + "）")
        }
    }

    /** JSON 里没有这个键时 `optDouble` 会给 NaN，这里换成 null（「没给」而不是 0）。 */
    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    /**
     * 抓一个列表页并挑出新闻链接。
     *
     * @return `(条目, 失败说明)`；成功时失败说明为空串
     */
    fun news(url: String, limit: Int = 8): Pair<List<Pair<String, String>>, String> {
        val html = try {
            get(url)
        } catch (e: Exception) {
            return emptyList<Pair<String, String>>() to
                ("抓不到这个页面（" + (e.message ?: e.javaClass.simpleName) + "）")
        }
        val items = CampusNewsText.pickLinks(html, url, limit)
        return if (items.isEmpty())
            items to "页面上没解析出列表（可能改版了）；直接看：" + url
        else items to ""
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("HTTP " + res.code)
            return res.body?.string().orEmpty()
        }
    }
}
