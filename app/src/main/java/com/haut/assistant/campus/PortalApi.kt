package com.haut.assistant.campus

import com.haut.assistant.net.NetResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** 学校公开网页协议：信息公开、校园门户的公告与热门应用。全部只读、匿名可访问。 */
object PortalApi {
    const val XXGK_URL = "https://xzbgs.haut.edu.cn/xxgk.htm"
    private const val PORTAL = "https://portal.haut.edu.cn/portal-pc"
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val form = "application/x-www-form-urlencoded".toMediaType()
    private val json = "application/json; charset=utf-8".toMediaType()

    private fun get(url: String): String? = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 13) GongdaAssistant")
            .header("Accept", "text/html,application/xhtml+xml,*/*").get().build()
        http.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
    }.getOrNull()

    private fun post(url: String, body: String, bodyType: okhttp3.MediaType): String? = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 13) GongdaAssistant")
            .header("Accept", "application/json, text/plain, */*").post(body.toRequestBody(bodyType)).build()
        http.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
    }.getOrNull()

    fun disclosure(): NetResult<List<PortalText.DisclosureItem>> {
        val html = get(XXGK_URL) ?: return NetResult.Failed("信息公开页没拉到（可能没网或学校网页改了）")
        return NetResult.ok(PortalText.disclosure(html))
    }

    fun broadcasts(): NetResult<List<PortalText.Broadcast>> {
        val body = post("$PORTAL/pc/broadcast/findBroadcastList", "pcBroadcastState=0", form)
            ?: return NetResult.Failed("校园门户公告接口没拉到")
        return NetResult.ok(PortalText.broadcasts(body))
    }

    fun apps(): NetResult<List<PortalText.PortalApp>> {
        val all = LinkedHashMap<String, PortalText.PortalApp>()
        var ok = false
        for (code in listOf("integrateApp", "independentApp")) {
            val body = post("$PORTAL/modelApp/getAllModelApp", "pCModulesCode=$code", form)
            if (body != null) {
                ok = true
                for (a in PortalText.apps(body)) all.putIfAbsent(a.name + "|" + a.url, a)
            }
        }
        val hot = post("$PORTAL/myCenter/getModelAppTreeForCurrentMemberByPCModulesCode", "hotApp", json)
        if (hot != null) {
            ok = true
            for (a in PortalText.apps(hot)) all.putIfAbsent(a.name + "|" + a.url, a)
        }
        if (!ok) return NetResult.Failed("校园门户应用接口一个都没拉到")
        return NetResult.ok(all.values.toList())
    }
}
