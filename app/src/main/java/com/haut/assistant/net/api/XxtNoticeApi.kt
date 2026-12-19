package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import com.haut.assistant.xxt.XxtNoticeList
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * **学习通收件箱的网络那一步**。
 *
 * 主路径用 POST 表单（`notice_type=0&lastValue=<游标>`），收件箱页面自己的翻页请求就是这一组字段；
 * 表单参数不对或被旧接口收回包时，再回退到最早实测可用的 GET（首屏无参、翻页 `?lastId=`）。
 * 两条路都只认 `notices.list` 形状的 JSON，不把 HTML 登录页当成功。
 */
object XxtNoticeApi {

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; M2012K11AC) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    private const val REFERER = "https://notice.chaoxing.com/pc/notice/myNotice"

    /**
     * 取一页收件箱。
     *
     * @param cookie 学习通登录态的整条 Cookie 头
     * @param lastId 下一页游标（上一页的 `lastGetId`）；首屏传空
     */
    fun fetch(cookie: String, lastId: String = ""): NetResult<XxtNoticeList.Page> {
        if (cookie.isBlank()) {
            return NetResult.Rejected(0, "没有学习通登录态：先去「学习通」页登录一次")
        }
        val post = postPage(cookie, lastId)
        if (post is NetResult.Ok) return post
        if (post is NetResult.NeedLogin) return post
        val legacy = getPage(cookie, lastId)
        if (legacy is NetResult.Ok) return legacy
        if (legacy is NetResult.NeedLogin) return legacy
        val postWhy = post.message("未知原因")
        val getWhy = legacy.message("未知原因")
        return NetResult.Failed("收件箱读取失败：表单翻页接口（$postWhy）；旧接口（$getWhy）")
    }

    private fun postPage(cookie: String, lastId: String): NetResult<XxtNoticeList.Page> {
        val body = FormBody.Builder()
            .add("type", "0")
            .add("notice_type", "0")
            .add("lastValue", lastId)
            .add("sort", "0")
            .add("folderUUID", "")
            .add("kw", "")
            .add("startTime", "")
            .add("endTime", "")
            .add("gKw", "")
            .add("gName", "")
            .add("year", "")
            .add("tag", "")
            .add("fidsCode", "")
            .add("filterSenderPuids", "")
            .add("filterTags", "")
            .build()
        val req = baseRequest(XxtNoticeList.LIST_URL, cookie)
            .post(body)
            .build()
        return execute(req, "表单")
    }

    private fun getPage(cookie: String, lastId: String): NetResult<XxtNoticeList.Page> {
        val url = if (lastId.isBlank()) XxtNoticeList.LIST_URL
        else XxtNoticeList.LIST_URL + "?lastId=" + lastId
        val req = baseRequest(url, cookie).get().build()
        return execute(req, "旧")
    }

    private fun baseRequest(url: String, cookie: String): Request.Builder = Request.Builder()
        .url(url)
        .header("User-Agent", UA)
        .header("Cookie", cookie)
        .header("Accept", "application/json, text/plain, */*")
        .header("Referer", REFERER)
        .header("X-Requested-With", "XMLHttpRequest")

    private fun execute(req: Request, label: String): NetResult<XxtNoticeList.Page> {
        return try {
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                when {
                    !resp.isSuccessful -> NetResult.Failed("${label}接口回了 HTTP " + resp.code)
                    text.isBlank() -> NetResult.Failed("${label}回包是空的")
                    text.trimStart().startsWith("<") ->
                        NetResult.NeedLogin("${label}接口回了网页而不是数据（学习通会话过期了，重新登录一次）")
                    else -> {
                        val page = XxtNoticeList.parsePageOrNull(text)
                        if (page != null) {
                            NetResult.ok(page)
                        } else {
                            NetResult.Failed("${label}回包不是收件箱 JSON（" + text.length + " 字节，可能接口变了）")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            NetResult.Failed(
                "连不上通知服务器（${label}）：" + (e.message ?: e.javaClass.simpleName),
                e
            )
        }
    }
}
