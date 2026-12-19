package com.haut.assistant.platform

import android.content.Context
import com.haut.assistant.campus.UnipusCourse
import com.haut.assistant.campus.UnipusCourseId
import com.haut.assistant.campus.UnipusIdBook
import com.haut.assistant.campus.UnipusParse
import com.haut.assistant.campus.UnipusShelfBook
import com.haut.assistant.campus.UnipusShelfClass
import org.json.JSONObject
import com.haut.assistant.campus.UnipusToken
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.net.NetResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * U校园（外研社）课程列表（2026-12-14 实测口径，第二批）。
 *
 * ## 端点（**改过 host，前一版写错了**）
 *
 * `POST https://ucloud.unipus.cn/api/tla/courseStudy/courseList`
 *
 * - 前一版用的是 `ucontent.unipus.cn`，实测回 **HTTP 404**（HTML「unipus课程平台404」）——
 *   文档 §5.1 那一行是错的，真 host 是 `ucloud`。证据见 `docs/协议文档/10-在线学习平台.md` 附录 E.2。
 * - 请求体**必须带 `courseResourceId`**：空体 `{}` 回 `{"code":500,"msg":"server error!"}`；
 *   带上它才回 `{"code":1,"msg":"SUCCESS","value":[…]}`。
 * - 请求头**必须带四个**：`Authorization: <jwt>`、`u-app-id: 39`、`u-openid: <jwt.openId>`、`u-platform: 2`。
 *   只带 Cookie 不够（同样 500）。
 * - `code` 是 **1** 不是 0，判成功看 `value` 是不是数组。
 *
 * ## Cookie / jwt 从哪来
 *
 * 用户自己在内嵌页（「校内网页 → 学习平台 → U校园课程」）登一次，
 * [com.haut.assistant.ui.EmbeddedWebScreen] 在页面加载完时把 CookieManager 的整串存进
 * 加密偏好（[SecureStore.putCookie]）。这里再从 Cookie 里挑出 `jwt=` 当 `Authorization`。
 *
 * ## 失败怎么说
 *
 * - 连不上/超时 → [NetResult.Failed]（可以重试）；
 * - 401/403 或回登录页 HTML → [NetResult.NeedLogin]（重试一万次也没用）；
 * - 没登录过 / jwt 解不出 openId → [NetResult.NeedLogin]；
 * - 没有课程资源 ID → [NetResult.Failed]，并说清「要先有一门课的 ID」，不冒充「你没课」；
 * - 其它 4xx/5xx → [NetResult.Rejected]，带状态码与一句中文。
 */
class UnipusApi(private val ctx: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * 已经存下的 U校园 Cookie：按 [HOSTS] 顺序找第一个非空的。
     *
     * 为什么要多个 host：用户是在 `uai.unipus.cn` / `u.unipus.cn` 那个页面里登的
     * （WebView 存的就是它），而接口在 `ucloud.unipus.cn`。SSO 的 `jwt` cookie 挂在
     * `.unipus.cn` 上、两边通用；但 CookieManager 按**当前页**给的串里 host 名是登录时的那个，
     * 所以存的时候按登录页 host 存、取的时候几个候选都试一遍最稳。
     */
    fun savedCookie(): String {
        HOSTS.forEach { h ->
            val ck = SecureStore.cookieOf(ctx, h)
            if (ck.isNotBlank()) return ck
        }
        return ""
    }

    /** 当前课程的资源 ID（最近一次进的那门；没有回空串）。 */
    fun savedResourceId(): String = SecureStore.cookieOf(ctx, KEY_RESOURCE).trim()

    /** 最近进过的课程 ID，新的在前（最多 [UnipusIdBook.MAX] 条）。 */
    fun recentResourceIds(): List<String> = UnipusIdBook.ids(SecureStore.cookieOf(ctx, KEY_BOOK))

    fun rememberResourceId(id: String) {
        val v = id.trim()
        if (v.isEmpty()) return
        SecureStore.putCookie(ctx, KEY_RESOURCE, v)
        SecureStore.putCookie(
            ctx,
            KEY_BOOK,
            UnipusIdBook.add(SecureStore.cookieOf(ctx, KEY_BOOK), v, System.currentTimeMillis())
        )
    }

    /** 从「最近进过的课程」里删掉一条（用户在标签上点叉时用）。 */
    fun forgetResourceId(id: String) {
        SecureStore.putCookie(
            ctx,
            KEY_BOOK,
            UnipusIdBook.remove(SecureStore.cookieOf(ctx, KEY_BOOK), id)
        )
    }

    /**
     * 拉课程列表。成功回 [UnipusCourse] 列表（空表 = 平台对这门课没返回内容）。
     *
     * @param resourceId 课程资源 ID（就是 URL 里 `courseResourceId=` 后面那串数字）。
     */
    fun courses(resourceId: String): NetResult<List<UnipusCourse>> {
        val id = resourceId.trim()
        if (id.isEmpty() || !id.all { it.isDigit() }) {
            return NetResult.Failed("还没有课程资源 ID：U校园 的列表接口必须带一门课的 ID，先去网页里进一次课程再看地址栏")
        }
        val ck = savedCookie()
        if (ck.isBlank()) {
            return NetResult.NeedLogin("还没登录 U校园，先去「校内网页 → 学习平台 → U校园课程」登一次")
        }
        val jwt = UnipusToken.jwtFromCookie(ck)
        if (jwt.isBlank()) {
            return NetResult.NeedLogin("存下的 LoginCookie 里没有 jwt，U校园 那边应该要重新登一次")
        }
        val openId = UnipusToken.openId(jwt)
        if (openId.isBlank()) {
            return NetResult.NeedLogin("登录票据里读不到 openId（可能被截断了），重新登一次")
        }
        val body = """{"courseResourceId":"$id"}"""
        val req = Request.Builder()
            .url(URL)
            .header("Authorization", jwt)
            .header("u-app-id", APP_ID)
            .header("u-openid", openId)
            .header("u-platform", PLATFORM)
            .header("Cookie", ck)
            .header("Referer", "https://u.unipus.cn/")
            .header("Origin", "https://u.unipus.cn")
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", UA)
            .post(body.toRequestBody(JSON_TYPE))
            .build()
        return runCatching {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val code = r.code
                when {
                    // 失败分类统一走 PlatformFailure（2026-12-14，Alpha 9.78.14）：
                    // 401/403 与「回登录页」都归「要重登」，字段变了归「协议变了，不许说成 0 门课」。
                    code == 401 || code == 403 ->
                        NetResult.NeedLogin(PlatformFailure.ofHttp(NAME, code, HINT_4XX).text)
                    code !in 200..299 ->
                        NetResult.Rejected(code, PlatformFailure.ofHttp(NAME, code, HINT_4XX).text)
                    text.isBlank() -> NetResult.Failed(PlatformFailure.blank(NAME).text)
                    !looksJson(text) -> NetResult.Failed(
                        PlatformFailure.notJson(NAME, WHAT).text
                    )
                    !hasValueArray(text) -> NetResult.Failed(
                        PlatformFailure.shapeChanged(NAME, WHAT).text
                    )
                    else -> NetResult.Ok(UnipusParse.courses(text))
                }
            }
        }.getOrElse { e ->
            NetResult.Failed(whyOf(e), e)
        }
    }

    /**
     * 我的书架课程列表（2026-12-19 实测）：
     * GET https://uai.unipus.cn/api/cmgt/course/my/bookshelf
     * 需要 Authorization: jwt、u-app-id: 39、u-openid、u-platform: 2。
     * value.groups.{CLASS_COURSE,PERSONAL,EXPIRED}[]，每本教材下面 classCourses 才是可进入的班级课程。
     */
    fun shelf(): NetResult<List<UnipusShelfBook>> {
        val ck = savedCookie()
        if (ck.isBlank()) return NetResult.NeedLogin("还没登录 U校园，先在统一登录或本页用账号密码登录")
        val jwt = UnipusToken.jwtFromCookie(ck)
        if (jwt.isBlank()) return NetResult.NeedLogin("存下的 Cookie 里没有 jwt，U校园 那边要重新登一次")
        val openId = UnipusToken.openId(jwt)
        if (openId.isBlank()) return NetResult.NeedLogin("登录票据里读不到 openId，重新登一次")
        val req = Request.Builder()
            .url(BOOKSHELF_URL)
            .header("Authorization", jwt)
            .header("u-app-id", APP_ID)
            .header("u-openid", openId)
            .header("u-platform", PLATFORM)
            .header("Cookie", "jwt=$jwt")
            .header("Referer", "https://uai.unipus.cn/")
            .header("Origin", "https://uai.unipus.cn")
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", UA)
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val code = r.code
                when {
                    code == 401 || code == 403 -> NetResult.NeedLogin("U校园 登录态已失效，请重新登录")
                    code !in 200..299 -> NetResult.Rejected(code, "U校园书架接口返回 HTTP $code")
                    text.isBlank() -> NetResult.Failed("U校园书架接口回了空内容")
                    !looksJson(text) -> NetResult.Failed("U校园书架接口回了非 JSON 内容，可能跳到了登录页")
                    else -> {
                        val root = JSONObject(text)
                        if (root.optInt("code", -1) != 1) {
                            val why = root.optString("msg").ifBlank { root.optString("message") }
                            NetResult.Rejected(code, "U校园书架没读到：" + why.ifBlank { "code=${root.optString("code")}" })
                        } else {
                            val groups = root.optJSONObject("value")?.optJSONObject("groups")
                            val out = ArrayList<UnipusShelfBook>()
                            listOf("CLASS_COURSE", "PERSONAL", "EXPIRED").forEach { g ->
                                val arr = groups?.optJSONArray(g) ?: return@forEach
                                for (i in 0 until arr.length()) {
                                    val o = arr.optJSONObject(i) ?: continue
                                    val inst = o.optString("instanceId")
                                    val rid = o.optString("resourceId")
                                    val classes = ArrayList<UnipusShelfClass>()
                                    val carr = o.optJSONArray("classCourses")
                                    if (carr != null) for (j in 0 until carr.length()) {
                                        val c = carr.optJSONObject(j) ?: continue
                                        val cid = c.optLong("courseId", 0L)
                                        val clz = c.optString("classId")
                                        if (cid > 0 || clz.isNotBlank()) {
                                            classes.add(
                                                UnipusShelfClass(
                                                    courseId = cid,
                                                    courseName = c.optString("courseName").ifBlank { o.optString("name") },
                                                    classId = clz,
                                                    className = c.optString("className")
                                                )
                                            )
                                        }
                                    }
                                    if (inst.isNotBlank() || classes.isNotEmpty()) {
                                        out.add(
                                            UnipusShelfBook(
                                                resourceId = rid,
                                                instance = inst,
                                                name = o.optString("name").ifBlank { "(没有课程名)" },
                                                image = o.optString("imgUrl").ifBlank { o.optString("bookCoverImage") },
                                                classes = classes,
                                                group = g
                                            )
                                        )
                                    }
                                }
                            }
                            NetResult.Ok(out)
                        }
                    }
                }
            }
        }.getOrElse { e -> NetResult.Failed(whyOf(e), e) }
    }

    companion object {
        /** 接口 host（实测 2026-12-14）；`ucontent` 是错的，见类注释。 */
        const val HOST = "ucloud.unipus.cn"
        const val URL = "https://$HOST/api/tla/courseStudy/courseList"
        const val BOOKSHELF_URL = "https://uai.unipus.cn/api/cmgt/course/my/bookshelf"

        /** 只要 ID 就能拿课程元信息（实测 `code:1 SUCCESS`）。 */
        const val INFO_PREFIX = "https://$HOST/api/cmgt/course/getCourseResourceInfoById/"

        const val SSO_HOST = "sso.unipus.cn"
        const val APP_ID = "39"
        const val PLATFORM = "2"

        /** 课程资源 ID 存在加密偏好的这个「键」下（不是真的 cookie，借用同一张表）。 */
        const val KEY_RESOURCE = "res.u-cloud"

        /** 最近进过的课程 ID 小本子（同样是借 cookie 表的一个键，见 [UnipusIdBook]）。 */
        const val KEY_BOOK = "res.u-cloud.book"

        /**
         * 采集路专用：网页里自动捡到 ID 时调它 —— 既当作「当前课程」，也记进最近的小本子。
         *
         * 判据与手填同一个（[UnipusCourseId.looksLikeId]）：不是纯数字就什么都不写，
         * **绝不把一段认不出的文本当成 ID 存下去**。
         */
        fun noteCaught(ctx: Context, id: String) {
            val v = id.trim()
            if (!UnipusCourseId.looksLikeId(v)) return
            SecureStore.putCookie(ctx, KEY_RESOURCE, v)
            SecureStore.putCookie(
                ctx,
                KEY_BOOK,
                UnipusIdBook.add(SecureStore.cookieOf(ctx, KEY_BOOK), v, System.currentTimeMillis())
            )
        }

        /** 课程接口 host 在前，登录页 host 跟随 —— 取 Cookie 与界面自检都遍历这一张表。 */
        val HOSTS = listOf(HOST, "uai.unipus.cn", "u.unipus.cn", "sso.unipus.cn")

        private const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0 Mobile Safari/537.36"

        private const val HINT_4XX = "接口地址或权限变了（实测口径见协议文档附录 E.2）"

        /** 话术里的平台名与「我们期望拿到的东西」—— 失败分类按这两个词拼句子。 */
        private const val NAME = "U校园"
        private const val WHAT = "课程列表"

        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /** 回包长得像不像 JSON 对象/数组（首字符判，不看 Content-Type —— 对面常写 text/html）。 */
        internal fun looksJson(body: String): Boolean {
            val t = body.trimStart()
            return t.startsWith("{") || t.startsWith("[")
        }

        /** 回包里到底有没有 `"value"` 这个键（区分「空课表」与「字段改了」）。 */
        internal fun hasValueArray(body: String): Boolean =
            body.contains("\"value\"") || body.contains("\"Value\"")

        /** 课程资源 ID 长得对不对：U校园 一律是纯数字。 */
        internal fun looksResourceId(id: String): Boolean =
            id.isNotBlank() && id.all { it.isDigit() }

        /** 异常 → 人话。超时说超时，DNS/证书说连不上，别一句「网络错误」打发。 */
        internal fun whyOf(e: Throwable): String = PlatformFailure.ofThrow(
            NAME,
            HOST,
            e.javaClass.simpleName,
            e.message.orEmpty()
        ).text
    }
}
