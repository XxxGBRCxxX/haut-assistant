package com.haut.assistant.campus

/**
 * 「最近进过的课程」小本子（2026-12-14，纯逻辑）。
 *
 * ## 为什么要它
 *
 * 课程资源 ID 现在是在内嵌网页里**自动捡**的（见 `platform/UnipusCapture.kt`）。
 * 只记一个的话，用户进第二门课就把第一门覆盖掉了 —— 而课程列表接口只认「一门课的 ID」，
 * 想来回看两门课就得再进一次网页。所以把捡到的 ID 全记下来，界面上给成一行可点的标签。
 *
 * ## 存法（写死在 [encode] / [parse] 里，改格式要两边一起改）
 *
 * 一条一行：`<ID>|<毫秒时间戳>`。空行、认不出的一律**丢掉不猜** —— 坏记录比丢记录更麻烦
 * （解不出来的记录会被当成「ID」拿去请求，页面只会显示一个莫名其妙的失败）。
 *
 * ## 边界
 *
 * - 只收**纯数字 5–20 位**（与 [UnipusCourseId] 同一条判据，走 [UnipusCourseId.looksLikeId]）；
 * - 去重：同一个 ID 只留一条，按**最近一次进课**的时间排在最前；
 * - 上限 [MAX] 条，超了从最旧的丢；
 * - 全部条目都是坏记录时回空表（不是回一条空 ID）。
 */
object UnipusIdBook {

    /** 最多记几条。够覆盖一学期的课，又不至于把偏好撑大。 */
    const val MAX = 10

    /** 一条记录 = 课程资源 ID + 最近一次进课的时刻（毫秒）。 */
    data class Entry(val id: String, val at: Long)

    /** 存进偏好的原始文本 → 条目表（新的在前，坏行丢弃）。 */
    fun parse(raw: String): List<Entry> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Entry>()
        raw.split('\n').forEach { line ->
            val t = line.trim()
            if (t.isEmpty()) return@forEach
            val bar = t.lastIndexOf('|')
            if (bar <= 0) return@forEach
            val id = t.substring(0, bar).trim()
            val ts = t.substring(bar + 1).trim().toLongOrNull() ?: return@forEach
            if (!UnipusCourseId.looksLikeId(id)) return@forEach
            if (out.any { it.id == id }) return@forEach
            out.add(Entry(id, ts))
            if (out.size >= MAX) return@forEach
        }
        return out.sortedByDescending { it.at }
    }

    /** 条目表 → 存进偏好的文本（坏条目先滤掉，保证 [parse] 一定能读回来）。 */
    fun encode(list: List<Entry>): String = list
        .filter { UnipusCourseId.looksLikeId(it.id) }
        .sortedByDescending { it.at }
        .take(MAX)
        .joinToString("\n") { it.id + "|" + it.at }

    /** 把一次新捡到的 ID 记进来：已在表里的提到最前并刷新时间，超上限丢最旧。 */
    fun add(raw: String, id: String, at: Long): String {
        val v = id.trim()
        if (!UnipusCourseId.looksLikeId(v)) return raw
        val keep = parse(raw).filterNot { it.id == v }
        return encode((listOf(Entry(v, at)) + keep).take(MAX))
    }

    /** 删掉一条（用户说「忘掉这门课」时用）。 */
    fun remove(raw: String, id: String): String =
        encode(parse(raw).filterNot { it.id == id.trim() })

    /** 只取 ID（界面画标签用），新的在前。 */
    fun ids(raw: String): List<String> = parse(raw).map { it.id }

    /** 表里最靠前那个 ID（没有回空串）。 */
    fun latest(raw: String): String = ids(raw).firstOrNull().orEmpty()
}
