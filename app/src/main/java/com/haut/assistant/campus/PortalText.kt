package com.haut.assistant.campus

import org.json.JSONArray
import org.json.JSONObject

/** 校园门户、信息公开、学工个人信息的纯解析逻辑（不联网，便于单测）。 */
object PortalText {
    data class Broadcast(val title: String, val url: String, val image: String)
    data class PortalApp(val name: String, val url: String, val system: String, val intro: String, val login: Boolean)
    data class DisclosureItem(val title: String, val url: String, val date: String, val section: String)

    private fun clean(s: String): String {
        var t = s.replace(Regex("(?is)<script.*?</script>"), " ")
            .replace(Regex("(?is)<style.*?</style>"), " ")
            .replace(Regex("(?s)<[^>]+>"), " ")
        val ents = mapOf("&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&ldquo;" to "“", "&rdquo;" to "”", "&mdash;" to "—", "&hellip;" to "…")
        for ((k, v) in ents) t = t.replace(k, v)
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private fun absolute(raw: String, base: String): String {
        val t = raw.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.startsWith("//") -> "https:$t"
            t.startsWith("/") -> base.trimEnd('/') + t
            t.startsWith("./") -> base.trimEnd('/') + "/" + t.substring(2)
            else -> base.trimEnd('/') + "/" + t
        }
    }

    fun broadcasts(json: String): List<Broadcast> = runCatching {
        val arr = JSONObject(json).optJSONObject("obj")?.optJSONArray("list") ?: return emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("pcBroadcastTitle").trim()
            if (title.isEmpty()) return@mapNotNull null
            val img = o.optString("pcBroadcastImage").trim()
            Broadcast(title, o.optString("pcBroadcastUrl").trim(), if (img.isEmpty()) "" else absolute(img, "https://portal.haut.edu.cn"))
        }
    }.getOrDefault(emptyList())

    fun apps(json: String): List<PortalApp> = runCatching {
        val root = JSONObject(json)
        val obj = root.opt("obj")
        val arr: JSONArray = when (obj) {
            is JSONArray -> obj
            is JSONObject -> obj.optJSONArray("appOrSystemList") ?: return emptyList()
            else -> return emptyList()
        }
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("appOrSystemName").trim()
            if (name.isEmpty()) return@mapNotNull null
            val raw = o.optString("appOrSystemUrl").trim()
            val url = if (raw.isBlank()) "" else absolute(raw, "https://portal.haut.edu.cn")
            PortalApp(name, url, o.optString("appOrSystemBelongSystemName").trim(), clean(o.optString("appOrSystemIntroduction")), o.optInt("appOrSystemLoginFlag", 0) != 0)
        }
    }.getOrDefault(emptyList())

    fun disclosure(html: String): List<DisclosureItem> {
        if (html.isBlank()) return emptyList()
        val out = LinkedHashMap<String, DisclosureItem>()
        for (m in Regex("(?is)<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>").findAll(html)) {
            val href = m.groupValues[1].trim()
            if (!href.contains("info/")) continue
            val text = clean(m.groupValues[2])
            val dm = Regex("^(\\d{4}-\\d{2}-\\d{2})\\s*(.+)$").find(text)
            val date = dm?.groupValues?.get(1).orEmpty()
            val title = dm?.groupValues?.get(2)?.trim().orEmpty().ifEmpty { text }
            if (title.length < 4) continue
            val section = when {
                href.contains("/1265/") -> "财务、资产及收费"
                href.contains("/1266/") -> "年度报告"
                else -> "公开栏目"
            }
            val url = absolute(href, "https://xzbgs.haut.edu.cn")
            out.putIfAbsent(url, DisclosureItem(title, url, date, section))
        }
        return out.values.toList()
    }
}
