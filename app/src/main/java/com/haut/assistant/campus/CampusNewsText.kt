package com.haut.assistant.campus

/**
 * **工大新闻与天气的解析规则**（2026-11-30，纯逻辑，可单测）。
 *
 * ## 来源（照搬工作区 `06-qqbot` 里已经跑通的那套）
 * - **天气**：`api.open-meteo.com`（公开、无 key、无账号），两个校区各取一份；
 * - **新闻**：学校官网与教务处**公开列表页**（不登录、不 cookie），
 *   用「标题 8–60 字 + href 里带 info/ 或 .htm」宽匹配挑链接 —— 不依赖 DOM 结构，
 *   学校站点常改版，靠 class 名抓必坏。
 *
 * ## 为什么把规则单独抽出来
 * 这些事情都有「看着对、其实错了」的坑：WMO 天气码 61 是**小雨**不是中雨；
 * 温度建议里在 5℃ 附近要不要说「带外套」；链接里把「更多>>」这种也当成新闻。
 * 抽成纯函数以后，每条规则都能用固定输入钉住。
 */
object CampusNewsText {

    // ────────────────────────── 天气 ──────────────────────────

    /** 莲花街校区（主校区，高新区莲花街 100 号）。 */
    const val LAT_LIANHUA = 34.83
    const val LON_LIANHUA = 113.53

    /** 嵩山路校区（东区，中原区嵩山路 140 号）。按门牌号估的，几百米误差。 */
    const val LAT_SONGSHAN = 34.7205
    const val LON_SONGSHAN = 113.6182

    const val CAMPUS_LIANHUA = "莲花街校区"
    const val CAMPUS_SONGSHAN = "嵩山路校区"

    /**
     * open-meteo 的 WMO 天气码 → 中文（与 qqbot 那份表逐条对齐）。
     *
     * 认不出的码**如实说「未知天气码 N」**，不猜成「多云」——
     * 猜错会让人以为不下雨，带不带伞是具体的事。
     */
    fun weatherText(code: Int): String = when (code) {
        0 -> "晴"
        1 -> "晴间多云"
        2 -> "多云"
        3 -> "阴"
        45 -> "雾"
        48 -> "雾凇"
        51 -> "毛毛雨"
        53 -> "小雨"
        55 -> "中雨"
        61 -> "小雨"
        63 -> "中雨"
        65 -> "大雨"
        66 -> "冻雨"
        67 -> "强冻雨"
        71 -> "小雪"
        73 -> "中雪"
        75 -> "大雪"
        77 -> "雪粒"
        80 -> "阵雨"
        81 -> "强阵雨"
        82 -> "暴雨"
        85 -> "阵雪"
        86 -> "强阵雪"
        95 -> "雷阵雨"
        96 -> "雷阵雨伴冰雹"
        99 -> "强雷暴伴冰雹"
        else -> "未知天气码 " + code
    }

    /** 降水类天气码（用于「要不要提醒带伞」）。 */
    fun isWet(code: Int): Boolean =
        code in setOf(51, 53, 55, 61, 63, 65, 66, 67, 80, 81, 82, 95, 96, 99)

    /**
     * 穿衣建议（照 qqbot 那套判据：按今日最低/最高温）。
     *
     * @return 一句人话，例如「短袖（按今日 18~26℃）」
     */
    fun adviceText(tMin: Double, tMax: Double, code: Int): String {
        val main = when {
            tMax >= 28 -> "短袖"
            tMax >= 20 -> "长袖或薄外套"
            tMax >= 12 -> "外套"
            tMax >= 5 -> "厚外套或薄羽绒"
            else -> "羽绒服"
        }
        val extra = ArrayList<String>()
        if (tMin <= 5.0 && tMax >= 15.0) extra.add("早晚温差大，带一件外套")
        if (tMin < 0.0) extra.add("最低温在零下，帽子手套别忘")
        if (isWet(code)) extra.add("有降水，带伞")
        val base = String.format(
            java.util.Locale.US, "%s（按今日 %.0f~%.0f℃）", main, tMin, tMax
        )
        return if (extra.isEmpty()) base else base + "；" + extra.joinToString("；")
    }

    /** 一个校区的一行：`莲花街校区 · 多云 21.4℃（今日 15~26℃，降水概率 10%）`。 */
    fun weatherLine(
        campus: String,
        code: Int,
        temp: Double?,
        tMin: Double?,
        tMax: Double?,
        humidity: Double?,
        wind: Double?,
        rainProb: Double?
    ): String {
        val sb = StringBuilder(campus).append(" · ").append(weatherText(code))
        if (temp != null) sb.append(String.format(java.util.Locale.US, " %.1f℃", temp))
        val range = if (tMin != null && tMax != null)
            String.format(java.util.Locale.US, "（今日 %.0f~%.0f℃", tMin, tMax) else "（"
        sb.append(range)
        if (rainProb != null) sb.append(String.format(java.util.Locale.US, "，降水概率 %.0f%%", rainProb))
        if (humidity != null) sb.append(String.format(java.util.Locale.US, "，湿度 %.0f%%", humidity))
        if (wind != null) sb.append(String.format(java.util.Locale.US, "，风 %.1fkm/h", wind))
        sb.append("）")
        return sb.toString()
    }

    /** open-meteo 的请求地址（两个校区用同一个模板）。 */
    fun weatherUrl(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon +
            "&current=temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=Asia%2FShanghai&forecast_days=2"

    // ────────────────────────── 新闻 ──────────────────────────

    /** 学校官网（首页就是新闻列表）。 */
    const val URL_NEWS = "https://www.haut.edu.cn/"

    /** 教务处通知。 */
    const val URL_NOTICE = "https://jwc.haut.edu.cn/"

    /**
     * 从列表页 HTML 里挑「像新闻」的链接。
     *
     * 判据与 qqbot 那份一致：
     * - 锚文本 8–60 字（太短是「更多>>」，太长是整段正文）；
     * - href 里带 `info/`、`.htm` 或 `content`；
     * - 绝对化后去重，最多 [limit] 条。
     */
    fun pickLinks(html: String, baseUrl: String, limit: Int = 8): List<Pair<String, String>> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        val seen = HashSet<String>()
        val re = Regex("<a[^>]+href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
        for (m in re.findAll(html)) {
            val href = m.groupValues[1].trim()
            val text = unescape(stripTags(m.groupValues[2])).trim()
            if (text.length < 8 || text.length > 60) continue
            if (!Regex("(info/|\\.htm|content)", RegexOption.IGNORE_CASE).containsMatchIn(href)) continue
            val url = absolute(baseUrl, href)
            if (!seen.add(url)) continue
            out.add(text to url)
            if (out.size >= limit) break
        }
        return out
    }

    /** `href` 绝对化：`/x/y.htm` 用 host 拼，`x/y.htm` 用 base 目录拼，已经是 http 的原样。 */
    fun absolute(baseUrl: String, href: String): String {
        val h = href.trim()
        if (h.startsWith("http://") || h.startsWith("https://")) return h
        val root = Regex("^(https?://[^/]+)").find(baseUrl)?.groupValues?.get(1) ?: return h
        val basePath = baseUrl.substringAfter(root).substringBefore('?').substringBefore('#')
        val dir = basePath.substringBeforeLast('/', "")
        val combined = if (h.startsWith("/")) h else dir + "/" + h
        val path = StringBuilder()
        for (seg in combined.split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> { val i = path.lastIndexOf("/"); if (i >= 0) path.setLength(i) }
                else -> path.append('/').append(seg)
            }
        }
        val query = h.substringAfter('?', "").let { if (it.isNotBlank() && h.contains('?')) "?" + it else "" }
        val noQuery = path.toString().substringBefore('?')
        return root + noQuery.ifBlank { "/" } + query
    }

    fun stripTags(s: String): String = s.replace(Regex("<[^>]+>"), "")

    fun unescape(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&amp;", "&")

    /** 新闻那一段的整段文案（无网络时用缓存，缓存也没有就如实说）。 */
    fun newsLines(label: String, items: List<Pair<String, String>>, err: String = ""): List<String> {
        if (err.isNotBlank()) return listOf(err)
        if (items.isEmpty()) return listOf("$label 页面上没解析出列表（可能改版了）")
        val out = ArrayList<String>(items.size)
        for ((i, it) in items.withIndex()) {
            out.add((i + 1).toString() + ". " + it.first)
        }
        return out
    }
}
