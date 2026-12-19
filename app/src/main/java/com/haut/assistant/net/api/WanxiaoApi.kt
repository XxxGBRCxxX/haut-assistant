package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 完美校园的智能水电查询（宿舍电费余额 / 每日用电 / 充值记录）。
 *
 * ## 接口形态（2026-10-21 按官方开放文档逐字段核过）
 *
 * 两个能力**同一个 Servlet**，靠 query 上的 `param` / `method` 区分：
 *
 * ```
 * POST https://xqh5.17wanxiao.com/smartWaterAndElectricityService/SWAEServlet
 *      ?param=<JSON>&customercode=43&method=<方法名>[&command=JBSWaterElecService]
 * ```
 *
 * ① 查绑定房间：`{"cmd":"getbindroom","account":"学号"}`，`method=getbindroom`
 * ② 查房间详情：`{"cmd":"h5_getstuindexpage","roomverify":"…","account":"学号","timestamp":"yyyyMMddHHmmss000"}`
 *    且**方法名与 cmd 不一样**：`method=h5_getstuindexpage` 之外还要多带
 *    `command=JBSWaterElecService`
 *
 * ## 四个踩过的坑（都写进这里，免得下一版又踩）
 *
 * 1. **参数名是全小写的 `customercode`**。写成 `customerCode` 一律回 `code_ 55`（无效的参数）——
 *    看起来像「学号不存在」，其实是参数名大小写。
 * 2. **详情接口的 `cmd` 不是 `getroomstatus`**，而是 `h5_getstuindexpage`。
 * 3. 必须带 `Origin` / `Referer`（`/userwaterelecmini/index.html`）/
 *    `X-Requested-With: com.newcapec.mobile.ncp`，UA 里要有 `Wanxiao/5.8.6`。
 * 4. 回包是**套娃**：外层 `{"code_":"0","body":"<JSON 字符串>"}`，body 还要再解一次，
 *    最多三层（[roomList] / [waterDetail] 里那层循环）。
 *
 * 这个接口不需要登录态、不碰任何 Cookie，所以本类自己建 OkHttpClient，
 * **不挂教务那份 [com.haut.assistant.net.AccountCookieJar]** ——
 * 把学校会话发给校外站点是另一类问题，这里不需要。
 */
class WanxiaoApi {

    /** 一个绑定房间。[odd] / [use] 是列表页顺带给的余额与用量，可能是空串（详情接口才有完整数）。 */
    data class Room(
        val name: String,
        val verify: String,
        val odd: String,
        val use: String
    )

    /** 一间房的水电详情。[week] / [month] 是「日期 → 用量」的序对，按时间正序。 */
    data class Water(
        val room: String,
        val verify: String,
        val device: String,
        /** 剩余电量，单位度（kWh）。[odd] 这个字段名容易误读，真实单位是度。 */
        val remainKwh: Double?,
        val todayKwh: Double?,
        /** 电价，元/度。 */
        val price: String,
        /** 累计购电量，单位度。 */
        val boughtKwh: Double?,
        val week: List<Pair<String, String>>,
        val month: List<Pair<String, String>>,
        /** 电控 accode（下单 subject 用）。 */
        val accode: String = "",
        /** 电控 ecardacccode（界面核对/后续下单扩展用）。 */
        val ecardAcc: String = ""
    ) {
        /** 每度电价；服务器没给或不是数字时为 null，不猜。 */
        val pricePerKwh: Double? get() = price.trim().toDoubleOrNull()

        /** 按剩余度数 × 电价折算的剩余电费（元）。缺少任一项时为 null。 */
        val remainYuan: Double?
            get() = remainKwh?.let { k -> pricePerKwh?.let { p -> k * p } }

        /** 按累计购电量 × 电价折算的累计电费（元）。 */
        val boughtYuan: Double?
            get() = boughtKwh?.let { k -> pricePerKwh?.let { p -> k * p } }
    }

    companion object {
        const val URL = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService/SWAEServlet"

        /** 河南工业大学的 customerCode（完美校园按学校分库，写死 43）。 */
        const val HAUT_CUSTOMER_CODE = 43

        private const val UA = "Mozilla/5.0 (Linux; Android 14; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/127.0.6533.103 Mobile Safari/537.36 Wanxiao/5.8.6"

        // ────────────────────────── 纯解析（单测直接喂字符串） ──────────────────────────

        /**
         * 把套娃回包解到「能看的那一层」。
         *
         * @return 成功时 [Pair.first] 为真、[Pair.second] 是内层对象；失败时第二个为 null
         *         且 [Pair.first] 为假 —— 调用方据此说「服务器回了什么」而不是猜。
         */
        fun unwrap(payload: JSONObject): Pair<Boolean, JSONObject?> {
            val code = payload.optString("code_", payload.optString("code", ""))
            val ok = code == "0" || code == "200"
            var body: Any? = payload.opt("body")
            // 最多扒三层：真实回包是 body 里一个 JSON 字符串，解出来才是 data。
            // 「解不开」与「服务器说失败」是两件事 —— 这里只把 body 置空、**不动 ok**，
            // 让调用方能分开说「服务器拒绝了」和「数据读不出来」。
            for (i in 0 until 3) {
                if (body !is String) break
                val parsed = runCatching { JSONObject(body) }.getOrNull()
                if (parsed == null) {
                    body = null
                    break
                }
                body = parsed
            }
            val inner = body as? JSONObject
            return ok to inner
        }

        /** 回包里的给人看的那句话（没有就空串，界面照实显示）。 */
        fun message(payload: JSONObject): String =
            payload.optString("message_", payload.optString("message", "")).trim()

        /**
         * `getbindroom` 的内层 → 房间列表。
         *
         * 两种真实结构都要认：
         *  · 多间：`{"roomlist":[{ "roomfullname":"…", "roomverify":"99-5--20-24603",
         *                         "detaillist":[{"odd":"196.86","use":"10066.2"}] }, …]}`
         *  · 单间：直接把上面那个对象放在顶层（没有 roomlist 这一层）
         *
         * 认不出（既没有 roomlist、也没有 roomverify）就回空列表 —— **不猜**。
         */
        fun roomList(inner: JSONObject?): List<Room> {
            if (inner == null) return emptyList()
            val arr: JSONArray? = inner.optJSONArray("roomlist")
            val items: List<JSONObject> = when {
                arr != null -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                inner.optString("roomverify").isNotBlank() ||
                    inner.optString("roomfullname").isNotBlank() -> listOf(inner)
                else -> emptyList()
            }
            return items.mapNotNull { r ->
                val verify = r.optString("roomverify").trim()
                if (verify.isBlank()) return@mapNotNull null
                val det = r.optJSONArray("detaillist")?.optJSONObject(0)
                Room(
                    name = r.optString("roomfullname").ifBlank { verify },
                    verify = verify,
                    odd = det?.optString("odd") ?: "",
                    use = det?.optString("use") ?: ""
                )
            }
        }

        /**
         * `h5_getstuindexpage` 的内层 → 详情。
         *
         * 真实结构：
         * ```
         * {"roomfullname":"E02公寓电控-1325","roomverify":"102-19--85-1325",
         *  "modlist":[{"devicename":"DDS1351电控","odd":10,"todayuse":2,"price":"0.56",
         *              "sumbuy":10.0,"weekuselist":[{"date":"10-15","use":4.3}],
         *              "monthuselist":[{"yearmonth":"2026-09","monthuse":31.2}]}]}
         * ```
         * 只认第一个设备（modlist[0]）—— 一间房通常就一个电控；多个时界面上会明说只看第一个。
         */
        fun waterDetail(inner: JSONObject?): Water? {
            if (inner == null) return null
            val mod = inner.optJSONArray("modlist")?.optJSONObject(0)
            val wk = ArrayList<Pair<String, String>>()
            val wkArr = mod?.optJSONArray("weekuselist")
            if (wkArr != null) {
                // 只取最后 7 天：服务器给的是整月，界面上「近 7 天」那一段用不到更早的
                val from = maxOf(0, wkArr.length() - 7)
                for (i in from until wkArr.length()) {
                    val it = wkArr.optJSONObject(i) ?: continue
                    wk.add(it.optString("date") to it.optString("use"))
                }
            }
            val mo = ArrayList<Pair<String, String>>()
            val moArr = mod?.optJSONArray("monthuselist")
            if (moArr != null) {
                val from = maxOf(0, moArr.length() - 3)
                for (i in from until moArr.length()) {
                    val it = moArr.optJSONObject(i) ?: continue
                    mo.add(it.optString("yearmonth") to it.optString("monthuse"))
                }
            }
            val room = inner.optString("roomfullname").ifBlank { inner.optString("roomverify") }
            if (room.isBlank() && mod == null) return null
            return Water(
                room = room,
                verify = inner.optString("roomverify"),
                device = mod?.optString("devicename")?.ifBlank { "电控" } ?: "电控",
                remainKwh = num(mod?.opt("odd")),
                todayKwh = num(mod?.opt("todayuse")),
                price = mod?.optString("price") ?: "",
                boughtKwh = num(mod?.opt("sumbuy")),
                week = wk,
                month = mo,
                accode = mod?.opt("accode")?.toString()?.trim() ?: "",
                ecardAcc = mod?.opt("ecardacccode")?.toString()?.trim() ?: ""
            )
        }

        /** 认不出的数一律回 null —— 界面上写「服务器没给」，**不拿 0 冒充余额**。 */
        private fun num(v: Any?): Double? = when (v) {
            null -> null
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        }
    }

    // ────────────────────────── 网络 ──────────────────────────

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(com.haut.assistant.net.NetLogInterceptor("完美校园"))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            // 不自动重试：写操作重发就是提交两遍；这里虽然都是读接口，也保持与教务那边一致
            .retryOnConnectionFailure(false)
            .build()
    }

    /** 查这个学号绑定的房间。 */
    fun rooms(sid: String): NetResult<List<Room>> {
        val param = JSONObject().put("cmd", "getbindroom").put("account", sid)
        val r = call(param, "getbindroom", null)
        val inner = r.valueOrNull() ?: return r.castFailure()
        val list = roomList(inner)
        if (list.isEmpty()) {
            return NetResult.Rejected(200, "接口通了，但没认出房间号（这可能是服务器改了回包，也可能是这个学号还没在完美校园里绑房间）")
        }
        return NetResult.ok(list)
    }

    /** 查某一间房的详情。[verify] 来自 [rooms]。 */
    fun water(sid: String, verify: String): NetResult<Water> {
        val ts = SimpleDateFormat("yyyyMMddHHmmss", Locale.CHINA).format(Date()) + "000"
        val param = JSONObject()
            .put("cmd", "h5_getstuindexpage")
            .put("roomverify", verify)
            .put("account", sid)
            .put("timestamp", ts)
        val r = call(param, "h5_getstuindexpage", "JBSWaterElecService")
        val inner = r.valueOrNull() ?: return r.castFailure()
        val w = waterDetail(inner)
            ?: return NetResult.Rejected(200, "这间房的详情里没认出用电数据（服务器可能改了回包）")
        return NetResult.ok(w)
    }

    /**
     * 发一次请求。参数走 query（不是 body），body 是空的。
     *
     * 失败分三种说法（照 [NetResult] 的规矩）：
     *  · 连不上 / 超时 → `Failed`（可以重试）
     *  · HTTP 4xx/5xx   → `Rejected`（带状态码）
     *  · 回包 code 不是 0/200 → `Rejected`（带服务器原话）
     */
    private fun call(param: JSONObject, method: String, command: String?): NetResult<JSONObject> {
        val q = StringBuilder()
        q.append("param=").append(enc(param.toString()))
        q.append("&customercode=").append(HAUT_CUSTOMER_CODE)
        q.append("&method=").append(enc(method))
        if (command != null) q.append("&command=").append(enc(command))

        val req = Request.Builder()
            .url(URL + "?" + q)
            .post(ByteArray(0).toRequestBody(null))
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .header("Origin", "https://xqh5.17wanxiao.com")
            .header("X-Requested-With", "com.newcapec.mobile.ncp")
            .header("Referer", "https://xqh5.17wanxiao.com/userwaterelecmini/index.html")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .build()

        val text = try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return NetResult.Rejected(resp.code, "完美校园回了 HTTP ${resp.code}")
                }
                body
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上完美校园的服务器：" + (e.message ?: e.javaClass.simpleName), e)
        }

        val payload = runCatching { JSONObject(text) }.getOrNull()
            ?: return NetResult.Failed("完美校园回的不是 JSON（可能被网络门户拦了）")
        val (ok, inner) = unwrap(payload)
        if (!ok) {
            val code = payload.optString("code_", payload.optString("code", ""))
            val msg = message(payload).ifBlank { "服务器没写原因（只给了一个错误码 $code）" }
            return NetResult.Rejected(200, msg)
        }
        if (inner == null) return NetResult.Rejected(200, "回包里没有可用的数据（body 解不开）")
        return NetResult.ok(inner)
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
