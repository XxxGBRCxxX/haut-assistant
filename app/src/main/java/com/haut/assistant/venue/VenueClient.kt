package com.haut.assistant.venue

import android.content.Context
import com.haut.assistant.net.api.XxtSession
import com.haut.assistant.xxt.XxtAccountStore
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 场馆预约的会话与探测（2026-12-08）。
 *
 * ## 凭什么能进这个页面
 *
 * `office.chaoxing.com` 与 `mobilelearn.chaoxing.com` 是同一套登录（`passport2`），
 * 所以学习通签到用的那份 Cookie 请求头（`_uid=..; fid=..; uf=..; _d=..`，见 `XxtSession`）
 * 拿来访问场馆预约页是成立的 —— 未登录时服务器直接 302 到 `passport2.chaoxing.com/login`，
 * 我们据此判断「登录失效」，**而不是去解析页面里的文字**。
 *
 * ## 为什么先只做「探测」
 *
 * 预约表单的字段名（场地 id、日期、时段 id）必须先登进去看一张真页面才知道。所以这里的
 * [probe] 只做三件事：带走 Cookie 请求一次、报告最终落到了哪个地址、把页面里认得出的线索
 * （场地名、id 字段、表单 action）挑出来。**认不出就说认不出**，不编一套参数去 POST。
 */
class VenueClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 探测结果。 */
    data class Probe(
        val ok: Boolean,
        val status: Int,
        val finalUrl: String,
        val title: String,
        val hints: List<String>,
        val problem: String
    )

    /**
     * 拿某个学习通账号的会话去探一次预约页。
     *
     * [uname] 为空时用第一个还有效会话的账号。
     */
    fun probe(ctx: Context, uname: String = "", url: String = DEFAULT_URL): Probe {
        val s = sessionOf(ctx, uname)
            ?: return Probe(false, 0, url, "", emptyList(), "没有可用的学习通会话，先去账号页登录")
        val target = VenueGrab.normalizeUrl(url)
            ?: return Probe(false, 0, url, "", emptyList(), "地址只能填 office.chaoxing.com 下的预约页")
        val req = Request.Builder()
            .url(target)
            .header("Cookie", s.header)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml")
            .get()
            .build()
        return try {
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                val finalUrl = res.request.url.toString()
                val login = finalUrl.contains("passport2.chaoxing.com/login")
                val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
                    .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                Probe(
                    ok = res.isSuccessful && !login,
                    status = res.code,
                    finalUrl = finalUrl,
                    title = title,
                    hints = hintsOf(body),
                    problem = when {
                        login -> "登录失效：服务器把请求转到了登录页"
                        res.code == 404 -> "这个地址在超星那边是 404：页脚没有挂在这台机器上，换用户实际点开的那个链接"
                        res.code !in 200..299 -> "服务器回了 HTTP " + res.code
                        else -> ""
                    }
                )
            }
        } catch (e: Exception) {
            Probe(false, 0, target, "", emptyList(), "连不上：${e.javaClass.simpleName}")
        }
    }

    /** 从页面里挑线索：id 字段、场地名、表单 action。只挑认得出的，挑不到就空。 */
    fun hintsOf(body: String): List<String> {
        val out = LinkedHashSet<String>()
        val keys = listOf("venueId", "venue_id", "siteId", "site_id", "venueSiteId", "appointId", "timeId", "slotId")
        for (k in keys) {
            if (Regex("[\"']$k[\"']\\s*[:=]").containsMatchIn(body)) out.add("有字段 $k")
        }
        Regex("<form[^>]*action=[\"']([^\"']+)[\"']").findAll(body).take(3).forEach {
            out.add("表单 action：${it.groupValues[1]}")
        }
        Regex("/front/[a-zA-Z0-9_/-]{3,40}").findAll(body).map { it.value }.distinct().take(6)
            .forEach { out.add("路径 $it") }
        return out.toList()
    }

    /** 取会话；没指定账号就用第一个还能用的。 */
    fun sessionOf(ctx: Context, uname: String): XxtSession.Saved? {
        val accounts = XxtAccountStore.list(ctx)
        val pick = if (uname.isNotBlank()) accounts.firstOrNull { it.uname == uname } else accounts.firstOrNull()
        val name = pick?.uname ?: uname
        if (name.isBlank()) return null
        return XxtAccountStore.session(ctx, name)
    }

    companion object {
        /**
         * 默认探测地址用**能打开的那一条**（`reserve/item/index?...`）。
         *
         * 2026-12-13 用户截图：`/front/web/venue/appoint` 在超星那边是 404，
         * 探它只会得到「这个地址在超星那边是 404」，白跑一趟。这条地址里的
         * `enc/wfwEnc/code` 是会过期的短票，过期后页面自己跳登录 —— 到时把新地址贴进来即可。
         */
        val DEFAULT_URL: String = com.haut.assistant.campus.XgxtPages.SPORTS.url

        /** 与 ``XxtSignApi`` 同一套 UA（学习通认这个尾巴）。 */
        val UA: String = com.haut.assistant.net.api.XxtSignApi.NATIVE_UA
    }
}
