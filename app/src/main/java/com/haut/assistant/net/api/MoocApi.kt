package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 中国大学 MOOC（icourse163）的公开课程搜索。
 *
 * 只调用「输入联想 / 课程建议」公开接口，不需要登录：
 *   1. GET  https://www.icourse163.org/search.htm 拿 NTESSTUDYSI Cookie；
 *   2. POST https://www.icourse163.org/web/j/courseSuggestionBean.listSimapleCourseDto.rpc?csrfKey=<cookie>
 *      form: keyword=<关键词>
 *
 * 返回的课程只有 id / 名称 / 学校 / 学期 id，没有成绩、学习进度或选课状态；
 * 页面按真实字段展示，点进课程仍走官方搜索页，不拼造课程详情地址。
 */
class MoocApi {
    data class Course(
        val id: Long,
        val name: String,
        val school: String,
        val termId: Long,
        val channel: String
    )

    companion object {
        const val HOME = "https://www.icourse163.org/"
        const val SEARCH_PAGE = "https://www.icourse163.org/search.htm?search="
        const val RPC =
            "https://www.icourse163.org/web/j/courseSuggestionBean.listSimapleCourseDto.rpc"

        private const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/127.0.0.0 Mobile Safari/537.36"

        private val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()

        /** 从多个 Set-Cookie 值里找 NTESSTUDYSI；找不到返回 null。 */
        fun studySession(setCookies: List<String>): String? {
            for (raw in setCookies) {
                val m = Regex("NTESSTUDYSI=([^;\\s]+)").find(raw) ?: continue
                if (m.groupValues[1].isNotBlank()) return m.groupValues[1]
            }
            return null
        }

        /** 解析返回 JSON；code != 0 或 result 缺失时抛出带服务端消息的异常。 */
        fun parse(body: String): List<Course> {
            val root = JSONObject(body)
            val code = root.optInt("code", -1)
            if (code != 0) {
                val msg = root.optString("message").ifBlank { "code=$code" }
                throw IllegalStateException("MOOC 接口拒绝：" + msg)
            }
            val arr: JSONArray = root.optJSONArray("result") ?: JSONArray()
            val out = ArrayList<Course>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                val id = o.optLong("id", 0L)
                if (name.isBlank() || id <= 0L) continue
                out.add(
                    Course(
                        id = id,
                        name = name,
                        school = o.optString("schoolName").trim(),
                        termId = o.optLong("currentTermId", 0L),
                        channel = o.optString("categoryChannel").trim()
                    )
                )
            }
            return out
        }

        fun searchUrl(keyword: String): String =
            SEARCH_PAGE + URLEncoder.encode(keyword.trim(), "UTF-8")
    }

    fun suggest(keywordIn: String): NetResult<List<Course>> {
        val keyword = keywordIn.trim()
        if (keyword.isBlank()) return NetResult.Rejected(400, "先输入课程名、学校或关键词。")
        try {
            val seed = Request.Builder()
                .url(SEARCH_PAGE + URLEncoder.encode(keyword, "UTF-8"))
                .header("User-Agent", UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .get()
                .build()
            val cookie = client.newCall(seed).execute().use { resp ->
                if (!resp.isSuccessful) return NetResult.Failed("MOOC 搜索页打不开（HTTP ${resp.code}）。")
                studySession(resp.headers.values("Set-Cookie"))
                    ?: return NetResult.Failed("MOOC 搜索页没有发来会话 Cookie，暂时无法查询。")
            }
            val url = RPC + "?csrfKey=" + URLEncoder.encode(cookie, "UTF-8")
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Cookie", "NTESSTUDYSI=" + cookie)
                .header("Referer", SEARCH_PAGE + URLEncoder.encode(keyword, "UTF-8"))
                .header("Origin", "https://www.icourse163.org")
                .header("Accept", "application/json, text/plain, */*")
                .post(FormBody.Builder().add("keyword", keyword).build())
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.code == 403) {
                    return NetResult.Rejected(resp.code, "MOOC 接口拒绝了这次查询（HTTP ${resp.code}）。")
                }
                if (!resp.isSuccessful) return NetResult.Failed("MOOC 查询失败（HTTP ${resp.code}）。")
                val list = parse(text)
                if (list.isEmpty()) return NetResult.Rejected(404, "没有查到和「$keyword」相关的公开课程。")
                return NetResult.Ok(list)
            }
        } catch (e: Exception) {
            return NetResult.Failed("MOOC 查询失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }
}
