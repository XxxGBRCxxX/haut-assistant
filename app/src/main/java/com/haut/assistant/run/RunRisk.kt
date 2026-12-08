package com.haut.assistant.run

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 闪动 8.8.1 的**跑步风控摘要** `ext`（**纯逻辑**，可单测）。
 *
 * ## 这是 8.8.1 新加的一道门（2026-11-01 从 EasyRun v0.1.11 逆向拿到）
 * 8.8.1 起，`finishSunRun_v2` 与 `abnormalFinishSunRun` 的请求体里要带一个 `ext`：
 *
 * ```
 * salt  = AES-256-CBC-Decrypt( base64(saltCipher),  riskKey )    // 服务端在 queryCommonUserInfo 里下发
 * token = AES-256-CBC-Decrypt( base64(tokenCipher), riskKey )    // 服务端在起跑/未完成记录里下发
 * ext   = md5hex( token + salt + action + timestamp )            // action = SUN_FINISH / SUN_ABNORMAL_FINISH
 * ```
 *
 * - `riskKey`：生产（环境 9）用 `m5G1LQmCcPK2w5LJhITkB30psyOzHL4V`，
 *   其它环境用 `android850aeskey0000000000000000`；
 * - IV 与签名那套一样是 `01234ABCDEF56789`；
 * - **任何一环缺了就算不出来**（salt 没拿到、token 没拿到、密文解不开）——
 *   这时客户端应当**省略 `ext`**（官方 App 也是这么做的），而不是塞个空串。
 *
 * ## 为什么它可能就是 2999 的原因
 * 8.7.9 及以前没有这个字段，那时我们提交能过；8.8.1 起服务端把「有没有正确的 `ext`」
 * 当成「是不是官方客户端在结算」的判据之一 —— 缺了就会被大数据风控判成脚本。
 */
object RunRisk {

    /** 生产环境判定（EasyRun 里 `environment == 9` 就是正式服）。 */
    const val ENV_PRODUCTION = 9

    const val ACTION_FINISH = "SUN_FINISH"
    const val ACTION_ABNORMAL_FINISH = "SUN_ABNORMAL_FINISH"

    private const val KEY_PRODUCTION = "m5G1LQmCcPK2w5LJhITkB30psyOzHL4V"
    private const val KEY_OTHER = "android850aeskey0000000000000000"
    private val IV = "01234ABCDEF56789".toByteArray(Charsets.UTF_8)

    /** 按环境取风控密钥（两把都是 32 字节，直接当 AES-256 的 key，**不补零**）。 */
    fun keyOf(environment: Int): ByteArray =
        (if (environment == ENV_PRODUCTION) KEY_PRODUCTION else KEY_OTHER).toByteArray(Charsets.UTF_8)

    private fun md5Hex(text: String): String {
        val d = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { b -> "%02x".format(b) }
    }

    /** AES-256-CBC 解 base64 密文；失败回空串（调用方据此省略 `ext`）。 */
    fun decryptB64(b64: String, key: ByteArray): String {
        if (b64.isBlank()) return ""
        return runCatching {
            val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(IV))
            String(c.doFinal(Base64.getDecoder().decode(b64.trim())), Charsets.UTF_8)
        }.getOrDefault("")
    }

    /**
     * 算 `ext`。
     *
     * @param saltCipher `queryCommonUserInfo` 回包里的 `ext`（服务端下发的加密盐）
     * @param tokenCipher 起跑 / 未完成记录回包里的 `ext`（每条跑步一个）
     * @param timestampMs 与请求体里 `timestamp` **同一个值**
     * @param action [ACTION_FINISH] 或 [ACTION_ABNORMAL_FINISH]
     * @return 摘要；任何一环缺了回空串（这时**不要**往 body 里塞 `ext`）
     */
    fun ext(
        saltCipher: String,
        tokenCipher: String,
        timestampMs: Long,
        action: String,
        runRecordCode: String,
        environment: Int = ENV_PRODUCTION
    ): String {
        if (runRecordCode.isBlank()) return ""
        if (action != ACTION_FINISH && action != ACTION_ABNORMAL_FINISH) return ""
        val key = keyOf(environment)
        val salt = decryptB64(saltCipher, key)
        if (salt.isBlank()) return ""
        val token = decryptB64(tokenCipher, key)
        if (token.isBlank()) return ""
        return md5Hex(token + salt + action + timestampMs.toString())
    }
}
