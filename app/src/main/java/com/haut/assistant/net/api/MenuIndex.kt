package com.haut.assistant.net.api

/**
 * 教务首页那份**真菜单**。
 *
 * ## 为什么要读菜单，而不是把路径写死
 * 2026-10-13 用真实账号（2026 级）实测：正方这套系统的 gnmkdm 与路径**每个学校、每个年级都不一样**。
 * 工程原来写死的那几条里，这一届学生真正能打开的只有两条（个人信息面板、课表、成绩），
 * 而 [InfoPages.STUDENT_INFO] 那条直接回「系统维护页面」（404）。
 * 但首页 HTML 里其实写着**当前账号真正能打开的每一项**，形如：
 *
 * ```html
 * <a onclick="clickMenu('N100801','/xsxxxggl/xsgrxxwh_cxXsgrxx.html','查询个人信息','null'); return false;">
 * ```
 *
 * 所以正确的做法是：登录之后先读一次首页，把菜单抓下来（[parse]），
 * 信息页按菜单标签去找真实路径（[findByKeywords]）；**找不到就说「这个账号的教务里没有这一项」** ——
 * 绝不能拿一个相近的路径顶上（把「学业预警」显示成「考试安排」比报错严重得多）。
 *
 * ## 只做纯解析
 * 这里不碰网络、不碰 Android，喂字符串进来就能在单测里跑（真菜单片段见 MenuIndexTest）。
 */
object MenuIndex {

    /** 菜单里的一项：教务的功能号 + 相对路径 + 中文名 */
    data class Item(val gnmkdm: String, val path: String, val label: String)

    /** `clickMenu('N100801','/xsxxxggl/xsgrxxwh_cxXsgrxx.html','查询个人信息','null')` */
    private val CLICK = Regex(
        """clickMenu\(\s*['"]([^'"]*)['"]\s*,\s*['"]([^'"]*)['"]\s*,\s*['"]([^'"]*)['"]"""
    )

    /** 兜底形态：`<a href="/jwglxt/xxx/yyy.html?gnmkdm=N1001">查询个人信息</a>` */
    private val ANCHOR = Regex(
        """<a\b[^>]*href=["']([^"']*\?[^"']*gnmkdm=[^"'&]+[^"']*)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val GNMKDM = Regex("""gnmkdm=([A-Za-z0-9_]+)""")

    /** 页面上「全部能点的功能」。顺序照教务给的顺序，重复的（同一路径出现两次）只留第一条。 */
    fun parse(html: String): List<Item> {
        val out = LinkedHashMap<String, Item>()
        for (m in CLICK.findAll(html)) {
            val gnmkdm = m.groupValues[1].trim()
            val path = m.groupValues[2].trim()
            val label = cleanLabel(m.groupValues[3])
            if (path.isBlank() || label.isBlank()) continue
            val key = gnmkdm + "|" + path
            if (out.containsKey(key)) continue
            out[key] = Item(if (gnmkdm.isBlank()) gnmkdmOf(path) else gnmkdm, path, label)
        }
        if (out.isEmpty()) {
            // 有的部署菜单是普通链接（没有 clickMenu），退回扫 <a href="…gnmkdm=…">
            for (m in ANCHOR.findAll(html)) {
                val href = m.groupValues[1]
                val label = cleanLabel(m.groupValues[2])
                val gnmkdm = gnmkdmOf(href)
                if (label.isBlank() || gnmkdm.isBlank()) continue
                val path = trimGnmdm(href)
                out.putIfAbsent(gnmkdm + "|" + path, Item(gnmkdm, path, label))
            }
        }
        return out.values.toList()
    }

    /**
     * 按关键词找一个菜单项。**关键词按给出的先后顺序依次找**，先命中的先用 ——
     * 这让调用方能把「最想要的那个说法」写在最前面（例如找个人信息时先试「查询个人信息」）。
     */
    fun findByKeywords(items: List<Item>, vararg keywords: String): Item? {
        for (k in keywords) {
            val want = norm(k)
            if (want.isBlank()) continue
            items.firstOrNull { norm(it.label) == want }?.let { return it }
        }
        for (k in keywords) {
            val want = norm(k)
            if (want.isBlank()) continue
            items.firstOrNull { norm(it.label).contains(want) }?.let { return it }
        }
        return null
    }

    /**
     * 菜单项 → 能直接发给教务的路径（补上 `?gnmkdm=`，并且**强制带 `/jwglxt` 前缀**，
     * 因为首页里写的是 `/xsxxxggl/…` 这种省掉前缀的相对路径，而业务请求的 URL 必须带它）。
     */
    fun requestPath(item: Item): String {
        val raw = item.path.trim()
        val withPrefix = if (raw.startsWith("/jwglxt/")) raw else "/jwglxt" + if (raw.startsWith("/")) raw else "/$raw"
        if (GNMKDM.containsMatchIn(withPrefix)) return withPrefix
        if (item.gnmkdm.isBlank()) return withPrefix
        val sep = if (withPrefix.contains("?")) "&" else "?"
        return withPrefix + sep + "gnmkdm=" + item.gnmkdm
    }

    /** 标签去掉空白与 `&nbsp;`，便于比较（教务的菜单名里常带首尾空格） */
    private fun cleanLabel(s: String): String =
        s.replace("&nbsp;", " ").replace(Regex("""<[^>]+>"""), " ").trim()

    private fun norm(s: String): String = cleanLabel(s).replace(Regex("""\s+"""), "")

    private fun gnmkdmOf(path: String): String = GNMKDM.find(path)?.groupValues?.get(1) ?: ""

    private fun trimGnmdm(path: String): String = path.substringBefore("?").trim()
}
