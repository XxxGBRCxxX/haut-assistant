package com.haut.assistant.platform

import android.content.Context
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * iTEST（外研社）只读概览。
 *
 * 登录走 `sso.unipus.cn` 的统一身份接口：手机号与密码先用平台页面同一套 AES-CBC
 * 参数加密成大写十六进制，再把 service ticket 换到 `itestcloud.unipus.cn` 的会话 Cookie。
 * 密码只在这一次请求里出现，不落盘；落盘的只有会话 Cookie（[SecureStore]）。
 * 所有方法都会发网，调用方放在 IO 线程。
 */
class ItestApi(private val ctx: Context) {

    private val jar = Jar()

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .cookieJar(jar)
        .build()

    fun hasSession(): Boolean = jar.sessionHeader().isNotBlank()

    fun logout() {
        jar.clearTarget()
        runCatching { SecureStore.putCookie(ctx, KEY_COOKIE, "") }
    }

    /** 读学生汇总；未登录或会话失效回 [NetResult.NeedLogin]。 */
    fun summary(): NetResult<ItestSummary> {
        if (!hasSession()) return NetResult.NeedLogin("还没登录 iTEST，先输入学号手机号和密码登录。")
        val req = Request.Builder()
            .url(SUMMARY)
            .header("User-Agent", UA)
            .header("Referer", "https://itestcloud.unipus.cn/utest/itest/s/exam")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/plain, */*")
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.code == 403) {
                    NetResult.NeedLogin("iTEST 登录已失效（HTTP ${resp.code}），请重新登录。")
                } else if (resp.code !in 200..299) {
                    NetResult.Rejected(resp.code, "iTEST 汇总接口回了 HTTP ${resp.code}，稍后再试。")
                } else {
                    ItestParse.parseSummary(body)
                }
            }
        } catch (e: Exception) {
            NetResult.Failed("没连上 iTEST：${e.message ?: "网络不可用"}", e)
        }
    }

    /** 读考试列表（只读分页）。未登录或会话失效回 [NetResult.NeedLogin]。 */
    fun exams(pageSize: Int = 20, curPage: Int = 1): NetResult<ItestExamPage> {
        if (!hasSession()) return NetResult.NeedLogin("还没登录 iTEST，先输入手机号/账号和密码。")
        val n = pageSize.coerceIn(1, 50)
        val body = "{\"curPage\":" + curPage.coerceAtLeast(1) + ",\"pageSize\":" + n + "}"
        val req = Request.Builder()
            .url(EXAM_LIST)
            .header("User-Agent", UA)
            .header("Referer", "https://itestcloud.unipus.cn/utest/itest/s/exam")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/plain, */*")
            .post(body.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                when {
                    resp.code == 401 || resp.code == 403 -> NetResult.NeedLogin("iTEST 登录已失效（HTTP ${resp.code}），请重新登录。")
                    resp.code !in 200..299 -> NetResult.Rejected(resp.code, "iTEST 考试列表回了 HTTP ${resp.code}，稍后再试。")
                    else -> ItestExamParse.parse(text)
                }
            }
        } catch (e: Exception) {
            NetResult.Failed("没连上 iTEST：${e.message ?: "网络不可用"}", e)
        }
    }

    /**
     * 用账号密码换 iTEST 会话。成功后直接返回第一份概览，省一次点击。
     * 密码错、要验证码等平台明确拒绝的情形回 [NetResult.Rejected] 并带上原话。
     */
    fun login(username: String, password: String): NetResult<ItestSummary> {
        val user = username.trim()
        if (user.isEmpty() || password.isEmpty()) {
            return NetResult.Rejected(-1, "手机号/账号和密码都要填。")
        }
        val ue = runCatching { ItestCrypto.encrypt(user) }.getOrNull()
            ?: return NetResult.Failed("本机加密组件初始化失败，没能发起登录。")
        val pe = runCatching { ItestCrypto.encrypt(password) }.getOrNull()
            ?: return NetResult.Failed("本机加密组件初始化失败，没能发起登录。")
        val payload = JSONObject()
            .put("username", ue)
            .put("password", pe)
            .put("service", SERVICE)
            .toString()
        return try {
            // 先访问登录页拿 SSO 会话（部分风控要求先有 JSESSIONID）
            runCatching { http.newCall(Request.Builder().url(LOGIN_PAGE).header("User-Agent", UA).build()).execute().close() }
            val res = http.newCall(
                Request.Builder()
                    .url(LOGIN_API)
                    .header("User-Agent", UA)
                    .header("Referer", LOGIN_PAGE)
                    .header("Accept", "application/json, text/plain, */*")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            ).execute()
            val text = res.use { it.body?.string().orEmpty() }
            val obj = runCatching { JSONObject(text) }.getOrNull()
                ?: return NetResult.Failed("统一登录接口没回 JSON（HTTP ${res.code}），可能改版或被风控，请去网页登录。")
            val code = obj.optString("code").ifBlank { obj.optString("status") }
            if (code != "0" && code != "200") {
                val msg = firstString(obj, "msg", "message", "errorMessage", "error").ifBlank { "平台没有说明原因" }
                return if (code == "1506" || msg.contains("验证码")) {
                    NetResult.Rejected(1506, "平台要求图形验证码：$msg。请点「打开官方网页」登录一次，再回来读。")
                } else {
                    NetResult.Rejected(code.toIntOrNull() ?: -1, "iTEST 登录没通过：$msg（code ${code.ifBlank { "?" }}）")
                }
            }
            val ticket = ticketOf(obj)
            if (ticket.isNotEmpty()) {
                followTicket(ticket)
            } else {
                // 有些版本不在 JSON 里直接给票，而是用刚拿到的 TGC 去登录页换 302 ticket
                val loc = runCatching { locationOfService() }.getOrNull().orEmpty()
                val t = ticketIn(loc)
                if (t.isNotEmpty()) followTicket(t)
            }
            // 无论票在哪一步换到，最终以 itestcloud 会话 Cookie 与汇总接口为准
            val sum = summary()
            if (sum is NetResult.Ok) {
                jar.persist()
                sum
            } else {
                sum
            }
        } catch (e: Exception) {
            NetResult.Failed("没连上统一登录：${e.message ?: "网络不可用"}", e)
        }
    }

    private fun followTicket(ticket: String) {
        val url = SERVICE + "&ticket=" + URLEncoder.encode(ticket, "UTF-8")
        runCatching {
            http.newCall(Request.Builder().url(url).header("User-Agent", UA).header("Referer", LOGIN_PAGE).build())
                .execute().use { it.body?.string() }
        }
        jar.persist()
    }

    private fun locationOfService(): String? {
        val noFollow = http.newBuilder().followRedirects(false).build()
        return noFollow.newCall(Request.Builder().url(SERVICE).header("User-Agent", UA).build()).execute().use { r ->
            r.header("Location") ?: ""
        }
    }

    private fun ticketIn(text: String): String =
        Regex("[?&]ticket=([^&#\\s]+)").find(text)?.groupValues?.getOrNull(1).orEmpty()

    private fun firstString(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val s = o.optString(k).trim()
            if (s.isNotEmpty() && !s.startsWith("{")) return s
        }
        return ""
    }

    /** 在登录回包里任意一层找 ticket / serviceTicket / redirectUrl 里的 ticket。 */
    private fun ticketOf(node: Any?): String {
        when (node) {
            is JSONObject -> {
                for (k in listOf("ticket", "serviceTicket", "ST")) {
                    if (node.has(k) && !node.isNull(k)) {
                        val v = node.optString(k).trim()
                        if (v.startsWith("ST-")) return v
                    }
                }
                val it = node.keys()
                while (it.hasNext()) {
                    val found = ticketOf(node.opt(it.next()))
                    if (found.isNotEmpty()) return found
                }
            }
            is org.json.JSONArray -> for (i in 0 until node.length()) {
                val found = ticketOf(node.opt(i))
                if (found.isNotEmpty()) return found
            }
            is String -> return ticketIn(node).let { raw ->
                if (raw.isEmpty()) "" else runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
        }
        return ""
    }

    private inner class Jar : CookieJar {
        private val cookies = LinkedHashMap<String, Cookie>()

        init {
            val saved = SecureStore.cookieOf(ctx, KEY_COOKIE)
            for (part in saved.split(';')) {
                val kv = part.trim().split('=', limit = 2)
                if (kv.size != 2 || kv[0].isBlank()) continue
                runCatching {
                    Cookie.Builder().domain(TARGET_HOST).path("/").name(kv[0].trim()).value(kv[1].trim()).build()
                }.getOrNull()?.let { cookies[key(it)] = it }
            }
        }

        private fun key(c: Cookie): String = c.domain + "|" + c.path + "|" + c.name

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (c in cookies) this.cookies[key(c)] = c
            persist()
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.values.filter { it.matches(url) }

        fun sessionHeader(): String = cookies.values
            .filter { it.domain.trimStart('.') == TARGET_HOST || it.domain.trimStart('.').endsWith(".unipus.cn") && it.name == "jwt" }
            .joinToString("; ") { it.name + "=" + it.value }

        fun persist() {
            // SSO 与 itestcloud 的 Cookie 都要留：只存 TARGET_HOST 时，.unipus.cn 域下的
            // jwt / SSO 会话下次启动就丢，表现为「刚登录完，过一会儿又让重登」。
            val header = cookies.values
                .filter { it.domain.trimStart('.').endsWith("unipus.cn") || it.domain == TARGET_HOST }
                .joinToString("; ") { it.name + "=" + it.value }
            if (header.isNotEmpty()) runCatching { SecureStore.putCookie(ctx, KEY_COOKIE, header) }
        }

        fun clearTarget() {
            cookies.keys.removeAll { k ->
                k.startsWith("." + TARGET_HOST) || k.startsWith(TARGET_HOST) || k.endsWith("unipus.cn")
            }
        }
    }

    companion object {
        const val TARGET_HOST = "itestcloud.unipus.cn"
        const val SERVICE = "https://itestcloud.unipus.cn/utest/itest/login?_rp=%2Fitest%2Fx%3D1797498094772"
        const val LOGIN_API = "https://sso.unipus.cn/sso/0.1/sso/cip/login"
        const val SUMMARY = "https://itestcloud.unipus.cn/utest/itest-mobile-api/student/summary?requestType=3"
        const val EXAM_LIST = "https://itestcloud.unipus.cn/utest/itest-mobile-api/student/exam/list"
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
        const val KEY_COOKIE = "res.itest.cookie"
        val LOGIN_PAGE: String = "https://sso.unipus.cn/sso/login?service=" + URLEncoder.encode(SERVICE, "UTF-8")
    }
}

/** 统一登录页的字段加密：AES-128-CBC/PKCS5，密文转大写十六进制。 */
object ItestCrypto {
    private val KEY = hex("8AD70B641C024C7ADA2ECD082EC0334F")
    private val IV = hex("0102030405060708090A0B0C0D0E0F10")

    private fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i ->
        s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(KEY, "AES"), IvParameterSpec(IV))
        return cipher.doFinal(plain.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }
    }
}
