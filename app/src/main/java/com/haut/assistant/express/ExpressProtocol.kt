package com.haut.assistant.express

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 五个快递查询平台（2026-12-08，用户要求「快递五平台合一」）。
 *
 * ## 为什么是这五家
 *
 * 参考的两个开源项目把国内能自助申请的渠道基本覆盖了：
 * `jaydenxiao2016/JEasyCheck`（快递100 / 快递鸟 / 阿里云市场，Android 侧老牌聚合）、
 * `fuzui/aggregatelogistics`（快递100 / 快递鸟 / 顺丰丰桥 / 快递网，Java 侧）。取两边的并集里
 * **只要 key 就能用、不依赖对方 SDK** 的五家：快递100、快递鸟、顺丰丰桥、阿里云市场、极速数据。
 *
 * ## 这一层只做三件纯事
 *
 * `needs`（缺哪几个凭据）→ `build`（拼请求：地址 / 头 / 表单）→ `parse`（回包 → [ExpressResult]）。
 * 真正发请求在 [ExpressClient]，所以签名、编码、字段映射**全部可以单测**，不需要联网、不需要 key。
 *
 * ## 一条硬规矩：签名不许写错顺序
 *
 * 快递100 的 `sign = MD5(param + key + customer)`、快递鸟的 `sign = Base64(MD5(data + appKey))`、
 * 顺丰的 `msgDigest = Base64(MD5(msgData + timestamp + checkword))` —— 三家都是
 * 「**原文 + 密钥**」，不是「密钥 + 原文」，也不是对编码后的串签名。写反了对方只会回「签名错误」，
 * 而这句话与「key 没配」长得一模一样，排起来能耗掉半天。
 */
enum class ExpressPlatform(
    val label: String,
    /** 申请入口（填在界面上，用户点得到） */
    val portal: String,
    /** 需要哪几个凭据，按重要性排 */
    val needs: List<String>
) {
    KD100("快递100", "https://api.kuaidi100.com/register/enterprise", listOf("key", "customer")),
    KDNIAO("快递鸟", "https://www.kdniao.com/reg", listOf("ebusinessId", "apiKey")),
    SF("顺丰丰桥", "https://open.sf-express.com/", listOf("partnerId", "checkword")),
    ALIYUN("阿里云市场", "https://market.aliyun.com/", listOf("appCode")),
    JISU("极速数据", "https://www.jisuapi.com/api/express/", listOf("appKey"));

    companion object {

        /** 界面上按这个顺序摆：先「免注册门槛最低」的两家。 */
        val order: List<ExpressPlatform> = listOf(KD100, KDNIAO, JISU, ALIYUN, SF)

        /**
         * 快递100 的签名：`MD5(param + key + customer)`，**大写**。
         *
         * `param` 是那个 JSON 串本身（未编码），这一点 1.82.0 在腾讯签名上已经踩过一次坑：
         * 参与签名的是原文，编码只用于发送。
         */
        fun kd100Sign(param: String, key: String, customer: String): String =
            md5(param + key + customer).uppercase()

        /** 快递鸟：`Base64(MD5(requestData + apiKey))`，`requestData` 为原文 JSON。 */
        fun kdniaoSign(requestData: String, apiKey: String): String =
            base64(md5Bytes(requestData + apiKey))

        /** 顺丰丰桥：`Base64(MD5(msgData + timestamp + checkword))`。 */
        fun sfSign(msgData: String, timestamp: String, checkword: String): String =
            base64(md5Bytes(msgData + timestamp + checkword))

        private fun md5(s: String): String = md5Bytes(s).joinToString("") { "%02x".format(it) }

        private fun md5Bytes(s: String): ByteArray =
            MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))

        /**
         * 标准 Base64（带 `=` 填充、不换行）。
         *
         * 这里手写而不调 `android.util.Base64`：一是它**在单元测试里是空壳**（JVM 上没有实现，
         * 一调就抛「not mocked」），签名这条最该被测的纯函数就变得测不了；二是
         * `java.util.Base64` 要 API 26，而 minSdk 是 24。二十行换「能测」，划算。
         */
        fun base64(b: ByteArray): String {
            val t = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val sb = StringBuilder((b.size + 2) / 3 * 4)
            var i = 0
            while (i < b.size) {
                val n = (b[i].toInt() and 0xFF shl 16) or
                    ((if (i + 1 < b.size) b[i + 1].toInt() and 0xFF else 0) shl 8) or
                    (if (i + 2 < b.size) b[i + 2].toInt() and 0xFF else 0)
                sb.append(t[(n shr 18) and 63])
                sb.append(t[(n shr 12) and 63])
                sb.append(if (i + 1 < b.size) t[(n shr 6) and 63] else '=')
                sb.append(if (i + 2 < b.size) t[n and 63] else '=')
                i += 3
            }
            return sb.toString()
        }

        /** 表单值编码（`URLEncoder` 会把空格变 `+`，而这几家都按 `%20` 认）。 */
        fun enc(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
}

/** 拼好的一个请求。`form` 非空走 POST 表单，否则 GET。 */
data class ExpressRequest(
    val url: String,
    val form: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap()
)

/** 平台解析失败的人话原因。 */
class ExpressParseException(message: String) : Exception(message)

/**
 * 五家的请求拼装与回包解析。
 *
 * 全部 `object` 静态函数：没有状态，单测直接喂样本 JSON 就能验。
 */
object ExpressProtocol {

    /**
     * 阿里云市场里「快递查询」这个服务的默认网关。
     *
     * 阿里云市场的每个服务商都有自己的 host，换服务商就得换这个串 —— 所以界面允许在
     * 「高级」里改（存在凭据里，字段名 `host`），这里只是缺省值。
     */
    const val ALIYUN_HOST = "kuaidi.market.alicloudapi.com"

    /** 按平台拼请求。凭据缺字段时抛 [IllegalArgumentException]（界面已经用 missing 挡过一次）。 */
    fun build(
        p: ExpressPlatform,
        number: String,
        carrier: Carrier,
        cfg: Map<String, String>
    ): ExpressRequest {
        fun need(k: String): String =
            cfg[k]?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("$k 没填")
        return when (p) {
            ExpressPlatform.KD100 -> kd100Request(number, carrier, need("key"), need("customer"))
            ExpressPlatform.KDNIAO -> kdniaoRequest(number, carrier, need("ebusinessId"), need("apiKey"))
            ExpressPlatform.SF ->
                sfRequest(number, need("partnerId"), need("checkword"), System.currentTimeMillis().toString())
            ExpressPlatform.ALIYUN ->
                aliyunRequest(number, carrier, cfg["host"]?.ifBlank { null } ?: ALIYUN_HOST, need("appCode"))
            ExpressPlatform.JISU -> jisuRequest(number, carrier, need("appKey"))
        }
    }

    /** 按平台解析回包。 */
    fun parse(p: ExpressPlatform, body: String, number: String, carrier: Carrier): ExpressResult =
        when (p) {
            ExpressPlatform.KD100 -> parseKd100(body, number, carrier)
            ExpressPlatform.KDNIAO -> parseKdniao(body, number, carrier)
            ExpressPlatform.SF -> parseSf(body, number)
            ExpressPlatform.ALIYUN -> parseAliyun(body, number, carrier)
            ExpressPlatform.JISU -> parseJisu(body, number, carrier)
        }

    // ---------------- 快递100 ----------------

    fun kd100Request(number: String, carrier: Carrier, key: String, customer: String): ExpressRequest {
        val param = JSONObject()
            .put("com", carrier.kd100)
            .put("num", number)
            .put("phone", "")
            .put("resultv2", "4")
            .toString()
        return ExpressRequest(
            url = "https://poll.kuaidi100.com/poll/query.do",
            form = mapOf(
                "customer" to customer,
                "sign" to ExpressPlatform.kd100Sign(param, key, customer),
                "param" to param
            )
        )
    }

    /**
     * 快递100 回包。
     *
     * 成功：`{"message":"ok","state":"3","data":[{"time":"…","context":"…"}]}`
     * 失败：`{"result":false,"returnCode":"…","message":"…"}` —— 失败时**没有 data**，
     * 所以先看 `result`，再看 `data` 是不是空数组（单号刚下单时就是空数组，那不是错误）。
     */
    fun parseKd100(body: String, number: String, carrier: Carrier): ExpressResult {
        val o = JSONObject(body)
        if (o.optBoolean("result", true).not()) {
            throw ExpressParseException(kd100Reason(o.optString("returnCode"), o.optString("message")))
        }
        val arr = o.optJSONArray("data") ?: JSONArray()
        val tracks = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            tracks += Track(it.optString("ftime").ifBlank { it.optString("time") }, it.optString("context"))
        }
        return ExpressResult(
            carrier = carrier,
            number = number,
            stage = Stage.ofKd100(o.optString("state")),
            tracks = ExpressResult.order(tracks),
            platform = ExpressPlatform.KD100.label
        )
    }

    /** 快递100 的错误码 → 人话。认不出的原样带出去（绝不吞掉）。 */
    fun kd100Reason(code: String, raw: String): String = when (code) {
        "400" -> "单号或快递公司不对（${raw.ifBlank { "无说明" }}）"
        "408" -> "快递100 说这个单号查不到，可能还没揽收"
        "500" -> "快递100 服务器出错了，过一会儿再试"
        "501" -> "快递100 说 key 或 customer 不对"
        "503" -> "快递100 今日查询次数用完了"
        "601" -> "快递100 说这个单号被锁了（查得太频繁）"
        else -> "快递100 拒绝了这次查询（${code.ifBlank { "?" }}：${raw.ifBlank { "无说明" }}）"
    }

    // ---------------- 快递鸟 ----------------

    fun kdniaoRequest(number: String, carrier: Carrier, ebusinessId: String, apiKey: String): ExpressRequest {
        val data = JSONObject()
            .put("OrderCode", "")
            .put("ShipperCode", carrier.kdniao)
            .put("LogisticCode", number)
            .toString()
        return ExpressRequest(
            url = "https://api.kdniao.com/Ebusiness/EbusinessOrderHandle.aspx",
            form = mapOf(
                "RequestData" to data,
                "EBusinessID" to ebusinessId,
                "RequestType" to "8001",
                "DataSign" to ExpressPlatform.kdniaoSign(data, apiKey),
                "DataType" to "2"
            ),
            headers = mapOf("Content-Type" to "application/x-www-form-urlencoded;charset=utf-8")
        )
    }

    /**
     * 快递鸟回包：`{"Success":true,"State":"3","Traces":[{"AcceptTime","AcceptStation"}]}`。
     *
     * `Success=false` 时 `Reason` 里是原因；**`State=0` 且没有轨迹**是「还没揽收」，不是错误。
     */
    fun parseKdniao(body: String, number: String, carrier: Carrier): ExpressResult {
        val o = JSONObject(body)
        if (o.optBoolean("Success", false).not()) {
            throw ExpressParseException(
                o.optString("Reason").ifBlank { "快递鸟拒绝了这次查询（没有给原因）" }
            )
        }
        val arr = o.optJSONArray("Traces") ?: JSONArray()
        val tracks = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            tracks += Track(it.optString("AcceptTime"), it.optString("AcceptStation"))
        }
        return ExpressResult(
            carrier = carrier,
            number = number,
            stage = Stage.ofKdniao(o.optString("State")),
            tracks = ExpressResult.order(tracks),
            platform = ExpressPlatform.KDNIAO.label
        )
    }

    // ---------------- 顺丰丰桥 ----------------

    /**
     * 顺丰丰桥 `EXP_RECE_SEARCH_ROUTES`。
     *
     * `msgData` 里 `trackingType` 传 `1`（按运单号查），`methodType` 传 `1`（返回全部轨迹）。
     */
    fun sfRequest(number: String, partnerId: String, checkword: String, stamp: String): ExpressRequest {
        val msgData = JSONObject()
            .put("language", "zh-CN")
            .put("trackingType", "1")
            .put("trackingNumber", JSONArray().put(number))
            .put("methodType", "1")
            .toString()
        return ExpressRequest(
            url = "https://bspgw.sf-express.com/std/service",
            form = mapOf(
                "partnerID" to partnerId,
                "requestID" to stamp,
                "serviceCode" to "EXP_RECE_SEARCH_ROUTES",
                "timestamp" to stamp,
                "msgDigest" to ExpressPlatform.sfSign(msgData, stamp, checkword),
                "msgData" to msgData
            )
        )
    }

    /**
     * 顺丰回包：`{"apiResultCode":"A1000","msgData":"<json 字符串>"}`，
     * `msgData` 解开后是 `{"routeResps":[{"routes":[{"acceptTime","remark"}]}]}`。
     *
     * 这里要**两次解析**（外层字符串里套 JSON）—— 顺丰一直这么干，第一次遇到很容易当成空结果。
     */
    fun parseSf(body: String, number: String): ExpressResult {
        val outer = JSONObject(body)
        val code = outer.optString("apiResultCode")
        if (code.isNotEmpty() && code != "A1000") {
            throw ExpressParseException(
                outer.optString("apiErrorMsg").ifBlank { "顺丰拒绝了这次查询（$code）" }
            )
        }
        val innerText = outer.optString("msgData")
        if (innerText.isBlank()) throw ExpressParseException("顺丰回了个空结果（msgData 为空）")
        val inner = JSONObject(innerText)
        val resps = inner.optJSONArray("routeResps") ?: JSONArray()
        val tracks = ArrayList<Track>()
        for (i in 0 until resps.length()) {
            val routes = resps.optJSONObject(i)?.optJSONArray("routes") ?: continue
            for (j in 0 until routes.length()) {
                val r = routes.optJSONObject(j) ?: continue
                tracks += Track(r.optString("acceptTime"), r.optString("remark"))
            }
        }
        val ordered = ExpressResult.order(tracks)
        val stage = ordered.firstOrNull()?.let { Stage.ofText(it.text) } ?: Stage.IN_TRANSIT
        return ExpressResult(Carrier.SF, number, stage, ordered, ExpressPlatform.SF.label)
    }

    // ---------------- 阿里云市场 ----------------

    /** 阿里云市场通用形态：`GET …?no=单号&type=编码`，身份走 `Authorization: APPCODE xxx`。 */
    fun aliyunRequest(number: String, carrier: Carrier, host: String, appCode: String): ExpressRequest =
        ExpressRequest(
            url = "https://$host/express/query?no=${ExpressPlatform.enc(number)}&type=${carrier.kd100}",
            headers = mapOf("Authorization" to "APPCODE $appCode")
        )

    /**
     * 阿里云市场没有统一回包（每个服务商自己定），这里只认最常见的两种：
     * `{"status":"0","data":[{"time","desc"}]}` 与 `{"result":{"list":[{"time","context"}]}}`。
     * 两样都不是就抛 [ExpressParseException]，并带上原始片段让用户/我们看得见。
     */
    fun parseAliyun(body: String, number: String, carrier: Carrier): ExpressResult {
        val o = JSONObject(body)
        val arr = o.optJSONArray("data")
            ?: o.optJSONObject("result")?.optJSONArray("list")
            ?: throw ExpressParseException("阿里云这个服务商的回包不认识：${body.take(120)}")
        val tracks = ArrayList<Track>()
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            tracks += Track(
                it.optString("time").ifBlank { it.optString("ftime") },
                it.optString("desc").ifBlank { it.optString("context") }
            )
        }
        val ordered = ExpressResult.order(tracks)
        return ExpressResult(
            carrier, number,
            ordered.firstOrNull()?.let { Stage.ofText(it.text) } ?: Stage.IN_TRANSIT,
            ordered, ExpressPlatform.ALIYUN.label
        )
    }

    // ---------------- 极速数据 ----------------

    fun jisuRequest(number: String, carrier: Carrier, appKey: String): ExpressRequest =
        ExpressRequest(
            url = "https://api.jisuapi.com/express/query?appkey=${ExpressPlatform.enc(appKey)}" +
                "&type=${carrier.kd100}&number=${ExpressPlatform.enc(number)}"
        )

    /** `{"status":"0","result":{"list":[{"time","status"}]}}`；`status` 不是 0 时 `msg` 是原因。 */
    fun parseJisu(body: String, number: String, carrier: Carrier): ExpressResult {
        val o = JSONObject(body)
        if (o.optString("status") != "0") {
            throw ExpressParseException(o.optString("msg").ifBlank { "极速数据拒绝了这次查询" })
        }
        val arr = o.optJSONObject("result")?.optJSONArray("list") ?: JSONArray()
        val tracks = ArrayList<Track>()
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            tracks += Track(it.optString("time"), it.optString("status"))
        }
        val ordered = ExpressResult.order(tracks)
        return ExpressResult(
            carrier, number,
            ordered.firstOrNull()?.let { Stage.ofText(it.text) } ?: Stage.IN_TRANSIT,
            ordered, ExpressPlatform.JISU.label
        )
    }
}
