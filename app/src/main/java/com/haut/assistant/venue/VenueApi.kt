package com.haut.assistant.venue

import android.content.Context
import com.haut.assistant.xxt.XxtAccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 场馆预约的真接口（2026-12-08 用真账号探出来的，不是猜的）。
 *
 * ## 地址与 Cookie
 *
 * 页面 `https://office.chaoxing.com/front/third/apps/reserve/item/reserve?...` 里写死了
 * `<base href="https://office.chaoxing.com/">`，所以页面里的 `data/apps/...` 全部落在**根路径**：
 * `https://office.chaoxing.com/data/apps/reserve/<接口>`。这一条是拿真包试出来的 ——
 * 加 `/front/...` 前缀一律 404（返回「出错了」页），只有根路径回 200 JSON。
 *
 * 登录态与学习通签到同一套（`passport2`），所以直接复用 [XxtAccountStore] 存的 Cookie 头。
 *
 * ## 三个只读接口
 *
 * - `item/detail`：场地本体（`reserveItemData`），含容量、`intervalSettingJson`、`advanceDays`。
 * - `item/setting`：`commonIntervalMap`，键是**星期几（1=周一…7=周日）**，值是时段数组，
 *   每段带 `id`（= 预约时要传的 `reserveIntervalId`）、`startTime`、`endTime`、`userNum`（容量）。
 * - `item/user/list`：某段日期内已经被约掉的记录，按 `reserveIntervalId + 日期` 聚合出人数。
 *
 * 余量 = `userNum` − 该时段该天已约人数。**算不出来就说算不出来**，不拿 0 冒充「约满」。
 */
class VenueApi(
    private val ctx: Context,
    private val uname: String,
    private val itemId: Long,
    private val reserveId: Long = DEFAULT_RESERVE_ID,
    private val fidEnc: String = DEFAULT_FID_ENC,
    private val reserveIdEnc: String = DEFAULT_RESERVE_ID_ENC
) {

    companion object {
        /** 场馆预约这个应用的 id（用户给的真实链接里带着它）。 */
        const val DEFAULT_RESERVE_ID = 11781L
        const val DEFAULT_RESERVE_ID_ENC = "a8ec80d7bea88bdb"
        const val DEFAULT_FID_ENC = "eec1ce5d85da99f1"
        const val BASE = "https://office.chaoxing.com/data/apps/reserve/"
        const val REFERER = "https://office.chaoxing.com/front/third/apps/reserve/item/reserve"

        /** 用户给的两个场地：乒乓球馆 / 羽毛球馆。 */
        const val ITEM_PINGPONG = 17463L
        const val ITEM_BADMINTON = 17464L

        fun dateOf(ms: Long): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(ms))

        /** 星期几：1=周一 … 7=周日（与 `commonIntervalMap` 的键一致）。 */
        fun weekdayOf(ms: Long): Int {
            val cal = java.util.Calendar.getInstance()
            cal.timeInMillis = ms
            val d = cal.get(java.util.Calendar.DAY_OF_WEEK)
            return if (d == java.util.Calendar.SUNDAY) 7 else d - 1
        }
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 一个可约的时段。 */
    data class Slot(
        val intervalId: Long,
        val start: String,
        val end: String,
        val capacity: Int,
        val alias: String
    )

    data class Detail(
        val name: String,
        val maxUser: Int,
        val advanceDays: Int,
        val advanceTime: String,
        val slots: List<Slot>
    )

    sealed class Result<out T> {
        data class Ok<T>(val value: T) : Result<T>()
        data class Fail(val why: String) : Result<Nothing>()
    }

    private fun cookie(): String? {
        val saved = XxtAccountStore.session(ctx, uname) ?: return null
        return saved.header.takeIf { it.isNotBlank() }
    }

    private fun get(path: String, params: Map<String, String>): Result<String> {
        val ck = cookie() ?: return Result.Fail("这个账号没有可用的学习通会话，先去账号页登录一次")
        val url = StringBuilder(BASE).append(path).append('?')
        params.forEach { (k, v) ->
            url.append(java.net.URLEncoder.encode(k, "UTF-8")).append('=')
                .append(java.net.URLEncoder.encode(v, "UTF-8")).append('&')
        }
        val req = Request.Builder()
            .url(url.toString())
            .header("Cookie", ck)
            .header("Referer", REFERER)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Mobile")
            .header("X-Requested-With", "XMLHttpRequest")
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful) Result.Fail("服务器回了 HTTP " + r.code)
                else if (!body.trimStart().startsWith("{")) Result.Fail("这次没有拿到数据（可能登录失效），回的是网页")
                else {
                    val o = runCatching { JSONObject(body) }.getOrNull()
                    if (o != null && !o.optBoolean("success", true)) {
                        // 服务器自己说了「未登录 / 没权限」：原话照给，别翻译成网络问题
                        val msg = o.optString("msg").ifBlank { "服务器拒绝了这次请求" }
                        if (msg.contains("登录")) Result.Fail("登录态不认（服务器说：" + msg + "），去账号页重新登录一次")
                        else Result.Fail(msg)
                    } else Result.Ok(body)
                }
            }
        }.getOrElse { Result.Fail("连不上：(" + (it.message ?: "网络异常") + ")") }
    }

    /** 场地本体：名字、容量、可提前几天、按时段表。 */
    suspend fun detail(): Result<Detail> = withContext(Dispatchers.IO) {
        when (val r = get("item/detail", mapOf(
            "id" to itemId.toString(),
            "reserveIdEnc" to reserveIdEnc,
            "fidEnc" to fidEnc
        ))) {
            is Result.Fail -> r
            is Result.Ok -> runCatching {
                val root = JSONObject(r.value)
                val data = root.optJSONObject("data") ?: error("回包里没有 data：" + r.value.take(120))
                val item = data.optJSONObject("reserveItemData") ?: error("回包里没有 reserveItemData")
                val slots = parseSlots(item.optString("intervalSettingJson"))
                Detail(
                    name = item.optString("name").ifBlank { "场地 " + itemId },
                    maxUser = item.optInt("maxUserNum", 0),
                    advanceDays = item.optInt("advanceDays", 0),
                    advanceTime = item.optString("advanceTime"),
                    slots = slots
                )
            }.fold({ Result.Ok(it) }, { Result.Fail("回包读不懂：" + (it.message ?: "格式变了")) })
        }
    }

    /** `intervalSettingJson` → 时段表（读不出的段直接丢，不猜）。 */
    fun parseSlots(raw: String): List<Slot> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val st = o.optString("startTime")
            val et = o.optString("endTime")
            val cap = o.optString("userNum").toIntOrNull() ?: return@mapNotNull null
            if (st.isBlank() || et.isBlank()) return@mapNotNull null
            Slot(
                intervalId = o.optLong("id", 0L),
                start = st,
                end = et,
                capacity = cap,
                alias = o.optString("timeAlias")
            )
        }
    }.getOrDefault(emptyList())

    /** 星期 → 该天的时段（带 `reserveIntervalId`，这才是提交时要传的 id）。 */
    suspend fun intervalsOf(ms: Long): Result<List<Slot>> = withContext(Dispatchers.IO) {
        when (val r = get("item/setting", mapOf(
            "reserveId" to reserveId.toString(),
            "itemId" to itemId.toString(),
            "fidEnc" to fidEnc
        ))) {
            is Result.Fail -> r
            is Result.Ok -> runCatching {
                val map = JSONObject(r.value).getJSONObject("data").optJSONObject("commonIntervalMap")
                    ?: return@runCatching emptyList<Slot>()
                val arr = map.optJSONArray(weekdayOf(ms).toString()) ?: return@runCatching emptyList<Slot>()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optLong("id", 0L)
                    val st = o.optString("startTime")
                    val et = o.optString("endTime")
                    if (id <= 0L || st.isBlank() || et.isBlank()) return@mapNotNull null
                    Slot(
                        intervalId = id,
                        start = st,
                        end = et,
                        capacity = o.optString("userNum").toIntOrNull() ?: 0,
                        alias = o.optString("timeAlias")
                    )
                }
            }.fold({ Result.Ok(it) }, { Result.Fail("时段读不出来：" + (it.message ?: "格式变了")) })
        }
    }

    /** 某天已被约掉的人数：键是 `reserveIntervalId`。 */
    suspend fun bookedOf(ms: Long): Result<Map<Long, Int>> = withContext(Dispatchers.IO) {
        val day = dateOf(ms)
        when (val r = get("item/user/list", mapOf(
            "reserveId" to reserveId.toString(),
            "itemId" to itemId.toString(),
            "fidEnc" to fidEnc,
            "startTime" to day,
            "endTime" to day
        ))) {
            is Result.Fail -> r
            is Result.Ok -> runCatching {
                val list = JSONObject(r.value).getJSONObject("data").optJSONArray("reserveUserList")
                    ?: return@runCatching emptyMap<Long, Int>()
                val out = HashMap<Long, Int>()
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue
                    val id = o.optLong("reserveIntervalId", 0L)
                    if (id <= 0L) continue
                    val n = o.optInt("reserveNum", 1).coerceAtLeast(1)
                    out[id] = (out[id] ?: 0) + n
                }
                out
            }.fold({ Result.Ok(it) }, { Result.Fail("预约记录读不出来：" + (it.message ?: "格式变了")) })
        }
    }

    /**
     * 提交预约。
     *
     * `reserveUsers` 的形状是从页面自己的提交代码里抄的：每一项只需 `itemId` + `starttime` + `endtime`
     * （`yyyy-MM-dd HH:mm`）+ `today`；服务器按登录态补人名与学号，**不需要我们在客户端填身份**。
     */
    suspend fun submit(slot: Slot, dateMs: Long): Result<String> = withContext(Dispatchers.IO) {
        val ck = cookie() ?: return@withContext Result.Fail("这个账号没有可用的学习通会话，先去账号页登录一次")
        val day = dateOf(dateMs)
        val users = JSONArray().put(JSONObject().apply {
            put("itemId", itemId)
            put("starttime", day + " " + slot.start)
            put("endtime", day + " " + slot.end)
            put("today", day == dateOf(System.currentTimeMillis()))
        })
        val body = FormBody.Builder()
            .add("itemId", itemId.toString())
            .add("reserveId", reserveId.toString())
            .add("reserveUsers", users.toString())
            .add("token", "")
            .add("reserveNum", "1")
            .add("cycleType", "0")
            .add("startDate", day)
            .add("endDate", day)
            .add("fidEnc", fidEnc)
            .add("ua", "thirdParty")
            .add("backStep", "1")
            .add("wfwEngineEnc", "")
            .build()
        val req = Request.Builder()
            .url(BASE + "multiple/submit")
            .header("Cookie", ck)
            .header("Referer", REFERER)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Mobile")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(body)
            .build()
        runCatching {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                when {
                    json == null -> Result.Fail("回的不是 JSON（HTTP " + r.code + "），可能登录失效")
                    json.optBoolean("success") -> Result.Ok(json.optString("msg").ifBlank { "提交成功" })
                    else -> Result.Fail(json.optString("msg").ifBlank { "服务器没同意这次预约" })
                }
            }
        }.getOrElse { Result.Fail("连不上：(" + (it.message ?: "网络异常") + ")") }
    }
}
