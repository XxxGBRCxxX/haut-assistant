package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 学习通签到：七种签到方式的协议实现。
 *
 * ## 协议出处
 *
 * 路径与参数来自 [MetaQiu/xxtSignApi](https://github.com/MetaQiu/xxtSignApi) 那份分析，
 * 加上本机对 `mobilelearn.chaoxing.com` 的实测（2026-10-22）。
 *
 * ## 一条铁律：所有签到前必须先「预签到」
 *
 * ```
 * /newsign/preSign?courseId=&classId=&activePrimaryId=&general=1&sys=1&ls=1&appType=15&tid=&uid=&ut=s
 * ```
 *
 * 跳过它直接签，`stuSignajax` 会回一句含糊的业务错误，或者干脆说「未签到成功」。
 *
 * ## 七种方式分三类
 *
 * | 类 | 方式 | 提交到 |
 * | --- | --- | --- |
 * | 什么都不用带 | 普通签到 | `stuSignajax?activeId=` |
 * | 要一个码/位置 | 手势、签到码、不提交位置的定位 | 同上（码从 getPPTActiveInfo 取） |
 * | 要额外数据 | 提交图片的拍照、提交位置的定位 | 多带 `objectId` 或 `address+经纬度` |
 *
 * ## 哪些验过、哪些没验
 *
 * - **路径与参数**：来自公开分析 + 本机实测过 `/ppt/activeAPI/courseactivelist`（真 JSON）
 * - **真的签成功过没有**：**没有**。手上那个账号是老师（`roletype=3`），看不到学生视角。
 *   所以这里每个方法都**如实返回服务器的原话**，不包装成「签到成功」。
 */
/**
 * 七种签到方式。
 *
 * 提到文件顶层（不在 XxtSignApi 里面）是为了让 SignResult 与单测都能直接引用，
 * 不用写 `XxtSignApi.Kind` 这种带前缀的路径。
 */
/** 签到方式的种类。 */
enum class Kind(val label: String) {
/** 老师点了「签到」但什么附加条件都没设。 */
NORMAL("普通签到"),

/** 老师设了手势（九宫格连线）。要带手势码。 */
GESTURE("手势签到"),

/** 老师发了一个数字码。要带签到码。 */
CODE("签到码签到"),

/**
* 老师要求拍照，但**不要求把图传上去**。
*
* 界面上的表现为「要求参与人拍照」那项没勾选上传，
* 签到时只需要 activeId，不用 objectId。
*/
PHOTO_NO_UPLOAD("拍照签到（不提交图片）"),

/**
* 老师设了位置，但**没设具体坐标**。
*
* 只要签了就行，不用带 address / latitude / longitude。
*/
LOCATION_NO_SUBMIT("位置签到（不提交位置）"),

/**
* 老师设了位置，**而且要求报到具体坐标**。
*
* 要带 address + latitude + longitude 三个参数。
*/
LOCATION_SUBMIT("位置签到（提交位置）"),

/**
* 老师要求拍照**并且要上传**。
*
* 要先把图传到超星网盘拿 objectId，再带着它签。
*/
PHOTO_UPLOAD("拍照签到（提交图片）"),

/**
 * 二维码签到（2026-11-11）。
 *
 * 老师在大屏上放一个二维码，学生扫码之后本地会拿到一个 enc 串，再拿它去打
 * pptSign/stuSignajax。所以这一种**必须带 enc** —— 没 enc 就和服务端对不上
 * （它认的是「你确实扫过那个码」）。
 *
 * 「自动」的部分在 [com.haut.assistant.xxt.QrEnc]：用户把二维码内容整段粘进来，
 * 那里自动把 enc 挑出来，不用他去找那 32 位。
 */
QRCODE("二维码签到"),

/**
 * 人脸签到（`activeSort == 5`，2026-12-11 从参考实现补进来）。
 *
 * **本机签不了**：超星的人脸签到要求账号先在学习通里采集人脸，提交时还要活体检测，
 * 协议层没有对应的提交路径。识别出它只为一件事 —— 别让用户以为「点了没反应」，
 * 界面要直接说「这个得你自己在学习通里刷脸」。
 */
FACE("人脸签到（要在学习通里刷脸）")
}

class XxtSignApi(
    private val cookie: String,
    private val uid: String,
    private val fid: String = "0",
    timeoutSec: Long = 20
) {

    companion object {
        const val HOST = "https://mobilelearn.chaoxing.com"

        /** 预签到 —— **所有签到前都必须先打这一条**。 */
        const val PATH_PRE_SIGN = "/newsign/preSign"

        /**
         * 群聊签到（2026-12-11，参考 cxOrz/chaoxing-signin 的 `CHAT_GROUP`）。
         *
         * 群聊里的签到**没有课程 id**，所以不能走 `newsign/preSign` 与 `pptSign/stuSignajax`：
         * 那条路要 courseId/classId，缺了就回「参数错误」。群聊有自己的一对入口。
         */
        const val PATH_CHAT_PRE = "/sign/preStuSign"
        const val PATH_CHAT_SIGN = "/sign/stuSignajax"

        /** 通用签到入口。七种方式里有五种走这里，只是参数不同。 */
        const val PATH_STU_SIGN = "/pptSign/stuSignajax"

        /**
         * 反作弊上报链的第一步（2026-12-11 补，来自 [lihe-he/xuexitong]）。
         *
         * 真实 H5 在提交 `stuSignajax` 之前**必定**先跑：
         *
         * ```
         * GET /pptSign/analysis?vs=1&DB_STRATEGY=RANDOM&aid=<activeId>
         *   → 回一段 JS：$.ajax({url:'/pptSign/analysis2?...code='+'<32hex>'...})
         * GET /pptSign/analysis2?DB_STRATEGY=RANDOM&code=<32hex>
         *   → 回纯文本 success
         * 等 ~500ms，再提交签到
         * ```
         *
         * 跳过这段，签到可能回 `success` 但**不计入**（服务端把它当机器请求）。
         * 之前只做了 preSign，这是签到最容易「看着成功、其实没签上」的地方。
         */
        const val PATH_ANALYSIS = "/pptSign/analysis"

        /** 上报链的第二步（把 analysis 里抠出的 code 交回去）。 */
        const val PATH_ANALYSIS2 = "/pptSign/analysis2"

        /**
         * `analysis2` 之后等多久再提交（毫秒）。
         *
         * H5 页面固定等 500ms；这里照抄，太快会被判「没有阅读过程」。
         * 做成常量是为了单测能把它调成 0。
         */
        @Volatile
        var submitDelayMs: Long = 500L

        /**
         * 从 `analysis` 返回的那段 JS 里抠出 code。
         *
         * 服务端两种写法都见过（参考实现里有注释）：
         * ```
         * $.ajax({url:'/pptSign/analysis2?...code='+'a739c0d2…'})
         * $.ajax({url:'/pptSign/analysis2?...code=a739c0d2…'})
         * ```
         * 认不出就回空串 —— **不要猜一个 32 位 hex 出来**，猜错等于上报一个假 code。
         */
        fun codeOfAnalysis(js: String): String {
            if (js.isBlank()) return ""
            val m = Regex("code\\s*=\\s*'\\s*\\+?\\s*'([0-9A-Za-z]{8,64})'").find(js)
            if (m != null) return m.groupValues[1]
            val m2 = Regex("code=([0-9A-Za-z]{8,64})").find(js)
            return m2?.groupValues?.get(1).orEmpty()
        }

        /**
         * 签到接口未登录时的原话（**200 状态码 + 一句中文**，不跳 302）。
         *
         * 实测：`pptSign/stuSignajax` 回「请先登录再进行签到」，
         * 群聊那条回「用户未登录」「未登陆或其他」。
         */
        fun isLoggedOutReply(text: String): Boolean {
            val t = text.trim()
            if (t.isEmpty() || t.length > 80) return false
            return listOf("请先登录", "未登录", "未登陆", "用户未登录", "请登录").any { t.contains(it) }
        }

        /** 活动详情：能拿到签到码 `signcode` 和老师设的位置。 */
        const val PATH_ACTIVE_INFO = "/v2/apis/active/getPPTActiveInfo"

        /** 学生视角的活动列表（进课程后才知道有哪些签到）。 */
        const val PATH_ACTIVE_LIST = "/v2/apis/active/student/activelist"

        /**
         * 活动列表的第二条路（2026-11-11，来自 xxtSignApi 的 README）。
         *
         * **必须带 [IOS_UA]**，不带就回空。第一条路失效时用它兜底 ——
         * 学习通收紧接口不会提前通知，留一条备用路比事后抓瞎强。
         */
        const val PATH_ACTIVE_LIST2 = "/ppt/activeAPI/taskactivelist"

        /**
         * 学习通 iOS 原生 UA（README 里给的那一串，**逐字抄**）。
         *
         * 注意里面那个 `(schild:...)` 与 `(@Kalimdor)` 不是注释，是学习通自己塞进去的标记 ——
         * 少一段服务端就不认。**别改成 Android 那串**（那是另一条接口用的）。
         */
        const val IOS_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0_3 like Mac OS X) " +
            "AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 " +
            "(schild:eaf4fb193ec970c0a9775e2a27b0232b) (device:iPhone11,2) Language/zh-Hans " +
            "com.ssreader.ChaoXingStudy/ChaoXingStudy_3_6.0.2_ios_phone_202209281930_99 " +
            "(@Kalimdor)_1665876591620212942"

        /** 网盘 token —— 提交图片的拍照要先往网盘传图。 */
        const val PATH_PAN_TOKEN = "https://pan-yz.chaoxing.com/api/token/uservalid"

        /** 网盘上传。 */
        const val PATH_PAN_UPLOAD = "https://pan-yz.chaoxing.com/upload"

        /**
         * 学习通原生 UA。
         *
         * 分析里特别提过：活动列表那条接口**不带这个 UA 会拿不到数据**。
         * 这里照抄，别改成浏览器的。
         */
        const val NATIVE_UA = "Mozilla/5.0 (Linux; Android 14; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/127.0.6533.103 Mobile Safari/537.36 " +
            "(schild:c3a2f4e8b1d5a6970e8f2c4b6a9d1e37) (device:Pixel 7) " +
            "Language/zh-CN com.ssreader.ChaoXingStudy/ChaoXingStudy_7.0.4_android_phone"


        /**
         * 预签到的**正确入口**（2026-11-11 按 GoodSign 对照后验证）：
         * `/widget/sign/pcStuSignController/preSign?activeId=<aid>`。
         *
         * 为什么换它：拿一个**已结束**的活动去问，这个入口的正文里明说「已结束」；
         * 而老的 `/newsign/preSign` 只回一句含糊的「失败」。
         * 能正确识别状态的入口，才可能在对的时间签上。
         */
        const val PATH_PRE_SIGN_PC = "/widget/sign/pcStuSignController/preSign"

        /** 预签到地址。 */
        fun preSignUrl(courseId: String, classId: String, activeId: String, uid: String): String {
            return HOST + PATH_PRE_SIGN +
                "?courseId=" + q(courseId) +
                "&classId=" + q(classId) +
                "&activePrimaryId=" + q(activeId) +
                "&general=1&sys=1&ls=1&appType=15&tid=&uid=" + q(uid) + "&ut=s"
        }

        /**
         * 通用签到的 URL。
         *
         * @param address 只在 [Kind.LOCATION_SUBMIT] 时给
         * @param latitude / [longitude] 同上
         * @param objectId 只在 [Kind.PHOTO_UPLOAD] 时给
         */
        fun stuSignUrl(
            activeId: String,
            address: String = "",
            latitude: String = "",
            longitude: String = "",
            objectId: String = "",
            fid: String = "0",
            enc: String = "",
            /** 学号 uid。GoodSign 的每种签到都带它（2026-11-11 对照出来的）。 */
            uid: String = "",
            /**
             * 课程 / 班级。**2026-12-11 补**：参考实现（xuexitong / Superstar-checkin）
             * 的公共参数里都带 `courseId` 与 `classId`，服务端用它做「这门课这个人」的校验；
             * 只给 activeId 时，个别活动会回「参数错误」。
             */
            courseId: String = "",
            classId: String = "",
            /** 真实姓名（服务端会拿它核对，空着也不影响大多数活动）。 */
            name: String = ""
        ): String {
            val sb = StringBuilder(HOST + PATH_STU_SIGN)
            sb.append("?activeId=").append(q(activeId))
            // uid 紧跟 activeId 之后（GoodSign 的顺序）；没有就不加
            if (uid.isNotBlank()) sb.append("&uid=").append(q(uid))
            // 课程 / 班级 / 姓名：有就带，没有就保持老形状（老调用点不用改）
            if (courseId.isNotBlank()) sb.append("&courseId=").append(q(courseId))
            if (classId.isNotBlank()) sb.append("&classId=").append(q(classId))
            if (name.isNotBlank()) sb.append("&name=").append(q(name))
            // 二维码签到：enc（扫码解码所得）+ fid（xxtSignApi 的 README 写明要带 fid=0）。
            // 其它种类 enc 为空，这里一个字都不会加，行为不变。
            if (enc.isNotBlank()) {
                sb.append("&enc=").append(q(enc))
                sb.append("&fid=").append(q(fid))
                // 参考实现二维码签到走 App 端参数（appType=15）；活动页也会核对这个值
                sb.append("&appType=15")
            }
            if (objectId.isNotBlank()) {
                sb.append("&objectId=").append(q(objectId))
            }
            // clientip 是参考实现（cxOrz / xxtSignApi）公共参数里的一个空值占位；
            // 位置签到那一支已经有自己的尾巴，不重复加（2026-12-11）
            if (address.isBlank() && latitude.isBlank() && longitude.isBlank()) {
                sb.append("&clientip=")
            }
            if (address.isNotBlank() || latitude.isNotBlank() || longitude.isNotBlank()) {
                sb.append("&address=").append(q(address))
                sb.append("&latitude=").append(q(latitude))
                sb.append("&longitude=").append(q(longitude))
                sb.append("&fid=").append(q(fid))
                sb.append("&appType=15&ifTiJiao=1")
            }
            return sb.toString()
        }

        /**
         * 群聊预签到的地址（纯逻辑，可单测）。
         *
         * 参数与参考实现逐字对齐：`courseId=null&classId=0&general=0&atype=null&sys=0&appType=0`。
         * 这些「看起来像占位符」的值**不能省** —— 服务端就是靠它们认出「这是群聊不是课程」。
         */
        fun chatPreUrl(activeId: String, uid: String, chatId: String = "", tuid: String = ""): String {
            val sb = StringBuilder(HOST + PATH_CHAT_PRE)
            sb.append("?activeId=").append(URLEncoder.encode(activeId.trim(), "UTF-8"))
            sb.append("&code=")
            sb.append("&uid=").append(URLEncoder.encode(uid.trim(), "UTF-8"))
            sb.append("&courseId=null&classId=0&general=0")
            sb.append("&chatId=").append(URLEncoder.encode(chatId.trim(), "UTF-8"))
            sb.append("&appType=0&tid=").append(URLEncoder.encode(tuid.trim(), "UTF-8"))
            sb.append("&atype=null&sys=0")
            return sb.toString()
        }

        /** 群聊提交签到的地址（纯逻辑）。只有三个参数，多带反而会被判成课程签到。 */
        fun chatSignUrl(activeId: String, uid: String): String =
            HOST + PATH_CHAT_SIGN + "?activeId=" + URLEncoder.encode(activeId.trim(), "UTF-8") +
                "&uid=" + URLEncoder.encode(uid.trim(), "UTF-8") + "&clientip="

        private fun q(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")
    }

    private val client = OkHttpClient.Builder()
        .addInterceptor(com.haut.assistant.net.NetLogInterceptor("学习通签到"))
        .connectTimeout(timeoutSec, TimeUnit.SECONDS)
        .readTimeout(timeoutSec, TimeUnit.SECONDS)
        .build()

    /**
     * 预签到。**每个 activeId 只需要打一次**，但要先于真正的签到。
     *
     * 回包不是 JSON，是一小段文本或空。所以只判断 HTTP 状态与有没有明显的失败字样。
     */
    fun preSign(courseId: String, classId: String, activeId: String): NetResult<String> {
        // 2026-11-11 按 GoodSign 换成正确入口：它能识别「已结束」，老入口只回含糊的「失败」。
        // 这个接口只看 activeId，不需要 courseId / classId —— 那两个参数留着给老入口兜底用。
        val pc = HOST + PATH_PRE_SIGN_PC + "?activeId=" + q(activeId.trim())
        val (pcBody, pcErr) = hit(pc)
        if (pcErr == null) {
            val txt = pcBody.orEmpty()
            // 回的是 HTML；只要 HTTP 通、且没明说「不在签到时间 / 已结束」，就认为预签到过了
            if (!txt.contains("已结束") && !txt.contains("不在签到时间")) {
                // 2026-12-11：接着跑反作弊上报链（analysis → analysis2 → 等 500ms）
                val chain = runAntiCheat(activeId)
                return NetResult.Ok((txt.take(160) + "｜上报链：" + chain).trim())
            }
            // 明确说结束了：照实报，不再去打老入口（打了也是失败）
            return NetResult.Failed("活动已结束或不在签到时间（服务端原话里有这句）", null)
        }
        val url = preSignUrl(courseId, classId, activeId, uid)
        val (body, err) = hit(url)
        if (err != null) return NetResult.Failed(err, null)
        val t = body.orEmpty().trim()
        // 这几句是能认出来的失败
        if (Regex("未登录|请登录|重新登录").containsMatchIn(t) && t.length < 200) {
            return NetResult.NeedLogin("预签到说没登录（服务器原话：「" + t.take(80) + "」）")
        }
        return NetResult.Ok(t)
    }

    /**
     * 反作弊上报链：`analysis` 拿 code → `analysis2` 交回去 → 等 500ms。
     *
     * **任何一步失败都不阻断签到**（参考实现也是这个口径）：这条链是「像不像真人」的加分项，
     * 不是签到的前置条件。所以这里只返回一句人能看懂的状态，不返回错误。
     *
     * @return `"code 已上报"` / `"analysis 里没找到 code"` / `"analysis 连不上"` 这类短语
     */
    private fun runAntiCheat(activeId: String): String {
        val (js, err) = hit(HOST + PATH_ANALYSIS + "?vs=1&DB_STRATEGY=RANDOM&aid=" + q(activeId))
        if (err != null) return "analysis 没跑到（" + err.take(40) + "）"
        val code = codeOfAnalysis(js.orEmpty())
        if (code.isBlank()) return "analysis 回包里没有 code"
        val (ack, ackErr) = hit(
            HOST + PATH_ANALYSIS2 + "?DB_STRATEGY=RANDOM&code=" + q(code)
        )
        if (ackErr != null) return "analysis2 没跑到（" + ackErr.take(40) + "）"
        val wait = submitDelayMs
        if (wait > 0) {
            runCatching { Thread.sleep(wait) }
        }
        return "code 已上报(" + code.take(6) + "…，" + ack.orEmpty().trim().take(20) + ")"
    }

    /**
     * 签到。
     *
     * @param kind 七种方式之一
     * @param codeOrGesture 手势码或签到码（[Kind.GESTURE] / [Kind.CODE] 时给）
     * @param address / [latitude] / [longitude] 只有 [Kind.LOCATION_SUBMIT] 用
     * @param objectId 只有 [Kind.PHOTO_UPLOAD] 用（先调 [uploadForPhoto] 拿）
     */
    fun sign(
        kind: Kind,
        activeId: String,
        codeOrGesture: String = "",
        address: String = "",
        latitude: String = "",
        longitude: String = "",
        objectId: String = "",
        /** 二维码签到用：扫码/粘贴二维码内容后提取出来的 enc。其它种类留空。 */
        enc: String = "",
        /** 学号 uid（GoodSign 每种签到都带；不带给个空串就行）。 */
        uid: String = "",
        /**
         * 课程 / 班级 / 姓名（2026-12-11 补）。
         *
         * 参考实现的公共参数里都有这三个；只给 activeId 时个别活动会回「参数错误」。
         * 老调用点不传也能照旧工作。
         */
        courseId: String = "",
        classId: String = "",
        name: String = ""
    ): NetResult<SignResult> {
        val id = activeId.trim()
        if (id.isBlank()) return NetResult.Rejected(400, "没有活动编号（activeId），先查活动列表")

        // 人脸签到：协议层没有提交路径，别发一个注定失败的请求出去
        if (kind == Kind.FACE) {
            return NetResult.Rejected(
                400,
                "人脸签到要在学习通里先采集人脸再刷脸，本机没法代签 —— 这一条请自己打开学习通完成"
            )
        }

        // 参数自检：该给的没给，就在这里拦住，别发出去被服务器含糊拒掉
        when (kind) {
            Kind.QRCODE -> {
                if (enc.isBlank()) {
                    return NetResult.Rejected(400, "二维码签到要 enc：把二维码内容粘进来，或点「取签到要求」看服务端有没有下发")
                }
            }
            // 签到码 / 手势（2026-11-11 改）：**不再要求填码**。
            //
            // 依据是 GoodSign 的实现：它这两种签到直接打 `stuSignajax?activeId=`，一个码都不带，
            // 注释写着「先访问 referer，才能进一步签到」。服务端认的是「你访问过那个页面」，
            // 不是「你把码抄给我」。而 `getPPTActiveInfo` 的 signCode 实测是空的（老师没下发）。
            //
            // 所以：填了就带上（老路径），没填也照发 —— 让服务端自己判断。
            Kind.GESTURE, Kind.CODE -> {
                // 以前这里是 `return NetResult.Rejected(400, …)`，等于把一条本来能走通的路堵死了。
            }
            Kind.LOCATION_SUBMIT -> {
                if (latitude.isBlank() || longitude.isBlank()) {
                    return NetResult.Rejected(400, "提交位置的定位签到要有经纬度，不能空着")
                }
            }
            Kind.PHOTO_UPLOAD -> {
                if (objectId.isBlank()) {
                    return NetResult.Rejected(400, "提交图片的拍照签到要先上传图片拿 objectId")
                }
            }
            else -> { /* 其余三种不带额外参数 */ }
        }

        val url = stuSignUrl(
            activeId = id,
            address = address,
            latitude = latitude,
            longitude = longitude,
            objectId = objectId,
            fid = fid,
            enc = enc,
            uid = uid,
            courseId = courseId,
            classId = classId,
            name = name
        )
        var reply = request(url)
        // 带上 `name=中文姓名` 时个别网络会被 WAF 拦成整页 HTML（2026-12-11）。
        // 遇到这种情况**去掉 name 再试一次**：课程 id 才是服务端要的，姓名不是必需品。
        if (reply.html && name.isNotBlank()) {
            val again = request(
                stuSignUrl(
                    activeId = id, address = address, latitude = latitude, longitude = longitude,
                    objectId = objectId, fid = fid, enc = enc, uid = uid,
                    courseId = courseId, classId = classId, name = ""
                )
            )
            if (!again.html) reply = again
        }
        if (reply.err != null) {
            // 仍是 HTML：这是「身份/风控」问题，不是参数问题，界面要引导去重登
            if (reply.html) {
                return NetResult.NeedLogin(
                    "签到接口回了一整页网页：登录态可能已经失效（或被风控拦了）。去「账号」页重新登录一次再签。"
                )
            }
            return NetResult.Failed(reply.err!!, null)
        }
        val text = reply.body.orEmpty()
        // 未登录是「换个身份重来」，不是「这次失败」：单独报出来，界面才好引导去重登
        if (isLoggedOutReply(text)) {
            return NetResult.NeedLogin("签到接口说没登录（服务器原话：「" + text.trim().take(60) + "」）")
        }
        return NetResult.Ok(parseSignResult(text, kind.label))
    }

    /**
     * 群聊签到（2026-12-11）。**没有课程 id 时走这条路**。
     *
     * 两步：`/sign/preStuSign` 预签 → `/sign/stuSignajax` 提交。
     * 与课程签到一样，回包原话照抄，成功与否交给 [SignResult] 与两路对照判。
     */
    fun chatSign(activeId: String, chatId: String = "", tuid: String = ""): NetResult<SignResult> {
        val id = activeId.trim()
        if (id.isEmpty() || !id.all { it.isDigit() }) {
            return NetResult.Rejected(400, "群聊签到要一个纯数字的活动 id")
        }
        val pre = request(chatPreUrl(id, uid, chatId, tuid))
        // 预签失败不拦：有的群聊活动不需要它；但 HTML 说明登录态没了，直接报出去
        if (pre.html) {
            return NetResult.NeedLogin("群聊预签到回了一整页网页：登录态可能失效了，去「账号」页重登一次。")
        }
        val r = request(chatSignUrl(id, uid))
        if (r.html) {
            return NetResult.NeedLogin("群聊签到回了一整页网页：登录态可能失效（或被风控拦了）。去「账号」页重登一次再签。")
        }
        if (r.err != null) return NetResult.Failed(r.err!!, null)
        val text = r.body.orEmpty()
        if (isLoggedOutReply(text)) return NetResult.NeedLogin("群聊签到说没登录（服务器原话：「" + text.trim().take(60) + "」）")
        return NetResult.Ok(parseSignResult(text, "群聊签到"))
    }

    /**
     * 查这次签到的要求：签到码、手势码、老师设的位置。
     *
     * 回包是 JSON，字段名做过同义兜底 —— 不同版本叫法不一样。
     */
    fun activeInfo(activeId: String): NetResult<ActiveInfo> {
        val id = activeId.trim()
        if (id.isBlank()) return NetResult.Rejected(400, "没有活动编号")
        val url = HOST + PATH_ACTIVE_INFO + "?activeId=" + q(id)
        val (body, err) = hit(url)
        if (err != null) return NetResult.Failed(err, null)
        val text = body.orEmpty().trim()
        if (text.isBlank()) return NetResult.Failed("服务器回空内容（这条接口没给我们数据）", null)
        if (!text.startsWith("{")) {
            return NetResult.Failed("回的不是 JSON：" + text.take(120), null)
        }
        return try {
            NetResult.Ok(ActiveInfo.parse(org.json.JSONObject(text)))
        } catch (e: Exception) {
            NetResult.Failed("回包解析失败：" + e.message, e)
        }
    }

    /**
     * 把图片传到超星网盘，拿 objectId。**提交图片的拍照签到专用。**
     *
     * 两步：先拿网盘 token，再传文件。
     */
    fun uploadForPhoto(imageBytes: ByteArray, fileName: String = "sign.jpg"): NetResult<String> {
        // 第一步：拿 token
        val (tokenBody, tokenErr) = hit(PATH_PAN_TOKEN)
        if (tokenErr != null) return NetResult.Failed("拿网盘 token 失败：" + tokenErr, null)
        val token = extractToken(tokenBody.orEmpty())
        if (token.isBlank()) {
            return NetResult.Failed(
                "网盘没给 token（回包：" + tokenBody.orEmpty().take(120) + "）。需要先登录学习通。",
                null
            )
        }

        // 第二步：上传
        val boundary = "----XxtBoundary" + System.currentTimeMillis()
        val body = buildMultipart(boundary, uid, token, fileName, imageBytes)
        val req = Request.Builder()
            .url(PATH_PAN_UPLOAD)
            .post(body.toRequestBody(("multipart/form-data; boundary=" + boundary).toMediaType()))
            .header("User-Agent", NATIVE_UA)
            .header("Cookie", cookie)
            .build()

        val text: String
        try {
            client.newCall(req).execute().use { r -> text = r.body?.string().orEmpty() }
        } catch (e: Exception) {
            return NetResult.Failed("上传图片时连不上：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val oid = extractObjectId(text)
        return if (oid.isBlank()) {
            NetResult.Failed("上传没拿到 objectId（回包：" + text.take(160) + "）", null)
        } else {
            NetResult.Ok(oid)
        }
    }

    /** 查某个课程下有哪些活动（学生视角）。 */
    /**
     * 查某个课程下有哪些活动（学生视角）。
     *
     * ## 两条路（2026-11-11 加第二条）
     * 1. `/v2/apis/active/student/activelist` —— 现在用的，不要求特殊 UA；
     * 2. `/ppt/activeAPI/taskactivelist` —— **要 iOS 原生 UA**，第一条拿不到活动时兜底。
     *
     * **判据是「有没有拿到活动」，不是「HTTP 有没有 200」** —— 这两条路都可能回一个结构完整
     * 但列表为空的 JSON，那时候继续拿它当结果，界面上就是「一条活动都没有」，谁也看不出是接口变了。
     */
    fun activeList(courseId: String, classId: String): NetResult<org.json.JSONObject> {
        val first = runOne(
            HOST + PATH_ACTIVE_LIST +
                "?fid=0&courseId=" + q(courseId) +
                "&classId=" + q(classId) +
                "&showNotStartedActive=0&_=" + System.currentTimeMillis(),
            NATIVE_UA
        )
        if (first is NetResult.Ok && XxtActList.countOf(first.data) > 0) return first

        // ① 拿不到活动 → 换第二条路（iOS UA）
        val second = runOne(
            HOST + PATH_ACTIVE_LIST2 +
                "?courseId=" + q(courseId) +
                "&classId=" + q(classId) +
                "&_=" + System.currentTimeMillis(),
            IOS_UA
        )
        if (second is NetResult.Ok && XxtActList.countOf(second.data) > 0) return second

        // 两条都没活动：把「有回包但为空」的那个交出去（界面据此说「这门课现在没有活动」），
        // 两条都失败才把错误一起报出来
        if (first is NetResult.Ok) return first
        if (second is NetResult.Ok) return second
        val m1 = first.message("未知")
        val m2 = second.message("未知")
        return NetResult.Failed("两条活动列表接口都没成功：\n① " + m1 + "\n② " + m2, null)
    }

    /** 打一次列表接口并按 JSON 解析。 */
    private fun runOne(url: String, ua: String): NetResult<org.json.JSONObject> {
        val (body, err) = hit(url, ua)
        if (err != null) return NetResult.Failed(err, null)
        val text = body.orEmpty().trim()
        if (!text.startsWith("{")) {
            return NetResult.Failed("回的不是 JSON（可能要学习通原生 UA，或者路径变了）：" + text.take(100), null)
        }
        return try {
            NetResult.Ok(org.json.JSONObject(text))
        } catch (e: Exception) {
            NetResult.Failed("回包解析失败：" + e.message, e)
        }
    }

    // ────────── 内部 ──────────

    private fun hit(url: String): Pair<String?, String?> {
        val r = request(url)
        return Pair(r.body, r.err)
    }

    /**
     * 一次请求的原始结果（2026-12-11 加）。
     *
     * 多一个 [html] 位：`stuSignajax` 在**登录态失效或触发风控**时会回整页 HTML
     * （登录页 / 拦截页），而老代码把它压成一句「路径不对或没登录」，
     * 用户看到的却是「签到返回一段网页」。现在能把这两种情况分开说，
     * 也给了 [sign] 一次「去掉中文参数重试」的机会 —— 带 `name=张三` 的 URL
     * 更容易被 WAF 拦成 HTML 页。
     */
    private class Reply(val body: String?, val err: String?, val html: Boolean)

    /** 同 [hit]，但可以换 UA（活动列表第二条路要 iOS 那串）。 */
    private fun hit(url: String, ua: String): Pair<String?, String?> {
        val r = request(url, ua)
        return Pair(r.body, r.err)
    }

    /**
     * 真正发请求的地方。
     *
     * 比老版本多两样：
     * - `Referer`：签到接口会校验「你是从签到页来的」，缺了容易回拦截页；
     * - [Reply.html]：把「整页 HTML」单独标出来，让调用方能换一种参数重试。
     */
    private fun request(url: String, ua: String = NATIVE_UA): Reply {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("Accept", "*/*")
            .header("Referer", HOST + "/")
            .build()
        return try {
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (r.code !in 200..299) {
                    return Reply(null, "HTTP " + r.code + "：" + text.take(120), false)
                }
                val head = text.trimStart().lowercase()
                // WAF 兜底页要认出来，别当成业务回包（有的拦截页开头是注释或 <meta）
                val html = head.startsWith("<!doctype") || head.startsWith("<html") ||
                    (head.startsWith("<") && head.contains("<head")) || head.contains("<title>")
                if (html) return Reply(null, "服务器回了网页而不是数据（多半是登录态失效或触发了风控）", true)
                Reply(text, null, false)
            }
        } catch (e: Exception) {
            Reply(null, "连不上学习通：" + (e.message ?: e.javaClass.simpleName), false)
        }
    }

    private fun extractToken(text: String): String {
        val t = text.trim()
        // 有的版本回纯文本 token，有的回 {"token":"..."}
        if (!t.startsWith("{")) return t.takeIf { it.isNotBlank() && !it.contains("<") } ?: ""
        return try {
            val j = org.json.JSONObject(t)
            j.optString("token").ifBlank { j.optString("_token") }
        } catch (e: Exception) {
            ""
        }
    }

    private fun extractObjectId(text: String): String {
        val t = text.trim()
        if (!t.startsWith("{")) return ""
        return try {
            val j = org.json.JSONObject(t)
            j.optString("objectId").ifBlank {
                j.optString("objectid").ifBlank {
                    j.optJSONObject("data")?.optString("objectId").orEmpty()
                }
            }
        } catch (e: Exception) {
            ""
        }
    }

    private fun buildMultipart(
        boundary: String,
        puid: String,
        token: String,
        fileName: String,
        bytes: ByteArray
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
        w("--" + boundary + "\r\n")
        w("Content-Disposition: form-data; name=\"puid\"\r\n\r\n" + puid + "\r\n")
        w("--" + boundary + "\r\n")
        w("Content-Disposition: form-data; name=\"_token\"\r\n\r\n" + token + "\r\n")
        w("--" + boundary + "\r\n")
        w("Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n")
        w("Content-Type: image/jpeg\r\n\r\n")
        out.write(bytes)
        w("\r\n--" + boundary + "--\r\n")
        return out.toByteArray()
    }

    private fun q(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")
}

/** 一次签到尝试的结果。**原文照抄服务器的，不包装。** */
data class SignResult(
    val ok: Boolean,
    val serverText: String,
    /** 签到方式的名字（「普通签到」「签到码签到」这样），用来拼人话 */
    val kindLabel: String,
    /**
     * 「两路对照」之后的结论（2026-12-11）。空 = 还没验（离线单测里就是这样）。
     *
     * 回包说成功不等于真签上：列表状态没变时这里会明说「不算签上」。
     */
    val note: String = ""
) {
    /** 人话总结。认不出来就照抄原文，不编「签到成功」。 */
    val human: String
        get() {
            // 「距离签到位置 37 米」是位置签到唯一能用来调坐标的反馈，单独拎出来
            val dist = Regex("距离签到位置\\s*(\\d+)\\s*米").find(serverText)?.groupValues?.get(1)
            if (note.isNotBlank()) return note
            return when {
                ok -> kindLabel + "：服务器说签上了"
                serverText.contains("已签到") -> kindLabel + "：这次之前就签过了"
                dist != null -> kindLabel + "：离签到点还差 " + dist + " 米（服务器原话「" +
                    serverText.take(60) + "」）"
                serverText.contains("validate") -> kindLabel + "：服务器要滑块验证 —— 得先在学习通里过一次人机验证"
                serverText.contains("未签到") || serverText.contains("失败") ->
                    kindLabel + "：没签上 —— 服务器原话「" + serverText.take(80) + "」"
                serverText.isBlank() -> kindLabel + "：服务器回了空内容，没法判断成功没有"
                else -> kindLabel + "：服务器原话「" + serverText.take(100) + "」"
            }
        }
}

/** 一次签到的要求（老师设的那些）。 */
data class ActiveInfo(
    /** 签到码或手势码。没有就是空串。 */
    val signCode: String,
        /**
         * 签到子类型。**这才是「哪种签到」的真正判据**（activeType 只说是签到）。
         *
         * 实测（2026-11-11）：2 = 扫码签到、4 = 位置签到、5 = 签到码签到。
         * 见 XxtKind。
         */
        val otherId: String = "",
        /**
         * 二维码是否**十秒刷新**（`ifRefreshEwm != 0`）。
         * README 那句「十秒一变」指的就是这一种 —— 原来它一直是有字段可判的（2026-11-11 从 GoodSign 对照出来的）。
         */
        val ifRefreshEwm: String = "",
        /**
         * 详情里的 `content` —— **一个 JSON 字符串**（不是对象）。
         *
         * 实测它装着 `creatorRealName` / `lateMinute` / `locationLongitude_gd` 这类字段；
         * 签到码如果服务端发了，也只可能藏在这里。原样留着，界面上想展开就展开。
         */
        val contentJson: String = "",
        /** 普通签到要不要拍照（`otherId == 0` 时用它区分普通/拍照）。 */
        val ifPhoto: String = "",
        /**
         * 新版详情里的 `activeSort`（2026-12-11 补，参考实现给的映射）。
         *
         * 5 = 人脸、6/7/8 = 二维码（角度/轮换不同）、9 = 签到码。
         * `otherId` 认不出时才用它兜底 —— 两个字段都认不出，就照实说「认不出」。
         */
        val activeSort: String = "",
    /** 老师设的位置名。 */
    val locationText: String,
    val latitude: String,
    val longitude: String,
    /** 原始 JSON，界面上想多看就展开它。 */
    val raw: String
) {
    companion object {
        /**
         * 从详情字段判签到类型（2026-12-11，按参考实现的映射表）。
         *
         * 判定顺序：
         * 1. `otherId` 命中已知值就用它（2 扫码 / 3 手势 / 4 位置 / 5 签到码）；
         * 2. `otherId == 0` 时**必须再看 `ifphoto`** —— 这是最容易翻车的一处：
         *    普通签到与拍照签到用的是同一个 otherId；
         * 3. 都没命中才退回 `activeSort`（5 人脸 / 6~8 二维码 / 9 签到码）。
         *
         * @return 判不出来回 `null` —— **不猜**，界面上照实说「认不出这是哪种签到」。
         */
        fun detectKind(otherId: String, ifPhoto: String, activeSort: String): Kind? {
            return when (otherId.trim().toIntOrNull()) {
                2 -> Kind.QRCODE
                3 -> Kind.GESTURE
                4 -> Kind.LOCATION_SUBMIT
                5 -> Kind.CODE
                0 -> if (ifPhoto.trim().toIntOrNull() == 1) Kind.PHOTO_UPLOAD else Kind.NORMAL
                else -> when (activeSort.trim().toIntOrNull()) {
                    5 -> Kind.FACE
                    6, 7, 8 -> Kind.QRCODE
                    9 -> Kind.CODE
                    else -> null
                }
            }
        }

        fun parse(j: org.json.JSONObject): ActiveInfo {
            val data = j.optJSONObject("data") ?: j
            fun pick(vararg keys: String): String {
                for (k in keys) {
                    val v = data.optString(k, "")
                    if (v.isNotBlank()) return v
                }
                return ""
            }
            // content 是个 JSON 字符串：里面的字段也算「服务端给的」。
            // 这样即使顶层 signCode 是空的、码藏在 content 里，也能捞到。
            val contentObj: org.json.JSONObject? = runCatching {
                val raw = data.optString("content").ifBlank { j.optString("content") }
                if (raw.trim().startsWith("{")) org.json.JSONObject(raw) else null
            }.getOrNull()

            fun pickIn(vararg keys: String): String {
                for (k in keys) {
                    val v = contentObj?.optString(k).orEmpty()
                    if (v.isNotBlank()) return v
                }
                return ""
            }
            return ActiveInfo(
                signCode = pick("signcode", "signCode", "code").ifBlank {
                    pickIn("signcode", "signCode", "code", "signId")
                },
                otherId = pick("otherId", "otherid"),
                contentJson = data.optString("content").ifBlank { j.optString("content") },
                ifRefreshEwm = pick("ifRefreshEwm", "ifrefreshewm"),
                ifPhoto = pick("ifPhoto", "ifphoto"),
                activeSort = pick("activeSort", "activesort"),
                locationText = pick("locationText", "locationtext", "address", "location"),
                latitude = pick("locationLatitude", "locationlatitude", "latitude", "lat")
                    .ifBlank { pickIn("locationLatitude", "latitude", "lat") },
                longitude = pick("locationLongitude", "locationlongitude", "longitude", "lng", "lon")
                    .ifBlank { pickIn("locationLongitude", "longitude", "lng", "lon") },
                raw = data.toString()
            )
        }
    }
}

/** 把签到回包判成成功还是失败。**认不出就算失败**，不硬说成功。 */
internal fun parseSignResult(text: String, kindLabel: String): SignResult {
    val t = text.trim()
    val ok = t.contains("签到成功") || t.contains("success") ||
        (t.contains("\"status\":true")) || t == "1"
    return SignResult(ok = ok, serverText = t, kindLabel = kindLabel)
}

