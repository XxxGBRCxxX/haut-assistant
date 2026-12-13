package com.haut.assistant.campus

import org.json.JSONArray

/**
 * 「河工大校内检索」的**本地索引**（2026-12-13，用户要求把它做成应用内的页，不再跳网页）。
 *
 * 数据还是站点那一份 `hs/docs.json`（`StudyWeb` 负责取、`SearchIndex` 负责算），
 * 但**搜索、分组、排序全部在本机做**：一次拉全量（5000 多条、约 2MB），之后输入即出结果，
 * 不再每敲一个字就请求一次网页。
 *
 * ## 为什么不在应用里重写抓取
 * 抓取那套（70 个站、每天一次、去重、正文摘要）已经在站点的生成脚本里跑好了；
 * 应用再抓一遍只会得到两份不一致的索引。这里的边界很清楚：
 * **站点负责「有什么」，应用负责「怎么找」**。
 *
 * ## 排序口径（可单测）
 * 每条按命中字段给分：标题 60、系统名 30、关键词 20、分类 10、说明 5、站点 3；
 * 整串出现在标题里再 +50。多个词是**与**关系（每个词都要在任意字段里出现），
 * 同分时按条目自带权重 `w` 降序 —— 权重是站点那边按「常用程度」拍的。
 */
object SearchIndex {

    /** 一条检索结果。字段名与 `docs.json` 一致，少改一处就少一处不一致。 */
    data class Doc(
        val u: String,
        val t: String,
        val d: String = "",
        val s: String = "",
        val ch: String = "",
        val sys: String = "",
        val k: String = "",
        val needLogin: Boolean = false,
        val note: String = "",
        val w: Int = 0
    )

    /** 一次最多回多少条：界面不画无穷列表，再多也看不过来。 */
    const val LIMIT = 80

    fun parse(json: String): List<Doc> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Doc>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val u = o.optString("u")
            if (u.isBlank()) continue
            out += Doc(
                u = u,
                t = o.optString("t").ifBlank { u },
                d = o.optString("d"),
                s = o.optString("s"),
                ch = o.optString("ch"),
                sys = o.optString("sys"),
                k = o.optString("k"),
                needLogin = o.optBoolean("needLogin", false),
                note = o.optString("note"),
                w = o.optInt("w", 0)
            )
        }
        return out
    }

    /** 索引里一共有多少条（`meta.json` 的 total 与它应当一致，界面用这个数）。 */
    fun total(json: String): Int =
        runCatching { org.json.JSONObject(json).optInt("total", 0) }.getOrDefault(0)

    /** 分类（学院 / 部门）按条数降序，界面拿它做筛选片。 */
    fun channels(docs: List<Doc>, max: Int = 12): List<Pair<String, Int>> =
        docs.asSequence()
            .map { it.ch.trim() }
            .filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(max)
            .map { it.key to it.value }

    /**
     * 搜索。
     *
     * @param q 关键词，空格分隔；空串 = 不过滤（按权重给前 [limit] 条）
     * @param onlyFree 只要不需要登录的
     * @param channel 分类精确匹配（空串 = 全部）
     */
    fun search(
        docs: List<Doc>,
        q: String,
        onlyFree: Boolean = false,
        channel: String = "",
        limit: Int = LIMIT
    ): List<Doc> {
        val toks = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val base = docs.asSequence()
            .filter { !onlyFree || !it.needLogin }
            .filter { channel.isBlank() || it.ch == channel }
        if (toks.isEmpty()) {
            // 空查询＝浏览：索引是按站点列表从旧到新堆的，倒过来才是「新的在前」；
            // 同权重时 stable sort 保留倒序，所以不会被标题字典序打乱。
            return base.toList().asReversed().sortedByDescending { it.w }.take(limit)
        }
        val full = q.trim().lowercase()
        return base.mapNotNull { d ->
            val t = d.t.lowercase()
            var score = 0
            for (tok in toks) {
                val hit = when {
                    t.contains(tok) -> 60
                    d.sys.lowercase().contains(tok) -> 30
                    d.k.lowercase().contains(tok) -> 20
                    d.ch.lowercase().contains(tok) -> 10
                    d.d.lowercase().contains(tok) -> 5
                    d.s.lowercase().contains(tok) -> 3
                    d.note.lowercase().contains(tok) -> 3
                    else -> 0
                }
                if (hit == 0) return@mapNotNull null
                score += hit
            }
            if (full.isNotEmpty() && t.contains(full)) score += 50
            d to score
        }.sortedWith(
            compareByDescending<Pair<Doc, Int>> { it.second }
                .thenByDescending { it.first.w }
                .thenBy { it.first.t }
        ).take(limit).map { it.first }.toList()
    }

    /** 结果的第二行：「分类 · 站点」这种一眼看得懂的来源，缺哪个就少哪个。 */
    fun sourceLine(d: Doc): String {
        val bits = ArrayList<String>(3)
        if (d.ch.isNotBlank()) bits += d.ch
        if (d.sys.isNotBlank()) bits += d.sys
        if (d.s.isNotBlank()) bits += d.s
        return bits.joinToString(" · ")
    }
}
