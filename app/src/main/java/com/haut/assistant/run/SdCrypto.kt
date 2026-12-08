package com.haut.assistant.run

import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 闪动校园（`com.huachenjie.shandong_school`）的签名与字段加密。
 *
 * 全部照 8.7.7 那一版逆向出来的实现写（与 `07-shandong-run/lib/crypto.js` 逐行对齐）：
 *
 * ```
 * 请求头 sign = base64( AES-256-CBC( swap8(sha256hex(原始请求体)) ) )
 * swap8(h)   = h 的末 8 位 + 中间 + 前 8 位
 * 密码字段    = base64( AES-256-CBC(明文) )          用 fieldKey
 * 滑块点位    = base64( AES-128-ECB({"x":…,"y":…}) ) 用 sliderKey
 * 完赛签名    = md5(runRecordCode + buildVersion + appVersion + imgRecordKey + timestamp)
 * ```
 *
 * ## 三条不能动的细节
 * 1. **`swap8` 是把 sha256 的十六进制串前后各 8 位对调**，不是字节级逆序。
 *    写错的话 sign 长度对、但服务器一律回签名失败。
 * 2. **密钥补零到 32 字节**（[k32]）：原始 key 只有 16 个字符，直接当 AES-256 的 key 长度不够。
 * 3. **数字要按浮点序列化**：`129.5 -> "129.5"`、`15 -> "15.0"`。
 *    滑块那个 JSON 是**先拼字符串再加密**，`15` 与 `15.0` 解出来是两个不同的明文，
 *    服务器认的是后者。
 *
 * ## 版本
 * 默认用 **2.0.9**（2026-10-22 拆包确认：接口路径未变、签名密钥换成 F44B0282BEA83557）。\n * 8.7.7 与 8.6.8 都保留着，改默认值一个常量就切回去。
 * 目前没有用到，留着是因为升级那天会需要。
 */
object SdCrypto {

    /** 一套版本的常量。 */
    data class Profile(
        val label: String,
        val appVersion: String,
        val buildVersion: String,
        val appCode: String,
        val signKey: ByteArray,
        val fieldKey: ByteArray,
        val iv: ByteArray,
        val sliderKey: ByteArray,
        val imgRecordKey: String,
        /** 渠道标识。8.7.9 起服务端对 `xiaomi` 更宽松（抓包里是 other，实测 xiaomi 更稳）。 */
        val channel: String = "xiaomi"
    )

    private val IV = "01234ABCDEF56789".toByteArray(Charsets.UTF_8)

    /** 把短 key 用 0 补到 32 字节（AES-256 的密钥长度）。 */
    private fun k32(s: String): ByteArray {
        val src = s.toByteArray(Charsets.UTF_8)
        val out = ByteArray(32)
        System.arraycopy(src, 0, out, 0, minOf(src.size, 32))
        return out
    }

    val PROFILE_877 = Profile(
        label = "8.7.7 (Build 26101017)",
        appVersion = "8.7.7",
        buildVersion = "26101017",
        appCode = "SD001",
        signKey = k32("RHXL092CDOYTQJVP"),
        fieldKey = k32("F44B0282BEA83557"),
        iv = IV,
        sliderKey = "Ukp3hmSe7BmMcgbE".toByteArray(Charsets.UTF_8),
        imgRecordKey = "2V8BQ8MYXWU10Y9Z"
    )

    /**
     * 8.6.8 那一版。**没有实现**，只登记常量：它的路径前缀与签名密钥都不同
     * （signKey 用的是 8.7.7 的 fieldKey），真要用得把 `ep` 那一套也搬过来。
     * 留在这里是为了让「换版本」这件事有地方落，而不是散在调用点里。
     */
    /**
     * 2.0.9（`com.huachenjie.shandong_school_pro_2.0.9.apk`，拆包得到）。
     *
     * 与 8.7.7 的差别**只有签名密钥**：`RHXL092CDOYTQJVP` 在整个 dex 里已经找不到，
     * `F44B0282BEA83557` 出现 3 次（原本是 8.6.8 的 signKey / fieldKey）。
     * 接口路径一字未变（`run-front/run/startSunRun_v2` 等），
     * buildVersion 从 `26101017` 变成 `26101018`。
     *
     * **不确定的一处**：`imgRecordKey`（`2V8BQ8MYXWU10Y9Z`）没在 dex 里找到，
     * 这里沿用旧值 —— 完赛那一步若报签名错，先怀疑它。
     *
     * 另外那个包里出现了 `libNetHTProtect.so`（网易易盾通信保护），
     * 说明 2.0.9 可能给通信加了额外一层；这一点静态看不出来，要真机验证。
     */
    val PROFILE_209 = Profile(
        label = "2.0.9 (Build 26101018)",
        appVersion = "2.0.9",
        buildVersion = "26101018",
        appCode = "SD001",
        signKey = k32("F44B0282BEA83557"),
        fieldKey = k32("F44B0282BEA83557"),
        iv = IV,
        sliderKey = "Ukp3hmSe7BmMcgbE".toByteArray(Charsets.UTF_8),
        imgRecordKey = "2V8BQ8MYXWU10Y9Z"
    )

    /**
     * 8.7.9（Build 26101910）—— **2026-10-23 实测能登录成功的那一档**。
     *
     * 与 2.0.9 的两处关键差别（也是之前一直回 `1604` 的原因）：
     *   1. **sign 的 key 不是字段 key**：加解密敏感字段仍用 `F44B0282BEA83557`，
     *      但 sign 用的是 `environmentSignSeed(9) = Z3MDTC9JATA1SSYB`；
     *   2. `channel` 用 `xiaomi`（不是 `other`）。
     *
     * 另外 8.7.9 的登录**必须带 `captchaPoint`**：先 `captcha/get` → 识别缺口 →
     * `captcha/check` → 再 `loginPassword`，否则服务端会用「密码不正确」这种通用话术回。
     */
    val PROFILE_879 = Profile(
        label = "8.7.9 (Build 26101910)",
        appVersion = "8.7.9",
        buildVersion = "26101910",
        appCode = "SD001",
        signKey = k32("Z3MDTC9JATA1SSYB"),
        fieldKey = k32("F44B0282BEA83557"),
        iv = IV,
        sliderKey = "Ukp3hmSe7BmMcgbE".toByteArray(Charsets.UTF_8),
        imgRecordKey = "2V8BQ8MYXWU10Y9Z",
        channel = "xiaomi"
    )

    /**
     * 8.8.1（Build 26102914）—— **EasyRun v0.1.11 适配的那一档**（2026-11-01 上游更新）。
     *
     * 与 8.7.9 的三处差别：
     *   1. `appVersion` 8.8.1、`buildVersion` 26102914；
     *   2. `channel` 从 `xiaomi` 改回 `other`（上游抓包确认）；
     *   3. `imgRecordKey` 换成 `9dLCADYy64tKQXoHYTGfrs4VlY0Yg4sI`
     *      （EasyRun 里叫 `environmentRunSecret(9)`，生产环境那一把）。
     *
     * 另外 8.8.1 起完赛要带风控摘要 `ext`，算法见 [RunRisk]。
     */
    val PROFILE_881 = Profile(
        label = "8.8.1 (Build 26102914)",
        appVersion = "8.8.1",
        buildVersion = "26102914",
        appCode = "SD001",
        signKey = k32("Z3MDTC9JATA1SSYB"),
        fieldKey = k32("F44B0282BEA83557"),
        iv = IV,
        sliderKey = "Ukp3hmSe7BmMcgbE".toByteArray(Charsets.UTF_8),
        imgRecordKey = "9dLCADYy64tKQXoHYTGfrs4VlY0Yg4sI",
        channel = "other"
    )

    val PROFILE_868 = Profile(
        label = "8.6.8 (Build 26082519)",
        appVersion = "8.6.8",
        buildVersion = "26082519",
        appCode = "SD001",
        signKey = k32("F44B0282BEA83557"),
        fieldKey = k32("F44B0282BEA83557"),
        iv = IV,
        sliderKey = "Ukp3hmSe7BmMcgbE".toByteArray(Charsets.UTF_8),
        imgRecordKey = ""
    )

    // ────────────────────────── 基础 ──────────────────────────

    fun sha256Hex(text: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { b -> "%02x".format(b) }
    }

    fun md5Hex(text: String): String {
        val d = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { b -> "%02x".format(b) }
    }

    /**
     * 把 sha256 的十六进制串**前后各 8 位对调**（逆向出来的 h58.c）。
     *
     * 例：`abcdefgh…12345678` → `12345678` + 中间 + `abcdefgh`
     */
    fun swap8(hex: String): String {
        if (hex.length < 16) return hex
        val head = hex.substring(0, 8)
        val mid = hex.substring(8, hex.length - 8)
        val tail = hex.substring(hex.length - 8)
        return tail + mid + head
    }

    private fun aesCbc(key: ByteArray, iv: ByteArray, plain: String): String {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val out = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(out)
    }

    // ────────────────────────── 对外 ──────────────────────────

    /** 请求头里的 `sign`。空体回空串（与参考实现一致）。 */
    fun sign(rawBody: String, p: Profile = PROFILE_209): String {
        if (rawBody.isEmpty()) return ""
        val h = sha256Hex(rawBody).lowercase(Locale.ROOT)
        return aesCbc(p.signKey, p.iv, swap8(h))
    }

    /** 加密一个明文字段（如密码）。 */
    fun encryptField(plain: String, p: Profile = PROFILE_209): String =
        aesCbc(p.fieldKey, p.iv, plain)

    /** 解密一个字段（回包里的用户名/学号/学校名都是密文）。失败时原样返回。 */
    fun decryptField(b64: String, p: Profile = PROFILE_209): String {
        if (b64.isBlank()) return ""
        return runCatching {
            val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(p.fieldKey, "AES"), IvParameterSpec(p.iv))
            String(c.doFinal(Base64.getDecoder().decode(b64)), Charsets.UTF_8)
        }.getOrDefault(b64)
    }

    /**
     * 数字按「浮点」序列化：整数补 `.0`，小数原样。
     *
     * 参考实现里这是为了对齐 Python 的 `float` 输出 —— 服务器解出来的明文差一个字符就不认。
     */
    fun jsonNum(v: Double): String {
        require(v.isFinite()) { "不是有限数：" + v }
        return if (v == Math.floor(v) && !v.isInfinite()) String.format(Locale.ROOT, "%.1f", v)
        else v.toString()
    }

    /** 滑块那一步的 x 偏移：先减 6.5 取整、再加 16.5（照客户端的分两步做）。 */
    fun sliderShift(rawX: Double): Double {
        val t = Math.floor(rawX - 6.5)
        return t + 16.5
    }

    /**
     * 滑块点位密文。
     *
     * @param rawX 缺口在图片上的原始 x 坐标
     * @param y 竖直方向恒为 15（参考实现里写死的）
     * @return 加密后的 base64 与它对应的明文（明文不进日志，只在单测里比对）
     */
    fun encryptSliderPoint(rawX: Double, y: Double = 15.0, p: Profile = PROFILE_209): Pair<String, String> {
        val x = sliderShift(rawX)
        val plain = "{\"x\":" + jsonNum(x) + ",\"y\":" + jsonNum(y) + "}"
        val c = Cipher.getInstance("AES/ECB/PKCS5Padding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(p.sliderKey, "AES"))
        val out = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(out) to plain
    }

    /**
     * 完赛防篡改签名。
     *
     * 参考实现是 `md5(runRecordCode + buildVersion + appVersion + imgRecordKey + timestamp)`，
     * 8.7.7 的 imgRecordKey 是 `2V8BQ8MYXWU10Y9Z`。
     */
    fun runImgRecord(runRecordCode: String, timestampMs: Long, p: Profile = PROFILE_209): String =
        md5Hex(runRecordCode + p.buildVersion + p.appVersion + p.imgRecordKey + timestampMs)
}
