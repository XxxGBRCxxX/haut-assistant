package com.haut.assistant.ai

/**
 * **检索来源（`retriever_resources`）**（2026-12-01 用户要求「显示检索来源」）。
 *
 * 实测：这台服务器当前**不返回**该字段（`online=是` 也没有）。所以这里只做两件事：
 * 1. 解析（有就显示、没有就不显示 —— 不假装"已联网检索"）；
 * 2. 提示词里也不承诺"我会去搜网页"。
 *
 * 纯逻辑，单测能钉。
 */
object RetrievalSources {

    /** 一条来源。 */
    data class Source(val title: String, val url: String, val score: Double?)

    /**
     * 解析一次回答里所有 `retriever_resources`（Dify 会放在 `message`/`message_end` 的 `metadata` 里）。
     *
     * 容忍三种位置：事件根上的 `retriever_resources`、`metadata.retriever_resources`、
     * 以及 `message_end.metadata.retriever_resources`。
     */
    fun parse(json: String): List<Source> {
        if (json.isBlank()) return emptyList()
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return emptyList()
        val arrays = listOfNotNull(
            o.optJSONArray("retriever_resources"),
            o.optJSONObject("metadata")?.optJSONArray("retriever_resources")
        )
        val out = ArrayList<Source>()
        for (arr in arrays) {
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val url = e.optString("url").ifBlank { e.optString("link") }
                val title = e.optString("dataset_name").ifBlank {
                    e.optString("document_name").ifBlank { e.optString("title") }
                }
                if (url.isBlank() && title.isBlank()) continue
                val score = if (e.has("score")) e.optDouble("score", Double.NaN) else null
                if (out.none { it.url == url && it.title == title }) {
                    out.add(Source(title.ifBlank { url }, url, score?.takeIf { !it.isNaN() }))
                }
            }
        }
        return out
    }

    /** 给人看的几行：`· 标题 — 域名（相关度 0.82）`。 */
    fun lines(list: List<Source>, max: Int = 5): List<String> = list.take(max).map { s ->
        val host = runCatching { java.net.URI(s.url).host }.getOrNull().orEmpty()
        val where = if (host.isNotBlank()) host else s.url.take(40)
        "· " + s.title + (if (where.isBlank()) "" else " — " + where) +
            (s.score?.let { "（相关度 " + String.format(java.util.Locale.ROOT, "%.2f", it) + "）" } ?: "")
    }
}
