package com.haut.assistant.express

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 菜鸟/淘宝取件信息（参考 MaShangQu 的公开协议整理）。
 * 只读，使用用户在 WebView 里自己登录后的 Cookie；不保存密码。
 */
object TaobaoPickupApi {
    const val APP_KEY = "12574478"
    const val API_IDENTITY = "mtop.cainiao.pickup.identity.getIdentityMessage"
    const val API_LIST = "mtop.cainiao.pickup.search.queryMultiStationPackages"

    data class Identity(val code: String, val name: String, val phone: String)
    data class Parcel(val station: String, val waybill: String, val code: String, val picked: Boolean)

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    private fun md5(s: String): String = MessageDigest.getInstance("MD5")
        .digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun tokenOf(cookie: String): String {
        val m = Regex("(?:^|;\\s*)_m_h5_tk=([^;_]+)").find(cookie) ?: return ""
        return m.groupValues[1].take(32)
    }

    /** 调一次 mtop；token 缺失时会从 Set-Cookie 取新 token 重试一次。 */
    private fun call(api: String, data: String, cookieIn: String, tokenIn: String): JSONObject {
        var cookie = cookieIn
        var token = tokenIn
        var last = JSONObject("{\"ret\":\"FAIL\"}")
        for (attempt in 1..2) {
            val t = System.currentTimeMillis().toString()
            val sign = md5(token + "&" + t + "&" + APP_KEY + "&" + data)
            val url = "https://h5api.m.taobao.com/h5/$api/1.0/?jsv=2.6.1&appKey=$APP_KEY&t=$t" +
                "&sign=$sign&api=$api&v=1.0&type=originaljson&dataType=json&data=" +
                URLEncoder.encode(data, "UTF-8")
            val req = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
                .header("Referer", "https://market.m.taobao.com/")
                .header("Cookie", cookie)
                .get().build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val setCookie = res.headers("Set-Cookie")
                val newToken = setCookie.mapNotNull { Regex("_m_h5_tk=([^;_]+)").find(it)?.groupValues?.get(1) }.firstOrNull()
                if (newToken != null) {
                    token = newToken.take(32)
                    val pair = "_m_h5_tk=" + newToken + "; _m_h5_tk_enc=" +
                        (setCookie.mapNotNull { Regex("_m_h5_tk_enc=([^;]+)").find(it)?.groupValues?.get(1) }.firstOrNull() ?: "")
                    cookie = cookie + "; " + pair
                }
                last = runCatching { JSONObject(text) }.getOrElse { JSONObject("{\"ret\":\"PARSE_FAIL\"}") }
                val ret = last.optString("ret")
                if (ret.contains("SUCCESS", true) || ret.contains("SUCCESS::", true)) return last
                if (!ret.contains("TOKEN", true) && !ret.contains("FAIL_SYS_TOKEN", true)) return last
            }
        }
        return last
    }

    fun fetchIdentity(cookie: String): Result<Identity> = runCatching {
        val j = call(API_IDENTITY, "{}", cookie, tokenOf(cookie))
        val d = j.optJSONObject("data")?.optJSONObject("data")
            ?: error(j.optString("ret", "淘宝没有返回身份码"))
        val code = d.optString("identityCode")
        if (code.isBlank()) error("回包里没有 identityCode（登录可能已过期）")
        Identity(code, d.optString("accountName"), d.optString("phone"))
    }

    fun fetchParcels(cookie: String): Result<List<Parcel>> = runCatching {
        val j = call(API_LIST, "{\"stationType\":\"XY\",\"pageNo\":1,\"pageSize\":30}", cookie, tokenOf(cookie))
        val arr = j.optJSONObject("data")?.optJSONObject("data")
            ?.optJSONArray("stationPackageAssembleList") ?: JSONArray()
        val out = ArrayList<Parcel>()
        for (i in 0 until arr.length()) {
            val station = arr.optJSONObject(i) ?: continue
            val meta = station.optJSONObject("stationMessageDTO")
            val name = meta?.optString("stationName")?.ifBlank { meta.optString("name") }
                ?: station.optString("stationName").ifBlank { "菜鸟驿站" }
            val groups = station.optJSONArray("groupList") ?: continue
            for (g in 0 until groups.length()) {
                val list = groups.optJSONObject(g)?.optJSONArray("certainPickupWaybillList") ?: continue
                for (k in 0 until list.length()) {
                    val p = list.optJSONObject(k) ?: continue
                    val wb = p.optString("waybillNo")
                    if (wb.isBlank()) continue
                    val picked = p.optString("pickedWaybill") == "true" || p.optString("signTime").isNotBlank()
                    out.add(Parcel(name, wb, p.optString("pickupCode"), picked))
                }
            }
        }
        out
    }
}
