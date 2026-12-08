package com.haut.assistant.xxt

import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 学习通签到日志（**纯逻辑**，可单测）——2026-11-19 用户要求：
 *
 * > 学习通底部导航栏增加日志模块
 *
 * ## 记什么
 * 每次**批量签到**存一条：什么时候、哪个活动、哪些账号成功/跳过/失败、一句话汇总。
 * 单账号签到不记 —— 那是「我点了一下」，没有回顾价值；
 * 批量签才需要「刚才到底帮谁签上了」这个凭证。
 *
 * ## 存哪
 * `filesDir/xxt_log.jsonl`，一行一条 JSON，追加写。与跑步日志同一套思路
 * （`RunLog`）：一学期几百条也不会慢，坏行跳过不影响别的行。
 */
object XxtLog {

    /** 一条批量签到记录。 */
    data class Entry(
        /** 什么时候。 */
        val atMs: Long,
        /** 活动 id。 */
        val activeId: String,
        /** 课程名（能拿到就写，拿不到空着）。 */
        val courseName: String = "",
        /** 成功几个。 */
        val ok: Int = 0,
        /** 跳过几个（没有这门课）。 */
        val skip: Int = 0,
        /** 失败几个。 */
        val fail: Int = 0,
        /** 逐行明细（`张三 成功` 这种），最多存 20 行。 */
        val lines: List<String> = emptyList()
    )

    /** 一条 JSON。 */
    fun encode(e: Entry): String = JSONObject().apply {
        put("t", e.atMs)
        put("a", e.activeId)
        put("c", e.courseName)
        put("ok", e.ok)
        put("sk", e.skip)
        put("fa", e.fail)
        put("l", org.json.JSONArray(e.lines.take(20)))
    }.toString()

    /** 解析一行；坏行回 null。 */
    fun parse(line: String): Entry? {
        val s = line.trim()
        if (s.isEmpty() || !s.startsWith("{")) return null
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return null
        val at = o.optLong("t", 0L)
        if (at <= 0L) return null
        val arr = o.optJSONArray("l")
        val lines = ArrayList<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                if (v.isNotBlank()) lines.add(v)
            }
        }
        return Entry(
            atMs = at,
            activeId = o.optString("a"),
            courseName = o.optString("c"),
            ok = o.optInt("ok", 0),
            skip = o.optInt("sk", 0),
            fail = o.optInt("fa", 0),
            lines = lines
        )
    }

    /** 整批解析。 */
    fun parseAll(text: String): List<Entry> = text.split('\n').mapNotNull { parse(it) }

    /** 标题：`11-19 20:15 · 高等数学 · 活动 26111917451590201`。 */
    fun title(e: Entry): String {
        val whenText = SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(Date(e.atMs))
        val course = e.courseName.ifBlank { "未知课程" }
        return whenText + " · " + course + " · 活动 " + e.activeId
    }

    /** 副标题：`成功 3 个，跳过 1 个，失败 0 个`。 */
    fun subtitle(e: Entry): String {
        val sb = StringBuilder()
        sb.append("成功 ").append(e.ok).append(" 个")
        if (e.skip > 0) sb.append("，跳过 ").append(e.skip).append(" 个")
        if (e.fail > 0) sb.append("，失败 ").append(e.fail).append(" 个")
        return sb.toString()
    }

    /** 从 BatchSign 的行结果汇总出这条记录。 */
    fun of(atMs: Long, activeId: String, courseName: String, rows: List<BatchSign.Row>): Entry =
        Entry(
            atMs = atMs,
            activeId = activeId,
            courseName = courseName,
            ok = rows.count { it.kind == BatchSign.Kind.OK },
            skip = rows.count { it.kind == BatchSign.Kind.SKIPPED_NO_COURSE },
            fail = rows.count { it.kind == BatchSign.Kind.FAILED },
            lines = rows.map { BatchSign.line(it) }
        )

    /** 存一条（上限 500 条，超了整份重写只留最近的）。 */
    fun append(ctx: android.content.Context, e: Entry) {
        runCatching {
            val f = File(ctx.filesDir, FILE_NAME)
            f.appendText(encode(e) + "\n")
            if (f.length() > 200_000L) {
                val keep = parseAll(f.readText()).sortedByDescending { it.atMs }.take(500)
                f.writeText(keep.sortedBy { it.atMs }.joinToString("") { encode(it) + "\n" })
            }
        }
    }

    /** 读全部（新的在前）。 */
    fun all(ctx: android.content.Context): List<Entry> {
        val f = File(ctx.filesDir, FILE_NAME)
        if (!f.isFile) return emptyList()
        return parseAll(runCatching { f.readText() }.getOrDefault(""))
            .sortedByDescending { it.atMs }
    }

    /** 清空。 */
    fun clear(ctx: android.content.Context) {
        runCatching { File(ctx.filesDir, FILE_NAME).delete() }
    }

    const val FILE_NAME = "xxt_log.jsonl"
}