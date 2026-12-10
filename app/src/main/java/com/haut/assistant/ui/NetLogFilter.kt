package com.haut.assistant.ui

import com.haut.assistant.net.NetLog

/**
 * 网络日志的筛选判据（2026-12-10，日志页重排）。
 *
 * 为什么把它单独拿出来：日志页原来只有「刷新 / 导出」和一条长列表，200 条一屏刷不完，
 * 找「刚才那个 500」得一条条往下翻。筛「出错」「慢」是排查时最常用的两个动作，
 * 判据写成纯函数就能单测，不必为了验它去连真服务器。
 *
 * 三条口径（与列表上点的颜色一致）：
 * - **出错**：没有状态码（连接层就挂了）、状态码 ≥400、或带 error 文本 —— 三者占一条就算；
 * - **慢**：耗时 ≥ [SLOW_MS]（1 秒）。1 秒是「人已经能感觉到卡」的门槛，不是性能预算；
 * - **搜索**：只在 `via / method / url` 三处做**忽略大小写**的子串匹配，
 *   不搜回包正文 —— 正文可能几百 KB，搜它既慢又容易误命中（token 都被打过码，也搜不出东西）。
 */
object NetLogFilter {

    /** 慢请求门槛：1 秒。 */
    const val SLOW_MS = 1000L

    enum class Kind(val key: String, val label: String) {
        ALL("all", "全部"),
        ERROR("error", "出错"),
        SLOW("slow", "慢于 1 秒")
    }

    fun kindOf(key: String?): Kind = Kind.entries.firstOrNull { it.key == key } ?: Kind.ALL

    /** 这一条算不算「出错」。 */
    fun failed(e: NetLog.Entry): Boolean =
        e.status <= 0 || e.status >= 400 || e.error.isNotBlank()

    /** 只看类别，不看搜索词。 */
    fun matches(e: NetLog.Entry, kind: Kind): Boolean = when (kind) {
        Kind.ALL -> true
        Kind.ERROR -> failed(e)
        Kind.SLOW -> e.ms >= SLOW_MS
    }

    /** 类别 + 搜索词。 */
    fun match(e: NetLog.Entry, kind: Kind, query: String): Boolean {
        if (!matches(e, kind)) return false
        val q = query.trim()
        if (q.isEmpty()) return true
        return e.via.contains(q, ignoreCase = true) ||
            e.method.contains(q, ignoreCase = true) ||
            e.url.contains(q, ignoreCase = true)
    }

    /**
     * 过滤一整份列表（**保持入参顺序**：调用方给的是新→旧）。
     *
     * @param limit 最多回多少条，≤0 表示不限
     */
    fun apply(
        all: List<NetLog.Entry>,
        kind: Kind,
        query: String,
        limit: Int = 0
    ): List<NetLog.Entry> {
        val hit = all.filter { match(it, kind, query) }
        return if (limit > 0 && hit.size > limit) hit.take(limit) else hit
    }

    /** 「命中 3 条，共 120 条。」 */
    fun countText(hit: Int, total: Int): String = "命中 " + hit + " 条，共 " + total + " 条。"

    /** 一条都没命中时说什么 —— 分「本来就没有」与「筛没了」两种，别让人以为日志丢了。 */
    fun emptyText(kind: Kind, query: String, total: Int): String {
        val q = query.trim()
        if (total == 0) return "还没有记录。去用一下要联网的功能，再回来看。"
        if (q.isNotEmpty()) return "没有匹配「" + q + "」的请求，换个词或点「全部」。"
        return when (kind) {
            Kind.ERROR -> "最近 " + total + " 条里没有出错的请求。"
            Kind.SLOW -> "最近 " + total + " 条都在 " + (SLOW_MS / 1000) + " 秒以内。"
            Kind.ALL -> "还没有记录。"
        }
    }
}
