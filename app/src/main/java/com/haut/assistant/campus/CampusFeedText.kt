package com.haut.assistant.campus

/**
 * **校园资讯聚合的纯解析逻辑**（2026-12-19）。
 *
 * 两类来源都免登录：
 * - 校招：就业信息网的宣讲会 / 双选会列表；
 * - 通知：教务处、学工部、团委、校医院、后勤、图书馆、信息化办与校级通知。
 *
 * 页面解析只做「标题 + 链接 + 时间/地点」，不抓正文、不存账号。
 * 站点模板会改，认不出就返回空表，界面按真实失败提示，不猜。
 */
object CampusFeedText {

    data class Source(val name: String, val url: String)

    data class Notice(
        val title: String,
        val url: String,
        val source: String,
        val date: String = ""
    )

    data class Job(
        val title: String,
        val url: String,
        val place: String = "",
        val time: String = "",
        val state: String = ""
    )

    /** 各通知列表页（2026-12-19 实测可匿名访问）。 */
    val NOTICE_SOURCES: List<Source> = listOf(
        Source("教务处", "https://jwc.haut.edu.cn/index/jxdt.htm"),
        Source("学工部", "https://xgb.haut.edu.cn/tzgg.htm"),
        Source("校团委", "https://youth.haut.edu.cn/xwdt/tzgg.htm"),
        Source("校医院", "https://hospital.haut.edu.cn/yygg.htm"),
        Source("后勤", "https://hqjt.haut.edu.cn/xwgg/tzgg.htm"),
        Source("图书馆", "https://lib.haut.edu.cn/xwgg.htm"),
        Source("信息化办", "https://xxb.haut.edu.cn/xwgg/tzgg.htm"),
        Source("校级通知", "https://www.haut.edu.cn/xwzx/tzgg.htm")
    )

    /** 就业信息网两个列表。 */
    val JOB_SOURCES: List<Source> = listOf(
        Source("宣讲会", "https://job.haut.edu.cn/module/campustalk/nid-8781"),
        Source("双选会", "https://job.haut.edu.cn/module/milkround/nid-6014")
    )

    private val DATE_RE = Regex("(20\\d{2})\\s*[年./-]\\s*(\\d{1,2})\\s*[月./-]\\s*(\\d{1,2})\\s*日?")
    private val LINK_RE = Regex("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
    private val JOB_BLOCK_RE = Regex(
        "<a[^>]+href=[\"']([^\"']*(?:campustalkdetail|milkrounddetail)[^\"']*)[\"'][^>]*>([\\s\\S]*?)</a>",
        RegexOption.IGNORE_CASE
    )
    private val HEX_ENTITY = Regex("&#x([0-9a-fA-F]{1,6});")
    private val DEC_ENTITY = Regex("&#(\\d{1,7});")

    /**
     * 从通知列表页挑文章。
     * 日期多半写在标题开头（如“2026年12月15日…”），顺手抽出来并从标题去掉。
     * 导航链接中的“更多 / 首页 / 登录”等短词不当作通知。
     */
    fun parseNotices(html: String, baseUrl: String, source: String, limit: Int = 8): List<Notice> {
        if (html.isBlank() || limit <= 0) return emptyList()
        val out = ArrayList<Notice>()
        val seenUrl = HashSet<String>()
        val seenTitle = HashSet<String>()
        for (m in LINK_RE.findAll(html)) {
            val href = decodeEntities(m.groupValues[1]).trim()
            val raw = cleanText(m.groupValues[2])
            if (href.isBlank() || raw.isBlank()) continue
            if (!Regex("(info/|content|\\.htm|/index/)", RegexOption.IGNORE_CASE).containsMatchIn(href)) continue
            if (raw.length < 6 || raw.length > 100) continue
            if (isNav(raw)) continue
            val url = CampusNewsText.absolute(baseUrl, href)
            val date = dateOf(raw)
            val title = DATE_RE.replace(raw, "").trim(' ', '　', '-', '·').ifBlank { raw }
            if (title.length < 4) continue
            if (!seenUrl.add(url) || !seenTitle.add(title)) continue
            out.add(Notice(title = title, url = url, source = source, date = date))
            if (out.size >= limit) break
        }
        return out
    }

    /**
     * 解析就业网的宣讲会 / 双选会列表。
     * 真实页面标题、场地、时间均在 `tipName / tipPlace / tipTime / tipState` 中，
     * 中文内容多为数字 HTML 实体，统一反转义。
     */
    fun parseJobs(html: String, baseUrl: String, limit: Int = 20): List<Job> {
        if (html.isBlank() || limit <= 0) return emptyList()
        val out = ArrayList<Job>()
        val seen = HashSet<String>()
        for (m in JOB_BLOCK_RE.findAll(html)) {
            val href = decodeEntities(m.groupValues[1]).trim()
            val block = m.groupValues[2]
            val title = cleanText(byClass(block, "tipName"))
            if (title.isBlank()) continue
            val url = CampusNewsText.absolute(baseUrl, href)
            if (!seen.add(url)) continue
            val place = stripLabel(cleanText(byClass(block, "tipPlace")))
            val time = stripLabel(cleanText(byClass(block, "tipTime")))
            val state = stripLabel(cleanText(byClass(block, "tipState")))
            out.add(Job(title = title, url = url, place = place, time = time, state = state))
            if (out.size >= limit) break
        }
        return out
    }

    /** 从带日期的文本里抽 `yyyy-MM-dd`，没有就返回空串。 */
    fun dateOf(text: String): String {
        val m = DATE_RE.find(text) ?: return ""
        val y = m.groupValues[1].toIntOrNull() ?: return ""
        val mo = m.groupValues[2].toIntOrNull() ?: return ""
        val d = m.groupValues[3].toIntOrNull() ?: return ""
        if (mo !in 1..12 || d !in 1..31) return ""
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", y, mo, d)
    }

    fun decodeEntities(s: String): String {
        if (s.isEmpty()) return s
        var t = HEX_ENTITY.replace(s) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp == null || cp <= 0 || cp > 0x10FFFF) m.value else String(Character.toChars(cp))
        }
        t = DEC_ENTITY.replace(t) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp == null || cp <= 0 || cp > 0x10FFFF) m.value else String(Character.toChars(cp))
        }
        return CampusNewsText.unescape(t)
            .replace("&ensp;", " ")
            .replace("&emsp;", " ")
            .replace("&middot;", "·")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace("&mdash;", "—")
            .replace("&hellip;", "…")
    }

    fun cleanText(s: String): String {
        val noTags = CampusNewsText.stripTags(s)
        val decoded = decodeEntities(noTags)
        return decoded.replace('\u00a0', ' ').replace('\u3000', ' ')
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun byClass(block: String, cls: String): String {
        val re = Regex(
            "<p[^>]*class=[\"'][^\"']*" + Regex.escape(cls) + "[^\"']*[\"'][^>]*>([\\s\\S]*?)</p>",
            RegexOption.IGNORE_CASE
        )
        return re.find(block)?.groupValues?.get(1).orEmpty()
    }

    private fun stripLabel(s: String): String {
        val idx = s.indexOf('：')
        if (idx >= 0) return s.substring(idx + 1).trim()
        val ascii = s.indexOf(':')
        if (ascii >= 0) return s.substring(ascii + 1).trim()
        return s.trim()
    }

    private fun isNav(s: String): Boolean {
        if (s.startsWith("更多") || s.startsWith("返回") || s.startsWith("点击")) return true
        return s in setOf("学校首页", "教务首页", "联系我们", "网站地图", "学校概况", "信息公开")
    }
}
