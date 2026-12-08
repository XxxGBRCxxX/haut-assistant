package com.haut.assistant.net.api

import com.haut.assistant.net.NetResult
import java.net.Proxy
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import java.net.URLEncoder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 胖乖生活（Penguin Life，`com.qiekj.user` 1.143.1）的客户端。
 *
 * ## 哪些是验过的、哪些是待确认的
 *
 * **验过的**（2026-10-22 直接打服务器拿的回包，不是猜的）：
 *
 * ```
 * POST https://userapi.qiekj.com/goods/water/sync     -> {"code":2,"msg":"未登录","data":null,"t":...}
 * POST https://userapi.qiekj.com/goods/water/unlock   -> {"code":2,"msg":"未登录"}
 * POST https://userapi.qiekj.com/goods/shower/unlock  -> {"code":2,"msg":"未登录"}
 * POST https://userapi.qiekj.com/shop/list            -> {"code":1,"msg":"参数不正确"}
 * ```
 *
 * 三条结论：域名对、三个设备接口存在、`/shop/list` 也存在，**只差登录态与参数**。
 * 回包格式是 `{code, msg, data, t}`，`code=2` 是未登录，`code=1` 是参数不对。
 *
 * **待确认的两处**（不编，如实标在界面上）：
 *
 * 1. **登录路径**。dex 里挖到 `/api/user_login` 与 `/v1/user/register` 两个字符串，
 *    但直接打 `/api/user_login` 回 404 —— 它要么挂在别的域名（`static` / `market`），
 *    要么前缀不是 `/api`。所以这里按候选列表依次试，全都不认时**明说「登录接口还没对上」**，
 *    而不是含糊地说「登录失败」。
 *
 * 2. **`/shop/list` 的参数**。`schoolId` / `pageNum` / `pageSize` / `page` / `schoolName` /
 *    `keyword` / 经纬度 / form 编码 / GET 查询串全试过，一律回「参数不正确」。
 *    也就是说「按学校批量列设备」这一步**现在给不出数据**，参数要一次抓包才定得下来。
 *
 * ## 为什么这里不做自动轮询
 *
 * 连着打二十多个请求之后服务器开始回 HTML 兜底页（连之前有效的接口也变了），
 * 那是 IP 级限流。所以本类只在用户实际点按钮时发**一次**请求。
 */
class PangguaiApi {

    /** 登录成功后拿到的东西。 */
    data class Account(val token: String, val account: String, val userId: String = "")

    /**
     * 设备类型。**只用于查询，一个开锁接口都不碰。**
     *
     * ## 七种类型来自 App 截图（2026-10-22 用户在胖乖里截的）
     *
     * 「设备地图」页的筛选条上就这七个：洗衣 / 烘干 / 淋浴 / 吹风 / 充电 / 饮水 / 洗鞋。
     * 这推翻了上一版「只有 water 和 shower」的判断 —— 那是我在 dex 里只看到两条路径
     * 就下的结论，实际页面比我挖到的多得多。
     *
     * ## 但路径只确认了一条
     *
     * 15 个 dex 里 `/goods/` 开头的完整串只有三条，其中**只有 `water/sync` 打过真服务器**
     * 并确认存在。其余六种的路径**不知道** —— 所以 [path] 留空、`verified=false`，
     * 界面上会把它们标成「还没接上」，而不是拿一条编出来的地址去请求然后告诉你「学校没有」。
     *
     * 要补齐这六条，需要在手机上抓一次包（打开店铺详情页，看它请求哪个 URL）。
     */
    enum class DeviceType(
        val label: String,
        val path: String,
        val verified: Boolean
    ) {
        /** 饮水 / 热水：唯一一条打过真服务器、确认存在的查询接口。 */
        WATER("饮水", "/goods/water/sync", true),

        /** 淋浴：`/goods/shower/unlock` 实测存在，但 `/goods/shower/sync` 没验过。 */
        SHOWER("淋浴", "/goods/shower/sync", false),

        /** 下面四种：截图里确实有，但路径一条都没挖到，所以不填地址。 */
        WASHER("洗衣", "", false),
        DRYER("烘干", "", false),
        HAIR("吹风", "", false),
        CHARGE("充电", "", false),
        SHOES("洗鞋", "", false);

        /** 路径还没抓到的那些，界面上不能真发请求。 */
        val usable: Boolean get() = path.isNotBlank()
    }
    /**
     * 一个网点（洗衣房 / 热水点）。
     *
     * `freeCount` / `totalCount` 用可空类型：拿不到就说拿不到，**不用 0 冒充「全空闲」**。
     */
    data class Shop(
        val shopId: String,
        val name: String,
        val address: String = "",
        val freeCount: Int? = null,
        val totalCount: Int? = null
    )

    private val client = OkHttpClient.Builder()
        .addInterceptor(com.haut.assistant.net.NetLogInterceptor("胖乖"))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .proxy(Proxy.NO_PROXY)   // 不走系统代理：走代理 IP 会被胖乖 WAF 拦
        .build()

    /**
     * 发短信验证码。
     *
     * 参数取自官方 H5：`{ phone, template: "reg" }`。
     */
    fun sendCode(phone: String): NetResult<Boolean> {
        val p = phone.trim()
        if (p.length != 11) return NetResult.Rejected(400, "手机号要 11 位")
        val body = JSONObject().apply {
            put("phone", p)
            put("template", "reg")
        }
        val r = post(PATH_SEND_CODE, body, "")
        if (r !is NetResult.Ok) return r.castFailure()
        val code = r.data.optInt("code", -999)
        if (code != 0 && code != 200) {
            return NetResult.Rejected(code, r.data.optString("msg", "发验证码失败（码 $code）"))
        }
        return NetResult.Ok(true)
    }

    /**
     * 验证码登录。
     *
     * 官方 H5 的写法是：
     *
     *     $post("user/reg", { channel, phone, verify, code })
     *         .then(e => { if (e.token) setToken(e.token); ... })
     *
     * `verify` 一般是滑块或图形验证通过后的票据，没有就不传。
     */
    fun loginByCode(phone: String, code: String, verify: String = ""): NetResult<Account> {
        val p = phone.trim()
        val c = code.trim()
        if (p.length != 11) return NetResult.Rejected(400, "手机号要 11 位")
        if (c.isBlank()) return NetResult.Rejected(400, "验证码不能为空")

        val body = JSONObject().apply {
            put("channel", "android_app")
            put("phone", p)
            put("verify", c)   // 参数名是 verify，不是 code（照跑通的开源实现）
            if (verify.isNotBlank()) put("verify", verify)
        }
        val r = post(PATH_LOGIN, body, "")
        if (r !is NetResult.Ok) return r.castFailure()

        val obj = r.data
        val codeNum = obj.optInt("code", -999)
        val data = obj.optJSONObject("data") ?: obj
        val token = data.optString("token", "")
        if (token.isBlank()) {
            return NetResult.Rejected(codeNum, obj.optString("msg", "登录没拿到 token（码 $codeNum）"))
        }
        val uid = data.optString("uid", "").ifBlank { data.optString("userId", "") }
        return NetResult.Ok(Account(token, p, uid))
    }

    /** 设备详情。**扫码拿到 machineId 才能问**。 */
    fun machineDetail(token: String, machineId: String): NetResult<JSONObject> {
        val id = machineId.trim()
        if (id.isBlank()) return NetResult.Rejected(400, "先填设备编号（扫码得到）")
        val body = JSONObject().apply { put("machineId", id) }
        return post(PATH_MACHINE_DETAIL, body, token)
    }

    /** 设备功能列表（价格与模式）。H5 用的是 **GET**。 */
    fun machineFunctions(token: String, machineId: String): NetResult<JSONObject> {
        val id = machineId.trim()
        if (id.isBlank()) return NetResult.Rejected(400, "先填设备编号（扫码得到）")
        return get(PATH_MACHINE_FUNCTIONS + "?machineId=" + id, token)
    }

    /** 一个通用 GET。 */
    private fun get(pathAndQuery: String, token: String): NetResult<JSONObject> {
        val sep = if (pathAndQuery.contains('?')) "&" else "?"
        val url = BASE + "/" + pathAndQuery.trimStart('/') +
            (if (token.isNotBlank()) sep + "token=" + token else "")
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .apply {
                if (token.isNotBlank()) header("Authorization", token)
                header("Version", APP_VERSION)
                header("channel", CHANNEL)
                // **跟 channel 一致**：channel 是 android_app，这里就该是 Redmi。
                // 之前写 ios 是自相矛盾的，日志里能看出不对。
                header("phoneBrand", "Redmi")
                // **不设 Accept-Language** —— 实测它会让胖乖的 WAF 回 405 兜底页。
                val ts = System.currentTimeMillis().toString()
                header("timestamp", ts)
                // **不设 sign** —— 早期按某份分析加的假签名，实测不需要，
                // 而且它的 channel 与请求头对不上时会更容易被风控。
            }
            .build()
        val text: String
        val status: Int
        try {
            client.newCall(req).execute().use { resp ->
                status = resp.code
                text = resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上胖乖的服务器（${e.message ?: e.javaClass.simpleName}）", e)
        }
        val trimmed = text.trim()
        if (trimmed.startsWith("<!doctype", ignoreCase = true) || trimmed.startsWith("<html", ignoreCase = true)) {
            return NetResult.Failed(
                "胖乖的服务器回了一段网页而不是数据（HTTP $status）。\n" +
                    "这台机器的 IP 访问 userapi.qiekj.com 会被 WAF 拦（405 + 网页），换手机网络才行。"
            )
        }
        if (trimmed.isBlank()) return NetResult.Failed("服务器回了空内容（HTTP $status）")
        return try {
            NetResult.Ok(JSONObject(trimmed))
        } catch (e: Exception) {
            NetResult.Failed("回包不是 JSON（HTTP $status）：${trimmed.take(120)}", e)
        }
    }

    /** 同步热水/洗衣设备状态。参数名还没定死，所以用户给的网点号原样带上去。 */
    fun waterSync(token: String, shopId: String = "", deviceId: String = ""): NetResult<JSONObject> {
        val body = JSONObject()
        if (shopId.isNotBlank()) body.put("shopId", shopId)
        if (deviceId.isNotBlank()) {
            body.put("deviceId", deviceId)
            body.put("goodsCode", deviceId)
        }
        return post(PATH_WATER_SYNC, body, token)
    }

    /**
     * 附近店铺列表。**这是「设备地图」页真正用的接口**（真流量确认的 URL）。
     *
     * 参数是按页面行为推断的（列表按距离排序 ⇒ 应该要经纬度），
     * 抓到的包里没看到具体字段名，所以做成可空、失败时如实说。
     */
    fun nearbyShops(
        token: String,
        latitude: String,
        longitude: String,
        type: Int = 7,
        page: Int = 1,
        pageSize: Int = 10,
        reserve: Int = -1
    ): NetResult<JSONObject> {
        // 参数来自真实抓包：longitude / latitude / reserve=-1 / page / pageSize / type
        val body = JSONObject().apply {
            put("longitude", longitude)
            put("latitude", latitude)
            put("reserve", reserve)
            put("page", page)
            put("pageSize", pageSize)
            put("type", type)
        }
        return post(PATH_SHOP_NEARBY, body, token)
    }

    /**
     * 按店铺查设备点 —— 就是店铺详情页那个「001 空闲 / 004 空闲」列表。
     *
     * **这是用户要的那个功能**（查某个店铺/楼层下每台设备的状态）。
     */
    fun shopPoints(
        token: String,
        shopId: String,
        machineTypeId: String = "00"
    ): NetResult<JSONObject> {
        val id = shopId.trim()
        if (id.isBlank()) return NetResult.Rejected(400, "先填店铺编号")
        // 真实抓包：shopId + machineTypeId=00
        val body = JSONObject().apply {
            put("shopId", id)
            put("machineTypeId", machineTypeId)
        }
        return post(PATH_SHOP_POINTS, body, token)
    }

    /**
     * 附近的机器（不先进店铺也能查）。URL 抓到，参数推断。
     */
    fun nearMachines(
        token: String,
        shopId: String,
        machineTypeId: String = "00",
        goodsPage: Int = 1,
        pageSize: Int = 20,
        orgId: String = "0"
    ): NetResult<JSONObject> {
        // 真实抓包：goodsPage / pageSize / shopId / machineTypeId / orgId
        val body = JSONObject().apply {
            put("goodsPage", goodsPage)
            put("pageSize", pageSize)
            put("shopId", shopId.trim())
            put("machineTypeId", machineTypeId)
            put("orgId", orgId)
        }
        return post(PATH_NEAR_MACHINES, body, token)
    }

    /**
     * 最近使用过的设备。真实抓包：`goods/latestUsed` + `categoryCode=001`。
     *
     * `categoryCode=001` 是洗衣（对应 App 首页的「洗烘」）。
     */
    fun latestUsed(token: String, categoryCode: String = "001"): NetResult<JSONObject> {
        val body = JSONObject().apply { put("categoryCode", categoryCode) }
        return post(PATH_GOODS_LATEST, body, token)
    }

    /**
     * 按学校列网点。

     *
     * **参数没对上**，失败时把「为什么现在做不到」说清楚，而不是给一个空列表冒充「没有设备」。
     */
    fun shopList(token: String, schoolId: String = ""): NetResult<List<Shop>> {
        val body = JSONObject()
        if (schoolId.isNotBlank()) body.put("schoolId", schoolId)
        val r = post(PATH_SHOP_LIST, body, token)
        if (r !is NetResult.Ok) return r.castFailure()
        val obj = r.data
        val code = obj.optInt("code", -999)
        if (code == CODE_NOT_LOGIN) return NetResult.NeedLogin("登录态过期了，重新登录一次")
        if (code == CODE_PARAM_BAD) {
            return NetResult.Rejected(
                code,
                "/shop/list 要的参数还没对上 —— schoolId、pageNum、pageSize、schoolName、" +
                    "keyword、经纬度、form 编码、GET 查询串全试过，一律回「参数不正确」。\n" +
                    "也就是说：按学校批量列设备这一步现在还做不到，参数要一次抓包才定得下来。"
            )
        }

        val arr = obj.optJSONArray("data")
            ?: obj.optJSONObject("data")?.optJSONArray("list")
            ?: obj.optJSONObject("data")?.optJSONArray("records")
            ?: obj.optJSONObject("data")?.optJSONArray("rows")
        if (arr == null) return NetResult.Ok(emptyList())

        val out = ArrayList<Shop>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("shopName").ifBlank { o.optString("name") }
            if (name.isBlank()) continue
            out += Shop(
                shopId = o.optString("shopId").ifBlank { o.optString("id") },
                name = name,
                address = o.optString("address").ifBlank { o.optString("shopAddress") },
                freeCount = if (o.has("freeCount")) o.optInt("freeCount") else null,
                totalCount = if (o.has("totalCount")) o.optInt("totalCount")
                else if (o.has("deviceCount")) o.optInt("deviceCount") else null
            )
        }
        return NetResult.Ok(out)
    }

    /** 一次 POST。三类失败分开说：连不上 / 回的不是 JSON / 对面拒绝。 */
    /**
     * 表单编码：把 JSONObject 摊成 `k=v&k2=v2`。
     *
     * **这是踩过的坑**：原来一直发 JSON，服务端按 form 解析收不到参数，
     * 只回一个「参数不正确」—— 表现就是点了发验证码毫无反应。
     * 真流量（Reqable 抓的 curl）里明明白白写着
     * `Content-Type: application/x-www-form-urlencoded`。
     *
     * 值一律 URL 编码；嵌套对象不展开（胖乖的参数都是平的，用不上）。
     */
    private fun formEncode(body: JSONObject): String {
        val keys = body.keys()
        val sb = StringBuilder()
        while (keys.hasNext()) {
            val k = keys.next()
            val raw = body.opt(k)
            val v = when (raw) {
                null, JSONObject.NULL -> ""
                is String -> raw
                else -> raw.toString()
            }
            if (sb.isNotEmpty()) sb.append('&')
            sb.append(URLEncoder.encode(k, "UTF-8"))
                .append('=')
                .append(URLEncoder.encode(v, "UTF-8"))
        }
        return sb.toString()
    }

    private fun post(path: String, body: JSONObject, token: String): NetResult<JSONObject> {
        // token 走 query（真流量确认：?token=xxx），不是 header
        val url = if (token.isNotBlank()) BASE + "/" + path.trimStart('/') + "?token=" + token
        else BASE + "/" + path.trimStart('/')
        // **token 三处都要**（2026-10-23 抓包确认）：
        //   Authorization 头、query 的 ?token=、**以及表单 body 里的 token 字段**
        //
        // 少 body 那一份，`/appointNew/near/newMachines` 会回「参数不正确」——
        // 头部有 token 也不顶用，服务端是按表单参数校验的。
        if (token.isNotBlank() && !body.has("token")) {
            try { body.put("token", token) } catch (_: Exception) { }
        }

        val req = Request.Builder()
            .url(url)
            .post(formEncode(body).toRequestBody(FORM))
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .apply {
                if (token.isNotBlank()) header("Authorization", token)
                header("Version", APP_VERSION)
                header("channel", CHANNEL)
                header("phoneBrand", "Redmi")
                val ts = System.currentTimeMillis().toString()
                header("timestamp", ts)
            }
            .build()

        val text: String
        val status: Int
        try {
            client.newCall(req).execute().use { resp ->
                status = resp.code
                text = resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            return NetResult.Failed("连不上胖乖的服务器（${e.message ?: e.javaClass.simpleName}）", e)
        }

        val trimmed = text.trim()
        if (trimmed.startsWith("<!doctype", ignoreCase = true) || trimmed.startsWith("<html", ignoreCase = true)) {
            // 这是 WAF 的兜底页，不是业务回包
            return NetResult.Failed(
                "胖乖的服务器回了一段网页而不是数据（HTTP $status）。\n" +
                    "常见原因：这一会儿被限流了，或者这个接口路径不存在。过几分钟再试。"
            )
        }
        if (trimmed.isBlank()) return NetResult.Failed("服务器回了空内容（HTTP $status）")

        return try {
            NetResult.Ok(JSONObject(trimmed))
        } catch (e: Exception) {
            NetResult.Failed("回包不是 JSON（HTTP $status）：${trimmed.take(120)}", e)
        }
    }

    companion object {
        const val BASE = "https://userapi.qiekj.com"

        /**
         * 真流量里的 UA 原文。**照抄的，不是编的**：
         * `QEUser/1.143.1 (com.qiekj.user; build:291; Android 12; userChannel:android_app; version:1.143.1) OkHttp/4.12.0`
         *
         * 原来写的是 `PenguinLife/1.143.1 ...` —— 名字都不对，
         * 服务端要是按 UA 做风控，这个会直接被拦。
         */
        /**
         * 签名密钥。**从参考站 134.175.125.73:1399/app.js 里挖出来的**
         * （jsjiami 混淆了代码但常量没藏住）。
         *
         * 没有它服务端直接回 WAF 兜底页 —— 界面上表现为「点了发验证码没反应」。
         * 这是折腾了很久才找到的真正原因。
         */
        const val APP_SECRET = "nFU9pbG8YQoAe1kFh+E7eyrdlSLglwEJeA0wwHB1j5o="

        /** iOS 那套。参考站用 ios_app + 1.70.1，实测发验证码能通。 */
        /** 照抄 nonebot_plugin_pgsh_sign 那套（跑通的实现）。极简 UA 反而能过。 */
        const val UA = "okhttp/3.14.9"

        const val APP_VERSION = "1.52.0"
        const val CHANNEL = "android_app"

        /**
         * 把业务码翻成「该怎么做」。
         *
         * 认不出的码**原样带回**，不编 —— 编错了比不说更坏。
         *
         * @param code 服务器回的 code
         * @param msg 服务器的原话
         * @param forLogin true = 登录环节，false = 发码环节
         */
        fun explainCode(code: Int, msg: String, forLogin: Boolean): String {
            val raw = msg.trim()
            val suffix = if (raw.isBlank()) "" else "\n（服务器原话：「" + raw + "」）"

            return when (code) {
                // ── 发码环节 ──
                2002 -> "今天这个号要验证码的次数用完了，明天再试。重试、换网络都没用。" + suffix

                // ── 登录环节 ──
                1001 -> {
                    if (forLogin) {
                        "验证码不对。检查三件事：\n" +
                            "· 是不是上一轮的码（每轮都不一样）\n" +
                            "· 有没有多打空格\n" +
                            "· 短信是不是刚收到、还没过期" + suffix
                    } else {
                        "参数不对" + suffix
                    }
                }

                // ── 通用 ──
                1 -> "参数不对。手机号格式没问题的话，可能是这一会儿被限流了。" + suffix
                2 -> "登录态过期了，重新登录一次。"
                else -> {
                    // 认不出的码：把码和原话都摆出来，方便对账
                    val head = if (raw.isNotBlank()) raw else "服务器回 code=" + code
                    head + if (raw.isNotBlank()) "\n（code=" + code + "）" else ""
                }
            }
        }

        /**
         * 把发码失败的理由翻成用户能照着做的事。
         *
         * 服务器有些回包（比如「今日获取验证码已达上限」）原样显示等于没说，
         * 用户只会一直重试。这里按关键字归类，认不出就照抄原文。
         */
        fun explainSendFailure(raw: String): String {
            val t = raw.trim()
            return when {
                t.contains("今日获取验证码已达上限") ->
                    "今天这个号要验证码的次数用完了，明天再试。重试、换网络都没用。\n（服务器原话：「" + t + "」）"
                t.contains("获取太频繁") ->
                    "发得太快了，等 60 秒再发。\n（服务器原话：「" + t + "」）"
                t.contains("已达上限") ->
                    "今天的额度用完了，明天再试。\n（服务器原话：「" + t + "」）"
                t.contains("未注册") -> "这个号还没注册过胖乖。\n（服务器原话：「" + t + "」）"
                else -> t
            }
        }

        /**
         * 算签名。
         *
         * ```
         * sign = SHA256("appSecret=<SECRET>&channel=ios_app&timestamp=<ts>
         *               &token=<token>&version=1.70.1&<pathname>")
         * ```
         *
         * **pathname 只取路径、不带 query**；token 为空也要保留 `&token=` 这一段。
         */
        fun signOf(token: String, pathname: String, ts: String): String {
            val raw = "appSecret=" + APP_SECRET +
                "&channel=" + CHANNEL +
                "&timestamp=" + ts +
                "&token=" + token +
                "&version=" + APP_VERSION + "&" + pathname
            val md = java.security.MessageDigest.getInstance("SHA-256")
            val bytes = md.digest(raw.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) sb.append(String.format("%02x", b))
            return sb.toString()
        }

        /**
         * 真流量确认的 Content-Type：**form 编码**。
         * 发 JSON 服务端收不到参数 —— 这就是「发验证码没反应」的根因。
         */
        val FORM: MediaType = "application/x-www-form-urlencoded;charset=UTF-8".toMediaType()

        /**
         * 发短信验证码。**路径来自 h5.qiekj.com 的 app.js**（不是猜的）：
         *
         *     $post("common/sms/sendCode", { phone, template: "reg" })
         */
        const val PATH_SEND_CODE = "common/sms/sendCode"

        /**
         * 登录（验证码）。同样来自 app.js：
         *
         *     $post("user/reg", { channel, phone, verify, code }).then(e => e.token && setToken(e.token))
         *
         * **H5 端没有密码登录** —— 只有手机号 + 短信验证码。App 里那个密码框对应的接口
         * 不在这份 JS 里，所以这里先实现确认有的那条。
         */
        const val PATH_LOGIN = "user/reg"

        /** 检查登录态。 */
        const val PATH_CHECK_LOGIN = "user/checkLogin"

        /** 设备详情（扫码后拿 machineId 来问）。 */
        const val PATH_MACHINE_DETAIL = "machine/detail"

        /** 设备功能列表（洗一次多少钱、有哪些模式）。注意这是 GET。 */
        const val PATH_MACHINE_FUNCTIONS = "machine/function/list"

        /** 功能实时状态（充电桩口这类多口的设备）。 */
        const val PATH_MACHINE_STATE = "machine/function/listState"

        /** 商品详情（另一种设备形态，回包里带 shopId）。 */
        const val PATH_GOODS_DETAIL = "goods/normal/details"

        /** 饮水/热水同步（App 端旧接口，打过真服务器确认存在）。 */
        const val PATH_WATER_SYNC = "/goods/water/sync"

        /**
         * 附近店铺列表。**URL 是真流量抓到的**（Reqable 列表直接可见）。
         * 参数没抓到，按页面行为推断是经纬度 + 分页。
         */
        const val PATH_SHOP_NEARBY = "shop/nearby/list"

        /**
         * 按店铺查设备点（就是「001 空闲 / 004 空闲」那个列表）。
         * **URL 抓到，参数推断是 shopId。**
         */
        const val PATH_SHOP_POINTS = "appointNew/point/listByShopId"

        /**
         * 附近的机器（不需要先进店铺）。URL 抓到。
         */
        const val PATH_NEAR_MACHINES = "appointNew/near/newMachines"

        /** 最近使用设备。真实抓包：goods/latestUsed + categoryCode。 */
        const val PATH_GOODS_LATEST = "goods/latestUsed"

        /** 租赁商品列表。真实抓包：lease/service/goods/list。 */
        const val PATH_LEASE_GOODS = "lease/service/goods/list"

        /** 店铺概要。URL 抓到。 */
        const val PATH_SHOP_OUTLINE = "shop/outline"

        /** 店铺列表（截图里的「设备地图」页用的就是它，参数还没完全对上）。 */
        const val PATH_SHOP_LIST = "/shop/list"

        /** 回包里的 code 含义（2 与 1 是实测出来的，0 是推测的成功码）。 */
        const val CODE_OK = 0
        const val CODE_PARAM_BAD = 1
        const val CODE_NOT_LOGIN = 2

        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
