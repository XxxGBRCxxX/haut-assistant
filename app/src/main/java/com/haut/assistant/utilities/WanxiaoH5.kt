package com.haut.assistant.utilities

import com.haut.assistant.net.NetResult
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 完美校园 H5 智能水电的加密会话与代缴下单。
 *
 * 2026-12-19 从官方 H5（`xqh5.17wanxiao.com/userwaterelecmini/index.html`）的
 * `index.ae8e10ea.js` 中还原本协议：
 *  · 请求参数先 JSON 包装成 `{param, customercode, method, command}`；
 *  · AES-128-ECB/PKCS7 + Base64（字段 `jmData`），key 由
 *    「时间戳前/后 6 位（按时间戳各位十进制滚动模 8 的奇偶）+ 10 位随机串」组成；
 *  · POST `SWAEEncryptServlet`，表单是 `jmData/randomStr/timestamp/method`；
 *  · 回包若带 `jmData`，用回包的 timestamp/randomStr 重新算 key 解密。
 *
 * 下单 `placeorder` 的 `subject` 是电控 `accode`（不是房间号），`txamt` 单位分；
 * 成功后官方 H5 会加载 `sdkurl` 并调用 `epaySdk.callPay`。本应用不加载远程脚本，
 * 只把服务端返回的支付页/二维码/小程序链接交给系统；缺 official H5 登录态
 * 或服务端拒绝时原样返回原因，不伪造支付成功。
 */
object WanxiaoH5 {

    const val BASE = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService"
    const val ENCRYPT_URL = "$BASE/SWAEEncryptServlet"
    const val H5_URL = "https://xqh5.17wanxiao.com/userwaterelecmini/index.html"
    const val COMMAND = "JBSWaterElecService"
    const val CUSTOMER_CODE = "43"
    private const val UA = "Mozilla/5.0 (Linux; Android 14; wv) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Version/4.0 Chrome/127.0.6533.103 Mobile Safari/537.36 Wanxiao/5.8.6"
    private val RANDOM_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray()
    private val secureRandom = SecureRandom()

    data class Reply(val data: JSONObject, val token: String)

    /** 服务端下发的支付形态。哪个为空就说明服务端没有给哪一种。 */
    data class Order(
        val payUrl: String = "",
        val qrUrl: String = "",
        val sdkUrl: String = "",
        val raw: String = ""
    ) {
        val empty: Boolean get() = payUrl.isBlank() && qrUrl.isBlank() && sdkUrl.isBlank()
    }

    data class Placed(val order: Order, val token: String)

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    // ────────────────────────── 纯算法（可单测） ──────────────────────────

    /** 与 H5 的 `c(timestamp, random)` 一致：1 个时间戳 + 10 位随机串 = 16 字节 AES key。 */
    fun deriveKey(timestamp: String, random: String): String {
        var m = 0
        for (ch in timestamp) {
            if (ch in '0'..'9') m = (10 * m + (ch - '0')) % 8
        }
        val ts = timestamp.padEnd(6, '0')
        val prefix = if (m % 2 == 1) ts.take(6) else ts.takeLast(6)
        return prefix + random.take(10)
    }

    fun randomStr(length: Int = 10): String {
        val n = length.coerceIn(1, 32)
        val out = StringBuilder(n)
        repeat(n) { out.append(RANDOM_CHARS[secureRandom.nextInt(RANDOM_CHARS.size)]) }
        return out.toString()
    }

    /** AES-128-ECB/PKCS7，与 CryptoJS 的 mode.ECB + pad.Pkcs7 相同。 */
    fun encrypt(plain: String, key: String): String {
        require(key.toByteArray(StandardCharsets.UTF_8).size == 16) { "加密 key 必须是 16 字节" }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"))
        return Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8)))
    }

    fun decrypt(base64: String, key: String): String {
        require(key.toByteArray(StandardCharsets.UTF_8).size == 16) { "解密 key 必须是 16 字节" }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"))
        return String(cipher.doFinal(Base64.getDecoder().decode(base64.trim())), StandardCharsets.UTF_8)
    }

    /**
     * 从服务端 JSON 中找到支付链接。字段名按官方 H5/各端可能出现的名字都试一遍，
     * 只认 `http(s)://`、`weixin://`、`alipays://`；找不到就返回空 [Order]。
     */
    fun orderOf(root: JSONObject): Order {
        var pay = ""
        var qr = ""
        var sdk = ""
        fun take(key: String, value: String) {
            val k = key.lowercase()
            if (!(value.startsWith("http://") || value.startsWith("https://") ||
                    value.startsWith("weixin://") || value.startsWith("alipays://"))
            ) return
            when {
                k.contains("sdk") -> if (sdk.isBlank()) sdk = value
                k.contains("qr") || k.contains("codeurl") || k.contains("qrcode") ->
                    if (qr.isBlank()) qr = value
                k.contains("pay") || k == "url" || k.contains("jump") ->
                    if (pay.isBlank()) pay = value
            }
        }
        fun walk(o: JSONObject, depth: Int) {
            if (depth > 4) return
            for (k in o.keys()) {
                when (val v = o.opt(k)) {
                    is String -> take(k, v.trim())
                    is JSONObject -> walk(v, depth + 1)
                    is JSONArray -> for (i in 0 until v.length()) {
                        v.optJSONObject(i)?.let { walk(it, depth + 1) }
                    }
                }
            }
        }
        walk(root, 0)
        return Order(payUrl = pay, qrUrl = qr, sdkUrl = sdk, raw = root.toString())
    }

    // ────────────────────────── 请求/解析 ──────────────────────────

    /**
     * 调一次加密服务。成功返回解密后的内层 JSON（已按官方 H5 的规则检查 `result_`/`code_`）。
     * `token` 可为空；回包里的 `jwtToken`/`token` 会放在 [Reply.token] 里。
     */
    fun service(
        method: String,
        cmd: String,
        args: JSONObject,
        account: String,
        token: String = "",
        customerCode: String = CUSTOMER_CODE,
        command: String = COMMAND
    ): NetResult<Reply> {
        if (method.isBlank()) return NetResult.Rejected(0, "缺少完美校园请求方法")
        val timestamp = System.currentTimeMillis().toString()
        val random = randomStr()
        val inner = JSONObject(args.toString())
        inner.put("cmd", if (cmd.isBlank()) method else cmd)
        inner.put("account", account)
        inner.put("timestamp", timestamp)
        val wrapper = JSONObject()
            .put("param", inner.toString())
            .put("customercode", customerCode)
            .put("method", method)
            .put("command", command)
        val key = deriveKey(timestamp, random)
        val encrypted = try { encrypt(wrapper.toString(), key) } catch (e: Exception) {
            return NetResult.Failed("完美校园参数加密失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val form = FormBody.Builder()
            .add("jmData", encrypted)
            .add("randomStr", random)
            .add("timestamp", timestamp)
            .add("method", method)
            .build()
        val builder = Request.Builder()
            .url(ENCRYPT_URL)
            .post(form)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", "https://xqh5.17wanxiao.com")
            .header("Referer", H5_URL)
            .header("X-Requested-With", "com.newcapec.mobile.ncp")
        if (token.isNotBlank()) builder.header("Authorization", token)
        val text = try {
            http.newCall(builder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return NetResult.Rejected(resp.code, "完美校园回了 HTTP ${resp.code}")
                body
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上完美校园的服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val outer = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("完美校园回的不是 JSON（可能被网络门户拦了）")
        val fresh = sequenceOf("jwtToken", "jwt_token", "token").map { outer.optString(it, "").trim() }
            .firstOrNull { it.isNotBlank() } ?: token
        val parsed = parseReply(outer)
        val data = parsed.valueOrNull() ?: return parsed.castFailure()
        return NetResult.ok(Reply(data, fresh))
    }

    /** 官方 H5 的下单字段：`txamt` 分、`subject=accode`、`outid`、`host`。 */
    fun placeOrder(
        account: String,
        outid: String,
        accode: String,
        roomverify: String,
        cents: Int,
        host: String,
        token: String
    ): NetResult<Placed> {
        if (account.isBlank()) return NetResult.Rejected(0, "先填学号")
        if (outid.isBlank()) return NetResult.Rejected(0, "完美校园登录信息里没有 outid，请重新登录")
        if (accode.isBlank()) return NetResult.Rejected(0, "这间房没有电控 accode，暂时不能下单")
        if (cents <= 0) return NetResult.Rejected(0, "充值金额必须大于 0")
        val args = JSONObject()
            .put("txamt", cents)
            .put("subject", accode)
            .put("outid", outid)
            .put("host", host)
            .put("roomverify", roomverify)
            .put("userid", "9999")
        val r = service(
            method = "placeorder",
            cmd = "placeorder",
            args = args,
            account = account,
            token = token
        )
        val reply = r.valueOrNull() ?: return r.castFailure()
        val order = orderOf(reply.data)
        return NetResult.ok(Placed(order, reply.token))
    }

    /** 解析外层/内层回包（也供单测直接喂 JSON）。 */
    fun parseReply(outer: JSONObject): NetResult<JSONObject> {
        var node = outer
        if (node.has("jmData")) {
            val raw = node.optString("jmData", "")
            val ts = node.optString("timestamp", "")
            val rnd = node.optString("randomStr", "")
            if (raw.isBlank() || ts.isBlank() || rnd.length < 10) {
                return NetResult.Rejected(200, "完美校园加密回包缺少 timestamp/randomStr")
            }
            val plain = runCatching { decrypt(raw, deriveKey(ts, rnd)) }.getOrNull()
                ?: return NetResult.Failed("完美校园加密回包解密失败（可能接口已改）")
            node = runCatching { JSONObject(plain) }.getOrNull()
                ?: return NetResult.Failed("完美校园解密后的内容不是 JSON")
        }
        val outerOk = node.optBoolean("result_", false) ||
            node.optString("result_", "").equals("true", true) ||
            node.optString("code_", "").let { it == "0" || it == "200" }
        if (!outerOk) {
            return NetResult.Rejected(200, serverMessage(node).ifBlank { "完美校园请求没有成功" })
        }
        var cur = node
        for (i in 0 until 3) {
            val body = cur.opt("body") ?: cur.opt("resultdata") ?: break
            val next = when (body) {
                is JSONObject -> body
                is String -> {
                    val t = body.trim()
                    if (t.isBlank() || t == "{}") break
                    runCatching { JSONObject(t) }.getOrNull() ?: break
                }
                else -> break
            }
            val code = next.optString("code_", "")
            if (code.isNotBlank() && code != "0" && code != "200") {
                return NetResult.Rejected(200, serverMessage(next).ifBlank { "完美校园返回错误码 $code" })
            }
            cur = next
        }
        return NetResult.ok(cur)
    }

    private fun serverMessage(o: JSONObject): String =
        o.optString("message_", o.optString("message", o.optString("_message", o.optString("msg", "")))).trim()
}
