package com.haut.assistant.utilities

import com.haut.assistant.net.NetResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 完美校园手机号登录（密码登录 + 新设备短信验证码登录）。
 *
 * 流程：本地生成 RSA 1024 -> exchangeSecretkey 换回 RSA 加密的 session / 3DES key
 * -> 3DES(CBC/PKCS5，IV=66666666) 加密参数 -> POST 时带 session/data 与 campusSign。
 * 密码登录走 loginnew.action；新设备验证码登录走 gainMatrixCaptcha543 发送、
 * registerUsersByTelAndLoginNew 提交。登录会挤掉官方 App 的设备会话。
 * 不在日志里输出密码、3DES 明文或 session。
 */
object WanxiaoLogin {

    const val EXCHANGE_URL = "https://server.17wanxiao.com/campus/cam_iface46/exchangeSecretkey.action"
    const val LOGIN_URL = "https://server.17wanxiao.com/campus/cam_iface46/loginnew.action"
    const val CHECK_PHONE_URL = "https://server.17wanxiao.com/campus/cam_iface46/checkBeforeSendRegisterCode.action"
    const val SEND_CODE_URL = "https://server.17wanxiao.com/campus/cam_iface46/gainMatrixCaptcha543.action"
    const val SMS_LOGIN_URL = "https://server.17wanxiao.com/campus/cam_iface46/registerUsersByTelAndLoginNew.action"
    private const val UA = "Dalvik/2.1.0 (Linux; U; Android 5.1.1; HUAWEI MLA-AL10 Build/HUAWEIMLA-AL10)"
    private const val IV = "66666666"
    private const val WANXIAO_VERSION = "10552101"

    private data class Secret(val session: String, val key: String, val pair: KeyPair)

    /** 登录会话；除 token 外的字段可能为空，空时调用方不能猜。 */
    data class Session(
        val token: String,
        val outid: String = "",
        val openid: String = "",
        val userId: String = ""
    )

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

    /** 解密 SMS 登录回包里 base64 的 3DES 数据。 */
    fun decrypt3Des(base64: String, key: String): String {
        val cipher = Cipher.getInstance("DESede/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, aesKey(key), IvParameterSpec(IV.toByteArray(StandardCharsets.UTF_8)))
        val plain = cipher.doFinal(Base64.getDecoder().decode(base64.trim()))
        return String(plain, StandardCharsets.UTF_8)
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

    /** 稳定的设备标识（16 位十六进制），验证码发送与提交必须用同一个。 */
    private fun deviceId(): String =
        MessageDigest.getInstance("SHA-256")
            .digest((android.os.Build.FINGERPRINT + "|" + android.os.Build.MODEL).toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)

    private fun post(url: String, body: String, sign: String? = null): Pair<Int, String> {
        val b = Request.Builder().url(url)
            .post(body.toRequestBody("application/text;charset=UTF-8".toMediaType()))
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/text;charset=UTF-8")
        if (sign != null) b.header("campusSign", sign)
        http.newCall(b.build()).execute().use { return it.code to it.body?.string().orEmpty() }
    }

    private fun handshake(): NetResult<Secret> {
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
            NetResult.ok(Secret(session, key, pair))
        } catch (e: Exception) {
            NetResult.Failed("完美校园换密钥失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** 用当前的 session/key 加密发送一次请求。 */
    private fun encryptedPost(url: String, s: Secret, args: JSONObject): NetResult<JSONObject> {
        val data = encrypt3Des(args.toString(), s.key)
        val upload = JSONObject().put("session", s.session).put("data", data).toString()
        val (code, body) = post(url, upload, sign(upload))
        if (code !in 200..299) return NetResult.Rejected(code, "完美校园回了 HTTP $code")
        val res = runCatching { JSONObject(body) }.getOrNull()
            ?: return NetResult.Rejected(code, "完美校园回包不是 JSON（可能接口已改）")
        val result = res.optBoolean("result_", false) || res.optString("result_") == "true"
        val codeText = res.optString("code_", res.optString("code", "0"))
        val ok = res.optString("code_").isBlank() || codeText == "0"
        if (!ok && !result) {
            val msg = res.optString("message_", res.optString("message", "完美校园没有返回原因")).trim()
            return NetResult.Rejected(code, msg.ifBlank { "完美校园请求没成功" })
        }
        return NetResult.ok(res)
    }

    /** 从登录成功的数据里取 token（data 是 base64 + 3DES，user.token 取前 36 位）。 */
    private fun tokenFrom(res: JSONObject, s: Secret): String? {
        val data = res.optString("data", "")
        if (data.isBlank()) return null
        val plain = runCatching { decrypt3Des(data, s.key) }.getOrNull() ?: return null
        val user = runCatching { JSONObject(plain).optJSONObject("user") }.getOrNull() ?: return null
        val token = user.optString("token", "").trim()
        return if (token.isBlank()) null else token.take(36)
    }

    private fun firstString(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.optString(k, "").trim()
            if (v.isNotBlank()) return v
        }
        return ""
    }

    /** 解开登录回包的 data（3DES），取出 token 与 H5 下单需要的 outid/openid。 */
    private fun sessionFrom(res: JSONObject, s: Secret): Session? {
        val data = res.optString("data", "")
        if (data.isBlank()) return null
        val plain = runCatching { decrypt3Des(data, s.key) }.getOrNull() ?: return null
        val root = runCatching { JSONObject(plain) }.getOrNull() ?: return null
        val user = root.optJSONObject("user") ?: root.optJSONObject("userInfo") ?: root
        val token = firstString(user, "token").ifBlank { firstString(root, "token", "session", "sessionId") }
        if (token.isBlank()) return null
        return Session(
            token = token.take(36),
            outid = firstString(user, "outid", "outId", "out_id", "outUserId", "outUserID"),
            openid = firstString(user, "openid", "openId", "open_id", "openIdStr"),
            userId = firstString(user, "userId", "userid", "id", "usercode", "userCode")
        )
    }

    /** 密码登录并保留完整会话（H5 加密下单需要 outid/openid）。 */
    fun loginSession(phoneIn: String, password: String): NetResult<Session> {
        val phone = phoneIn.trim()
        if (phone.isBlank() || password.isBlank()) {
            return NetResult.Rejected(0, "先填完美校园手机号和密码")
        }
        val hs = handshake()
        val s = hs.valueOrNull() ?: return hs.castFailure()
        val model = android.os.Build.MODEL.ifBlank { "Android" }
        val args = JSONObject()
            .put("appCode", "M002")
            .put("deviceId", deviceId())
            .put("netWork", "wifi")
            .put("password", encryptPassword(password, s.key))
            .put("qudao", "tencent")
            .put("requestMethod", "cam_iface46/loginnew.action")
            .put("shebeixinghao", model)
            .put("systemType", "android")
            .put("telephoneInfo", "12")
            .put("telephoneModel", model)
            .put("type", "1")
            .put("userName", phone)
            .put("wanxiaoVersion", WANXIAO_VERSION)
            .put("yunyingshang", "07")
        val r = encryptedPost(LOGIN_URL, s, args)
        val res = r.valueOrNull() ?: return r.castFailure()
        sessionFrom(res, s)?.let { return NetResult.ok(it) }
        val token = tokenFrom(res, s) ?: res.optString("session", "").ifBlank { s.session }
        return NetResult.ok(Session(token))
    }

    fun login(phoneIn: String, password: String): NetResult<String> =
        when (val r = loginSession(phoneIn, password)) {
            is NetResult.Ok -> NetResult.ok(r.data.token)
            else -> r.castFailure()
        }

    /** 新设备验证：向绑定手机号发送短信验证码。 */
    fun sendCode(phoneIn: String): NetResult<String> {
        val phone = phoneIn.trim()
        if (!phone.matches(Regex("^1\\d{10}$"))) return NetResult.Rejected(0, "先填 11 位完美校园手机号")
        val hs = handshake()
        val s = hs.valueOrNull() ?: return hs.castFailure()
        val args = JSONObject()
            .put("action", "registAndLogin")
            .put("confirm", false)
            .put("deviceId", deviceId())
            .put("mobile", phone)
            .put("requestMethod", "cam_iface46/gainMatrixCaptcha543.action")
            .put("type", "sms")
        val check = encryptedPost(CHECK_PHONE_URL, s, args)
        if (check !is NetResult.Ok) return check.castFailure()
        val r = encryptedPost(SEND_CODE_URL, s, args)
        val res = r.valueOrNull() ?: return r.castFailure()
        val msg = res.optString("message_", res.optString("message", "")).trim()
        return NetResult.ok(msg.ifBlank { "验证码已发送" })
    }

    /** 新设备验证码登录。 */
    fun loginBySms(phoneIn: String, codeIn: String): NetResult<String> {
        val phone = phoneIn.trim()
        val sms = codeIn.trim()
        if (!phone.matches(Regex("^1\\d{10}$"))) return NetResult.Rejected(0, "先填 11 位完美校园手机号")
        if (sms.isBlank()) return NetResult.Rejected(0, "先填完美校园短信验证码")
        val hs = handshake()
        val s = hs.valueOrNull() ?: return hs.castFailure()
        val args = JSONObject()
            .put("appCode", "M002")
            .put("deviceId", deviceId())
            .put("mobile", phone)
            .put("netWork", "wifi")
            .put("qudao", "tencent")
            .put("requestMethod", "cam_iface46/registerUsersByTelAndLoginNew.action")
            .put("shebeixinghao", "LGE-AN10")
            .put("sms", sms)
            .put("systemType", "android")
            .put("telephoneInfo", "12")
            .put("telephoneModel", "LGE-AN10")
            .put("wanxiaoVersion", WANXIAO_VERSION)
        val r = encryptedPost(SMS_LOGIN_URL, s, args)
        val res = r.valueOrNull() ?: return r.castFailure()
        val token = tokenFrom(res, s)
            ?: return NetResult.Rejected(200, "验证码已通过，但登录回包里没有 user.token（可能接口已改）")
        return NetResult.ok(token)
    }

    /** 从密钥里取公钥（供单测/诊断核对算法）；不参与登录主流程。 */
    fun publicKeyOf(privateKey: PrivateKey): String {
        val kf = KeyFactory.getInstance("RSA")
        val priv = PKCS8EncodedKeySpec(privateKey.encoded)
        val k = kf.generatePrivate(priv)
        return Base64.getEncoder().encodeToString(k.encoded)
    }
}
