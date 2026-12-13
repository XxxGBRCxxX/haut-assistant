package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import com.haut.assistant.xxt.XxtNoticeList
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * **学习通收件箱的网络那一步**（2026-12-13 实测可用）。
 *
 * `notice.chaoxing.com` 与 `mobilelearn` / `mooc1` 不同域，[XxtApi] 里的 CookieJar 不跨域，
 * 所以这里直接把 [XxtAccountStore] 存下来的**整条 Cookie 头**塞进去 —— 和签到那条路一个做法。
 *
 * 回包是 UTF-8 JSON（实测 98,933 字节 / 20 条）；**不是网页**。
 * 如果被踢回登录页，会回一段 HTML，这里如实报「会话过期」，不硬解析。
 */
object XxtNoticeApi {

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 手机浏览器的 UA：与学习通网页端一致，避免被当成爬虫。 */
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; M2012K11AC) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    /**
     * 取一页收件箱。
     *
     * @param cookie 学习通登录态的整条 Cookie 头
     * @param lastId 翻页用（上一页回包里的 `lastGetId`）；首屏传空
     */
    fun fetch(cookie: String, lastId: String = ""): NetResult<List<XxtNoticeList.Notice>> {
        if (cookie.isBlank()) {
            return NetResult.Rejected(0, "没有学习通登录态：先去「学习通」页登录一次")
        }
        val url = if (lastId.isBlank()) XxtNoticeList.LIST_URL
        else XxtNoticeList.LIST_URL + "?lastId=" + lastId
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", UA)
            .header("Cookie", cookie)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "https://i.chaoxing.com/base?ws=1")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                when {
                    !resp.isSuccessful -> NetResult.Failed("收件箱接口回了 HTTP " + resp.code)
                    text.isBlank() -> NetResult.Failed("收件箱回包是空的")
                    text.trimStart().startsWith("<") ->
                        NetResult.Failed("收件箱回了网页而不是数据（学习通会话过期了，重新登录一次）")
                    else -> {
                        val list = XxtNoticeList.parse(text)
                        // 解析出 0 条时要把「服务器说了什么」带回去，不能只说「没有通知」
                        if (list.isEmpty()) {
                            NetResult.Failed("收件箱里一条都没解析出来（回包 " + text.length + " 字节，可能是接口变了）")
                        } else {
                            NetResult.ok(list)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            NetResult.Failed("连不上通知服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }
}
