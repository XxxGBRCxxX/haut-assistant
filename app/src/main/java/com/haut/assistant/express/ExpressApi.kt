package com.haut.assistant.express

import com.haut.assistant.net.NetResult
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 快递 100 的公开查询端点。它不要求 key，但只做单号查询。
 *
 * `temp` 是网页端防缓存参数；`phone` 可为空（顺丰、中通的部分单号会要求手机号后四位，
 * 这里没有收集，接口拒绝时把原因原样带回界面，不猜结果）。
 */
object ExpressApi {
    private const val ENDPOINT = "https://www.kuaidi100.com/query"

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun queryOne(
        number: String,
        com: String,
        customer: String = "",
        key: String = ""
    ): Pair<NetResult<ExpressShipment>, String> {
        val req = if (ExpressProtocol.hasKey(customer, key)) {
            val param = ExpressProtocol.signedParam(number, com)
            val form = FormBody.Builder()
                .add("customer", customer.trim())
                .add("sign", ExpressProtocol.signedSign(param, key.trim(), customer.trim()))
                .add("param", param)
                .build()
            Request.Builder()
                .url(ExpressProtocol.AUTH_ENDPOINT)
                .header("User-Agent", ExpressProtocol.USER_AGENT)
                .header("Referer", ExpressProtocol.REFERER)
                .header("Accept", "application/json,text/plain,*/*")
                .post(form)
                .build()
        } else {
            val url = ExpressProtocol.requestUrl(
                number = number,
                company = com,
                temp = ExpressProtocol.tempParam(Math.random())
            )
            Request.Builder()
                .url(url)
                .header("User-Agent", ExpressProtocol.USER_AGENT)
                .header("Referer", ExpressProtocol.REFERER)
                .header("Accept", "application/json,text/plain,*/*")
                .build()
        }
        return try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (ExpressCore.looksLikePlaceholder(body, number)) {
                    return NetResult.Rejected(
                        422,
                        "快递平台返回的是占位演示轨迹（不是真实物流），已丢弃。请用快递公司官方渠道核对单号。"
                    ) to body
                }
                val parsed = ExpressCore.parse(body, number, com)
                val problem = ExpressProtocol.failure(resp.code, body, parsed != null)
                if (parsed != null) {
                    NetResult.Ok(parsed) to body
                } else {
                    val code = if (resp.code == 401 || resp.code == 403 || resp.code >= 500) resp.code else 404
                    NetResult.Rejected(code, problem ?: ExpressCore.failureMessage(body)) to body
                }
            }
        } catch (e: Exception) {
            NetResult.Failed("没连上快递平台：${e.message ?: "网络不可用"}", e) to ""
        }
    }

    /** 指定公司查询；customer 与 key 都非空时走官方签名接口，否则回退公开免 key 查询。 */
    fun query(number: String, com: String, customer: String = "", key: String = ""): NetResult<ExpressShipment> =
        queryOne(number, com, customer, key).first

    /**
     * 自动识别：先按单号前缀有把握的公司，再依次试几家主流公司。
     * 只有回包真带轨迹才算命中；全部拒绝时如实说没查到，不编造物流节点。
     */
    fun auto(number: String, customer: String = "", key: String = ""): NetResult<ExpressShipment> {
        var last: NetResult<ExpressShipment>? = null
        for (c in ExpressCore.candidates(number).take(8)) {
            val r = queryOne(number, c.code, customer, key).first
            if (r is NetResult.Ok) return r
            if (r is NetResult.Failed) return r
            if (r is NetResult.Rejected && r.code == 422) return r
            last = r
        }
        return when (val l = last) {
            is NetResult.Rejected -> NetResult.Rejected(404, "自动识别没查到这条单号：${l.message}。可以手动选快递公司再试。")
            else -> l ?: NetResult.Rejected(404, "没查到这条单号，核对后再试")
        }
    }
}
