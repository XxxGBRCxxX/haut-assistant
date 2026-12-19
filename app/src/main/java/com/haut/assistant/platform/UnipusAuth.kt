package com.haut.assistant.platform

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import com.haut.assistant.campus.UnipusToken
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * U校园（外研社统一认证 USSO）原生密码登录（2026-12-19 实测）。
 *
 * 1. POST https://sso.unipus.cn/sso/0.1/sso/cip/login
 *    body {service, username:<AES>, password:<AES>, remember:true}
 *    用户名和密码都先用 AES-128-CBC/PKCS7 加密再转大写十六进制：
 *    密钥 8AD70B641C024C7ADA2ECD082EC0334F，IV = 字节 1..16。
 * 2. GET https://sso.unipus.cn/sso/serviceTicket/validate?service=...&ticket=...
 *    拿回 {jwt, rt}；jwt 里的 openId 就是后续所有 U校园接口要的 u-openid。
 *
 * 这里只做登录换票，不提交学习进度、不写作业。
 */
object UnipusAuth {
    const val SSO_HOST = "sso.unipus.cn"
    const val SERVICE = "https://uai.unipus.cn/portal"
    const val LOGIN_URL = "https://$SSO_HOST/sso/0.1/sso/cip/login"
    const val VALIDATE_URL = "https://$SSO_HOST/sso/serviceTicket/validate"
    const val KEY_REFRESH = "unipus.refresh"
    const val KEY_OPEN_ID = "unipus.openid"

    private const val AES_KEY_HEX = "8AD70B641C024C7ADA2ECD082EC0334F"
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    data class Session(
        val jwt: String,
        val refreshToken: String,
        val openId: String,
        val nickname: String
    )

    /** 纯算法：AES-128-CBC/PKCS7 后转大写十六进制；单测可直接验。 */
    fun encrypt(plain: String): String {
        val key = hex(AES_KEY_HEX)
        val iv = ByteArray(16) { (it + 1).toByte() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val out = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return out.joinToString("") { "%02X".format(it) }
    }

    private fun hex(s: String): ByteArray {
        require(s.length % 2 == 0)
        return ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** 密码登录并保存会话；失败时区分账号/密码被拒与网络错误。 */
    fun login(ctx: Context, account: String, password: String): NetResult<Session> {
        val user = account.trim()
        if (user.isBlank() || password.isBlank()) {
            return NetResult.Failed("请先填写 U校园 账号和密码")
        }
        val rs = runCatching {
            val body = JSONObject()
                .put("service", SERVICE)
                .put("username", encrypt(user))
                .put("password", encrypt(password))
                .put("remember", true)
                .toString()
            val req = Request.Builder()
                .url(LOGIN_URL)
                .post(body.toRequestBody(JSON))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Origin", "https://uai.unipus.cn")
                .header("Referer", "https://uai.unipus.cn/portal/sso/login")
                .header("User-Agent", UA)
                .build()
            val (code, text) = http.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
            if (code !in 200..299) {
                return@runCatching NetResult.Rejected(code, "U校园登录接口返回 HTTP $code")
            }
            val j = JSONObject(text)
            if (j.optString("code") != "0") {
                val why = j.optString("msg").ifBlank { j.optString("message") }.ifBlank { "账号或密码没通过" }
                return@runCatching NetResult.Rejected(code, "U校园登录没成功：$why")
            }
            val r = j.optJSONObject("rs") ?: JSONObject()
            val ticket = r.optString("serviceTicket")
            if (ticket.isBlank()) {
                return@runCatching NetResult.Rejected(code, "U校园登录没成功：回包里没有 serviceTicket")
            }
            val url = Uri.parse(VALIDATE_URL).buildUpon()
                .appendQueryParameter("service", SERVICE)
                .appendQueryParameter("ticket", ticket)
                .build().toString()
            val vreq = Request.Builder().url(url).get().header("User-Agent", UA)
                .header("Referer", "https://uai.unipus.cn/portal/sso/login").build()
            val vtext = http.newCall(vreq).execute().use { it.body?.string().orEmpty() }
            val vj = JSONObject(vtext)
            val vr = vj.optJSONObject("rs") ?: JSONObject()
            val jwt = vr.optString("jwt").ifBlank { r.optString("jwt") }
            val rt = vr.optString("rt").ifBlank { r.optString("rt") }
            val openId = UnipusToken.openId(jwt)
            if (jwt.isBlank() || openId.isBlank()) {
                return@runCatching NetResult.NeedLogin("U校园登录回包里没有可用的 jwt / openId，请重试")
            }
            val nick = r.optString("nickname").ifBlank { r.optString("fullname") }.ifBlank { user }
            NetResult.Ok(Session(jwt, rt, openId, nick))
        }.getOrElse { e ->
            NetResult.Failed("连接 U校园 登录服务失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val result = rs
        if (result is NetResult.Ok) {
            saveSession(ctx, result.data)
        }
        return result
    }

    private fun saveSession(ctx: Context, s: Session) {
        val cookie = "jwt=" + s.jwt
        runCatching { SecureStore.putCookie(ctx, UnipusApi.HOST, cookie) }
        runCatching { SecureStore.putCookie(ctx, UnipusApi.SSO_HOST, cookie) }
        runCatching { SecureStore.putCookie(ctx, "uai.unipus.cn", cookie) }
        runCatching { SecureStore.putCookie(ctx, KEY_REFRESH, s.refreshToken) }
        runCatching { SecureStore.putCookie(ctx, KEY_OPEN_ID, s.openId) }
        // 网页兜底登录：只给 .unipus.cn 写 jwt，不覆盖其它平台 Cookie。
        runCatching {
            val cm = CookieManager.getInstance()
            for (h in listOf("https://uai.unipus.cn", "https://ucloud.unipus.cn", "https://sso.unipus.cn")) {
                cm.setCookie(h, "jwt=${s.jwt}; path=/; domain=.unipus.cn")
            }
            cm.flush()
        }
    }
}
