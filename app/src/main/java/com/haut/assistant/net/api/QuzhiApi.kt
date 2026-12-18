package com.haut.assistant.net.api

import com.haut.assistant.net.NetLogInterceptor
import com.haut.assistant.net.NetResult
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 趣智校园（热水 / 直饮水）只读查询。
 *
 * 协议来自公开整理的趣智校园 API：Base URL `https://v3-api.china-qzxy.cn`。
 * 登录用手机号 + 密码，请求密码字段是 `MD5(密码)` 转大写后的后 10 位；
 * 登录返回 loginCode / userId / accountId / projectId，之后每个接口都要带上
 * 这一组鉴权参数以及学校项目号。
 *
 * 本类只调用登录与只读查询接口，不打开水阀、不充值、不提交订单。
 */
class QuzhiApi {

    data class Session(
        val loginCode: String,
        val userId: String,
        val accountId: String,
        val projectId: String,
        val telephone: String,
        val name: String = ""
    ) {
        val valid: Boolean
            get() = loginCode.isNotBlank() && userId.isNotBlank() &&
                accountId.isNotBlank() && projectId.isNotBlank()
    }

    /** 界面展示用的一份汇总；哪些子接口失败会写进 [notes]。 */
    data class Overview(
        val name: String = "",
        val studentNumber: String = "",
        val telephone: String = "",
        val projectName: String = "",
        val walletMoney: String = "",
        val accountRealMoney: String = "",
        val accountGivenMoney: String = "",
        val campusAmount: String = "",
        val campusSignStatus: String = "",
        val notes: List<String> = emptyList()
    ) {
        val empty: Boolean
            get() = listOf(
                name, studentNumber, telephone, projectName, walletMoney,
                accountRealMoney, accountGivenMoney, campusAmount,
                campusSignStatus
            ).all { it.isBlank() }
    }

    companion object {
        const val BASE = "https://v3-api.china-qzxy.cn"
        const val VERSION = "6.5.28"

        /** 密码请求值：MD5 大写后 10 位。 */
        fun passwordValue(raw: String): String {
            val md5 = MessageDigest.getInstance("MD5")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02X".format(it) }
            return md5.takeLast(10)
        }

        private fun text(o: JSONObject?, vararg keys: String): String {
            if (o == null) return ""
            for (k in keys) {
                val v = o.opt(k)
                if (v != null && v != JSONObject.NULL) {
                    val s = v.toString().trim()
                    if (s.isNotBlank() && s != "null") return s
                }
            }
            return ""
        }

        /** 目前密码登录接口的 data 可能把用户字段放在 userAccount 里，这里两种都认。 */
        fun parseSession(root: JSONObject?): Session? {
            val data = root?.optJSONObject("data") ?: root ?: return null
            val ua = data.optJSONObject("userAccount")
            val loginCode = text(data, "loginCode", "login_code")
            val userId = text(data, "userId", "user_id", "id")
            val accountId = text(data, "accountId", "account_id")
            val projectId = text(data, "projectId", "project_id")
                .ifBlank { text(ua, "projectId", "project_id") }
            val telephone = text(data, "telephone", "phone", "mobile")
            val name = text(ua, "name", "realName").ifBlank { text(data, "name", "realName") }
            val session = Session(loginCode, userId, accountId, projectId, telephone, name)
            return if (session.valid) session else null
        }

        fun parseOverview(
            wallet: JSONObject?,
            info: JSONObject?,
            campus: JSONObject?,
            project: JSONObject?,
            notes: List<String> = emptyList()
        ): Overview {
            val name = text(campus, "studentName", "name")
                .ifBlank { text(info, "studentName", "name", "realName") }
            val number = text(campus, "studentNumber", "stuNo")
                .ifBlank { text(info, "studentNumber", "stuNo", "studentNo") }
            val phone = text(info, "telephone", "phone", "mobile")
            val projectName = text(project, "projectName", "name", "title")
                .ifBlank { text(info, "projectName", "schoolName") }
            return Overview(
                name = name,
                studentNumber = number,
                telephone = phone,
                projectName = projectName,
                walletMoney = text(wallet, "money", "accountMoney"),
                accountRealMoney = text(wallet, "accountRealMoney", "realMoney"),
                accountGivenMoney = text(wallet, "accountGivenMoney", "givenMoney"),
                campusAmount = text(campus, "amount", "balance"),
                campusSignStatus = text(campus, "signStatus", "sign_state"),
                notes = notes
            )
        }
    }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(NetLogInterceptor("趣智校园"))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun request(
        path: String,
        session: Session? = null,
        form: Map<String, String> = emptyMap()
    ): NetResult<JSONObject> {
        val urlBuilder = (BASE + path).toHttpUrl().newBuilder()
        if (session != null) {
            urlBuilder.addQueryParameter("loginCode", session.loginCode)
            urlBuilder.addQueryParameter("userId", session.userId)
            urlBuilder.addQueryParameter("accountId", session.accountId)
            urlBuilder.addQueryParameter("projectId", session.projectId)
            urlBuilder.addQueryParameter("telephone", session.telephone)
            urlBuilder.addQueryParameter("telPhone", session.telephone)
            urlBuilder.addQueryParameter("phoneSystem", "android")
            urlBuilder.addQueryParameter("version", VERSION)
        }
        val body = if (form.isNotEmpty()) {
            FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        } else null
        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", "okhttp/4.12.0")
            .header("Accept", "application/json")
            .apply { if (body != null) post(body) }
            .build()
        val text = try {
            http.newCall(req).execute().use { resp ->
                val t = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return NetResult.Rejected(resp.code, "趣智校园回了 HTTP ${resp.code}")
                }
                t
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上趣智校园服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("趣智校园回的不是 JSON（可能被网络门户拦了）")
        val msg = root.optString("msg").ifBlank { root.optString("message") }.trim()
        val ok = root.optBoolean("success", true) &&
            root.optInt("errorCode", 0) == 0 &&
            root.optString("code", "").let { it.isBlank() || it == "0" || it == "200" }
        if (!ok) {
            return NetResult.Rejected(200, msg.ifBlank { "趣智校园拒绝了请求" })
        }
        val data = root.optJSONObject("data")
            ?: return NetResult.Rejected(200, msg.ifBlank { "趣智校园没有返回 data" })
        return NetResult.ok(data)
    }

    /** 手机号 + 密码登录。密码只出现在这一次请求里，不写日志。 */
    fun login(phone: String, password: String): NetResult<Session> {
        val r = request(
            "/user/login",
            form = mapOf(
                "telephone" to phone.trim(),
                "password" to passwordValue(password),
                "phoneSystem" to "android",
                "type" to "0",
                "version" to VERSION
            )
        )
        val data = r.valueOrNull() ?: return r.castFailure()
        val s = parseSession(JSONObject().put("data", data))
            ?: return NetResult.Rejected(200, "登录成功但没认出 loginCode / userId / 账号 / 项目号")
        return NetResult.ok(s)
    }

    /** 读钱包、账号、一卡通与项目名。单个子接口失败不影响其余项，失败原因放进 notes。 */
    fun overview(session: Session): NetResult<Overview> {
        val notes = ArrayList<String>()
        fun fetch(path: String, label: String): JSONObject? {
            return when (val r = request(path, session)) {
                is NetResult.Ok -> r.data
                is NetResult.Rejected -> {
                    notes.add(label + "：" + r.message)
                    null
                }
                is NetResult.NeedLogin -> {
                    notes.add(label + "：需要重新登录")
                    null
                }
                is NetResult.Failed -> {
                    notes.add(label + "：" + r.message)
                    null
                }
            }
        }
        val wallet = fetch("/account/wallet", "钱包")
        val info = fetch("/account/info", "账号")
        val campus = fetch("/settlement/campus/userInfo", "一卡通")
        val project = fetch("/project/info/triple", "学校项目")
        if (wallet == null && info == null && campus == null && project == null && notes.size == 4) {
            return NetResult.Failed(notes.joinToString("；"))
        }
        return NetResult.ok(parseOverview(wallet, info, campus, project, notes))
    }
}
