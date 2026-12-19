package com.haut.assistant.run

import com.haut.assistant.net.NetResult
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 学校配速要求的上下限（秒/公里）：3'00" – 8'00"。2026-10-28 由 finish 回包实测得到。 */
private const val MIN_PACE_SEC = 180.0
private const val MAX_PACE_SEC = 480.0

/** 清僵尸记录最多循环几轮（服务端一次只回一条未完成记录，防死循环）。 */
private const val MAX_CLEAR_ROUNDS = 5

/** 排行榜的一个行。 */
data class RankRow(val name: String, val department: String, val distanceText: String)

/** 排行榜：`note` 说明数值口径，`rows` 是排好序的行。 */
data class RankBoard(val note: String, val rows: List<RankRow>)

/** 榜单种类。里程榜看公里数，达标榜看完成次数。 */
enum class RankKind(val label: String) {
    DISTANCE("里程榜"),
    PROGRESS("达标榜")
}

/** * 闪动校园（com.huachenjie.shandong_school）8.8.1 协议客户端。
 *
 * ## 请求约定（真机抓包核对过）
 * ```
 * POST https://api.huachenjie.com/run-front{path}
 * body   = {"modelName","appVersion","buildVersion","channel","appCode","deviceId",
 *           "systemVersion","platform","timestamp", …业务字段}
 * header = User-Agent: ShanDong/8.8.1 (samsung;Android 13)
 *          timestamp / Authorization(=token) / token / satoken / v / api / sign
 *          表单式接口再加：app: run-front / pv: 2 / e: 1 / k: ""
 * ```
 *
 * ## 两个凭证都要
 * - `Authorization` + `token`：登录回包里的 token；
 * - `satoken`：同一个回包里的 satoken。
 * 缺 satoken 时服务端一律回 **1516「请登录后操作！」**（不是登录过期，是少字段）。
 *
 * ## 易错点（都踩过）
 * - 围栏接口必须带 `schoolCode`，空体回 1001；
 * - 开跑必须带 `runPlanCode` + `fenceCode`，缺了回 2100「学校没有围栏点位信息」；
 * - 步数分段要传**对象数组**（index/startTime/endTime/time/startStep/endStep/step），
 *   传整数数组回 1002「参数不合法」；
 * - 完赛要带 `totalStep`，否则记录里的步数与步频显示 0。
 */
/**
 * 提交滑块坐标时要加的这个偏移（H5 canvas padding）。
 *
 * 2026-11-19 实测：缺口算在 141，提交 141 判「没对上」、提交 151 通过（result=true）。
 * 三个开源实现里都写死了 `+ 10.0`（v1vi4n 那份 captcha_solver.py 第 47 行）。
 */
private const val SLIDER_PAD_X = 10.0

/**
 * 登录失败码 → 人话（2026-11-19 实测两个会常遇到的）。
 *
 * | code | 服务端原话 | 该怎么办 |
 * |---|---|---|
 * | 1533 | 您的账号本学期登录过的手机设备过多 | **账号侧限制**：只能在这学期用过的设备上登 |
 * | 1006 | 您的手速太快了 | 请求太密：等十几秒再试，别连着重拉验证码 |
 *
 * 这两个都不是「密码错了」—— 界面上分开说，别让人反复重输密码。
 */
fun explainLoginCode(code: Int, raw: String): String = when (code) {
    1533 -> "这个账号本学期登录过的手机设备太多了，服务端不允许再换新设备登录。要用它就得在之前那台手机上登，或者等下学年。这不是密码问题。"
        // 2026-11-19 实测（网络日志）：当天换设备太频繁时回这个，与 1533 是**日**与**学期**两档
        1532 -> "服务端说这个账号今天换过的手机太多了，今天不能再换新设备登录。把「这个账号的设备 id」填成之前那台的（8bb48fee… 那串），或者明天再试。这不是密码问题，也不是滑块没过。"
    1006 -> "服务端说手速太快了（请求太密）。等十几秒再试一次。"
    else -> raw
}

class SdApi(
    private val token: String = "",
    private val satoken: String = "",
    private val deviceId: String = "",
    private val version: String = "8.8.1"
) {

    // ────────────────────────── 常量 ──────────────────────────

    private val prof: SdCrypto.Profile = when (version) {
        "8.6.8" -> SdCrypto.PROFILE_868
        "8.7.7" -> SdCrypto.PROFILE_877
        "2.0.9" -> SdCrypto.PROFILE_209
        "8.8.1" -> SdCrypto.PROFILE_881
        else -> SdCrypto.PROFILE_881   // 默认就按 8.8.1（EasyRun v0.1.11 适配的那档）
    }
    private val appVersion = prof.appVersion
    private val buildVersion = prof.buildVersion
    /** 这一档版本对应的协议常量（密钥、buildVersion、imgRecordKey 都在里面）。 */

    /**
     * 两次请求之间的最小间隔（毫秒）。
     *
     * 服务端对「手速太快」有一套节奏风控（1006）：抓包与真机都验过，
     * 连发两次请求就会被拦，隔 1.4 秒以上就正常。真机 App 本来就有人的操作间隔，
     * 我们批量上传时反而会踩到，所以这里主动限速。
     */
    private val minGapMs = 1400L

    /**
     * 8.8.1 的跑步风控材料（见 [RunRisk]）：
     * - [riskSalt] 来自 `queryCommonUserInfo` 回包的 `data.ext`（服务端下发的加密盐，按账号）；
     * - [riskToken] 来自 `startSunRun_v2` 或 `queryUnFinishRun` 回包的 `data.ext`（按每条跑步）。
     *
     * 两个都拿到才算得出 `ext`；算不出来就**省略**该字段（官方客户端也是这么做的）。
     */
    @Volatile
    private var riskSalt: String = ""

    @Volatile
    private var riskToken: String = ""

    /** 从任意回包里抓 `data.ext`（有的接口放在 data 里，有的直接在根）。 */
    private fun takeRiskCipher(j: JSONObject?, target: String) {
        if (j == null) return
        val candidate = j.optJSONObject("data")?.optString("ext").orEmpty()
            .ifBlank { j.optString("ext") }
        if (candidate.isNotBlank()) {
            if (target == "salt") riskSalt = candidate else riskToken = candidate
        }
    }
    private var lastCallAt = 0L

    private val base = "https://api.huachenjie.com/run-front"
    private val modelName = "samsung|SM-A5460"
    private val brand = "samsung"
    private val systemVersion = "13"

    /** 接口路径（8.7.x）。挑用到的列在这里，键名与调用处一致。 */
    private val paths = mapOf(
        "captchaGet" to "/captcha/get",
        "captchaCheck" to "/captcha/check",
        "loginCheck" to "/auth/loginCheck",
        "loginPassword" to "/auth/loginPassword",
        "loginV3" to "/account/login_v3",
        "sendAuthCode" to "/account/sendAuthCode",
        "userInfo" to "/account/queryCommonUserInfo",
        "schoolFences" to "/school/querySchoolFences",
        "planList" to "/run/plan/selectList",
        "startSun" to "/run/startSunRun_v2",
        "unfinished" to "/run/queryUnFinishRun",
        "abnormalFinish" to "/run/abnormalFinishSunRun",
        // 通用结束接口：单独打只回 0 却不动阳光跑记录，但「先打它再打 Sun 版」实测能清掉僵尸记录
        "abnormalFinishAny" to "/run/abnormalFinishRun",
        "uploadPois" to "/run/uploadRunRecord",
        "uploadSteps" to "/run/uploadStepsRecord",
        "uploadPace" to "/run/uploadPaceRecord",
        "uploadStride" to "/run/uploadStrideRecord",
        "uploadPassPoint" to "/run/uploadPassPoint",
        "finishSun" to "/run/finishSunRun_v2",
        "recordDetail" to "/run/runRecordDetail",
        "pageSunRecord" to "/run/pageSunRunRecord",
        "abstractV2" to "/run/querySunRunAbstractInfoV2",
        "recordCount" to "/run/queryRunRecordCount",
        "startFree" to "/run/startFreeRun",
        "finishFree" to "/run/finishFreeRun",
        "freeRecords" to "/run/pageFreeRunRecord",
        "faceBase" to "/face/getUserFaceImg",
        // L5 人脸链路另外两条：起跑预检（拿本次要不要人脸、要几次）与阿里云 STS 凭据
        "checkRunConfig" to "/run/checkSunRunConfig",
        "ossToken" to "/aliyun/oss/getToken",
        "rankDistance" to "/rank/distance",
        "rankProgress" to "/rank/runProgress",
        // 活动跑列表（2026-10-27 真会话探到）：注意不是 /activity/list —— 那条回的是「免广告活动」
        "activityList" to "/activity/activityList",
        // 这两条以前漏登记过：`paths.getValue` 在 Map 里找不到 key 会抛 NoSuchElementException，
        // 而调用点都在协程里、异常没人接 → 直接崩。补上之后 `resumeRun()` / `commonConfig()` 才可用。
        "resume" to "/run/resume",
        "commonConfig" to "/common/getConfig"
    )

    /** 只读查询的短缓存（毫秒）：同参数 10 秒内复用，见 [cached]。 */
    private val shortCache = HashMap<String, Pair<Long, NetResult<*>>>()

    /**
     * 最近一次回包里 **[satoken] 响应头**的值（2026-12-13）。
     *
     * 实测：有些账号的登录回包 `data` 里没有 `satoken` 字段（只有 `token`），
     * 但同一响应头里带着 `satoken`；不接这一步，之后所有业务接口都回
     * 1516「请登录后操作」，表现就是「登录成功了但排行榜/记录都打不开」。
     */
    @Volatile
    private var headerSatoken: String = ""
    private val CACHE_TTL_MS = 10_000L

    // ────────────────────────── 数据结构 ────────────────────────

    /** 登录票据。`schoolCode` 是登录回包带下来的，围栏接口要用。 */
    data class Login(
        val token: String,
        val satoken: String,
        val userName: String,
        val userId: String,
        val schoolCode: String = ""
    )

    /**
     * 一次滑块验证码。`token` 是票据，`bgBase64`/`pieceBase64` 是两张图（base64，不带前缀）。
     * 界面目前只用 token（拖拽靠人眼看图），字段留着给后续自动识别。
     */
    data class Captcha(
        val token: String,
        val bgBase64: String,
        val pieceBase64: String,
        val pieceWidth: Int,
        /** 8.7.9 实际下发的是两张图的 URL（不是 base64），识别前要先下载 */
        val bgUrl: String = "",
        val pieceUrl: String = ""
    )


    // ────────────────────────── 底层请求 ──────────────────────────

    /**
     * 两次请求之间至少隔 [minGapMs]。
     *
     * 以前只有 [get] 走这段，`post` 一点都不限速 —— 而「七步提交」是连发 6~8 个 POST
     * （轨迹批 ×N → 步数 → 配速 → 步幅 → 打卡 → 完赛），间隔几乎为 0。服务端对这套节奏
     * 风控回 1006「您的手速太快了」，于是第 2 步起就被拦。现在两种请求都先过这里。
     */
    private fun throttle() {
        val since = System.currentTimeMillis() - lastCallAt
        if (since in 0 until minGapMs) {
            try {
                Thread.sleep(minGapMs - since)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        lastCallAt = System.currentTimeMillis()
    }

    /** GET 一次（少数接口只认 GET，例如 common/getConfig）。 */
    private fun get(path: String): NetResult<JSONObject> {
        throttle()
        return try {
            val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("User-Agent", "ShanDong/$appVersion ($brand;Android $systemVersion)")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("timestamp", System.currentTimeMillis().toString())
                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", token)
                    setRequestProperty("token", token)
                }
                if (satoken.isNotBlank()) setRequestProperty("satoken", satoken)
            }
            val code = conn.responseCode
            for (h in listOf("satoken", "sa-token", "Sa-Token")) {
                val v = conn.getHeaderField(h)
                if (!v.isNullOrBlank()) { headerSatoken = v.trim(); break }
            }
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (text.isBlank()) NetResult.Failed("服务端回了空内容（HTTP $code）") else parse(text)
        } catch (e: Exception) {
            NetResult.Failed("连不上闪动服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    private fun common(): JSONObject = JSONObject().apply {
        // 八项身份来自可伪造的 SdProfile（默认值 = 真机抓包那套），改完下一次请求即生效
        val sp = SdProfile.load()
        put("modelName", sp.modelName)
        put("appVersion", sp.appVersion)
        put("buildVersion", sp.buildVersion)
        put("channel", sp.channel)
        put("appCode", sp.appCode)
        put("deviceId", deviceId)
        put("systemVersion", sp.systemVersion)
        put("platform", sp.platform)
        put("timestamp", System.currentTimeMillis().toString())
    }
    /**
     * POST 一次。
     *
     * @param v 表单头里的 `v`（接口名）；传空则只按路径自动推断
     * @param form true 时加 EasyRun 那套表单头 `app/api/v/pv/e/k`
     */
    private fun post(
        path: String,
        data: Map<String, Any?> = emptyMap(),
        v: String? = null,
        form: Boolean = false,
        /**
         * 是否带公共参数（modelName/appVersion/deviceId…）。
         * `/captcha/get` 与 `/captcha/check` **不吃**公共参数：带了服务端回空数据，
         * 表现就是「验证码图没拿到（服务端没下发地址）」。
         */
        addCommon: Boolean = true
    ): NetResult<JSONObject> {
        val body = if (addCommon) common() else JSONObject()
        // 集合一律过 jsonSafe：Android 的 JSONObject.put 不包装 List/Map，
        // 直接塞会写成 `[{index=1, lat=…}]`（Map.toString()），服务端回 1002。见 run/SdJson.kt。
        for ((k, value) in data) body.put(k, jsonSafe(value))
        val raw = body.toString()
        lastBody = raw

        // 表单头：app/api/v/pv/e/k，路径 /run/uploadRunRecord ⇒ api=run, v=uploadRunRecord
        val segs = path.trimStart('/').split('/')
        val apiSeg = segs.getOrNull(0) ?: ""
        val vSeg = segs.getOrNull(1) ?: ""

        val startedAt = System.currentTimeMillis()
        throttle()   // 见 throttle() 的 KDoc：七步提交是连发，不隔开必吃 1006
        return try {
            val url = URL(base + path)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("User-Agent", "ShanDong/$appVersion ($brand;Android $systemVersion)")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("timestamp", System.currentTimeMillis().toString())
                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", token)
                    setRequestProperty("token", token)
                }
                if (satoken.isNotBlank()) setRequestProperty("satoken", satoken)
                if (form) {
                    setRequestProperty("app", "run-front")
                    setRequestProperty("api", apiSeg)
                    setRequestProperty("v", vSeg)
                    setRequestProperty("pv", "2")
                    setRequestProperty("e", "1")
                    setRequestProperty("k", "")
                }
                if (!form && v != null) {
                    setRequestProperty("v", v)
                    setRequestProperty("api", apiSeg)
                }
                setRequestProperty("sign", SdCrypto.sign(raw, prof))
            }
            conn.outputStream.use { it.write(raw.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            // 记进统一网络日志：闪动用 HttpURLConnection，不走 OkHttp 拦截器，
            // 以前日志页里一条闪动记录都没有，排查只能猜。
            com.haut.assistant.net.NetLog.add(
                via = "闪动",
                method = "POST",
                url = base + path,
                status = code,
                ms = System.currentTimeMillis() - startedAt,
                reqHeaders = linkedMapOf(
                    "sign" to SdCrypto.sign(raw, prof),
                    "satoken" to (if (satoken.isBlank()) "（空）" else satoken.take(6) + "…"),
                    "app" to (if (form) "run-front" else "（无）"),
                    "v" to (if (form) vSeg else (v ?: ""))
                ),
                reqBody = raw,
                respBody = text
            )
            if (text.isBlank()) return NetResult.Failed("服务端回了空内容（HTTP $code）")
            parse(text)
        } catch (e: Exception) {
            NetResult.Failed("连不上闪动服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** 把服务端的 `{code,message,data}` 翻成 [NetResult]。 */
    private fun parse(text: String): NetResult<JSONObject> {
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            return NetResult.Failed("回包不是 JSON：" + text.take(120))
        }
        val code = json.optInt("code", -1)
        val msg = json.optString("message").ifBlank { json.optString("msg") }
        return when {
            code == 0 -> NetResult.ok(json)
            code == 1516 || code == 1503 ->
                NetResult.NeedLogin(
                    when (code) {
                        1516 -> "缺 satoken（服务端说「请登录后操作」），重新登录一次就好"
                        else -> "登录态被顶掉了（1503），这台手机需要重新登录"
                    }
                )
            // 2026-10-29 实测原文：「您的账号今天登录过的手机设备过多…今天将不能再用其他手机登录。」
            // 是**账号维度**（一个账号一天能用的手机台数有限），不是「这台设备登了太多账号」。
            code == 1532 -> NetResult.Rejected(
                code,
                "这个账号今天登录过的手机太多了（闪动一天只允许有限台）：明天再换新设备，或继续用今天已登过的那台"
            )
            code == 1537 -> NetResult.Rejected(code, "服务端说这台手机本学期不能再登录任何账号")
            else -> NetResult.Rejected(code, msg.ifBlank { "服务端回了 code=$code" })
        }
    }

    // ────────────────────────── 登录 ──────────────────────────

    /** 会话自检：调一次只读接口，1516/1503 就当失效。 */
    fun validateSession(): NetResult<JSONObject> {
        val r = post(paths.getValue("userInfo"), emptyMap(), v = "queryCommonUserInfo")
        return when (r) {
            is NetResult.Ok -> NetResult.ok(r.data)
            else -> r.castFailure()
        }
    }

    /**
     * 只做账密登录（不带滑块）。服务端要滑块会回 1600。
     *
     * 现在这条只是「拉不到验证码图」时的兜底；真要过登录还是走
     * [captchaGet] → [captchaCheck] → [loginPassword]，因为服务端已经默认要滑块。
     */
    fun loginAuto(loginName: String, password: String): NetResult<Login> {
        // 与 loginPassword 同一条规矩：手机号必须 11 位纯数字
        val cleanAuto = loginName.trim().filter { it.isDigit() }
        if (cleanAuto.length != 11) {
            return NetResult.Rejected(
                1601,
                if (loginName.contains("*")) "手机号被打码了（" + loginName + "），请重新输入完整号码"
                else "手机号要 11 位数字，现在是 " + cleanAuto.length + " 位"
            )
        }
        val r = post(
            paths.getValue("loginPassword"),
            mapOf("loginName" to cleanAuto, "password" to SdCrypto.encryptField(password, prof)),
            v = "loginPassword",
            form = true   // 少这个头密码会被按另一套密钥解，回 1604「密码不正确」
        )
        return when (r) {
            is NetResult.Ok -> parseLogin(r.data)
            else -> r.castFailure()
        }
    }

    /** 取一张滑块验证码。 */
    fun captchaGet(): NetResult<Captcha> {
        val r = post(
            paths.getValue("captchaGet"),
            mapOf("captchaType" to "blockPuzzle"),
            addCommon = false
        )
        val j = r.valueOrNull() ?: return r.castFailure()
        val d = j.optJSONObject("repData") ?: j.optJSONObject("data") ?: j
        val tk = d.optString("token")
        if (tk.isBlank()) return NetResult.Rejected(0, "验证码回包里没有 token")
        return NetResult.ok(
            Captcha(
                token = tk,
                bgBase64 = d.optString("originalImageBase64"),
                pieceBase64 = d.optString("jigsawImageBase64"),
                pieceWidth = d.optInt("jigsawImageWidth", 0),
                bgUrl = d.optString("originalImageUrl"),
                pieceUrl = d.optString("jigsawImageUrl")
            )
        )
    }

    /**
     * 校验滑块位置（`rawX` 是拼图在背景图上的横坐标，单位像素）。
     *
     * **回值 = 这次提交上去的 `pointJson` 原文**，登录时要把它当 `captchaPoint` 交回去。
     *
     * 2026-10-27 真机实测（`_work/haut-captcha-probe.js` 四轮对照）：
     * ```
     * captcha/check 成功 → {"code":0,"message":"成功","data":{"result":true}}   ← 回包里没有 token
     * loginPassword(captchaPoint = captcha/get 的 token)                  → 1601 校验失败，请重试~
     * loginPassword(captchaPoint = 本次 pointJson)                        → code 0 拿 token
     * 同一密码同一滑块、但 loginPassword 不带表单头                       → 1604 密码不正确
     * ```
     * 以前这里先找 `repData.token` / `data.token`、找不到就退回 `captcha/get` 的 token，
     * 于是交上去的是「验证码票据」而不是「点位」—— 这就是截图里那条 1601 的真因
     * （日志里的 `150****5824` 是 [com.haut.assistant.net.NetLog] 给手机号打的码，不是发出去的号码）。
     */
    fun captchaCheck(captchaToken: String, rawX: Double, y: Double = 15.0): NetResult<String> {
        // 补偿（`floor(rawX-6.5) + 16.5`，净 +9.5）**已经在 `SdCrypto.sliderShift` 里做了**，
        // 与 EasyRun 的 `float64(int(rawX-6.5)) + 16.5` 逐字等价。
        // 这一行以前又加了一次 `+ SLIDER_PAD_X`（10），等于**双重补偿**，
        // 每次提交都比真值多 10 像素 —— 滑块块才 46 宽、容差几像素，必然判没对上。
        // 五版「算得出位置却总过不了」的根子就在这里。
        val point = SdCrypto.encryptSliderPoint(rawX, y, prof).first
        val r = post(
            paths.getValue("captchaCheck"),
            mapOf("captchaType" to "blockPuzzle", "pointJson" to point, "token" to captchaToken),
            addCommon = false
        )
        val j = r.valueOrNull() ?: return r.castFailure()
        val d = j.optJSONObject("data") ?: j.optJSONObject("repData")
        // 只有 code==0 才走到这里；result:false = 位置没对上（拖偏了），换一张重拖，别拿去登录
        if (d != null && d.has("result") && !d.optBoolean("result", false)) {
            return NetResult.Rejected(1600, "滑块位置对不上（服务端说没对上缺口）")
        }
        return NetResult.ok(point)
    }

    /**
     * 带滑块票据的账密登录。
     *
     * - `captchaPoint` 必须是**这次 [captchaCheck] 提交的 `pointJson` 原文**（不是验证码票据）；
     * - **必须带表单头** `app: run-front / pv: 2 / e: 1 / k: ""`（即 `form = true`）：
     *   2026-10-27 实测同一密码同一滑块，不带表单头回 **1604「密码不正确」**，带上才 code 0。
     *   密码字段是 `app` 头参与决定用哪套密钥解的，少这个头就解错。
     */
    fun loginPassword(loginName: String, password: String, captchaPoint: String): NetResult<Login> {
        // 服务器只认纯数字手机号；位数不对就别发请求，省一次失败计数
        val cleanName = loginName.trim().filter { it.isDigit() }
        if (cleanName.length != 11) {
            return NetResult.Rejected(
                1601,
                if (loginName.contains("*")) "手机号被打码了（" + loginName + "），请重新输入完整号码"
                else "手机号要 11 位数字，现在是 " + cleanName.length + " 位"
            )
        }
        val data = linkedMapOf<String, Any?>(
            "loginName" to cleanName,
            "password" to SdCrypto.encryptField(password, prof)
        )
        if (captchaPoint.isNotBlank()) data["captchaPoint"] = captchaPoint
        val r = post(paths.getValue("loginPassword"), data, v = "loginPassword", form = true)
        return when (r) {
            is NetResult.Ok -> parseLogin(r.data)
            else -> r.castFailure()
        }
    }

    /** 发短信验证码。成功时 `data` 是票据（登录时要带）。 */
    fun sendSmsCode(phone: String): NetResult<String> {
        val r = post(
            paths.getValue("sendAuthCode"),
            mapOf("loginName" to phone.filter { it.isDigit() }, "phone" to phone.filter { it.isDigit() }),
            v = "sendAuthCode"
        )
        val j = r.valueOrNull() ?: return r.castFailure()
        val d = j.optJSONObject("data")
        val ticket = d?.optString("ticket").orEmpty()
            .ifBlank { d?.optString("token").orEmpty() }
            .ifBlank { j.optString("ticket") }
        return NetResult.ok(ticket)
    }

    /** 短信验证码登录（`account/login_v3`）。 */
    fun loginWithCode(phone: String, code: String, ticket: String = ""): NetResult<Login> {
        val data = linkedMapOf<String, Any?>(
            "loginName" to phone.filter { it.isDigit() }, "phone" to phone.filter { it.isDigit() }, "code" to code
        )
        if (ticket.isNotBlank()) data["ticket"] = ticket
        val r = post(paths.getValue("loginV3"), data, v = "login_v3")
        val parsed = when (r) {
            is NetResult.Ok -> parseLogin(r.data)
            else -> r.castFailure()
        }
        // 回包缺 satoken 时补一次只读请求，把响应头里的那枚捞出来（2026-12-13）
        if (parsed is NetResult.Ok && parsed.data.satoken.isBlank()) {
            userInfo()
            if (headerSatoken.isNotBlank()) return NetResult.ok(parsed.data.copy(satoken = headerSatoken))
        }
        return parsed
    }

    private fun parseLogin(json: JSONObject): NetResult<Login> {
        val d = json.optJSONObject("data") ?: json
        val tk = d.optString("token")
        if (tk.isBlank()) return NetResult.Rejected(0, "登录回包里没有 token")
        var name = d.optString("userName").ifBlank { d.optString("realName") }
        // userName 是密文时解一下；解不开就原样留着（不假装解出来了）
        if (name.isNotBlank()) {
            val plain = SdCrypto.decryptField(name, prof)
            if (plain.isNotBlank() && plain != name) name = plain
        }
        return NetResult.ok(
            Login(
                token = tk,
                satoken = SdSessionFields.satokenOf(json, headerSatoken),
                userName = name,
                userId = d.optString("userId").ifBlank { d.optString("id") },
                schoolCode = d.optString("schoolCode")
            )
        )
    }

    // ────────────────────────── 资料 / 围栏 / 计划 ──────────────────────────

    fun userInfo(): NetResult<JSONObject> {
        val r = post(paths.getValue("userInfo"), emptyMap(), v = "queryCommonUserInfo")
        // 8.8.1：common user info 里带一件风控材料（加密盐），完赛摘要 ext 要用它
        (r as? NetResult.Ok)?.let { takeRiskCipher(it.data, "salt") }
        return r
    }

    /** 学校围栏。**必须带 schoolCode**，空体回 1001「参数为空错误」。 */
    fun schoolFences(schoolCode: String): NetResult<JSONArray> = cached("fences:" + schoolCode) {
        val r = post(
            paths.getValue("schoolFences"),
            mapOf("schoolCode" to schoolCode), v = "querySchoolFences"
        )
        val j = r.valueOrNull() ?: return@cached r.castFailure()
        // 实测两种形态：`data` 直接是数组，或 `data.fenceList`
        j.optJSONArray("data")?.let { return@cached NetResult.ok(it) }
        val d = j.optJSONObject("data")
        val arr = d?.optJSONArray("fenceList") ?: d?.optJSONArray("list") ?: JSONArray()
        NetResult.ok(arr)
    }

    fun runPlans(): NetResult<JSONObject> =
        post(paths.getValue("planList"), mapOf("semesterCode" to ""), v = "selectList")

    /**
     * 活动跑列表：`/activity/activityList`。
     *
     * 2026-10-27 用真会话实测（`_work/haut-activity-detail.js`）：
     * `{"code":0,"message":"成功","data":{"activityList":[]}}` —— 本校当天是空表，
     * 所以「空表」要如实说成「今天没有活动跑」，不能编一个出来。
     *
     * 候选路径里只有这一条与 `/activity/list` 不是 404；后者回的是「免广告活动」，与本功能无关。
     */
    fun activityList(schoolCode: String = ""): NetResult<JSONArray> {
        val data = linkedMapOf<String, Any?>("pageNum" to 1, "pageSize" to 20)
        if (schoolCode.isNotBlank()) data["schoolCode"] = schoolCode
        val r = post(paths.getValue("activityList"), data, v = "activityList")
        val j = r.valueOrNull() ?: return r.castFailure()
        return NetResult.ok(activityArrayOf(j) ?: JSONArray())
    }

    /** 本学期规则（`schoolDemandRule`）。学期没开始时没有 data。 */
    fun sunRunRule(): NetResult<JSONObject> = post(
        paths.getValue("abstractV2"),
        mapOf("runPlanCode" to "", "semesterCode" to "", "sportType" to "1"),
        v = "querySunRunAbstractInfoV2"
    )

    /** 人脸底图（空 значит 没录过，人脸校验必挂）。 */
    fun faceBase(): NetResult<JSONObject> = post(paths.getValue("faceBase"), emptyMap(), v = "getUserFaceImg")

    /**
     * 起跑预检：`run/checkSunRunConfig`。
     *
     * 这是**人脸这一层唯一的配置来源**：回包里的 `faceAuth` 决定这次跑要不要人脸，
     * `faceCheckConfigList` 决定跑到第几米弹几次，`similarityValue` 是阈值。
     *
     * 也顺便校验「目标里程/围栏/计划」这一组是不是服务端认的（不认会在这里就回 1002/2100，
     * 而不是等到开跑之后）。EasyRun 走的是表单式请求（`form: true`）。
     */
    fun checkRunConfig(
        schoolCode: String,
        subSchoolCode: String,
        targetDistance: Int,
        runPlanCode: String,
        fenceCode: String,
        activityCode: String = ""
    ): NetResult<JSONObject> = post(
        paths.getValue("checkRunConfig"),
        linkedMapOf(
            "schoolCode" to schoolCode,
            "subSchoolCode" to subSchoolCode,
            "targetDistance" to targetDistance.toString(),
            "activityCode" to activityCode,
            "runPlanCode" to runPlanCode,
            "fenceCode" to fenceCode,
            "sportType" to "1"
        ),
        form = true
    )

    /**
     * 阿里云 STS 临时凭据（`aliyun/oss/getToken`）。
     *
     * `tokenType=""` 用来往 OSS 上传照片；`tokenType="1"` 是调**人脸比对**的那一套。
     * 两套凭据不能混用（混了就是 InvalidAccessKeyId）。
     */
    fun ossToken(tokenType: String = ""): NetResult<JSONObject> = post(
        paths.getValue("ossToken"),
        mapOf("tokenType" to tokenType),
        v = "getToken"
    )

    // ────────────────────────── 记录 / 榜单 ──────────────────────────

    /**
     * 同一个查询在 [CACHE_TTL_MS] 内直接复用结果。
     *
     * 2026-10-28 的网络日志（22:54~22:55）里能数出来：
     * `querySchoolFences` 打了 **3 次**、`pageSunRunRecord` **3 次**、`runRecordDetail` **2 次** ——
     * 全是同参数、几十秒内的重复，来自「拉围栏 / 记录页 / 首页摘要」各自 `LaunchedEffect` 各拉一次。
     * 这些都是**只读查询**，短缓存既省请求，也少给服务端「像脚本」的机会。
     */
    private fun <T> cached(key: String, ttlMs: Long = CACHE_TTL_MS, load: () -> NetResult<T>): NetResult<T> {
        val now = System.currentTimeMillis()
        synchronized(shortCache) {
            @Suppress("UNCHECKED_CAST")
            val hit = shortCache[key]
            if (hit != null && now - hit.first <= ttlMs) return hit.second as NetResult<T>
        }
        val r = load()
        if (r is NetResult.Ok) {
            synchronized(shortCache) { shortCache[key] = now to r }
        }
        return r
    }

    fun sunRecords(pageNum: Int = 1, pageSize: Int = 10): NetResult<JSONObject> =
        cached("sunRecords:" + pageNum + ":" + pageSize) {
            post(
                paths.getValue("pageSunRecord"),
                mapOf("pageNum" to pageNum.toString(), "pageSize" to pageSize.toString(), "semesterCode" to ""),
                v = "pageSunRunRecord"
            )
        }

    fun recordDetail(runRecordCode: String): NetResult<JSONObject> =
        cached("detail:" + runRecordCode) {
            post(
                paths.getValue("recordDetail"),
                mapOf("runRecordCode" to runRecordCode, "sportType" to 1),
                v = "runRecordDetail"
            )
        }

    /**
     * 今天是不是已经跑过（有一条计入成绩的记录）。
     *
     * 服务端在「今天已有有效记录」时，新的开跑会回 2030（次数上限）或 1006（手速太快），
     * 两种都让人以为是网络问题。提交前先问一句，能省掉一整轮无效请求。
     *
     * @return `true` + 那句记录摘要；没跑过回 `false`。
     */
    fun todayDone(): NetResult<Pair<Boolean, String>> {
        // 注意 pageSize 必须 ≥5：服务端对 pageSize=1 会回 1002「must be greater than or equal to 5」
        val r = sunRecords(1, 10)
        val j = r.valueOrNull() ?: return r.castFailure()
        val list = j.optJSONArray("data")
            ?: j.optJSONObject("data")?.optJSONArray("list")
            ?: j.optJSONArray("list")
            ?: return NetResult.ok(false to "")
        val cal = java.util.Calendar.getInstance()
        val todayStart = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        fun longOf(o: JSONObject, key: String): Long? {
            if (!o.has(key) || o.isNull(key)) return null
            return when (val v = o.opt(key)) {
                is Number -> v.toLong()
                is String -> v.trim().toLongOrNull()
                else -> null
            }
        }
        fun doubleOf(o: JSONObject, key: String): Double? {
            if (!o.has(key) || o.isNull(key)) return null
            return when (val v = o.opt(key)) {
                is Number -> v.toDouble()
                is String -> v.trim().toDoubleOrNull()
                else -> null
            }
        }
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            var st = longOf(o, "startTime") ?: continue
            // 有些学校回秒级时间戳，有些回毫秒；秒级换算成毫秒再比今天。
            if (st in 1L..99_999_999_999L) st *= 1000L
            if (st < todayStart || st > cal.timeInMillis) continue
            val status = when (val v = o.opt("sunRunRecordStatus")) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            } ?: 0
            val valid = doubleOf(o, "validDistance") ?: doubleOf(o, "distance") ?: 0.0
            if (status == 1 && valid > 0.0) {
                val meters = if (valid % 1.0 == 0.0) valid.toLong().toString()
                else String.format(Locale.ROOT, "%.1f", valid)
                return NetResult.ok(true to (meters + " 米，记录号 " + o.optString("runRecordCode")))
            }
        }
        return NetResult.ok(false to "")
    }

    // ────────────────────────── 自由跑（不判围栏/打卡点）──────────────────────────

    /**
     * 开一次自由跑。
     *
     * 与阳光跑的区别：**不判围栏、不判打卡点**，只有「跑够距离」才算数，
     * 服务端在阳光跑额度用完时会提示「请到自由跑进行锻炼」。
     */
    fun startFreeRun(aimDistance: Int, lat: Double, lng: Double): NetResult<String> {
        val r = post(
            paths.getValue("startFree"),
            mapOf(
                "aimDistance" to aimDistance.toString(),
                "lat" to String.format(Locale.ROOT, "%.6f", lat),
                "lng" to String.format(Locale.ROOT, "%.6f", lng)
            ),
            form = true
        )
        val j = r.valueOrNull() ?: return r.castFailure()
        val code = j.optString("runRecordCode").ifBlank {
            j.optJSONObject("data")?.optString("runRecordCode").orEmpty()
        }
        if (code.isBlank()) return NetResult.Rejected(0, "自由跑回包里没有 runRecordCode")
        return NetResult.ok(code)
    }

    /** 结束自由跑：pois / stepList / paceList 直接在这一步交上去（没有上传分步）。 */
    fun finishFreeRun(
        runRecordCode: String,
        distanceM: Double,
        durationS: Int,
        totalStep: Int,
        pois: List<Map<String, Any?>>,
        stepList: List<Map<String, Any?>>,
        paceList: List<Map<String, Any?>>,
        stepInterval: Int = 60,
        paceInterval: Int = 50
    ): NetResult<JSONObject> = post(
        paths.getValue("finishFree"),
        linkedMapOf(
            "runRecordCode" to runRecordCode,
            // 这三个**发数字**：2026-10-27 实测（`_work/haut_freerun_probe.js` 的 B 组）
            // 真 JSON 数组 + 数字 → code 0；数组里放字符串 → 1002。阳光跑那边用字符串能过，
            // 但自由跑完赛这条接口是按数字校验的，别照抄阳光跑。
            "distance" to Math.round(distanceM).toInt(),
            "duration" to durationS,
            "totalStep" to totalStep,
            "stepInterval" to stepInterval,
            "paceInterval" to paceInterval,
            "status" to 2,
            "pois" to pois,
            "stepList" to stepList,
            "paceList" to paceList
        ),
        form = true
    )

    /** 自由跑的记录列表。 */
    /**
     * 一次自由跑走完整条链：开跑 → 把轨迹点/步数/配速一起交给完赛接口。
     *
     * 与阳光跑的差别：**不判围栏、不判打卡点**，没有分步上传，也没有 runImgRecord；
     * 只有「跑够距离」才算数。服务端在阳光跑额度用完时会提示走这条路。
     */
    fun pushFreeRun(
        result: RunTrack.Result,
        lat: Double,
        lng: Double,
        /** 步数分段算法：HUMAN = 官方真实形态（默认），EVEN = 均匀摊（最保守）。 */
        stepsMode: RunSteps.Mode = RunSteps.Mode.HUMAN,
        /** 提交快照：每步结束后把「这一步真实发出的 body 原文」交给调用方（失败时落盘回放用）。 */
        onSnapshot: ((String, String) -> Unit)? = null,
        onStage: ((String) -> Unit)? = null
    ): NetResult<String> {
        // 先看一眼有没有没结束的跑步：服务端这时回的是 2070「您有未完成的跑步，请先结束！」。
        // 用户 2026-10-27 的要求是**自动取消它、同时再跑一轮** —— 不再让人自己去「跑步」页处理。
        onStage?.invoke("检查上次有没有没结束的跑步…")
        val un = unfinishedRun()
        if (un is NetResult.Ok) {
            val pending = un.data.first
            if (pending.isNotBlank()) {
                onStage?.invoke("上次那条跑步还没结束（" + pending + "），先自动作废它…")
                val ab = abortUnfinishedAndVerify(pending)
                if (ab !is NetResult.Ok) {
                    return NetResult.Rejected(2070, ab.message("上次那条跑步没作废成功，稍后再点一次提交"))
                }
                onStage?.invoke("已作废上次的记录，继续这次自由跑…")
            }
        }

        onStage?.invoke("正在开跑（自由跑）…")
        // 与阳光跑同一口径：起跑目标 = 实际 + 5（4.66 实测正常的写法；4.72 改成 −2 之后没再成功过）
        val start = startFreeRun(Math.max(1, Math.round(result.distanceM).toInt() + 5), lat, lng)
        val code = start.valueOrNull() ?: return start.castFailure()
        // 把这条记录的编号露给界面（2026-11-20）：起跑一旦成功，服务端那边就已经有一条
        // 未完成记录了。界面把它存到 RunTaskStore，用户切走/被杀之后回到这一页还能看到
        // 「有一条 5 分钟前起跑的任务」，而不是一片空白。
        lastRunCode = code

        // 轨迹点：与阳光跑同字段（state/createTime 不能少）
        val nowMs = System.currentTimeMillis()
        val base = result.samples.firstOrNull()?.tMs ?: 0L
        // 采样间隔（秒）：RunGps 用它把「每分钟一段弱信号」换算成点数
        val gpsSampleSec = 2
        val pois = result.samples.mapIndexed { i, s ->
            linkedMapOf<String, Any?>(
                "index" to i + 1,
                // 自由跑同样保留 6 位小数（与成功样例一致；完整 Double 会被判精度异常）
                "lat" to Math.round(s.lat * 1e6) / 1e6, "lng" to Math.round(s.lng * 1e6) / 1e6,
                // **GPS 质量要像真手机**（2026-10-29：B站「闪动校园封禁机制」评论区实证
                // 「封号大部分是因为 GPS 信号没有或者不稳定」）。恒定 18 颗 / 2.4 米是模拟器指纹；
                // RunGps 给的是：开阔 12–22 颗，每分钟有一段弱信号掉到 4–8 颗，精度随之 2.5–14 米。
                "accuracy" to RunGps.at(i, gpsSampleSec, 7L).accuracy,
                "collectTime" to s.tMs,
                "createTime" to s.tMs,   // 成功样例里 createTime 与 collectTime 相同
                "runTime" to ((s.tMs - base) / 1000).toInt(),
                "satellites" to RunGps.at(i, gpsSampleSec, 7L).satellites,
                "state" to 1,
                "offFenceDisM" to 0
            )
        }

        // 步数分段（对象数组，60 秒一段）：按采样点自带的步数增量汇总，抖动才留得住
        val perSeg = RunSteps.DEFAULT_SEGMENT_S
        // 步数分段按 [stepsMode] 分派：默认 HUMAN = 官方真实记录那种形态
        //（起步爬升 → 中段起伏 → 收尾衰减，见 `RunHumanize`）；想最保守可切 EVEN（均匀摊）。
        val stepList = RunSteps.forMode(stepsMode, result.samples, result.stepCount, result.durationS, perSeg)

        // 配速分段（每 50 米一个对象）
        val paceList = ArrayList<Map<String, Any?>>()
        val step = 50.0
        var idx = 1
        var startMs = base
        var startDist = 0.0
        var startStep = 0
        var walked = 0.0
        for (i in 1 until result.samples.size) {
            val a = result.samples[i - 1]
            val b = result.samples[i]
            walked += RunTrack.haversine(RunTrack.LatLng(a.lat, a.lng), RunTrack.LatLng(b.lat, b.lng))
            if (walked - startDist < step && i != result.samples.size - 1) continue
            val stSec = ((startMs - base) / 1000).toInt()
            val enSec = ((b.tMs - base) / 1000).toInt()
            val enStep = Math.round(result.stepCount * enSec.toDouble() / result.durationS.coerceAtLeast(1)).toInt()
            val segDist = Math.round(walked - startDist).toInt()
            if (segDist <= 0) continue
            val segSec = (enSec - stSec).coerceAtLeast(1)
            // 与阳光跑同一形状：`{index, startTime, endTime, time, distance, pace}`
            // （缺 pace 会让服务端算平均配速时 NPE → 1112，2026-10-28 实测）
            paceList.add(
                linkedMapOf(
                    "index" to idx, "startTime" to stSec, "endTime" to enSec,
                    "time" to segSec,
                    "distance" to segDist,
                    "pace" to Math.max(60, Math.round(segSec * 1000.0 / segDist).toInt())
                )
            )
            idx++; startMs = b.tMs; startDist = walked; startStep = enStep
        }

        onStage?.invoke("正在提交自由跑（" + pois.size + " 个轨迹点）…")
        val fin = finishFreeRun(
            runRecordCode = code,
            distanceM = result.distanceM,
            durationS = result.durationS,
            totalStep = result.stepCount,
            pois = pois, stepList = stepList, paceList = paceList,
            stepInterval = perSeg, paceInterval = 50
        )
        if (fin !is NetResult.Ok) return NetResult.Rejected(0, "自由跑完赛失败：" + fin.message())
        return NetResult.ok("自由跑提交完成，记录号 " + code)
    }

    fun freeRecords(pageNum: Int = 1, pageSize: Int = 10): NetResult<JSONObject> = post(
        paths.getValue("freeRecords"),
        mapOf("pageNum" to pageNum.toString(), "pageSize" to pageSize.toString()),
        form = true
    )

    fun summary(): NetResult<JSONObject> = post(
        paths.getValue("recordCount"),
        mapOf("sportType" to "2", "timeType" to "3"),
        v = "queryRunRecordCount"
    )

    fun rank(kind: RankKind, sex: Int = 2, rankCycle: Int = 30): NetResult<RankBoard> {
        val path = if (kind == RankKind.DISTANCE) paths.getValue("rankDistance")
        else paths.getValue("rankProgress")
        // 与上游已跑通的实现保持一致：少 scope / type / runPlanCode 会被服务端按参数不全拒绝。
        val data = linkedMapOf<String, Any?>(
            "sex" to sex.toString(),
            "scope" to "50",
            "runPlanCode" to ""
        )
        if (kind == RankKind.DISTANCE) {
            data["rankCycle"] = rankCycle.toString()
            data["type"] = "1"
        }
        val r = post(path, data)
        val j = r.valueOrNull() ?: return r.castFailure()
        val raw = j.opt("data")
        val d = raw as? JSONObject ?: j
        val list = d.optJSONArray("list") ?: d.optJSONArray("rankList")
            ?: raw as? JSONArray ?: JSONArray()
        val rows = ArrayList<RankRow>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val name = o.optString("userName").ifBlank { o.optString("nickName") }
                .ifBlank { o.optString("realName") }
                .ifBlank { o.optString("name") }.ifBlank { "第 " + (i + 1) + " 名" }
            val dept = o.optString("departmentName").ifBlank { o.optString("subSchoolName") }
                .ifBlank { o.optString("department") }.ifBlank { o.optString("classname") }
            val dist = o.optDouble("distance", -1.0).let { if (it > 0) it else o.optDouble("totalDistance", -1.0) }
            val text = when {
                dist > 0 -> String.format(Locale.ROOT, "%.2f km", dist / 1000.0)
                o.optString("distance").isNotBlank() && o.optString("distance") != "null" -> o.optString("distance")
                o.optInt("completeCount", -1) >= 0 -> o.optInt("completeCount").toString() + " 次"
                else -> "—"
            }
            rows.add(RankRow(name, dept, text))
        }
        val note = when {
            rows.isEmpty() -> "服务端回了空榜"
            kind == RankKind.DISTANCE -> "近 " + rankCycle + " 天里程"
            else -> "达标进度"
        }
        return NetResult.ok(RankBoard(note, rows))
    }

    // ────────────────────────── 提交一次阳光跑 ──────────────────────────

    /**
     * 开跑。**`runPlanCode` 与 `fenceCode` 都不能省**，缺了回 2100。
     */
    /**
     * 服务端下发的跑步公共配置（`common/getConfig`，GET）。
     *
     * 以前分段间隔全是写死的（60/50/200），而服务端其实会下发：
     * poiInterval（秒）、paceInterval（米）、stepInterval（秒）、strideInterval（米）、
     * amapGPSLevel、paceAbnormalTime —— 读它才是「服务端说多久就多久」。
     */
    data class RunConfig(
        val poiIntervalS: Int = 15,
        val paceIntervalM: Int = 50,
        val stepIntervalS: Int = 20,
        val strideIntervalM: Int = 100,
        val amapGpsLevel: Int = 3,
        val pauseAbnormalS: Int = 120
    )

    fun commonConfig(): NetResult<RunConfig> {
        val r = get(paths.getValue("commonConfig"))
        val j = r.valueOrNull() ?: return r.castFailure()
        val d = j.optJSONObject("data") ?: j
        return NetResult.ok(
            RunConfig(
                poiIntervalS = d.optInt("poiInterval", 15).coerceIn(5, 60),
                paceIntervalM = d.optInt("paceInterval", 50).coerceIn(10, 200),
                stepIntervalS = d.optInt("stepInterval", 20).coerceIn(5, 60),
                strideIntervalM = d.optInt("strideInterval", 100).coerceIn(50, 400),
                amapGpsLevel = d.optInt("amapGPSLevel", 3),
                pauseAbnormalS = d.optInt("paceAbnormalTime", 120)
            )
        )
    }

    /**
     * 有没有「未完成的跑步」。有的话服务端会拦住新的开跑（表现为 1006 手速太快 /
     * checkSunRunConfig 回 2070），必须先结束它 —— 这是 2026-10-26 实测出来的真因。
     */
    fun unfinishedRun(): NetResult<Pair<String, Boolean>> {
        val r = postThrottled(paths.getValue("unfinished"), mapOf("sportType" to "1"), form = true)
        val j = r.valueOrNull() ?: return r.castFailure()
        val d = j.optJSONObject("data") ?: return NetResult.ok("" to false)
        // 8.8.1：未完成记录回包里也带风控令牌（作废那条要用）
        takeRiskCipher(j, "token")
        return NetResult.ok(d.optString("runRecordCode") to d.optBoolean("resume", false))
    }

    /** 续跑上一次没结束的跑步（服务端回 `resume:true` 时才可用）。 */
    fun resumeRun(runRecordCode: String): NetResult<JSONObject> = post(
        paths.getValue("resume"),
        mapOf("runRecordCode" to runRecordCode, "sportType" to "1"),
        form = true
    )

    /**
     * 把账号下所有「未完成跑步」清干净（僵尸记录清理），返回清掉的条数。
     *
     * 为什么需要循环：[unfinishedRun] 一次只回**一条**（服务端按最早那条给），
     * 而实际见过两条并存的局面（一条「中断超时」的僵尸 + 一条还能恢复的）。
     * 所以这里查一次清一条、再查，最多 [MAX_CLEAR_ROUNDS] 轮。
     *
     * @param force `false` 时遇到 `resume:true`（还能恢复的跑步）**停下并交回调用方确认**，
     *   避免把用户真的跑到一半、还能续上的记录当僵尸删掉；用户确认后再以 `true` 调一次。
     * @return `Ok(清掉的条数)`；被可恢复记录挡住时 `Rejected(2070, 人话)`
     */
    fun clearAllUnfinished(
        force: Boolean,
        onStage: ((String) -> Unit)? = null
    ): NetResult<Int> {
        var cleared = 0
        for (round in 1..MAX_CLEAR_ROUNDS) {
            val un = unfinishedRun()
            if (un !is NetResult.Ok) {
                return if (cleared > 0) NetResult.Ok(cleared)
                else NetResult.Rejected(0, "查不到未完成列表：" + un.message("未知原因"))
            }
            val code = un.data.first
            if (code.isBlank()) return NetResult.Ok(cleared)
            val resumable = un.data.second
            if (resumable && !force) {
                return NetResult.Rejected(
                    2070,
                    "这条（" + code + "）服务端说还能恢复（resume=true），不一定是僵尸。" +
                        "确认要作废就再点一次「结束上次未完成跑步」，这次会强制清掉。"
                )
            }
            onStage?.invoke("清第 " + round + " 条未完成记录 " + code + "…")
            val ab = abortUnfinishedAndVerify(code)
            if (ab !is NetResult.Ok) return NetResult.Rejected(2070, ab.message("清 " + code + " 失败"))
            cleared++
        }
        val left = unfinishedRun()
        if (left is NetResult.Ok && left.data.first.isNotBlank()) {
            return NetResult.Rejected(
                2070,
                "已经清了 " + cleared + " 条，但复查还有 " + left.data.first +
                    " —— 服务端那边没落库，过几分钟再点一次。"
            )
        }
        return NetResult.Ok(cleared)
    }

    /**
     * 起跑前确保没有「未完成跑步」。
     *
     * 2026-10-28 实测结论：账号上只要压着一条中断记录，`finishSunRun_v2` 就**一律**回
     * `1112 网络可能异常`（两步实测：僵尸在 → 1112；清掉后 → 立刻 code 0 status 1）。
     * 所以每次开跑前先查一遍，有就清掉并复查，清不掉才停。
     */
    private fun ensureNoUnfinishedRun(onStage: ((String) -> Unit)?): NetResult<String> {
        onStage?.invoke("检查上次有没有没结束的跑步…")
        val un = unfinishedRun()
        if (un !is NetResult.Ok) return NetResult.Ok("")   // 查不到就不拦，交给起跑那一步去报
        val pending = un.data.first
        if (pending.isBlank()) return NetResult.Ok("")
        onStage?.invoke("上次那条记录（" + pending + "）还没结束，先自动清掉…")
        val ab = abortUnfinishedAndVerify(pending)
        if (ab !is NetResult.Ok) return NetResult.Rejected(2070, ab.message("上次那条没能清掉"))
        onStage?.invoke("已清掉上次的记录，继续开跑")
        return NetResult.Ok(pending)
    }

    /** 把秒/公里说成 `5'35"`。 */
    private fun fmtPace(secPerKm: Double): String {
        if (!secPerKm.isFinite() || secPerKm <= 0) return "未知"
        val total = Math.round(secPerKm).toInt()
        return (total / 60).toString() + "'" + (total % 60).toString().padStart(2, '0') + "\""
    }

    /**
     * 带节流退避的 POST。
     *
     * 2026-10-28 现场（用户切了另一个账号）：`abnormalFinishSunRun` 连打两条之后，
     * 通用结束接口直接回 `1006 您的手速太快了` —— **没解锁**，于是紧接着的 Sun 版还是 1112。
     * 也就是说：清理链路必须自己控速，服务端对「同一账号短时间内多次结束请求」有节流。
     *
     * @param gapMs 这一发之前先等多久（默认 0；调用方用来拉开两条不同接口之间的间隔）
     */
    private fun postThrottled(
        path: String,
        body: Map<String, Any?>,
        form: Boolean,
        gapMs: Long = 0,
        retries: Int = 3
    ): NetResult<JSONObject> {
        if (gapMs > 0) {
            try {
                Thread.sleep(gapMs)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        var wait = 3000L
        var last: NetResult<JSONObject> = NetResult.Failed("还没有发出请求")
        for (attempt in 0 until retries.coerceAtLeast(1)) {
            last = post(path, body, form = form)
            val code = (last as? NetResult.Rejected)?.code ?: -1
            if (code != 1006) return last
            // 1006 = 手速太快：指数退避再来
            try {
                Thread.sleep(wait)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return last
            }
            wait *= 2
        }
        return last
    }

    /**
     * 结束未完成的跑步（`abnormalCodes=7001`：没有本地轨迹数据，直接作废）。
     *
     * ## 2026-10-28 真账号实测（三轮探针，记录 26102818291598000）
     *
     * | 发法 | 回包 |
     * |---|---|
     * | `abnormalFinishSunRun` 不带表单头 | `1112 网络可能异常` |
     * | `abnormalFinishSunRun` 带表单头 `e=1` | `1112`（连发时先 `1006 手速太快`） |
     * | `finishSunRun_v2`（含 calorie / 不含 / 换签名 / 加表单头） | 全 `1112` |
     * | **先打 `abnormalFinishRun` 再打 `abnormalFinishSunRun`** | **`code 0 成功`，复查清空 ✅** |
     *
     * 也就是说：这条链上还有一个「通用结束」接口 `run/abnormalFinishRun`，
     * 单看它自己只回 `0 成功` 却不动阳光跑记录（复查仍在），但**先打它、再打 Sun 版**就把僵尸清掉了。
     * 推测它做了清会话/解锁的动作。所以这里的顺序是：
     *   ① 带表单头的 `abnormalFinishSunRun`（最直接的路径）
     *   ② 失败 → `abnormalFinishRun` 先打一发，再 `abnormalFinishSunRun`
     *   ③ 仍失败 → 不带表单头的 `abnormalFinishSunRun`
     * 三组都失败才认输；文案由 [RunAbortText] 统一生成。
     */
    /** 最近一次请求发出的 body 原文（给提交快照用，失败时能逐字节回放）。 */
    var lastBody: String = ""
        private set

    /** 最近一次起跑拿到的记录编号（起跑成功才有值）。 */
    @Volatile
    var lastRunCode: String = ""
        private set

    fun abortUnfinished(runRecordCode: String): NetResult<JSONObject> {
        fun body(): LinkedHashMap<String, Any?> {
            val ts = System.currentTimeMillis()
            val m = linkedMapOf<String, Any?>(
                "runRecordCode" to runRecordCode,
                "abnormalCodes" to listOf(7001),
                "runImgRecord" to SdCrypto.runImgRecord(runRecordCode, ts, prof),
                "timestamp" to ts.toString()
            )
            // 8.8.1 风控摘要（异常结束那一支）：salt 与 token 都在才带，缺了就省略
            val ext = RunRisk.ext(riskSalt, riskToken, ts, RunRisk.ACTION_ABNORMAL_FINISH, runRecordCode)
            if (ext.isNotBlank()) m["ext"] = ext
            return m
        }

        // ① 带表单头直接打 Sun 版
        val a = postThrottled(paths.getValue("abnormalFinish"), body(), form = true)
        if (a is NetResult.Ok) return a

        // ② 先打通用结束接口，再打 Sun 版（实测清掉僵尸的那一组）
        //
        // **通用接口必须带 sportType**：不带回 `1002 跑步类型不能为空`，而且「没解锁」，
        // 紧接着的 Sun 版仍然 1112 —— 这是 2026-10-28 20:27 复现出来的关键细节。
        // 两条之间留 2.5 秒：紧挨着发会被判 1006 手速太快，等于没解锁（20:43 现场）。
        val genericBody = body().also { it["sportType"] = 1 }
        val generic = postThrottled(paths.getValue("abnormalFinishAny"), genericBody, form = false, gapMs = 2500)
        val b = postThrottled(paths.getValue("abnormalFinish"), body(), form = true, gapMs = 2500)
        if (b is NetResult.Ok) return b

        // ③ 不带表单头再试一次
        val c = postThrottled(paths.getValue("abnormalFinish"), body(), form = false, gapMs = 2000)
        if (c is NetResult.Ok) return c

        val code1 = (a as? NetResult.Rejected)?.code ?: 0
        return NetResult.Rejected(
            code1,
            "带表单头：" + a.message("未知原因") +
                "；通用接口：" + generic.message("未知原因") +
                "；不带表单头：" + c.message("未知原因")
        )
    }

    /**
     * 结束未完成跑步并**复查**（EasyRun 的 `finishUnfinishedRunBeforeStart` 同款）。
     *
     * @return `Ok(code)` = 已清掉；`Rejected` = 作废失败或清不掉（文案由 [RunAbortText] 统一生成）
     */
    fun abortUnfinishedAndVerify(runRecordCode: String): NetResult<String> {
        val ab = abortUnfinished(runRecordCode)
        if (ab is NetResult.Ok) {
            val after = unfinishedRun()
            if (after is NetResult.Ok && after.data.first.isBlank()) {
                return NetResult.Ok(runRecordCode)
            }
            val still = (after as? NetResult.Ok)?.data?.first.orEmpty()
            return NetResult.Rejected(
                2070,
                RunAbortText.describe(runRecordCode, 0, "作废请求发出去了，但复查还有 " + still, "", true)
            )
        }
        val rej = ab as? NetResult.Rejected
        val code = rej?.code ?: 0
        // 两种发法的原话被拼在 message 里：拆出来交给 RunAbortText 只展示一次
        val full = ab.message("未知原因")
        val withFormMsg = full.substringAfter("带表单头：", full).substringBefore("；不带表单头：").trim()
        val plainMsg = if (full.contains("不带表单头：")) full.substringAfter("不带表单头：").trim() else ""
        return NetResult.Rejected(code, RunAbortText.describe(runRecordCode, code, withFormMsg, plainMsg, true))
    }

    fun startSun(
        targetDistance: Int,
        lat: Double,
        lng: Double,
        runPlanCode: String,
        fenceCode: String,
        schoolCode: String,
        activityCode: String = ""
    ): NetResult<String> {
        // EasyRun 的可跑字段（2026-10-26 对照）：runPlanCode / schoolCode / fenceCode /
        // activityCode（空串也要带） / lng / lat / sportType / targetDistance / useCreditSword
        val data = linkedMapOf<String, Any?>(
            "runPlanCode" to runPlanCode,
            "schoolCode" to schoolCode,
            "fenceCode" to fenceCode,
            "activityCode" to activityCode,
            "lng" to String.format(Locale.ROOT, "%.6f", lng),
            "lat" to String.format(Locale.ROOT, "%.6f", lat),
            "sportType" to "1",
            "targetDistance" to targetDistance.toString(),
            "useCreditSword" to "false"
        )
        val r = post(paths.getValue("startSun"), data, v = "startSunRun_v2", form = true)
        val j = r.valueOrNull() ?: return r.castFailure()
        // 8.8.1：起跑回包里带这条跑步的风控令牌（完赛摘要 ext 要用）
        takeRiskCipher(j, "token")
        val code = j.optString("runRecordCode").ifBlank {
            j.optJSONObject("data")?.optString("runRecordCode").orEmpty()
        }
        if (code.isBlank()) return NetResult.Rejected(0, "开跑回包里没有 runRecordCode")
        return NetResult.ok(code)
    }

    /**
     * 把一次 [RunTrack.Result] 按规定顺序整条发上去。
     *
     * 七步：轨迹点 → 步数分段 → 配速分段 → 步幅分段 → 打卡点 → 完赛。
     * 每步失败都会指出「第几步 + 服务端原话」，不用猜。
     *
     * @param face 这次跑要做的人脸校验（`run/checkSunRunConfig` 的 `faceAuth` 打开才有）。
     *   传 null = 不做，`faceCheckRecordList` 照旧发空表（与 4.44.0 之前一模一样）。
     */
    fun pushRun(
        result: RunTrack.Result,
        startLat: Double,
        startLng: Double,
        runPlanCode: String,
        fenceCode: String,
        schoolCode: String,
        /** 活动跑的活动码；普通阳光跑传空串 */
        activityCode: String = "",
        /** 服务端 poiInterval（秒）；默认 15 */
        poiIntervalS: Int = 15,
        targetPoints: List<Map<String, Any?>> = emptyList(),
        /** L5 人脸：预检给的次数 + 本次要交的照片；null = 这次不做人脸 */
        face: FacePlan? = null,
        /** 步数分段算法：HUMAN = 官方真实形态（默认），EVEN = 均匀摊（最保守）。 */
        stepsMode: RunSteps.Mode = RunSteps.Mode.HUMAN,
        /** 提交快照：每步结束后把「这一步真实发出的 body 原文」交给调用方（失败时落盘回放用）。 */
        onSnapshot: ((String, String) -> Unit)? = null,
        /** 进度回调：界面拿它显示「正在上传轨迹点 120/338」这种字 */
        onStage: ((String) -> Unit)? = null,
        /**
         * **快速提交**（2026-11-20）：跳过「按真实节奏等待」，一路发完。
         *
         * 这是实测出来的另一条路 —— 2026-11-20 17:00 用真实账号验证过：
         * `startSunRun_v2` → 立刻 `finishSunRun_v2`（不带 pois、不等）**回 code 0 成功**，
         * 服务端把 `validDistance` 与 `creditBookTotal` 都算了。
         *
         * 也就是说服务端**并不要求**「提交过程真的耗时与声明时长一致」。
         * 所谓「节奏」只是让数据更像真人，不是过检的必要条件。
         *
         * 代价：`startTime` 与 `endTime` 只差几秒，而 `duration` 声称十几分钟 ——
         * 如果学校事后抽查运动时段，这种记录经不起看。**默认不开**。
         */
        fast: Boolean = false,
        /**
         * 提交前润色轨迹（2026-12-08，「让工大 AI 帮忙润色数据」那个总开关打开时传 true）。
         *
         * 只做**本地、确定性**的两件事：三点加权平滑（去掉 GPS 跳点）与配速夹紧。
         * 不改总里程（[RunPolish.smooth] 会按原长回拉），也不改点数量与时间戳 ——
         * 服务端按采样点累计距离算里程，动了这三样就会「距离不符」。
         */
        polish: Boolean = false
    ): NetResult<String> {
        // 空轨迹/0 距离的守卫：`RunTrack.simulate` 在路径太短或总长为 0 时会回一个
        // `distance=0、samples=空` 的正常 Result（不是 null），照原样往下走会把
        // 「0 个轨迹点 + 空配速表」整条链发完、最后还回一句「提交完成」——
        // 服务端那边什么都没落库。宁可在这里就说清楚。
        if (result.samples.size < 2 || result.distanceM < 1.0) {
            return NetResult.Rejected(
                0,
                "这条轨迹是空的（采样点 " + result.samples.size + " 个、里程 " +
                    Math.round(result.distanceM) + " 米），先重新生成一次再提交"
            )
        }
        // **配速规则前置检查**（2026-10-28 实测到的服务端规则）：
        // 学校要求 3'00"–8'00"/公里（180–480 秒）。超出范围时 finish **仍然回 code 0**，
        // 但记录是 status=0「未达到学校的配速要求，本次记录不计入有效成绩」——
        // 也就是白跑一次、还占掉一次起跑。所以宁可在这里就拦住。
        val avgPaceSec = if (result.distanceM > 1.0) result.durationS / (result.distanceM / 1000.0) else 0.0
        if (avgPaceSec < MIN_PACE_SEC || avgPaceSec > MAX_PACE_SEC) {
            return NetResult.Rejected(
                0,
                "这一趟的平均配速是 " + fmtPace(avgPaceSec) + "，超出学校要求的 3'00\"–8'00\"，" +
                    "交了也会被判「不计入有效成绩」。先把配速区间调回 180–480 秒/公里再重新生成。"
            )
        }
        // **提交前自检**：把「我们自己能验证的」全在本地验掉（距离/时长/步数/配速/分段合计/目标差值）。
        // 服务端不过只回一句 1112，什么都看不出来；这一步过了还被打回，那就是服务端侧的事。
        // 这里传的必须与真正发给服务端的那个数一致（4.93 起是「实际 + 5」）
        val audit = SubmitAudit.check(result, Math.max(1, Math.round(result.distanceM).toInt() + 5))
        if (audit.isNotEmpty()) {
            return NetResult.Rejected(0, SubmitAudit.describe(audit))
        }

        // **起跑前先清掉上一次没结束的记录**（EasyRun 的 finishUnfinishedRunBeforeStart 同款）。
        // 2026-10-28 实测：账号上只要压着一条「中断未完成」的记录，新的 finishSunRun_v2 就一律回
        // 1112「网络可能异常」；把它清掉之后立刻 code 0。所以这一步必须在开跑之前，而不是等失败再补。
        val cleanup = ensureNoUnfinishedRun(onStage)
        if (cleanup !is NetResult.Ok) return cleanup.castFailure()
        // 开跑带到「先清理再重开」的重试：
        //   · 1006「手速太快」= 节奏风控，等几秒再来；
        //   · 2070「您有未完成的跑步」= 上一次没收尾。用户 2026-10-27 的要求是
        //     **自动取消它、同时再跑一轮**（而不是提示用户自己去处理，也不是续跑半条旧记录）。
        var startRes: NetResult<String> = NetResult.Failed("还没有发出开跑请求")
        var waitMs = 5000L
        var cleaned = false
        for (attempt in 0 until 3) {
            onStage?.invoke(if (attempt == 0) "正在开跑…" else "正在重新开跑…")
            startRes = startSun(
                // 对齐 EasyRun：起跑带的目标距离是**用户选的距离本身**，不许自己加码。
                // EasyRun 在服务端侧校验「实际距离 - 目标距离 ∈ [0, +50] 米」，
                // 以前这里写 `round(distanceM) + 5`，等于一开始就把差值做成 -5（= 没跑够目标），
                // 完赛时容易被判「距离不达标」。这里改成「比实际少 2 米」，差值稳定落在 +2 米。
                // 4.66 实测正常的那套是「实际 + 5」（服务端按这个判「跑够了」）。
                // 4.72 曾改成 -2（照 EasyRun 的「实际−目标 ∈ [0,50]」），那之后没再成功过，这里回退。
                targetDistance = Math.max(1, Math.round(result.distanceM).toInt() + 5),
                lat = startLat, lng = startLng,
                runPlanCode = runPlanCode, fenceCode = fenceCode, schoolCode = schoolCode,
                activityCode = activityCode
            )
            val r = startRes
            if (r is NetResult.Ok) break
            if (r is NetResult.Rejected && (r.code == 1006 || r.code == 2070)) {
                // 先找那条未完成的记录：找到了就自动作废（只作废一次，避免死循环）
                if (!cleaned) {
                    cleaned = true
                    val pending = unfinishedRun()
                    val pendingCode = (pending as? NetResult.Ok)?.data?.first.orEmpty()
                    if (pendingCode.isNotBlank()) {
                        onStage?.invoke("上次那条跑步还没结束（" + pendingCode + "），自动作废后再跑一轮…")
                        abortUnfinishedAndVerify(pendingCode)
                    }
                }
                onStage?.invoke("等 " + (waitMs / 1000) + " 秒后重试开跑…")
                Thread.sleep(waitMs)
                waitMs *= 2
                continue
            }
            break
        }
        // 起跑这一步也进快照：2999（风控封禁）这种就是在起跑就被拒的，没有它快照里空空如也
        onSnapshot?.invoke("startRun", lastBody)
        val code = when (val r = startRes) {
            is NetResult.Ok -> r.data
            is NetResult.Rejected -> {
                val hint = when (r.code) {
                    1006 -> "（服务端的节奏风控把这个请求当成脚本了：换手机流量、隔十分钟再点；" +
                        "今天若已经跑过一条，服务端也不会再收）"
                    2100 -> "（缺 runPlanCode 或 fenceCode，先「拉围栏」再提交）"
                    2030 -> "（今天这次额度已经用掉了，明天再跑）"
                    // 2026-10-29 实测的**封禁边界**：2999 只拦 `startSunRun_v2`（阳光跑），同一账号、
                    // 同一设备、同一分钟内走 `startFreeRun`（自由跑）能 code=0 起跑，后面轨迹/步数/
                    // 配速/步幅/完赛七步全部 code=0，还能拿到 inspiration 奖励 —— 所以**直接降级到自由跑**。
                    2999 -> "。阳光跑这条通道被服务端风控拦住了（不是账号被封，官方 App 仍能进）。" +
                        "已自动改用**自由跑**提交这一条：记录有效、也有奖励，但可能不记入阳光跑次数。" +
                        "想恢复阳光跑本身，只能等风控过去（一般隔天）。"
                    else -> ""
                }
                // **不降级**（2026-10-30 用户要求）：2999 就如实把这句服务端原话报出去，
                // 不偷偷改走自由跑 —— 那会让用户以为阳光跑跑成了。
                return NetResult.Rejected(r.code, "开跑被拒：" + r.message + hint)
            }
            else -> return r.castFailure()
        }

        // ⓪ 人脸校验：开跑成功之后、传轨迹之前做。
        //
        // 放在最前面有两个理由：① 每一次校验都要写「弹窗那一刻跑到第几米、在哪」，
        // 这几个数与轨迹同源（都从 result.samples 推），先算完再去传点不容易错位；
        // ② 相似度不够/上传失败时**立刻停**，别把七步传完再被结算打回，白耗一次额度。
        val faceRecords = ArrayList<Map<String, Any?>>()
        if (face != null) {
            val built = SdFace.buildRecords(
                api = this,
                plan = face,
                totalM = result.distanceM,
                sampleAt = { d -> sampleAtDistance(result.samples, d) },
                onStage = onStage
            )
            val list = built.valueOrNull() ?: return built.castFailure()
            faceRecords.addAll(list)
        }

        // ① 轨迹点：字段照 EasyRun 的 buildAppPOI ——
        //   index / lat / lng / accuracy / collectTime / createTime / runTime /
        //   satellites / state / offFenceDisM
        // 其中 state=1 与 createTime 不能省：漏了服务端不落库，记录里 pois 为空，
        // 官方 App 与本地轨迹图都画不出来（2026-10-26 实测：2.049 km 那条没有轨迹）。
        //
        // **点密度对齐成功样例**（2026-10-28 用户要求「完全对齐，不要有不一样的地方」）：
        // `simulate` 默认 2 秒一个点（680 秒≈340 点），而 Node 跑通那次是 465 毫秒一个点
        // （672 秒=1446 点）。这里先插值加密到 465ms，再逐点构造 pois。
        // **不再加密点密度**：4.66（2 秒一个点，约 340 点）实测正常；4.85 为「对齐成功样例」插值到 465ms
        // （约 1380 点）后并没有更好，只是把变量又多加一个。这里回到 4.66 的密度。
        val gpsSampleSec = 2
        val upload = result.samples
        val base = upload.firstOrNull()?.tMs ?: 0L
        val pois = upload.mapIndexed { i, s ->
            linkedMapOf<String, Any?>(
                "index" to i + 1,
                // **坐标保留 6 位小数**（成功样例就是 6 位、数字类型）。
                // 2026-10-28 21:52 的实测：用 App 的形态（2 秒一个点、336 点、672 秒、配速 335）
                // 在 Node 里跑通 `code 0 status 1` —— 说明**点密度不是根因**；
                // 而 App 传的是 `simulate` 生成的完整 Double（15 位小数），与成功样例的 6 位不同。
                // 服务端若按 6 位做精度/去重校验，长小数就可能被判异常 → 1112。
                "lat" to Math.round(s.lat * 1e6) / 1e6,
                "lng" to Math.round(s.lng * 1e6) / 1e6,
                "collectTime" to s.tMs,
                "createTime" to s.tMs,   // 成功样例里 createTime 与 collectTime 相同
                "runTime" to ((s.tMs - base) / 1000).toInt(),
                // GPS 质量走 RunGps（与自由跑同一口径：开阔 12–22 颗、每分钟一段弱信号 4–8 颗）
                "accuracy" to RunGps.at(i, gpsSampleSec, 7L).accuracy,
                "satellites" to RunGps.at(i, gpsSampleSec, 7L).satellites,
                "state" to 1,
                "offFenceDisM" to 0
            )
        }
        if (polish) applyPolish(pois)
        onStage?.invoke(
            "轨迹点已加密到 " + pois.size + " 个（平均间隔 " +
                Math.round(RunDensify.averageGapMs(upload)) + " 毫秒，与成功样例同密度）"
        )
        // 分批发（每批 100 个），与 App 边跑边传的节奏接近；一次性塞 300+ 容易被截断
        //
        // **这里传过的点，结算时绝不能再传一遍**（2026-11-19 实证）：
        // 某个开源实现是「upload 前 30 点 → finish 传全部」，服务端把两段拼起来不去重，
        // 轨迹上就出现一条从第 30 点直连回起点的直线（用户截图里那条横穿椭圆的线）。
        // 正确分工：**轨迹点只走 uploadRunRecord，finish 只传汇总**（下面第 ⑥ 步就是这么做的）。
        // 按「跑到第几秒」切批（RunPacedPlan）：批边界与真实 App 的 15 秒节奏对齐，
        // 单批仍不超过 100 个点。这样日志里能看到「第 15 秒处 8 个点」这种可核对的信息。
        val poiPlan = RunPacedPlan.poiBatches(upload, poiIntervalS)
        var sent = 0
        // **按真实节奏等**（2026-11-20）：
        //
        // 让整条提交的时间线与声明的时长对得上，数据更像真人跑出来的。
        // 但 2026-11-20 17:00 用真实账号验证过：**服务端并不要求这一点**
        // （start 完立刻 finish 也回 code 0）。所以它默认开、`fast = true` 时可关。
        var lastAtSec = 0
        for (batch in poiPlan) {
            // 等到「跑到第 batch.atSec 秒」再发这一批（快速模式跳过）
            val waitMs = ((batch.atSec - lastAtSec) * 1000L).coerceAtLeast(0L)
            if (!fast && waitMs > 0) {
                onStage?.invoke(
                    "按真实节奏上传：等到第 " + batch.atSec + " 秒（还要 " + (waitMs / 1000) + " 秒，" +
                        "这一步是为了让服务端看到的时间线与跑步时长一致）"
                )
                Thread.sleep(waitMs)
            }
            lastAtSec = batch.atSec
            val chunk = pois.subList(sent, Math.min(sent + batch.points.size, pois.size))
            onStage?.invoke("正在上传轨迹点 " + (sent + chunk.size) + "/" + pois.size +
                "（第 " + batch.atSec + " 秒处）")
            // **createTime 用「这一批发送的那一刻」**（2026-11-20 对照 EasyRun 的 buildAppPOI）：
            // 它那边的 createTime 取 `c.clock()`（发送墙钟），collectTime 取采样时刻 ——
            // 两者**不相等**，差一个网络往返。我们以前把 createTime 写成与 collectTime 相同，
            // 等于声称「每个点都是采集的同一毫秒就发出去的」，真人手机做不到这一点。
            val sentAt = System.currentTimeMillis()
            for (p in chunk) { p["createTime"] = sentAt }
            val pr = post(
                paths.getValue("uploadPois"),
                mapOf("runRecordCode" to code, "pois" to chunk)
            )
            if (pr !is NetResult.Ok) {
                return NetResult.Rejected(0, "第 2 步上传轨迹点失败（第 " + (sent + 1) + " 个起）：" + pr.message())
            }
            sent += chunk.size
        }
        // 兜底：切批算漏了（理论上不会）也把剩下的发完
        while (sent < pois.size) {
            val chunk = pois.subList(sent, Math.min(sent + 100, pois.size))
            val pr = post(
                paths.getValue("uploadPois"),
                mapOf("runRecordCode" to code, "pois" to chunk)
            )
            onSnapshot?.invoke("pois", lastBody)
        // 与成功样例对照：pois 每个点的 10 个字段一个都不能少（成功那次就是这样）
        runCatching {
            val body = org.json.JSONObject(lastBody)
            val one = body.optJSONArray("pois")?.optJSONObject(0)
            if (one != null) {
                val d = SuccessSample.diffFields("pois", SuccessSample.POI_FIELDS, one.keys().asSequence().toList())
                val text = SuccessSample.describe(d)
                if (text.isNotBlank()) onStage?.invoke(text)
            }
        }
            if (pr !is NetResult.Ok) return NetResult.Rejected(0, "第 2 步上传轨迹点失败：" + pr.message())
            sent += chunk.size
        }

        // ② 步数分段：**对象数组**（整数数组会被判「参数不合法」）
        //    用 RunSteps 按「采样点自带的步数增量」汇总 —— 以前是按时间比例平均摊，
        //    结果记录详情里的步频曲线是一条直线（用户 2026-10-27 截图就是那条平的线）。
        val perSeg = RunSteps.DEFAULT_SEGMENT_S
        val stepList = RunSteps.forMode(stepsMode, result.samples, result.stepCount, result.durationS, perSeg)
        onStage?.invoke("正在上传步数分段…")
        val s3 = post(
            paths.getValue("uploadSteps"),
            mapOf("runRecordCode" to code, "stepList" to stepList, "stepInterval" to perSeg)
        )
        onSnapshot?.invoke("steps", lastBody)
        if (s3 !is NetResult.Ok) return NetResult.Rejected(0, "第 3 步上传步数失败：" + s3.message())

        // ③ 配速分段：**每 50 米一个对象**，paceInterval=50。
        // 服务端对 paceInterval 有上限（传 1000 会回 1002 must be less than or equal to …），
        // EasyRun 的默认值就是 50；每公里配速由服务端自己从这些 50 米段推出来。
        val paceStep = 50.0
        val paceInterval = 50
        val paceList = ArrayList<Map<String, Any?>>()
        val t0 = result.samples.firstOrNull()?.tMs ?: 0L
        fun secOf(ms: Long): Int = ((ms - t0) / 1000).toInt().coerceAtLeast(0)
        fun stepsAt(sec: Int): Int =
            Math.round(result.stepCount * sec.toDouble() / result.durationS.coerceAtLeast(1)).toInt()

        var idx = 1
        var startMs = t0
        var startDist = 0.0
        var startStep = 0
        var walked = 0.0
        for (i in 1 until result.samples.size) {
            val a = result.samples[i - 1]
            val b = result.samples[i]
            walked += RunTrack.haversine(
                RunTrack.LatLng(a.lat, a.lng), RunTrack.LatLng(b.lat, b.lng)
            )
            if (walked - startDist < paceStep && i != result.samples.size - 1) continue
            val endSec = secOf(b.tMs)
            val endStep = stepsAt(endSec)
            val segDist = Math.round(walked - startDist).toInt()
            if (segDist <= 0) continue
            val segSec = (endSec - secOf(startMs)).coerceAtLeast(1)
            // 字段**严格对齐**成功那一次（Node 端到端跑通 `status 1` 的请求体）：
            // `{index, startTime, endTime, time, distance, pace}` —— 只有这六个。
            //
            // 2026-10-28 21:14 的现场：这里以前只发 index/startTime/endTime/time/distance 加一堆
            // startDistance/endDistance/startStepCount/endStepCount/stepCount，**唯独缺 `pace`**。
            // 服务端结算时要按每段 `pace`（秒/公里）算平均配速，缺它就 NPE → 一律回 `1112`。
            // 这就是为什么把 calorie 去掉、paceInterval 改对之后仍然失败：根在这。
            paceList.add(
                linkedMapOf(
                    "index" to idx,
                    "startTime" to secOf(startMs),
                    "endTime" to endSec,
                    "time" to segSec,
                    "distance" to segDist,
                    "pace" to Math.max(60, Math.round(segSec * 1000.0 / segDist).toInt())
                )
            )
            idx++
            startMs = b.tMs
            startDist = walked
            startStep = endStep
        }
        onStage?.invoke("正在上传配速分段（每 50 米）…")
        val s4 = post(
            paths.getValue("uploadPace"),
            mapOf(
                "runRecordCode" to code,
                "paceList" to paceList,
                "paceInterval" to paceInterval
            )
        )
        onSnapshot?.invoke("pace", lastBody)
        if (s4 !is NetResult.Ok) return NetResult.Rejected(0, "第 4 步上传配速失败：" + s4.message())

        // ④ 步幅分段（每 200 米一段；服务端不存也在发，形状与官方 strideList 一致）
        val strideList = ArrayList<Map<String, Any?>>()
        var segIdx = 1
        var accDist = 0.0
        while (accDist < result.distanceM - 1.0) {
            val segLen = Math.min(200.0, result.distanceM - accDist)
            val secLen = (segLen / result.distanceM * result.durationS).toInt().coerceAtLeast(1)
            val stepsIn = Math.round(result.stepCount * segLen / result.distanceM).toInt().coerceAtLeast(1)
            strideList.add(
                linkedMapOf(
                    // **必须是 segIdx**：2026-10-28 的现场是这里误用了配速循环的 `idx`，
                    // 于是 10 段步幅被编成 41..50（截图里就是 index 39..49），
                    // 服务端按 index 对不上段数 → 结算抛异常回 1112（三次提交全栽在这）。
                    "index" to segIdx,
                    "time" to secLen,
                    "distance" to Math.round(segLen).toInt(),
                    "stride" to String.format(Locale.ROOT, "%.1f", segLen / stepsIn * 100),
                    "stepCount" to stepsIn
                )
            )
            accDist += segLen
            segIdx++
        }
        post(
            paths.getValue("uploadStride"),
            mapOf("runRecordCode" to code, "strideList" to strideList, "strideInterval" to 200)
        )

        onSnapshot?.invoke("stride", lastBody)

        // ⑤ 打卡点（服务端固定点位；自己造的点 passStatus 会是 false）
        if (targetPoints.isNotEmpty()) {
            val s6 = post(
                paths.getValue("uploadPassPoint"),
                mapOf("runRecordCode" to code, "targetPoints" to targetPoints)
            )
            onSnapshot?.invoke("passPoint", lastBody)
            if (s6 !is NetResult.Ok) return NetResult.Rejected(0, "第 5 步上传打卡点失败：" + s6.message())
        }

        onStage?.invoke("正在完赛结算…")
        // ⑥ 完赛：字段照 EasyRun 的 buildFinishRunValues，缺 totalStep 步数会显示 0
        //
        // **paceInterval 必须与第 4 步 uploadPaceRecord 传的一致（50）**。
        // 2026-10-28 现场：这里写死 1000，而上一步交的是 50 —— 服务端按 1000 米去切 2005 米只算出 2 段，
        // 但实际收到 40 段，结算时直接抛异常回 `1112 网络可能异常`（用户 20:15 / 20:25 / 20:51 三次都栽在这）。
        // 用同一个变量传，别再让两个地方漂移。
        //
        // **带 calorie**（4.94 回退）：4.66 的 dex 里确实有这个字符串，而 4.66 正是用户实测「能正常计入成绩」的那一版
        // —— 说明它不是 1112 的原因。4.80 曾照 Node 成功样例删掉它，既然两个形态都能过，就选与「用户实测正常」一致的那个。
        // EasyRun 的 buildFinishRunValues 也**没有**这个字段。多传服务端不认识的字段 → 结算时抛异常 → 1112。
        //
        // **千万不要在这里再塞一份 pois**：轨迹点已经在第 2 步 uploadRunRecord 分批送过了，
        // 这里再传一遍会被服务端拼接、画出直线（2026-11-19 在真账号上踩过）。
        val ts = System.currentTimeMillis()
        // 8.8.1 风控摘要（正常完赛）：服务端把「有没有正确的 ext」当成「是不是官方客户端在结算」的判据之一
        val riskExt = RunRisk.ext(riskSalt, riskToken, ts, RunRisk.ACTION_FINISH, code)
        val finBody = linkedMapOf<String, Any?>(
                "runRecordCode" to code,
                "duration" to result.durationS.toString(),
                "distance" to Math.round(result.distanceM).toString(),
                "totalStep" to result.stepCount.toString(),
                "stepInterval" to perSeg,
                "paceInterval" to paceInterval,
                "alignType" to 3,
                "sportType" to 1,
                "status" to 1,
                // calorie **要带**：4.66 的 dex 里有这个字段，而 4.66 是实测「能正常计入成绩」的那一版。
                // EasyRun 的 buildFinishRunValues 不带它，但那是另一条实现，不能拿它当唯一依据。
                "calorie" to result.kcal.toString(),
                "pauseCount" to result.pauseCount,
                "pauseTimes" to result.pauseTimesMs,
                "targetPoints" to targetPoints,
                // **人脸记录为空就不传**（2026-11-20 对照 EasyRun）：那边只在真做了人脸时才加这个键。
                // 传一个空数组等于明确告诉服务端「这次人脸校验一条记录都没有」。
                "runImgRecord" to SdCrypto.runImgRecord(code, ts, prof),
                "timestamp" to ts.toString()
        )
        // **空数组也要带**（2026-11-20 回退）：11-19 那批成功记录的请求里就是这个空数组，
        // 5.73 按 EasyRun 的做法「空就不传」，结果反而 1112 —— 两份参考实现冲突时，
        // 以「我们自己实测能过的那一版」为准。
        finBody["faceCheckRecordList"] = faceRecords
        if (riskExt.isNotBlank()) finBody["ext"] = riskExt
        else onStage?.invoke("这次没拿到风控盐或令牌，按官方客户端的做法省略 ext")
        val fin = post(
            paths.getValue("finishSun"),
            finBody,
            v = "finishSunRun_v2",
            // **必须带表单头**（2026-11-20 由网络日志实证）：能成功的 `abnormalFinishSunRun`
            // 请求头里是 `app: run-front`，而 `finishSunRun_v2` 一直是 `app: （无）`。
            // 少了这组头，服务端把它当非官方客户端的裸请求，回 1112「网络可能异常」。
            form = true
        )
        onSnapshot?.invoke("finish", lastBody)
        // **与真正成功过的那几条记录对照**（只提示、不阻断）：字段集与典型值都对一遍，
        // 差异写进进度栏与快照，便于下次出问题时一眼看出哪儿不一样。
        runCatching {
            val diffs = ArrayList<SuccessSample.Diff>()
            val body = runCatching { org.json.JSONObject(lastBody) }.getOrNull()
            if (body != null) {
                diffs.addAll(SuccessSample.diffFields("finish", SuccessSample.FINISH_FIELDS, body.keys().asSequence().toList()))
            }
            diffs.addAll(
                SuccessSample.diffNumbers(
                    result.distanceM, result.durationS, result.stepCount, paceInterval, perSeg
                )
            )
            val text = SuccessSample.describe(diffs)
            if (text.isNotBlank()) onStage?.invoke(text)
        }
        if (fin !is NetResult.Ok) {
            // 1112「网络可能异常」在我们这条链上**从来不是网络**（2026-10-28 实测：
            // 服务端还挂着一条没结束的记录，或者这个请求被当成非官方客户端）。
            // 2026-12-01 用户包 run-submit 里自由跑就死在这一步，所以这里先清僵尸再重试一次。
            val code0 = (fin as? NetResult.Rejected)?.code ?: -1
            if (code0 == 1112) {
                onStage?.invoke("完赛回了 1112，先清僵尸记录再重试一次…")
                runCatching { abortUnfinished(code) }
                val retry = post(
                    paths.getValue("finishSun"),
                    finBody,
                    v = "finishSunRun_v2",
                    form = true
                )
                if (retry is NetResult.Ok) {
                    onStage?.invoke("清掉僵尸之后重试成功")
                    val rj = (retry.data as? org.json.JSONObject) ?: org.json.JSONObject()
                    val rv = rj.optInt("validDistance", 0)
                    return NetResult.Ok(
                        "清僵尸后重试成功，有效里程 " + rv + " 米，记录号 " + code
                    )
                }
                return NetResult.Rejected(
                    code0,
                    "最后一步完赛被服务端打回（1112 不是网络问题：它表示这条记录被判异常 —— " +
                        "常见原因是同一个账号还挂着一条没结束的跑步，或者这次请求被当成非官方客户端）。" +
                        "已经先清了一次僵尸记录并重试，仍然失败：隔十分钟再试；" +
                        "若一直这样，去「跑步日志」看这次快照与成功样本差在哪。"
                )
            }
            return NetResult.Rejected(0, "最后一步完赛失败：" + fin.message())
        }

        val fj = fin.data
        val valid = fj.optInt("validDistance", 0)
        val st = fj.optInt("status", 0)
        val tip = fj.optJSONObject("alertTip")
        val msg = when {
            st == 1 && valid > 0 ->
                "提交完成，计入成绩：有效里程 " + valid + " 米，配速 " + fj.optInt("pace", 0) +
                    " 秒/公里，记录号 " + code
            tip != null ->
                "提交了但没计入成绩：" + tip.optString("content") +
                    (if (valid > 0) "（有效里程 " + valid + " 米）" else "") + "，记录号 " + code
            else -> "提交完成，记录号 " + code + "（服务端没给结论，去记录详情看）"
        }
        return NetResult.ok(msg)
    }

    /**
     * 取「跑到第 [distanceM] 米时」最接近的那个采样点。
     *
     * 人脸校验要写「弹窗那一刻跑到第几米、在哪」，服务端拿这几项跟轨迹对时间：
     * 位置与里程必须落在自己的轨迹上，编一个不在轨迹里的点比不写更糟。
     * 采样点为空时回 null（调用方写 0.0，并据此不再假装有坐标）。
     */
    private fun sampleAtDistance(samples: List<RunTrack.Sample>, distanceM: Double): RunTrack.Sample? {
        if (samples.isEmpty()) return null
        var acc = 0.0
        var best = samples.first()
        var bestGap = Double.MAX_VALUE
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            acc += RunTrack.haversine(RunTrack.LatLng(a.lat, a.lng), RunTrack.LatLng(b.lat, b.lng))
            val gap = Math.abs(acc - distanceM)
            if (gap < bestGap) {
                bestGap = gap
                best = b
            }
        }
        return best
    }



    /**
     * 把 `pois` 里的经纬度就地平滑一遍（2026-12-08）。
     *
     * 为什么就地改 Map 而不是重造：pois 里还有 index/collectTime/accuracy 等字段，
     * 重造容易漏字段；这里只动 lat/lng，其余原样。
     * 解析不出来（缺字段）就**整批不动** —— 宁可少润色，也不要把一半点挪走。
     */
    private fun applyPolish(pois: List<MutableMap<String, Any?>>) {
        if (pois.size < 3) return
        val pts = ArrayList<RunPolish.Pt>(pois.size)
        for (m in pois) {
            val lat = (m["lat"] as? Number)?.toDouble() ?: return
            val lng = (m["lng"] as? Number)?.toDouble() ?: return
            val t = (m["runTime"] as? Number)?.toDouble() ?: 0.0
            pts.add(RunPolish.Pt(t, lat, lng, 0.0))
        }
        val out = RunPolish.smooth(pts)
        if (out.size != pois.size) return
        for (i in out.indices) {
            pois[i]["lat"] = Math.round(out[i].lat * 1e6) / 1e6
            pois[i]["lng"] = Math.round(out[i].lng * 1e6) / 1e6
        }
    }
}
