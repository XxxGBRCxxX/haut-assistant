package com.haut.assistant.campus

/**
 * 从网页地址或请求体里认出 U校园 的「课程资源 ID」（2026-12-14，纯逻辑）。
 *
 * ## 为什么要它
 *
 * `ucloud.unipus.cn` 的课程列表接口必须带 `courseResourceId`，而「列出我的全部课程」
 * 那个接口对学生身份是 `permission denied`（2026-12-14 实测）。所以这个 ID 只能从
 * **用户自己进课程时产生的网络流量**里捡回来 —— 手粘是最后的兜底，不是办法。
 *
 * ## 认哪几种写法（都来自实测过的页面与请求）
 *
 * | 形态 | 例子 |
 * | --- | --- |
 * | 查询串 | `…/default?courseResourceId=20001217658` |
 * | JSON 体 | `{"courseResourceId":"20001217658","courseId":…}` |
 * | JSON 数字 | `{"courseResourceId":20001217658}` |
 * | 路径段 | `…/courseResourceId/20001217658` |
 * | 元信息接口 | `…/api/cmgt/course/getCourseResourceInfoById/20001217658` |
 *
 * ## 边界
 *
 * - **只认纯数字**（U校园 的 ID 一律数字）；认不出回空串，绝不猜一个出来。
 * - 多个命中时取**第一个**（同一次页面加载里它们通常就是同一个课程）。
 * - 长度 5–20 位：太短像别的参数，太长不像 ID。
 */
object UnipusCourseId {

    /** 太短的多半是别的参数（例如 `?courseResourceId=1` 是筛选值），太长不像 ID。 */
    private const val MIN_LEN = 5
    private const val MAX_LEN = 20

    /** URL 里认 ID（查询串 / 路径 / 元信息接口三种写法）。 */
    fun fromUrl(url: String): String {
        if (url.isBlank()) return ""
        queryValue(url, "courseResourceId").let { if (it.isNotEmpty()) return it }
        pathAfter(url, "courseResourceId/").let { if (it.isNotEmpty()) return it }
        pathAfter(url, "getCourseResourceInfoById/").let { if (it.isNotEmpty()) return it }
        return ""
    }

    /**
     * 在一段任意文本（请求体、地址）里认 ID：先找 `courseResourceId` 这个键，
     * 再看它后面第一个数字串。找不到回空串。
     */
    fun fromText(text: String): String {
        if (text.isBlank()) return ""
        fromUrl(text).let { if (it.isNotEmpty()) return it }
        val key = "courseResourceId"
        var at = text.indexOf(key)
        while (at >= 0) {
            var i = at + key.length
            // 跳过 " / ' / 空白 / : / = 这些分隔符，然后读数字串
            while (i < text.length && !text[i].isDigit()) {
                if (text[i].isLetter() && text[i] != 'e' && text[i] != 'E') break
                i++
            }
            val d = digitsAt(text, i)
            if (d.isNotEmpty()) return d
            at = text.indexOf(key, at + key.length)
        }
        return ""
    }

    /** 这串东西长得像不像课程资源 ID。 */
    fun looksLikeId(s: String): Boolean {
        val t = s.trim()
        return t.length in MIN_LEN..MAX_LEN && t.all { it.isDigit() }
    }

    internal fun digitsAt(text: String, start: Int): String {
        var i = start
        val sb = StringBuilder()
        while (i < text.length && text[i].isDigit()) {
            sb.append(text[i])
            i++
        }
        val d = sb.toString()
        return if (looksLikeId(d)) d else ""
    }

    internal fun queryValue(url: String, key: String): String {
        val q = url.indexOf('?')
        if (q < 0) return ""
        val seg = url.substring(q + 1)
        seg.split('&').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq).equals(key, ignoreCase = true)) {
                val v = pair.substring(eq + 1).trim()
                if (looksLikeId(v)) return v
            }
        }
        return ""
    }

    internal fun pathAfter(text: String, marker: String): String {
        val at = text.indexOf(marker, ignoreCase = true)
        if (at < 0) return ""
        return digitsAt(text, at + marker.length)
    }
}
