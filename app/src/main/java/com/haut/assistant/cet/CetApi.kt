package com.haut.assistant.cet

import com.haut.assistant.net.NetResult
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 全国大学英语四、六级考试（CET）成绩查询。
 *
 * 只走 NEEA 官方公开接口，不保存姓名/准考证号，不代理第三方查询：
 *  - 配置：`https://www.neea.edu.cn/cet/js/latest_config.js`（GBK JS 变量）
 *  - 当次查询：`https://appquery.neea.edu.cn/latest/results/cet?km=&xm=&no=&source=pc`
 *
 * 官方在不同阶段可能要求登录、下线下线时回 `code=403`；这里原样把官方原因交给界面，
 * 不把“服务已下线”说成“没有成绩”。历史成绩需登录 NEEA，本页只提供官方历史入口。
 */
object CetApi {
    private const val CONFIG_URL = "https://www.neea.edu.cn/cet/js/latest_config.js?dv="
    private const val QUERY_URL = "https://appquery.neea.edu.cn/latest/results/cet"
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    enum class Stage(val label: String) {
        CLOSED("当前没有开启的成绩查询批次"),
        NOT_OPEN("本批次成绩查询尚未开放"),
        PUBLIC("成绩查询已开放（可直接查询）"),
        LOGIN("成绩查询已开放，需登录 NEEA 账号"),
        OFFLINE("本批次当次查询已下线，可前往官方历史查询页")
    }

    data class Config(
        val name: String,
        val status: Int,
        val stage: Stage,
        val ftime: Long,
        val dtime: Long,
        val xtime: Long,
        val allowThird: Boolean
    ) {
        /** 阶段说明，直接显示在页面上；同时说明参考依据。 */
        fun stageText(): String = when (stage) {
            Stage.OFFLINE -> "官方当次查询已下线；历史成绩请打开官方查询页并登录 NEEA。"
            Stage.NOT_OPEN -> "官方配置显示尚未到开放时间，开放后本页可直接查询。"
            Stage.PUBLIC -> "官方配置显示已开放非登录查询；查询结果以下方返回为准。"
            Stage.LOGIN -> "官方当前要求登录 NEEA 账号；可打开官方页面登录后查询。"
            Stage.CLOSED -> "官方配置 status=0，当前批次暂停查询。"
        }
    }

    data class Score(
        val km: Int,
        val name: String,
        val school: String,
        val idCard: String,
        val ticket: String,
        val total: String,
        val listening: String,
        val reading: String,
        val writing: String,
        val oral: String,
        val note: String,
        val reportId: String
    ) {
        fun kmName(): String = when (km) {
            1 -> "英语四级（CET4）"
            2 -> "英语六级（CET6）"
            3 -> "日语四级（CJT4）"
            4 -> "日语六级（CJT6）"
            5 -> "德语四级（PHD4）"
            6 -> "德语六级（PHD6）"
            7 -> "俄语四级（CRT4）"
            8 -> "俄语六级（CRT6）"
            9 -> "法语四级（TFU4）"
            else -> "四六级"
        }
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun config(now: Long = System.currentTimeMillis()): NetResult<Config> {
        return try {
            val req = Request.Builder().url(CONFIG_URL)
                .header("User-Agent", UA)
                .header("Referer", "https://www.neea.edu.cn/")
                .get().build()
            http.newCall(req).execute().use { r ->
                if (r.code !in 200..299) {
                    return NetResult.Failed("读取 NEEA 考试配置失败：HTTP ${r.code}")
                }
                val bytes = r.body?.bytes() ?: ByteArray(0)
                if (bytes.isEmpty()) return NetResult.Failed("NEEA 考试配置回了空内容")
                val text = String(bytes, charset("GBK"))
                val cfg = parseConfig(text, now)
                    ?: return NetResult.Rejected(400, "NEEA 考试配置格式变了，页面无法判断查询阶段")
                NetResult.Ok(cfg)
            }
        } catch (e: Throwable) {
            NetResult.Failed("连接 NEEA 失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** 解析 `latest_config.js`；任何必需字段缺失都返回 null，不假装拿到配置。 */
    fun parseConfig(text: String, now: Long = System.currentTimeMillis()): Config? {
        if (text.isBlank()) return null
        val name = str(text, "NAME")
        if (name.isBlank()) return null
        val status = num(text, "STATUS")?.toInt() ?: return null
        val ftime = num(text, "FTIMESTAMP") ?: parseTime(str(text, "FTIME")) ?: return null
        val dtime = num(text, "DTIMESTAMP") ?: parseTime(str(text, "DTIME")) ?: return null
        val xtime = num(text, "XTIMESTAMP") ?: parseTime(str(text, "XTIME")) ?: return null
        val allow = num(text, "ALLOW_THIRD_NON_LOGIN") == 1L || str(text, "ALLOW_THIRD_NON_LOGIN") == "true"
        val stage = stageOf(status, now, ftime, dtime, xtime, allow)
        return Config(name = name, status = status, stage = stage, ftime = ftime,
            dtime = dtime, xtime = xtime, allowThird = allow)
    }

    fun stageOf(status: Int, now: Long, ftime: Long, dtime: Long, xtime: Long,
                allowThird: Boolean): Stage {
        if (status == 0) return Stage.CLOSED
        if (xtime > 0 && now >= xtime) return Stage.OFFLINE
        if (dtime > 0 && now >= dtime) return Stage.LOGIN
        if (ftime > 0 && now >= ftime) {
            return if (allowThird) Stage.PUBLIC else Stage.LOGIN
        }
        return Stage.NOT_OPEN
    }

    /**
     * 实名信息 + 准考证号查当次成绩。官方返回 code=200 才算成功；
     * 403（已下线）、400（参数/阶段）等都被转成可直接显示的失败原因。
     */
    fun query(km: Int, name: String, ticket: String): NetResult<Score> {
        val n = name.trim()
        val no = ticket.trim()
        if (km != 1 && km != 2) return NetResult.Rejected(400, "请选择英语四级或英语六级")
        if (n.isBlank()) return NetResult.Rejected(400, "请填写姓名")
        if (no.isBlank()) return NetResult.Rejected(400, "请填写准考证号")
        return try {
            val q = "km=$km&xm=${enc(n)}&no=${enc(no)}&source=pc"
            val req = Request.Builder().url("$QUERY_URL?$q")
                .header("User-Agent", UA)
                .header("Referer", "https://cjcx.neea.edu.cn/")
                .header("Accept", "application/json, text/plain, */*")
                .get().build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val root = runCatching { JSONObject(text) }.getOrNull()
                    ?: return if (r.code !in 200..299) {
                        NetResult.Failed("NEEA 成绩查询失败：HTTP ${r.code}")
                    } else {
                        NetResult.Failed("NEEA 成绩查询回了非 JSON 内容")
                    }
                val code = root.optInt("code", -1)
                if (code != 200) {
                    val why = clean(root.optString("msg", "")).ifBlank { "官方拒绝查询（code=$code）" }
                    return if (code == 403) NetResult.Rejected(403, why)
                    else NetResult.Rejected(code, why)
                }
                val d = root.optJSONObject("data") ?: root
                val score = Score(
                    km = d.optInt("km", km),
                    name = d.optString("xm", n),
                    school = d.optString("xx", ""),
                    idCard = d.optString("sfz", ""),
                    ticket = d.optString("zkzh", no),
                    total = d.optString("score", ""),
                    listening = d.optString("sco_lc", ""),
                    reading = d.optString("sco_rd", ""),
                    writing = d.optString("sco_wt", ""),
                    oral = d.optString("ky_sco", ""),
                    note = d.optString("BEIZHU", ""),
                    reportId = d.optString("id", "")
                )
                if (score.total.isBlank() && score.listening.isBlank() && score.reading.isBlank()) {
                    return NetResult.Rejected(200, "官方回包里没有成绩字段，可能结果页格式变了")
                }
                NetResult.Ok(score)
            }
        } catch (e: Throwable) {
            NetResult.Failed("连接 NEEA 成绩查询失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun clean(s: String): String = s.replace(Regex("<[^>]*>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").trim()

    private fun str(text: String, key: String): String =
        Regex("\"?" + Regex.escape(key) + "\"?\\s*:\\s*\"([^\"]*)\"").find(text)?.groupValues?.get(1).orEmpty()

    private fun num(text: String, key: String): Long? =
        Regex("\"?" + Regex.escape(key) + "\"?\\s*:\\s*\"?(\\d+)\"?").find(text)?.groupValues?.get(1)?.toLongOrNull()

    private fun parseTime(s: String): Long? {
        if (s.isBlank()) return null
        val p = s.trim().split("/", " ", ":").mapNotNull { it.toIntOrNull() }
        if (p.size < 5) return null
        return runCatching {
            java.util.Calendar.getInstance().apply {
                set(p[0], p[1] - 1, p[2], p[3], p[4], if (p.size > 5) p[5] else 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
        }.getOrNull()
    }

    private fun charset(name: String) = runCatching { java.nio.charset.Charset.forName(name) }
        .getOrDefault(Charsets.UTF_8)
}
