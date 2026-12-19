package com.haut.assistant.platform

import android.content.Context
import android.net.Uri
import com.haut.assistant.campus.UnipusCourseProgress
import com.haut.assistant.campus.UnipusProgressParse
import com.haut.assistant.campus.UnipusToken
import com.haut.assistant.net.NetResult
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * U校园课程任务点与学习进度（只读）。协议见 [com.haut.assistant.campus.UnipusProgressParse]。
 * 只读取，不提交任何内容、不改学习进度。
 */
class UnipusProgressApi(private val ctx: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun load(instanceId: String): NetResult<UnipusCourseProgress> {
        val instance = instanceId.trim()
        if (instance.isBlank()) return NetResult.Failed("这门教材没有课程实例 ID，读不到任务点")
        val ck = UnipusApi(ctx).savedCookie()
        val jwt = UnipusToken.jwtFromCookie(ck)
        if (jwt.isBlank()) return NetResult.NeedLogin("还没登录 U校园，先在统一登录或本页登录")
        val openId = UnipusToken.openId(jwt).ifBlank {
            runCatching { com.haut.assistant.data.prefs.SecureStore.cookieOf(ctx, UnipusAuth.KEY_OPEN_ID) }.getOrDefault("")
        }
        if (openId.isBlank()) return NetResult.NeedLogin("U校园登录票据里没有 openId，请重新登录")
        val token = annotatorToken(openId)
            ?: return NetResult.Failed("U校园 openId 不是 32 位十六进制，无法签名进度请求")
        val headers = HashMap<String, String>()
        headers["Authorization"] = jwt
        headers["Cookie"] = "jwt=$jwt"
        headers["u-app-id"] = "39"
        headers["u-openid"] = openId
        headers["u-platform"] = "2"
        headers["Accept"] = "application/json, text/plain, */*"
        headers["Content-Type"] = "application/json;charset=UTF-8"
        headers["X-Requested-With"] = "XMLHttpRequest"
        headers["Origin"] = "https://ucontent.unipus.cn"
        headers["Referer"] = "https://ucontent.unipus.cn/"
        headers["x-annotator-auth-token"] = token
        headers["User-Agent"] = UA

        val safeInstance = Uri.encode(instance, ":+-")
        val treeUrl = "https://ucontent.unipus.cn/course/api/course/$safeInstance/default"
        val treeBody = get(treeUrl, headers)
        if (treeBody is Fetch.Fail) return treeBody.result
        val treeText = (treeBody as Fetch.Ok).text
        val units = UnipusProgressParse.tree(treeText)
            ?: return shapeError(treeText, "课程树")
        if (units.isEmpty()) return NetResult.Failed("U校园课程树里没有单元")
        val states = HashMap<String, Map<String, UnipusProgressParse.LeafState>>()
        for (u in units) {
            val url = "https://ucontent.unipus.cn/course/api/v2/course_progress/" +
                "$safeInstance/${Uri.encode(u.id)}/${Uri.encode(openId)}/default/"
            val res = get(url, headers)
            if (res is Fetch.Fail) return res.result
            val text = (res as Fetch.Ok).text
            val j = runCatching { JSONObject(text) }.getOrNull()
                ?: return NetResult.Failed("U校园任务点进度回了非 JSON 内容")
            val code = j.optInt("code", -1)
            if (code != 0) {
                if (code == 2 || code == 401) return NetResult.NeedLogin("U校园登录态已失效，请重新登录")
                val msg = j.optString("msg").ifBlank { j.optString("message") }
                return NetResult.Rejected(200, "U校园任务点进度没读到：" + msg.ifBlank { "code=$code" })
            }
            states[u.id] = UnipusProgressParse.progress(text)
        }
        return NetResult.Ok(UnipusProgressParse.merge(units, states))
    }

    private sealed class Fetch {
        data class Ok(val text: String) : Fetch()
        data class Fail(val result: NetResult<Nothing>) : Fetch()
    }

    private fun get(url: String, headers: Map<String, String>): Fetch {
        return try {
            val b = Request.Builder().url(url).get()
            headers.forEach { (k, v) -> b.header(k, v) }
            http.newCall(b.build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                when {
                    r.code == 401 || r.code == 403 ->
                        Fetch.Fail(NetResult.NeedLogin("U校园登录态已失效，请重新登录"))
                    r.code !in 200..299 ->
                        Fetch.Fail(NetResult.Rejected(r.code, "U校园进度接口返回 HTTP ${r.code}"))
                    text.isBlank() ->
                        Fetch.Fail(NetResult.Failed("U校园进度接口回了空内容"))
                    else -> {
                        val j = runCatching { JSONObject(text) }.getOrNull()
                        if (j == null) Fetch.Fail(NetResult.Failed("U校园进度接口回了非 JSON 内容"))
                        else Fetch.Ok(text)
                    }
                }
            }
        } catch (e: Throwable) {
            Fetch.Fail(NetResult.Failed("连接 U校园 进度接口失败：" + (e.message ?: e.javaClass.simpleName), e))
        }
    }

    private fun shapeError(body: String, what: String): NetResult<Nothing> {
        val j = runCatching { JSONObject(body) }.getOrNull()
        val code = j?.optInt("code", -1) ?: -1
        if (code == 2 || code == 401) return NetResult.NeedLogin("U校园登录态已失效，请重新登录")
        val msg = j?.optString("msg").orEmpty().ifBlank { j?.optString("message").orEmpty() }
        return NetResult.Failed("U校园${what}回包结构变了" + if (msg.isNotBlank()) "：$msg" else "（code=$code）")
    }

    companion object {
        private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private const val ANNOTATOR_SECRET = "a824b379f126b8b7aa5e33dee83fb0a05aa7462c"
        private const val ANNOTATOR_ISS = "c4f772063dcfa98e9c50"
        private const val ANNOTATOR_AUD = "edx.unipus.cn"

        private fun b64(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun b64(s: String): String = b64(s.toByteArray(StandardCharsets.UTF_8))

        /** 现签 x-annotator-auth-token（HS256）；格式与 U校园 前端/实测脚本一致。 */
        fun annotatorToken(openId: String, nowMs: Long = System.currentTimeMillis()): String? {
            val oid = openId.trim()
            if (oid.length != 32 || oid.any { it !in "0123456789abcdefABCDEF" }) return null
            val exp = nowMs + 30 * 60 * 1000L
            val head = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}"
            // 键按字典序：aud, exp, iss, open_id（与实测 sort_keys=True 一致）。
            val body = "{\"aud\":\"$ANNOTATOR_AUD\",\"exp\":$exp,\"iss\":\"$ANNOTATOR_ISS\",\"open_id\":\"$oid\"}"
            val input = b64(head) + "." + b64(body)
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(ANNOTATOR_SECRET.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
            val sig = mac.doFinal(input.toByteArray(StandardCharsets.US_ASCII))
            return input + "." + b64(sig)
        }
    }
}
