package com.haut.assistant.huyou

import org.json.JSONObject

/** 狐友热门（只读）：解析圈子列表与动态，不发帖、不登录。 */
object HuyouHot {

    /** 河南工业大学圈子（用户指定默认只查这个圈子）。 */
    const val HAUT_CIRCLE_ID = "808119095072600960"
    const val HAUT_CIRCLE_NAME = "河南工业大学"

    data class Circle(val id: String, val name: String, val userCount: Int)

    /** 优先把河工大圈子放到第一位；接口未返回它时补一个，保证默认查询不跑偏。 */
    fun preferHaut(circles: List<Circle>): List<Circle> {
        val hit = circles.firstOrNull { it.id == HAUT_CIRCLE_ID || it.name.contains("河南工业大学") }
            ?: Circle(HAUT_CIRCLE_ID, HAUT_CIRCLE_NAME, 0)
        return listOf(hit) + circles.filter { it.id != hit.id }
    }
    data class Feed(
        val id: String,
        val content: String,
        val author: String,
        val circle: String,
        val exposure: Int,
        val comments: Int,
        val timeMs: Long,
        val avatar: String,
        val images: List<String> = emptyList(),
        val reposts: Int = 0,
        val userId: String = ""
    )

    private fun fullUrl(raw: String): String {
        val t = raw.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.startsWith("//") -> "https:$t"
            t.isEmpty() -> ""
            else -> "https://$t"
        }
    }

    private fun pictures(src: JSONObject): List<String> {
        val arr = src.optJSONObject("picFeed")?.optJSONArray("pics") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("bp").ifBlank { o.optString("rp") }.ifBlank { o.optString("tp") }
            if (url.isNotBlank()) out.add(fullUrl(url))
        }
        return out
    }

    private fun parseFeed(src: JSONObject, defaultCircle: String = ""): Feed? {
        val id = src.optString("feedId")
        val text = src.optString("content").trim()
        if (id.isEmpty()) return null
        val circle = src.optJSONObject("circle")?.optString("circleName").orEmpty()
        return Feed(
            id = id,
            content = text,
            author = src.optString("userName").ifEmpty { "狐友用户" },
            circle = circle.ifEmpty { defaultCircle }.ifEmpty { "狐友" },
            exposure = src.optInt("exposureCount"),
            comments = src.optInt("commentCount"),
            timeMs = src.optLong("score"),
            avatar = fullUrl(src.optString("avatar")),
            images = pictures(src),
            reposts = src.optInt("repostCount"),
            userId = src.optString("userId")
        )
    }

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
        // v8/circle/feed/list 成功时只回 {"data":{"feedList":[...]}}，没有 status 字段。
        val arr = obj.optJSONObject("data")?.optJSONArray("feedList") ?: return emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val src = arr.optJSONObject(i)?.optJSONObject("sourceFeed") ?: return@mapNotNull null
            parseFeed(src)
        }
    }.getOrDefault(emptyList())

    /** 解析 `/v7/feeds/show` 的详情；详情允许正文为空（纯图片帖），但 feedId 必须在。 */
    fun detail(json: String): Feed? = runCatching {
        val root = JSONObject(json)
        val data = root.optJSONObject("data")
        val src = data?.optJSONObject("sourceFeed") ?: root.optJSONObject("sourceFeed")
        if (src == null) null else parseFeed(src)
    }.getOrNull()

    fun feedUrl(feedId: String): String = "https://h5-ol.sns.sohu.com/hy-moyukik-h5/share/feed/$feedId"
}
