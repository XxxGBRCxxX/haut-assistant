package com.haut.assistant.run

import com.haut.assistant.net.NetLog
import com.haut.assistant.net.NetResult
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Random

/** 预检里的一次人脸校验：跑到 `[lowerLimit, upperLimit)` 米之间随便哪一点弹一次。 */
data class FaceCheckPoint(val lowerLimit: Int, val upperLimit: Int)

/**
 * 起跑预检（`run/checkSunRunConfig`）里的人脸配置。
 *
 * `faceAuth=false` 表示这次跑步**不查人脸**（学校没开），`faceEnabled` 是账号级的旧开关，
 * 两个都看到不代表都要做 —— 以 `faceAuth` 为准（协议文档第八节最后一句）。
 */
data class RunFaceConfig(
    val faceAuth: Boolean = false,
    val runScene: Int = 0,
    val similarity: Int = FaceSign.DEFAULT_SIMILARITY,
    val faceImg: String = "",
    val faceModelType: Int = 0,
    val checks: List<FaceCheckPoint> = emptyList()
) {
    /**
     * 这次到底要不要做人脸。
     *
     * 照 EasyRun 的判据：`faceAuth` 打开，且场景是阳光跑（`runScene` 0 或 20）。
     * 别的场景（活动跑等）即使 faceAuth 打开也**不进** `faceCheckRecordList`。
     */
    val required: Boolean get() = faceAuth && (runScene == 0 || runScene == 20)
}

/** 一次校验的结论（上传后的图片地址 + 相似度）。 */
data class FaceResult(
    val imageUrl: String,
    val confidence: Double,
    val requestId: String,
    val threshold: Int
) {
    val passed: Boolean get() = FaceSign.passed(confidence, threshold)
}

/**
 * 本次提交要带的人脸「弹药」：底图地址 + 这次要交的那张脸 + 阈值 + 校验次数。
 *
 * ## 照片从哪来（用户只给了两条路，这里都做了）
 * 1. **账号底图**（`face/getUserFaceImg` 回的那张，先下回来再传上去）——
 *    协议上完全合法（比对发生在阿里云侧、两边都是 URL），相似度必然 100；
 * 2. **相册里选一张**（`ActivityResultContracts.GetContent`）—— 想用真脸就用这条。
 *
 * @param image 照片字节（jpeg/png/webp，≤ [FaceSign.MAX_IMAGE_BYTES]）
 * @param checks 预检给的几次校验；空表时按「一次、跑到一半」兜底
 */
data class FacePlan(
    val baseUrl: String,
    val image: ByteArray,
    val contentType: String,
    val threshold: Int,
    val checks: List<FaceCheckPoint>
) {
    /** 兜底：预检没给区间就按「跑到一半弹一次」。 */
    fun checksOrHalfway(totalM: Double): List<FaceCheckPoint> =
        if (checks.isNotEmpty()) checks
        else listOf(FaceCheckPoint(0, maxOf(1, (totalM / 2).toInt())))

    // ByteArray 在 data class 里 equals 比的是引用，这里按内容比，免得「同一个计划」被当成不同对象
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FacePlan) return false
        return baseUrl == other.baseUrl &&
            contentType == other.contentType &&
            threshold == other.threshold &&
            checks == other.checks &&
            image.contentEquals(other.image)
    }

    override fun hashCode(): Int {
        var h = baseUrl.hashCode()
        h = 31 * h + contentType.hashCode()
        h = 31 * h + threshold
        h = 31 * h + checks.hashCode()
        h = 31 * h + image.contentHashCode()
        return h
    }
}

/** `aliyun/oss/getToken` 下发的临时凭据（字段名大小写不一致，取值时都兜一遍）。 */
internal data class OssToken(
    val akId: String,
    val akSecret: String,
    val securityToken: String,
    val directory: String,
    val domain: String
)

/**
 * L5 人脸链路的**网络部分**（纯逻辑在 [FaceSign]）。
 *
 * ```
 * 1) run/checkSunRunConfig          → faceAuth / runScene / faceCheckConfigList / similarityValue / faceImg
 * 2) 准备一张照片                    → 账号底图（先下回来）或相册选一张
 * 3) aliyun/oss/getToken {tokenType:""} → STS 凭据
 *    PUT https://sd-campus-badge.oss-cn-hangzhou.aliyuncs.com/<dir>/face/run/<md5>.<ext>
 * 4) aliyun/oss/getToken {tokenType:"1"} → 换一套凭据
 *    POST facebody.cn-shanghai.aliyuncs.com  Action=CompareFace → Data.Confidence
 * 5) confidence ≥ similarityValue 才算过，最后把每一次写进 finish 的 faceCheckRecordList
 * ```
 *
 * 比对在**阿里云侧**完成，两边都是 URL —— 所以「底图原样传成 face/run 的一张图再跟底图自己比」
 * 在协议上是合法的，这一层只保证比对分数够；服务端有没有另做「原图重放」检测是另一层的事。
 */
object SdFace {

    /** 把 `run/checkSunRunConfig` 的 `data` 读成配置。读不出来的字段按「不要人脸」处理，不猜。 */
    fun configOf(data: JSONObject?): RunFaceConfig {
        if (data == null) return RunFaceConfig()
        val d = data.optJSONObject("data") ?: data
        val checks = ArrayList<FaceCheckPoint>()
        val arr = d.optJSONArray("faceCheckConfigList")
            ?: d.optJSONArray("faceCheckList")
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lo = o.optInt("lowerLimit", o.optInt("lower", 0))
            val hi = o.optInt("upperLimit", o.optInt("upper", lo))
            checks.add(FaceCheckPoint(lo, hi))
        }
        // 有的账号只给 faceEnabled（账号级），没有 faceAuth（本次跑步级）——
        // 按协议文档：跑不跑看 faceAuth。两个字段都缺就当成不要。
        val auth = if (d.has("faceAuth")) d.optBoolean("faceAuth", false) else false
        return RunFaceConfig(
            faceAuth = auth,
            runScene = d.optInt("runScene", 0),
            similarity = FaceSign.thresholdOf(
                d.optInt("similarityValue", d.optInt("similarity", 0))
            ),
            faceImg = d.optString("faceImg"),
            faceModelType = d.optInt("faceModelType", 0),
            checks = checks
        )
    }

    /** 从 `face/getUserFaceImg` 的回包里拿底图地址与阈值（这个接口的字段真机验过）。 */
    fun baseOf(json: JSONObject?): Pair<String, Int> {
        if (json == null) return "" to FaceSign.DEFAULT_SIMILARITY
        val d = json.optJSONObject("data") ?: json
        return d.optString("faceImg") to
            FaceSign.thresholdOf(d.optInt("similarityValue", d.optInt("similarity", 0)))
    }

    /** 把一张图下回来（底图是 http 直链，OSS 域名）。上限 [FaceSign.MAX_IMAGE_BYTES]。 */
    fun downloadImage(url: String, timeoutMs: Int = 20000): NetResult<ByteArray> {
        if (url.isBlank()) return NetResult.Rejected(0, "底图地址是空的（账号还没录过人脸）")
        val started = System.currentTimeMillis()
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
            }
            val code = conn.responseCode
            val bytes = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes() } ?: ByteArray(0)
            conn.disconnect()
            NetLog.add(
                via = "人脸",
                method = "GET",
                url = url,
                status = code,
                ms = System.currentTimeMillis() - started,
                respBody = "（" + bytes.size + " 字节）"
            )
            when {
                code !in 200..299 -> NetResult.Rejected(code, "下底图失败：HTTP " + code)
                bytes.isEmpty() -> NetResult.Rejected(code, "底图下回来是空的")
                bytes.size > FaceSign.MAX_IMAGE_BYTES ->
                    NetResult.Rejected(code, "底图有 " + bytes.size + " 字节，超过 8 MB 上限，不传")
                else -> NetResult.ok(bytes)
            }
        } catch (e: Exception) {
            NetResult.Failed("下底图连不上：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /**
     * 一次完整校验：上传本次图 → 与底图比对。
     *
     * 失败会把「哪一步 + 服务端原话」带回来（上传失败 ≠ 比对失败 ≠ 相似度不够，
     * 这三句在界面上是三句不同的话）。
     */
    fun check(
        api: SdApi,
        image: ByteArray,
        contentType: String,
        baseUrl: String,
        threshold: Int
    ): NetResult<FaceResult> {
        if (image.isEmpty()) return NetResult.Rejected(0, "没有照片可传（先取底图或选一张）")
        if (image.size > FaceSign.MAX_IMAGE_BYTES) {
            return NetResult.Rejected(0, "照片有 " + image.size + " 字节，超过 8 MB 上限，不传")
        }
        if (baseUrl.isBlank()) return NetResult.Rejected(0, "账号没有底图，比对不了（先去闪动 App 录人脸）")
        val ct = contentType.ifBlank { FaceSign.contentTypeOf(image) }
        if (ct.isBlank()) return NetResult.Rejected(0, "这张图的格式认不出来（只认 jpeg/png/webp）")

        val up = uploadRunImage(api, image, ct)
        val imageUrl = up.valueOrNull() ?: return up.castFailure()
        val cmp = compareFace(api, imageUrl, baseUrl)
        val hit = cmp.valueOrNull() ?: return cmp.castFailure()
        return NetResult.ok(FaceResult(imageUrl, hit.first, hit.second, threshold))
    }

    /** 把本次照片 PUT 到 `face/run/<md5>.<ext>`，回可访问地址。 */
    fun uploadRunImage(api: SdApi, image: ByteArray, contentType: String): NetResult<String> {
        val tokRes = ossTokenOf(api, "")
        val tok = tokRes.valueOrNull() ?: return tokRes.castFailure()
        val now = System.currentTimeMillis()
        val digest = FaceSign.md5Hex(image)
        val obj = FaceSign.objectName(tok.directory, digest, contentType)
        val date = FaceSign.dateRfc1123(now)
        val auth = FaceSign.ossAuthorization(
            akId = tok.akId,
            akSecret = tok.akSecret,
            method = "PUT",
            contentType = contentType,
            dateRfc1123 = date,
            securityToken = tok.securityToken,
            objectName = obj
        )
        val url = "https://" + FaceSign.OSS_BUCKET + "." + FaceSign.OSS_HOST + "/" + obj
        val started = System.currentTimeMillis()
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                connectTimeout = 20000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", contentType)
                setRequestProperty("Date", date)
                setRequestProperty("x-oss-security-token", tok.securityToken)
                setRequestProperty("Authorization", auth)
                setFixedLengthStreamingMode(image.size)
            }
            conn.outputStream.use { it.write(image) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            NetLog.add(
                via = "人脸",
                method = "PUT",
                url = url,
                status = code,
                ms = System.currentTimeMillis() - started,
                reqHeaders = linkedMapOf(
                    "Authorization" to (tok.akId.take(6) + "…（OSS 签名）"),
                    "x-oss-security-token" to tok.securityToken.take(6) + "…",
                    "Content-Type" to contentType
                ),
                reqBody = "（" + image.size + " 字节照片）",
                respBody = text
            )
            if (code !in 200..299) {
                NetResult.Rejected(code, "上传本次照片失败：HTTP " + code + " " + ossReason(text))
            } else {
                NetResult.ok(FaceSign.objectUrl(tok.domain, obj))
            }
        } catch (e: Exception) {
            NetResult.Failed("上传本次照片连不上：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** 阿里云 `CompareFace`：`imageUrlA` 是本次图，`imageUrlB` 是底图。回（相似度, RequestId）。 */
    fun compareFace(api: SdApi, imageUrlA: String, imageUrlB: String): NetResult<Pair<Double, String>> {
        val tokRes = ossTokenOf(api, "1")
        val tok = tokRes.valueOrNull() ?: return tokRes.castFailure()
        val now = System.currentTimeMillis()
        val params = FaceSign.compareFaceParams(
            akId = tok.akId,
            akSecret = tok.akSecret,
            securityToken = tok.securityToken,
            imageUrlA = imageUrlA,
            imageUrlB = imageUrlB,
            nonce = FaceSign.nonceOf(now, imageUrlA, imageUrlB),
            atMs = now
        )
        val body = FaceSign.rpcFormBody(params).toByteArray(Charsets.UTF_8)
        val started = System.currentTimeMillis()
        return try {
            val conn = (URL(FaceSign.FACEBODY_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            NetLog.add(
                via = "人脸",
                method = "POST",
                url = FaceSign.FACEBODY_URL + "?Action=CompareFace",
                status = code,
                ms = System.currentTimeMillis() - started,
                reqHeaders = linkedMapOf("Action" to "CompareFace", "Version" to FaceSign.FACEBODY_VERSION),
                reqBody = "ImageURLA=" + imageUrlA + "\nImageURLB=" + imageUrlB,
                respBody = text
            )
            val json = runCatching { JSONObject(text) }.getOrNull()
            val data = json?.optJSONObject("Data")
            val conf = data?.optDouble("Confidence", -1.0) ?: -1.0
            val requestId = json?.optString("RequestId").orEmpty()
            when {
                code !in 200..299 || json == null ->
                    NetResult.Rejected(code, "人脸比对失败：HTTP " + code + " " + aliReason(text))
                requestId.isBlank() -> NetResult.Rejected(code, "人脸比对没有回 RequestId：" + aliReason(text))
                else -> NetResult.ok(conf to requestId)
            }
        } catch (e: Exception) {
            NetResult.Failed("人脸比对连不上：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** 按预检给的次数，逐次把「上传 + 比对」做完。 */
    fun buildRecords(
        api: SdApi,
        plan: FacePlan,
        totalM: Double,
        sampleAt: (Double) -> RunTrack.Sample?,
        rnd: Random = Random(),
        onStage: ((String) -> Unit)? = null
    ): NetResult<List<Map<String, Any?>>> {
        val points = plan.checksOrHalfway(totalM)
        val out = ArrayList<Map<String, Any?>>(points.size)
        for ((i, cp) in points.withIndex()) {
            val dist = FaceSign.plannedDistance(cp.lowerLimit, cp.upperLimit, rnd)
            val s = sampleAt(dist.toDouble())
            onStage?.invoke(
                "正在做人脸校验 " + (i + 1) + "/" + points.size + "（第 " + dist + " 米处）…"
            )
            val r = check(api, plan.image, plan.contentType, plan.baseUrl, plan.threshold)
            val hit = r.valueOrNull()
                ?: return NetResult.Rejected(
                    0,
                    "第 " + (i + 1) + " 次人脸校验失败：" + r.message("未知原因")
                )
            if (!hit.passed) {
                return NetResult.Rejected(
                    0,
                    "第 " + (i + 1) + " 次人脸相似度 " +
                        String.format(java.util.Locale.ROOT, "%.1f", hit.confidence) +
                        " 低于要求 " + hit.threshold + "，这次先别交"
                )
            }
            out.add(
                FaceSign.faceRecord(
                    checkIndex = i + 1,
                    randomDistance = dist,
                    popTimeMs = System.currentTimeMillis(),
                    checkDistanceM = dist,
                    checkLng = s?.lng ?: 0.0,
                    checkLat = s?.lat ?: 0.0,
                    runFaceImg = hit.imageUrl,
                    confidence = hit.confidence,
                    requestId = hit.requestId
                )
            )
        }
        return NetResult.ok(out)
    }

    // ────────────────────────── 内部 ──────────────────────────

    private fun ossTokenOf(api: SdApi, tokenType: String): NetResult<OssToken> {
        val r = api.ossToken(tokenType)
        val json = r.valueOrNull() ?: return r.castFailure()
        val d = json.optJSONObject("data") ?: json
        val ak = d.optString("AccessKeyID")
            .ifBlank { d.optString("accessKeyId") }
            .ifBlank { d.optString("accessKeyID") }
        val secret = d.optString("AccessKeySecret").ifBlank { d.optString("accessKeySecret") }
        val st = d.optString("SecurityToken").ifBlank { d.optString("securityToken") }
        if (ak.isBlank() || secret.isBlank()) {
            return NetResult.Rejected(0, "拿阿里云临时凭据失败：回包没有 AccessKeyID/Secret —— " + json.toString().take(160))
        }
        return NetResult.ok(
            OssToken(
                akId = ak,
                akSecret = secret,
                securityToken = st,
                directory = d.optString("Directory").ifBlank { d.optString("directory") },
                domain = d.optString("Domain").ifBlank { d.optString("domain") }
            )
        )
    }

    /** 从 OSS 的错误体里抠一句人话（`<Code>InvalidAccessKeyId</Code><Message>…</Message>`）。 */
    private fun ossReason(text: String): String {
        val code = Regex("<Code>([^<]*)</Code>").find(text)?.groupValues?.get(1).orEmpty()
        val msg = Regex("<Message>([^<]*)</Message>").find(text)?.groupValues?.get(1).orEmpty()
        return listOf(code, msg).filter { it.isNotBlank() }.joinToString("：").ifBlank { text.take(160) }
    }

    /** 从阿里云的错误体里抠一句人话（`{"Code":"…","Message":"…"}`）。 */
    private fun aliReason(text: String): String {
        val j = runCatching { JSONObject(text) }.getOrNull() ?: return text.take(160)
        val code = j.optString("Code")
        val msg = j.optString("Message")
        return listOf(code, msg).filter { it.isNotBlank() }.joinToString("：").ifBlank { text.take(160) }
    }
}
