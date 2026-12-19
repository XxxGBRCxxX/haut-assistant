package com.haut.assistant.fitness

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.AccountCookieJar
import com.haut.assistant.net.NetResult
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 体测 H5 回包的纯解析逻辑，方便单测。 */
object TiceParser {
    data class Item(
        val title: String,
        val raw: String,
        val score: String,
        val grade: String
    )

    data class Score(
        val yearLabel: String,
        val name: String,
        val studentNo: String,
        val totalGrade: String,
        val totalScore: String,
        val reportType: String,
        val reportDesc: String,
        val lackMsg: Boolean,
        val freeMsg: Boolean,
        val items: List<Item>
    )

    private val ITEMS = listOf(
        "身高体重（厘米/千克）" to "bmi",
        "肺活量（毫升）" to "vc",
        "立定跳远（厘米）" to "jump",
        "坐位体前屈（厘米）" to "sit_and_reach",
        "引体向上 / 仰卧起坐（次）" to "pull_and_sit",
        "50 米（秒）" to "50m",
        "800 米 / 1000 米（分'秒）" to "run"
    )

    private fun text(o: JSONObject, key: String): String {
        if (!o.has(key) || o.isNull(key)) return ""
        return o.optString(key, "").trim()
    }

    /** 接口的总分是浮点数，51.899999999999999 这类二进制误差只展示到一位小数。 */
    private fun totalText(o: JSONObject, key: String): String {
        if (!o.has(key) || o.isNull(key)) return ""
        val raw = o.opt(key)
        val txt = text(o, key)
        val numeric = raw is Number || Regex("-?\\d+\\.\\d{4,}").matches(txt)
        if (!numeric) return txt
        val value = txt.toDoubleOrNull() ?: return txt
        return BigDecimal.valueOf(value)
            .setScale(1, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    }

    fun info(body: String): String {
        return runCatching { text(JSONObject(body), "info") }.getOrDefault("")
    }

    fun token(body: String): String? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (root.optInt("status", -1) != 1) return null
        return text(root, "code").ifBlank { null }
    }

    fun parseLogin(body: String): NetResult<Unit> {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: return NetResult.Failed("体测系统登录回包不是 JSON。")
        val status = root.optInt("status", -99)
        val info = text(root, "info")
        return when (status) {
            1 -> NetResult.Ok(Unit)
            -1 -> NetResult.NeedLogin(info.ifBlank { "体测系统要求重新登录。" })
            else -> NetResult.Rejected(
                status,
                info.ifBlank { "体测系统拒绝了这次登录（status=" + status + "）。" }
            )
        }
    }

    fun parseScore(body: String): NetResult<Score> {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: return NetResult.Failed("体测成绩回包不是 JSON。")
        val status = root.optInt("status", -99)
        if (status != 1) {
            val info = text(root, "info")
            return if (status == -1) {
                NetResult.NeedLogin(info.ifBlank { "体测系统登录已失效，请重新登录。" })
            } else {
                NetResult.Rejected(
                    status,
                    info.ifBlank { "体测系统拒绝了这次查询（status=" + status + "）。" }
                )
            }
        }
        val data = root.opt("data")
        val obj: JSONObject? = when (data) {
            is JSONObject -> data
            is JSONArray -> if (data.length() == 0) null else data.optJSONObject(0)
            else -> null
        }
        if (obj == null || obj.length() == 0) {
            return NetResult.Rejected(404, "这一年没有查到体测成绩。")
        }
        val items = ArrayList<Item>()
        for ((title, key) in ITEMS) {
            val raw = text(obj, key + "_score")
            val score = text(obj, key + "_score2")
            val grade = text(obj, key + "_grade")
            if (raw.isNotBlank() || score.isNotBlank() || grade.isNotBlank()) {
                items.add(Item(title, raw, score, grade))
            }
        }
        return NetResult.Ok(
            Score(
                yearLabel = text(obj, "studentYear"),
                name = text(obj, "student_name"),
                studentNo = text(obj, "student_num"),
                totalGrade = text(obj, "total_grade"),
                totalScore = totalText(obj, "total_score"),
                reportType = text(obj, "report_type"),
                reportDesc = text(obj, "report_desc"),
                lackMsg = obj.optInt("lack_show_score_msg", 0) == 1,
                freeMsg = obj.optInt("free_show_score_msg", 0) == 1,
                items = items
            )
        )
    }
}

/** 工大体质监测（体测 H5）客户端：图形验证码登录 + 体测成绩查询，只读。 */
class TiceApi(private val ctx: Context? = null) {
    private val jar = AccountCookieJar()
    private val client = OkHttpClient.Builder()
        .cookieJar(jar)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    init {
        ctx?.let { jar.restore(Prefs.ticeCookie(it), hostOnly = true) }
    }

    private fun persist() {
        ctx?.let { Prefs.setTiceCookie(it, jar.dump()) }
    }

    private fun req(url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("User-Agent", UA)
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Origin", "https://tzjc.haut.edu.cn")
        .header("Referer", REFERER)

    fun getToken(): NetResult<String> {
        val req = req(BASE + "/index/Login/getToken").get().build()
        return try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                persist()
                if (!resp.isSuccessful) {
                    return NetResult.Failed("体测登录页打不开（HTTP " + resp.code + "）。")
                }
                val token = TiceParser.token(body)
                if (token != null) {
                    NetResult.Ok(token)
                } else {
                    val info = TiceParser.info(body)
                    NetResult.Rejected(
                        resp.code,
                        info.ifBlank { "体测系统没有发来登录令牌。" }
                    )
                }
            }
        } catch (e: Exception) {
            NetResult.Failed("体测登录页连不上：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    fun captcha(token: String): NetResult<ByteArray> {
        val url = BASE + "/index/Login/verify?token=" +
            URLEncoder.encode(token, "UTF-8") + "&random=" + System.currentTimeMillis()
        val req = req(url).header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .get().build()
        return try {
            client.newCall(req).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                persist()
                if (!resp.isSuccessful) {
                    return NetResult.Failed("验证码接口打不开（HTTP " + resp.code + "）。")
                }
                val type = resp.header("Content-Type").orEmpty()
                if (bytes.isEmpty() || !type.startsWith("image/", ignoreCase = true)) {
                    return NetResult.Failed("体测系统没有返回验证码图片。")
                }
                NetResult.Ok(bytes)
            }
        } catch (e: Exception) {
            NetResult.Failed("验证码加载失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    fun login(studentNo: String, password: String, verify: String, token: String): NetResult<Unit> {
        val sno = studentNo.trim()
        if (sno.isBlank()) return NetResult.Rejected(400, "先输入学号。")
        if (password.isBlank()) return NetResult.Rejected(400, "先输入体测系统密码。")
        if (verify.trim().isBlank()) return NetResult.Rejected(400, "先输入图形验证码。")
        if (token.isBlank()) return NetResult.Rejected(400, "验证码还没加载，点图片刷新一下。")
        val form = FormBody.Builder()
            .add("school_id", SCHOOL_ID)
            .add("student_num", sno)
            .add("password", password)
            .add("verify", verify.trim())
            .add("login_type", "2")
            .add("token", token)
            .build()
        val req = req(BASE + "/index/Login/login").post(form).build()
        return try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                persist()
                if (!resp.isSuccessful) {
                    return NetResult.Failed("体测登录接口失败（HTTP " + resp.code + "）。")
                }
                TiceParser.parseLogin(body)
            }
        } catch (e: Exception) {
            NetResult.Failed("体测登录请求失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    fun score(year: String): NetResult<TiceParser.Score> {
        val form = FormBody.Builder()
            .add("school_id", SCHOOL_ID)
            .add("year_num", year)
            .add("sign", "")
            .build()
        val req = req(BASE + "/index/Report/getStudentScore").post(form).build()
        return try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                persist()
                if (!resp.isSuccessful) {
                    return NetResult.Failed("体测成绩接口失败（HTTP " + resp.code + "）。")
                }
                TiceParser.parseScore(body)
            }
        } catch (e: Exception) {
            NetResult.Failed("体测成绩查询失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /**
     * 直接导入从浏览器或学校 H5 拿到的 Cookie，省掉账号密码与图形验证码。
     * 只保留体测域名需要的 Cookie，并立即写回本机偏好。
     */
    fun useCookie(raw: String): Boolean {
        val text = raw.trim()
        if (text.isBlank()) return false
        jar.clear()
        jar.restore(text, hostOnly = true)
        persist()
        return true
    }

    fun clearSession() {
        jar.clear()
        ctx?.let { Prefs.clearTiceCookie(it) }
    }

    companion object {
        const val SCHOOL_ID = "800"
        const val BASE = "https://tzjc.haut.edu.cn/bdlp_h5_fitness_test/public/index.php"
        private const val REFERER = "https://tzjc.haut.edu.cn/bdlp_h5_fitness_test/view/main/login/login.html"
        private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/127.0.0.0 Mobile Safari/537.36 MicroMessenger"
    }
}
