package com.haut.assistant.huyou

import org.json.JSONObject

/** 狐友热门（只读）：解析圈子列表与动态，不发帖、不登录。 */
object HuyouHot {

    data class Circle(val id: String, val name: String, val userCount: Int)
    data class Feed(
        val id: String,
        val content: String,
        val author: String,
        val circle: String,
        val exposure: Int,
        val comments: Int,
        val timeMs: Long,
        val avatar: String
    )

    fun circles(json: String): List<Circle> = runCatching {
        val arr = JSONObject(json).optJSONObject("data")?.optJSONArray("circleList") ?: return emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("circleId")
            val name = o.optString("circleName")
            if (id.isEmpty() || name.isEmpty()) null else Circle(id, name, o.optInt("userCount"))
        }
    }.getOrDefault(emptyList())

    fun feeds(json: String): List<Feed> = runCatching {
        val obj = JSONObject(json)
        if (obj.optInt("status") != 200) return emptyList()
        val arr = obj.optJSONObject("data")?.optJSONArray("feedList") ?: return emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val src = arr.optJSONObject(i)?.optJSONObject("sourceFeed") ?: return@mapNotNull null
            val id = src.optString("feedId")
            val text = src.optString("content").trim()
            if (id.isEmpty() || text.isEmpty()) return@mapNotNull null
            val circle = src.optJSONObject("circle")?.optString("circleName").orEmpty()
            Feed(
                id = id,
                content = text,
                author = src.optString("userName").ifEmpty { "狐友用户" },
                circle = circle.ifEmpty { "狐友" },
                exposure = src.optInt("exposureCount"),
                comments = src.optInt("commentCount"),
                timeMs = src.optLong("score"),
                avatar = src.optString("avatar")
            )
        }
    }.getOrDefault(emptyList())

    fun feedUrl(feedId: String): String = "https://h5-ol.sns.sohu.com/hy-moyukik-h5/share/feed/$feedId"
}
