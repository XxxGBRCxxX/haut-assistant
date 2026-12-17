package com.haut.assistant.express

/**
 * 快递查询的纯逻辑：公司识别、查询结果解析、状态文案。
 *
 * 这里不碰 Android 与网络，单测直接喂快递 100 的原始回包。
 */
data class ExpressTrace(val time: String, val detail: String)

data class ExpressShipment(
    val number: String,
    val com: String,
    val comName: String,
    val state: Int,
    val traces: List<ExpressTrace>,
    val signature: String
) {
    val stateText: String get() = ExpressCore.stateText(state)
    val latest: ExpressTrace? get() = traces.firstOrNull()
}

data class ExpressCompany(val code: String, val name: String)

object ExpressCore {
    /** 常见公司。自动识别按这里的顺序试，前缀命中会把对应公司排到最前。 */
    val COMPANIES = listOf(
        ExpressCompany("yuantong", "圆通速递"),
        ExpressCompany("zhongtong", "中通快递"),
        ExpressCompany("shentong", "申通快递"),
        ExpressCompany("yunda", "韵达快递"),
        ExpressCompany("shunfeng", "顺丰速运"),
        ExpressCompany("jtexpress", "极兔速递"),
        ExpressCompany("jd", "京东快递"),
        ExpressCompany("ems", "EMS"),
        ExpressCompany("youzhengguonei", "邮政快递包裹"),
        ExpressCompany("debangkuaidi", "德邦快递"),
        ExpressCompany("huitongkuaidi", "百世快递"),
        ExpressCompany("tianditong", "天天快递")
    )

    fun normalize(raw: String): String = raw.trim().replace(" ", "").replace("-", "").uppercase()

    fun isPhone(raw: String): Boolean = normalize(raw).matches(Regex("^1[3-9]\\d{9}$"))

    fun validNumber(raw: String): Boolean {
        val n = normalize(raw)
        return n.length in 8..24 && n.all { it.isLetterOrDigit() }
    }

    fun nameOf(code: String): String =
        COMPANIES.firstOrNull { it.code == code }?.name ?: code

    /** 有把握的前缀规则；不认识时返回空，再由调用方按默认顺序试。 */
    fun guessByPrefix(number: String): List<ExpressCompany> {
        val n = normalize(number)
        val picked = ArrayList<ExpressCompany>()
        val rules = listOf(
            Regex("^SF\\d{8,}") to "shunfeng",
            Regex("^YT\\d{8,}") to "yuantong",
            Regex("^JD[A-Z0-9]{8,}") to "jd",
            Regex("^JT\\d{8,}") to "jtexpress",
            Regex("^DP[KC]?\\d{8,}") to "debangkuaidi",
            Regex("^(EMS|E[A-Z])\\d{8,}") to "ems",
            Regex("^7[0-9]{11,}$") to "zhongtong",
            Regex("^77[0-9]{10,}$") to "shentong",
            Regex("^3[0-9]{11,}$") to "yuantong",
            Regex("^4[0-9]{11,}$") to "yunda"
        )
        for ((re, code) in rules) {
            if (re.matches(n)) {
                COMPANIES.firstOrNull { it.code == code }?.let { if (it.code !in picked.map { p -> p.code }) picked.add(it) }
            }
        }
        return picked
    }

    /** 自动识别候选顺序：前缀命中的在前，随后补主流公司，每家公司最多试一次。 */
    fun candidates(number: String): List<ExpressCompany> {
        val out = LinkedHashMap<String, ExpressCompany>()
        guessByPrefix(number).forEach { out[it.code] = it }
        listOf("yuantong", "zhongtong", "shentong", "yunda", "shunfeng", "jtexpress", "jd", "ems")
            .forEach { code -> out.getOrPut(code) { ExpressCompany(code, nameOf(code)) } }
        return out.values.toList()
    }

    fun stateText(state: Int): String = when (state) {
        0 -> "运输中"
        1 -> "已揽收"
        2 -> "疑难件"
        3 -> "已签收"
        4 -> "退签"
        5 -> "派件中"
        6 -> "退回"
        7 -> "转投"
        else -> "状态未知"
    }

    /** 把 JSON 字符串里的转义还原（只处理快递接口会出现的几种）。 */
    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i + 1 >= s.length) {
                sb.append(c)
                i++
                continue
            }
            when (val e = s[i + 1]) {
                'n' -> { sb.append('\n'); i += 2 }
                'r' -> { sb.append('\r'); i += 2 }
                't' -> { sb.append('\t'); i += 2 }
                '"' -> { sb.append('"'); i += 2 }
                '\\' -> { sb.append('\\'); i += 2 }
                '/' -> { sb.append('/'); i += 2 }
                'u' -> {
                    val hex = if (i + 6 <= s.length) s.substring(i + 2, i + 6) else ""
                    val code = hex.toIntOrNull(16)
                    if (code != null) {
                        sb.append(code.toChar())
                        i += 6
                    } else {
                        sb.append(e)
                        i += 2
                    }
                }
                else -> { sb.append(e); i += 2 }
            }
        }
        return sb.toString()
    }

    private fun stringValue(body: String, key: String): String? {
        val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
            .find(body) ?: return null
        return unescape(m.groupValues[1])
    }

    private fun intValue(body: String, key: String): Int? {
        val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"?(-?\\d+)")
            .find(body) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    /**
     * 快递 100 对部分查询会回一套模板轨迹（文三路营业点 / 小周 / 000-0000-0001，且标成已签收），
     * 这不是真实物流。遇到单号对不上、占位电话、模板文案，或标已签收却没有任何签收/代收/取件节点时，
     * 一律当作占位数据丢弃，宁可说没查到。
     */
    fun looksLikePlaceholder(body: String, number: String): Boolean {
        val text = unescape(body)
        val nu = stringValue(body, "nu")?.trim()
        if (!nu.isNullOrBlank() && normalize(nu) != normalize(number)) return true
        if (Regex("0{3,}-0{3,}-0{4}").containsMatchIn(text)) return true
        if (Regex("测试数据|示例数据|演示数据|虚构数据|模拟数据|占位数据").containsMatchIn(text)) return true
        val state = intValue(body, "state")
        if (state == 3) {
            val signed = Regex("签收|已签|代收|取件|取件码|已取|妥投|驿站|快递柜|丰巢").containsMatchIn(text)
            if (!signed) return true
        }
        return false
    }

    /**
     * 解析快递 100 的公开回包。
     * 成功条件是 status=200 且 data 非空 —— 空 data 就算 status=200 也按「查不到」处理。
     */
    fun parse(body: String, number: String, requestedCom: String): ExpressShipment? {
        if (body.isBlank()) return null
        if (looksLikePlaceholder(body, number)) return null
        val status = intValue(body, "status") ?: return null
        if (status != 200) return null
        val dataStart = body.indexOf("\"data\"")
        if (dataStart < 0) return null
        val open = body.indexOf('[', dataStart)
        val close = body.lastIndexOf(']')
        if (open < 0 || close <= open) return null
        val arr = body.substring(open + 1, close).trim()
        if (arr.isEmpty()) return null
        val traces = ArrayList<ExpressTrace>()
        Regex("\\{(.*?)\\}", RegexOption.DOT_MATCHES_ALL).findAll(arr).forEach { m ->
            val item = m.groupValues[1]
            val detail = stringValue(item, "context")?.trim().orEmpty()
            if (detail.isEmpty()) return@forEach
            val time = stringValue(item, "ftime")?.takeIf { it.isNotBlank() }
                ?: stringValue(item, "time").orEmpty()
            traces.add(ExpressTrace(time.trim(), detail))
        }
        if (traces.isEmpty()) return null
        val com = stringValue(body, "com")?.takeIf { it.isNotBlank() } ?: requestedCom
        val state = intValue(body, "state") ?: 0
        val nu = stringValue(body, "nu")?.takeIf { it.isNotBlank() } ?: number
        val signature = state.toString() + "|" + traces.first().time + "|" + traces.first().detail
        return ExpressShipment(nu, com, nameOf(com), state, traces, signature)
    }

    /** 接口明确说查不到（参数错误 / 没有记录）时，给出人话。 */
    fun failureMessage(body: String): String {
        val msg = stringValue(body, "message").orEmpty()
        val status = intValue(body, "status") ?: 0
        return when {
            msg.contains("参数错误") -> "这个单号格式不对，或快递公司没选对"
            status == 400 -> "没查到这条单号，核对一下单号与快递公司"
            msg.isNotBlank() -> msg
            else -> "快递平台没有返回可读的结果"
        }
    }
}
