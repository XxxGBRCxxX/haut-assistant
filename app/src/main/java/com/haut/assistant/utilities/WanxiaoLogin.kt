package com.haut.assistant.utilities

import java.util.Base64
import com.haut.assistant.net.NetResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 完美校园手机号 + 密码登录（本地协议研究实现）。
 *
 * 流程：本地生成 RSA 1024 密钥对 -> exchangeSecretkey 换回用 RSA 加密的
 * session / 3DES key -> 用 3DES 加密每个密码字符与登录参数 -> loginnew。
 * 登录成功会把官方 App 的同设备会话挤下线，界面必须提示这一点。
 * 不在日志里输出密码、3DES 明文或 session。
 */
object WanxiaoLogin {

    const val EXCHANGE_URL = "https://server.17wanxiao.com/campus/cam_iface46/exchangeSecretkey.action"
    const val LOGIN_URL = "https://server.17wanxiao.com/campus/cam_iface46/loginnew.action"
    private const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 6 Build/TQ3A.230805.001; wv) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/114.0.5735.196 Mobile Safari/537.36 Wanxiao/5.8.6"
    private const val IV = "66666666"

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun aesKey(key: String): SecretKeySpec {
        val raw = key.toByteArray(StandardCharsets.UTF_8)
        require(raw.size >= 24) { "完美校园返回的密钥长度不对" }
        return SecretKeySpec(raw.copyOf(24), "DESede")
    }

    /** 3DES/CBC/PKCS5，密钥取 24 字节，IV 固定 66666666。 */
    fun encrypt3Des(text: String, key: String): String {
        val cipher = Cipher.getInstance("DESede/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey(key), IvParameterSpec(IV.toByteArray(StandardCharsets.UTF_8)))
        return Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray(StandardCharsets.UTF_8)))
    }

    /** 密码的每个字符各自 3DES 再 base64，服务端按这个数组逐字解。 */
    fun encryptPassword(password: String, key: String): String {
        val out = StringBuilder("[")
        password.forEachIndexed { i, c ->
            if (i > 0) out.append(',')
            out.append('"').append(encrypt3Des(c.toString(), key)).append('"')
        }
        return out.append(']').toString()
    }

    fun sign(body: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(body.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** exchangeSecretkey 回包：base64 -> RSA/PKCS1 解密 -> JSON（session + key）。 */
    fun decryptExchange(body: String, privateKey: PrivateKey): JSONObject {
        val clean = body.trim().trim('"').replace("\\s+".toRegex(), "")
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, privateKey)
        val plain = cipher.doFinal(Base64.getDecoder().decode(clean))
        return JSONObject(String(plain, StandardCharsets.UTF_8))
    }

    private fun post(url: String, body: String, sign: String? = null): Pair<Int, String> {
        val b = Request.Builder().url(url).post(body.toRequestBody(jsonType))
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/json;charset=UTF-8")
        if (sign != null) b.header("campusSign", sign)
        http.newCall(b.build()).execute().use { return it.code to it.body?.string().orEmpty() }
    }

    fun login(phoneIn: String, password: String): NetResult<String> {
        val phone = phoneIn.trim()
        if (phone.isBlank() || password.isBlank()) {
            return NetResult.Rejected(0, "先填完美校园手机号和密码")
        }
        return try {
            val gen = KeyPairGenerator.getInstance("RSA")
            gen.initialize(1024)
            val pair = gen.generateKeyPair()
            val pub = Base64.getEncoder().encodeToString(pair.public.encoded)
            val (code1, body1) = post(EXCHANGE_URL, JSONObject().put("key", pub).toString())
            if (code1 !in 200..299) return NetResult.Rejected(code1, "完美校园换密钥失败（HTTP $code1）")
            val secret = runCatching { decryptExchange(body1, pair.private) }.getOrNull()
                ?: return NetResult.Rejected(code1, "完美校园换密钥回包解不开（可能接口已改）")
            val session = secret.optString("session")
            val key = secret.optString("key")
            if (session.isBlank() || key.length < 24) {
                return NetResult.Rejected(code1, "完美校园没有返回登录会话")
            }
            val model = android.os.Build.MODEL.ifBlank { "Android" }
            val args = JSONObject()
                .put("appCode", "M002")
                .put("deviceId", "android-" + android.os.Build.FINGERPRINT)
                .put("netWork", "wifi")
                .put("password", encryptPassword(password, key))
                .put("qudao", "guanwang")
                .put("requestMethod", "cam_iface46/loginnew.action")
                .put("shebeixinghao", model)
                .put("telephoneInfo", model)
                .put("telephoneModel", model)
                .put("systemType", "android")
                .put("type", "1")
                .put("userName", phone)
                .put("wanxiaoVersion", "10462101")
                .put("yunyingshang", "07")
            val data = encrypt3Des(args.toString(), key)
            val upload = JSONObject().put("session", session).put("data", data).toString()
            val (code2, body2) = post(LOGIN_URL, upload, sign(upload))
            if (code2 !in 200..299) return NetResult.Rejected(code2, "完美校园登录服务回了 HTTP $code2")
            val res = runCatching { JSONObject(body2) }.getOrNull()
                ?: return NetResult.Rejected(code2, "完美校园登录回包不是 JSON（可能接口已改）")
            val ok = res.optBoolean("result_", false) || res.optString("result_") == "true"
            if (!ok) {
                val msg = res.optString("message_", res.optString("message", "账号或密码不对，或设备被限制登录")).trim()
                return NetResult.Rejected(code2, msg.ifBlank { "完美校园登录没成功" })
            }
            val token = res.optString("session", session).ifBlank { session }
            NetResult.ok(token)
        } catch (e: Exception) {
            NetResult.Failed("完美校园登录失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** 从密钥里取公钥（供单测/诊断核对算法）；不参与登录主流程。 */
    fun publicKeyOf(privateKey: PrivateKey): String {
        val kf = KeyFactory.getInstance("RSA")
        val priv = PKCS8EncodedKeySpec(privateKey.encoded)
        val k = kf.generatePrivate(priv)
        return Base64.getEncoder().encodeToString(k.encoded)
    }
}
