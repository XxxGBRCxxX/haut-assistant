package com.haut.assistant.express

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * 快递 100 公开查询端点的协议层：请求地址、请求头与失败分类。
 *
 * 只负责单号查询；手机号查件需要官方短信验证，不在这里拼参数。
 */
object ExpressProtocol {
    const val ENDPOINT = "https://www.kuaidi100.com/query"
    const val AUTH_ENDPOINT = "https://poll.kuaidi100.com/poll/query.do"
    const val REFERER = "https://www.kuaidi100.com/"
    const val REGISTER_URL = "https://api.kuaidi100.com/register"

    /** 使用稳定的移动端浏览器 UA，避免默认 OkHttp UA 被当作脚本。 */
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36"

    /**
     * 组装单号查询地址。
     *
     * `temp` 是网页端防缓存参数，固定 6 位小数；`phone` 只在调用方确有后四位时传入，
     * 没有就传空串，不拿手机号整串去查。
     */
    fun requestUrl(number: String, company: String, temp: String, phone: String = ""): HttpUrl =
        ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("type", company)
            .addQueryParameter("postid", ExpressCore.normalize(number))
            .addQueryParameter("temp", temp)
            .addQueryParameter("phone", phone)
            .build()


    /**
     * 官方实时查询签名：sign = MD5(param + key + customer)，32 位大写。
     * 参数 JSON 只包含 alnum 编码的快递公司与规范化单号，不插入用户自由文本。
     */
    fun signedParam(number: String, company: String): String =
        "{\"com\":\"" + company.trim().lowercase() + "\",\"num\":\"" +
            ExpressCore.normalize(number) + "\"}"

    fun signedSign(param: String, key: String, customer: String): String {
        val md = java.security.MessageDigest.getInstance("MD5")
        val bytes = md.digest((param + key + customer).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02X".format(it) }
    }

    fun hasKey(customer: String, key: String): Boolean =
        customer.trim().isNotBlank() && key.trim().isNotBlank()

    /** 防缓存参数：0 到 1 之间的 6 位小数。 */
    fun tempParam(random: Double): String =
        "%.6f".format(java.util.Locale.US, random.coerceIn(0.0, 0.999999))

    /**
     * 把 HTTP 状态与回包分类成一句人话。
     *
     * 已解析出轨迹时返回 null；否则 401/403 说平台拒绝，5xx 说平台自己出错，
     * 其他情况交给回包里的 message，认不出再给通用说明。
     */
    fun failure(httpCode: Int, body: String, parsed: Boolean): String? {
        if (parsed) return null
        return when {
            httpCode == 401 || httpCode == 403 ->
                "快递平台拒绝了这次请求（HTTP $httpCode），稍后再试"
            httpCode >= 500 ->
                "快递平台自己出错了（HTTP $httpCode），稍后再试"
            else -> ExpressCore.failureMessage(body)
        }
    }
}
