package com.haut.assistant.run

import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * L5 人脸的**纯逻辑**：签名、对象名、请求体、`faceCheckRecordList` 条目。
 *
 * ## 这一层为什么单独拆出来
 * 人脸链路里有三处「一个字节都不能差」的算法，而它们全都**不需要联网**就能验：
 *
 * 1. **OSS V1 签名**（把本次照片传到 `face/run/` 那个桶）
 *    ```
 *    stringToSign = PUT \n (空 Content-MD5) \n contentType \n date \n
 *                   x-oss-security-token:<token> \n /<bucket>/<object>
 *    Authorization = OSS <AK>:base64(hmacSha1(AKSecret, stringToSign))
 *    ```
 * 2. **阿里云 RPC 签名**（调 `CompareFace` 做比对）
 *    ```
 *    canonical   = 按参数名升序的 percentEncode(k)=percentEncode(v) 用 & 连
 *    stringToSign = POST & %2F & percentEncode(canonical)
 *    Signature    = base64(hmacSha1(AKSecret + "&", stringToSign))
 *    ```
 *    注意 HMAC 的 key 是 `secret + "&"`（不是 secret 本身），少个 `&` 就是 `SignatureDoesNotMatch`。
 * 3. **`faceCheckRecordList` 的条目形状**（进 finish 的包）。
 *
 * 签名算法错了报的是 `SignatureDoesNotMatch` / `InvalidAccessKeyId.NotFound` 这种
 * 看起来像「密钥不对」的话，实际上九成是签名串的顺序或编码写错了 ——
 * 所以把它们做成纯函数，用固定输入钉死期望值（见 `FaceSignTest`），
 * 真机上再错就只剩「凭据过期」这一种可能。
 *
 * ## 依据
 * 协议来自 EasyRun（Go 参考实现，`_work/easyrun/run.go` 的 `performFaceCheck`）
 * 与网页版 `07-shandong-run/lib/face.js`（OSS/RPC 两个签名逐字照抄）。
 */
object FaceSign {

    /** OSS 桶名（`sd-campus-badge.oss-cn-hangzhou.aliyuncs.com`）。 */
    const val OSS_BUCKET = "sd-campus-badge"

    /** OSS 端点（杭州）。 */
    const val OSS_HOST = "oss-cn-hangzhou.aliyuncs.com"

    /** 阿里云人脸比对（Facebody 2019-12-30）的入口。 */
    const val FACEBODY_URL = "https://facebody.cn-shanghai.aliyuncs.com/"

    /** Facebody 的 RegionId。 */
    const val FACEBODY_REGION = "cn-shanghai"

    /** Facebody 的 API 版本。 */
    const val FACEBODY_VERSION = "2019-12-30"

    /** 服务端没给阈值时用的默认值（EasyRun 与协议文档都是 50）。 */
    const val DEFAULT_SIMILARITY = 50

    /** 一张待校验照片的上限：8 MB。再大不是手机拍的，是有人拿错文件了。 */
    const val MAX_IMAGE_BYTES = 8 * 1024 * 1024

    // ────────────────────────── 编码 / 摘要 ──────────────────────────

    /**
     * 小写十六进制。**不补前导零**是错的：`0x0f` 要写成 `0f`，
     * 否则 md5 长度会变、对象名与签名都对不上。
     */
    fun hexBytes(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0f])
        }
        return sb.toString()
    }

    /** 照片字节的 md5（对象名就是它）。 */
    fun md5Hex(bytes: ByteArray): String =
        hexBytes(MessageDigest.getInstance("MD5").digest(bytes))

    /** 字符串的 md5（`SignatureNonce` 的后半段用它）。 */
    fun md5Hex(text: String): String = md5Hex(text.toByteArray(Charsets.UTF_8))

    /**
     * HMAC-SHA1 → base64。OSS 与阿里云 RPC 都吃这一个。
     *
     * 用 `java.util.Base64`（minSdk 26 起可用），**不用 `android.util.Base64`** ——
     * 后者在 JVM 单测里是桩实现，会返回 null，签名测试就永远是假的。
     */
    fun hmacSha1Base64(key: String, text: String): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        return java.util.Base64.getEncoder()
            .encodeToString(mac.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /**
     * 内容的扩展名。**认不出按 jpg 算**（服务端只按扩展名判断能不能打开），
     * 但调用方在真正发请求前已经用 [contentTypeOf] 归一过类型了。
     */
    fun extOf(contentType: String): String = when (contentType.trim().lowercase(Locale.ROOT)) {
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        else -> ".jpg"
    }

    /**
     * 按字节认图片类型（**认不出回空串，不猜**）。
     *
     * JPEG `FF D8 FF` / PNG `89 50 4E 47` / WEBP `RIFF....WEBP`。
     */
    fun contentTypeOf(bytes: ByteArray): String {
        if (bytes.size < 12) return ""
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return "image/jpeg"
        }
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val webp = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff == "RIFF" && webp == "WEBP") return "image/webp"
        return ""
    }

    /**
     * 阿里云那套 percentEncode（等价 JS 的 `encodeURIComponent` 再补三处替换）。
     *
     * 保留集合是 `A-Z a-z 0-9 - _ . ! ~ * ' ( )`，然后把 `*` 换成 `%2A`、`'` 换成 `%27`。
     * 空格必须是 `%20`（不是 `+`）—— 阿里云的签名串里出现 `+` 会算错。
     */
    fun percentEncode(v: String): String {
        val sb = StringBuilder()
        for (ch in v) {
            if (ch.isLetterOrDigit() && ch.code < 128) {
                sb.append(ch)
            } else if (ch in "-_.!~()") {
                sb.append(ch)
            } else when (ch) {
                '*' -> sb.append("%2A")
                '\'' -> sb.append("%27")
                else -> {
                    val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                    for (b in bytes) {
                        val x = b.toInt() and 0xff
                        // **百分号编码用大写十六进制**（`%2F` 不是 `%2f`）：阿里云那边按字面比字符串，
                        // 小写和参考实现就对不上，签名会差一位。
                        sb.append('%').append(HEX_UP[x ushr 4]).append(HEX_UP[x and 0x0f])
                    }
                }
            }
        }
        return sb.toString()
    }

    /** OSS 的 `Date` 头：RFC 1123（GMT，英文月份）。 */
    fun dateRfc1123(atMs: Long): String =
        fmt("EEE, dd MMM yyyy HH:mm:ss 'GMT'", "GMT").format(Date(atMs))

    /** 阿里云 RPC 的 `Timestamp`：ISO8601，**秒级、无毫秒**，结尾一个 `Z`。 */
    fun isoTimestamp(atMs: Long): String =
        fmt("yyyy-MM-dd'T'HH:mm:ss'Z'", "GMT").format(Date(atMs))

    private fun fmt(pattern: String, tz: String): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone(tz) }

    // ────────────────────────── OSS 上传 ──────────────────────────

    /** 对象名：`<Directory>/face/run/<md5>.<ext>`（Directory 前后多余的斜杠去掉）。 */
    fun objectName(directory: String, digest: String, contentType: String): String {
        val dir = directory.trim().trim('/')
        val prefix = if (dir.isEmpty()) "" else dir + "/"
        return prefix + "face/run/" + digest + extOf(contentType)
    }

    /** 访问地址：`<Domain>/<object>`；Domain 为空就退回桶的默认域名。 */
    fun objectUrl(domain: String, objectName: String): String {
        val host = domain.trim().trimEnd('/').ifEmpty { "https://" + OSS_BUCKET + "." + OSS_HOST }
        return host + "/" + objectName
    }

    /**
     * OSS 的待签名串。
     *
     * 顺序是死的：`PUT` → 空行（Content-MD5 留空）→ Content-Type → Date →
     * `x-oss-security-token:` 一行 → `/桶名/对象名`。多一个空格、少一个换行都是 SignatureDoesNotMatch。
     */
    fun ossStringToSign(
        method: String,
        contentType: String,
        dateRfc1123: String,
        securityToken: String,
        objectName: String
    ): String = method.uppercase(Locale.ROOT) + "\n" +
        "\n" +
        contentType + "\n" +
        dateRfc1123 + "\n" +
        "x-oss-security-token:" + securityToken + "\n" +
        "/" + OSS_BUCKET + "/" + objectName

    /** OSS 的 `Authorization` 头：`OSS <AK>:<签名>`。 */
    fun ossAuthorization(
        akId: String,
        akSecret: String,
        method: String,
        contentType: String,
        dateRfc1123: String,
        securityToken: String,
        objectName: String
    ): String {
        val sign = ossStringToSign(method, contentType, dateRfc1123, securityToken, objectName)
        return "OSS " + akId + ":" + hmacSha1Base64(akSecret, sign)
    }

    // ────────────────────────── 阿里云 RPC ──────────────────────────

    /**
     * RPC 签名。`params` 里**不要**放 `Signature` 本身（放了会把自己算进去）。
     */
    fun rpcSignature(method: String, params: Map<String, String>, akSecret: String): String {
        val canonical = params.entries
            .filter { it.key != "Signature" }
            .sortedBy { it.key }
            .joinToString("&") { percentEncode(it.key) + "=" + percentEncode(it.value) }
        val stringToSign = method.uppercase(Locale.ROOT) + "&%2F&" + percentEncode(canonical)
        return hmacSha1Base64(akSecret + "&", stringToSign)
    }

    /** `CompareFace` 的全部参数（含 Signature）。键顺序与官方示例一致，值原样，不做二次编码。 */
    fun compareFaceParams(
        akId: String,
        akSecret: String,
        securityToken: String,
        imageUrlA: String,
        imageUrlB: String,
        nonce: String,
        atMs: Long
    ): LinkedHashMap<String, String> {
        val p = LinkedHashMap<String, String>()
        p["AccessKeyId"] = akId
        p["Action"] = "CompareFace"
        p["Format"] = "JSON"
        p["RegionId"] = FACEBODY_REGION
        p["SignatureMethod"] = "HMAC-SHA1"
        p["SignatureNonce"] = nonce
        p["SignatureVersion"] = "1.0"
        p["Timestamp"] = isoTimestamp(atMs)
        p["Version"] = FACEBODY_VERSION
        p["SecurityToken"] = securityToken
        p["ImageURLA"] = imageUrlA
        p["ImageURLB"] = imageUrlB
        p["Signature"] = rpcSignature("POST", p, akSecret)
        return p
    }

    /** 把参数拼成 `application/x-www-form-urlencoded` 的正文（含 Signature）。 */
    fun rpcFormBody(params: Map<String, String>): String =
        params.entries.joinToString("&") {
            percentEncode(it.key) + "=" + percentEncode(it.value)
        }

    /** `SignatureNonce`：时间戳 + 两个 URL 的 md5，保证同一次校验不会撞。 */
    fun nonceOf(atMs: Long, imageUrlA: String, imageUrlB: String): String =
        atMs.toString() + "-" + md5Hex(imageUrlA + imageUrlB)

    // ────────────────────────── 阈值 / 计划 / 记录条目 ──────────────────────────

    /** 阈值：服务端给 ≤0 或没给就按 50。 */
    fun thresholdOf(similarity: Int): Int =
        if (similarity <= 0) DEFAULT_SIMILARITY else similarity

    /** 这次比对算不算过。 */
    fun passed(confidence: Double, threshold: Int): Boolean =
        confidence >= threshold.toDouble()

    /**
     * 预检里 `faceCheckConfigList` 的每一次校验要落在「跑到第几米」。
     *
     * 照抄 EasyRun：`nextInt(upper - lower) + lower`（上界开区间）。
     * 传进来的区间写反了先交换；`upper <= lower` 就固定用 lower。
     */
    fun plannedDistance(lower: Int, upper: Int, rnd: Random): Int {
        val lo = maxOf(0, minOf(lower, upper))
        val hi = maxOf(lower, upper)
        return if (hi > lo) rnd.nextInt(hi - lo) + lo else lo
    }

    /**
     * 一条 `faceCheckRecordList` 条目。
     *
     * 字段名与 EasyRun 的 `FaceCheckRecord` 结构体同名（驼峰），协议里其余字段
     * （`runRecordCode` / `passStatus` / `offFenceDisM`）全是驼峰，这里按同一套写。
     * `popTime` / `checkDistance` / `checkLng` / `checkLat` 是**弹窗那一刻**的位置与里程，
     * 服务端拿它跟轨迹对时间，缺了就会被当成没做过校验。
     */
    fun faceRecord(
        checkIndex: Int,
        randomDistance: Int,
        popTimeMs: Long,
        checkDistanceM: Int,
        checkLng: Double,
        checkLat: Double,
        runFaceImg: String,
        confidence: Double,
        requestId: String
    ): LinkedHashMap<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["checkIndex"] = checkIndex
        m["randomDistance"] = randomDistance
        m["popTime"] = popTimeMs
        m["checkDistance"] = checkDistanceM
        m["checkLng"] = checkLng
        m["checkLat"] = checkLat
        m["runFaceImg"] = runFaceImg
        m["runFaceUpload"] = runFaceImg.isNotBlank()
        m["confidence"] = confidence
        m["hasChecked"] = true
        if (requestId.isNotBlank()) m["faceRequestId"] = requestId
        m["finishFaceCheck"] = runFaceImg.isNotBlank()
        return m
    }

    private val HEX = "0123456789abcdef".toCharArray()
    private val HEX_UP = "0123456789ABCDEF".toCharArray()
}
