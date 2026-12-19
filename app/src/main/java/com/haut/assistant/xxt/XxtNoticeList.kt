package com.haut.assistant.xxt

import org.json.JSONObject

/**
 * **学习通收件箱（通知中心）的解析规则**。
 *
 * ## 接口是从哪儿来的（2026-12-13 实测）
 *
 * `https://i.chaoxing.com/base?ws=1` 的左侧菜单里，收件箱那一项的真实地址是
 * `https://notice.chaoxing.com/pc/notice/myNotice?s=<一串>`（`s` 每次登录变）。
 * 打开那个页面后，真正的数据接口是：
 *
 * ```
 * GET https://notice.chaoxing.com/pc/notice/getNoticeList
 * Cookie: <学习通登录态>
 * ```
 *
 * 回包（UTF-8 JSON，实测 98,933 字节、20 条）：
 *
 * ```json
 * {"status":true,"notices":{"lastPage":0,"lastGetId":"…","list":[
 *   {"uuid":"$CACG$…","title":"作业:《高等数学B（一）》第10次作业",
 *    "content":"课程名称：高等数学B（一）\r作业名称：第10次作业\r截止时间：2026-12-13 22:00",
 *    "sendTime":"2026-12-11 22:59:39","isread":1,"sourceType":14,
 *    "attachment":"[{\"att_web\":{\"examOrWork\":\"work\",\"url\":\"https://…\"}}]"}
 * ]}}
 * ```
 *
 * 所以 [LIST_URL] 与字段名都是**照实际回包写的**，不是猜的。
 *
 * ## 为什么在这里只做「解析」，不做网络
 * 网络那一步在 [com.haut.assistant.net.api.XxtNoticeApi]；解析写成纯函数才好钉单测
 * （回包里 `attachment` 是**字符串套 JSON**、`content` 用 `\r` 分行，这两点都很容易写错）。
 */
object XxtNoticeList {

    /** 数据接口（实测可用）。 */
    const val LIST_URL = "https://notice.chaoxing.com/pc/notice/getNoticeList"

    /** 一条通知。 */
    data class Notice(
        val id: String,
        val title: String,
        /** 作业 / 考试 / 通知 */
        val kind: String,
        /** 服务器给的下发时刻原文，例如 `2026-12-11 22:59:39`。 */
        val time: String,
        val read: Boolean,
        val course: String,
        /** 作业/考试的直达地址（`attachment.att_web.url`）；通知类为空。 */
        val url: String,
        /** 正文里的截止时刻（抠不到就是空串，**不编**）。 */
        val deadline: String,
        /** 正文原文（`\r` 已换成换行）。 */
        val content: String
    )

    /** 一页收件箱结果：当前页 + 下一页游标。 */
    data class Page(
        val notices: List<Notice> = emptyList(),
        val lastId: String = "",
        val lastPage: Boolean = false
    ) {
        val hasMore: Boolean get() = !lastPage && lastId.isNotBlank()
    }

    /** 解析整包。**认不出的条目直接跳过**，绝不拿默认值凑数。 */
    fun parse(json: String): List<Notice> = parsePage(json).notices

    /** 解析一页，同时保留 `lastGetId`/`lastPage` 供翻页。 */
    fun parsePage(json: String): Page {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return Page()
        val holder = root.optJSONObject("notices") ?: return Page()
        val arr = holder.optJSONArray("list") ?: return Page()
        val out = ArrayList<Notice>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title").trim()
            if (title.isBlank()) continue
            var content = o.optString("content")
                .replace("\\r\\n", "\n").replace("\\r", "\n")
                .replace("\r\n", "\n").replace('\r', '\n').trim()
            content = content.replace("&nbsp;", " ")
            val att = attachOf(o.optString("attachment"))
            out.add(
                Notice(
                    id = o.optString("uuid").ifBlank { o.optString("idCode") },
                    title = title,
                    kind = kindOf(title, content, att.first),
                    time = o.optString("sendTime").ifBlank { o.optString("completeTime") },
                    read = o.optInt("isread", 0) == 1,
                    course = courseOf(content),
                    url = att.second,
                    deadline = deadlineOf(content),
                    content = content
                )
            )
        }
        val lp = holder.opt("lastPage")
        val lastPage = lp == true || lp?.toString()?.trim() == "1" ||
            lp?.toString()?.trim()?.equals("true", true) == true
        val lastId = holder.optString("lastGetId").ifBlank { holder.optString("lastId") }
        return Page(notices = out, lastId = lastId, lastPage = lastPage)
    }

    /** JSON 不是收件箱回包（没有 notices.list）时回 null，方便 API 决定是否走旧接口兜底。 */
    fun parsePageOrNull(json: String): Page? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val holder = root.optJSONObject("notices") ?: return null
        if (holder.optJSONArray("list") == null) return null
        return parsePage(json)
    }

    /**
     * `attachment` 是**字符串**（里面才是 JSON 数组）。回 (examOrWork, url)。
     *
     * 实测形态：`[{"att_web":{"examOrWork":"work","url":"https://…"}}]`。
     * 解析失败一律回空 —— 宁可少一个「点开」按钮，也不要拼出一个错地址。
     */
    fun attachOf(raw: String): Pair<String, String> {
        if (raw.isBlank()) return "" to ""
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return "" to ""
        for (i in 0 until arr.length()) {
            val web = arr.optJSONObject(i)?.optJSONObject("att_web") ?: continue
            val kind = web.optString("examOrWork")
            val url = web.optString("url")
            if (url.isNotBlank()) return kind to url
        }
        return "" to ""
    }

    /** 判类型：先看附件里的 `examOrWork`，再看标题，最后看正文。 */
    fun kindOf(title: String, content: String, attachKind: String): String = when {
        attachKind.equals("exam", true) -> "考试"
        attachKind.equals("work", true) -> "作业"
        title.contains("考试") -> "考试"
        title.contains("作业") -> "作业"
        content.contains("考试") && !content.contains("作业") -> "考试"
        else -> "通知"
    }

    /** 正文里「课程名称：X」那一行。 */
    fun courseOf(content: String): String {
        for (line in content.split('\n')) {
            val t = line.trim()
            if (t.startsWith("课程名称")) {
                val v = t.substringAfter('：', "").ifBlank { t.substringAfter(':', "") }
                if (v.isNotBlank()) return v.trim()
            }
        }
        return ""
    }

    /**
     * 正文里的截止时刻。
     *
     * 只认三种写法（实测回包里就是这几种）：
     * `截止时间：2026-12-13 22:00`、`截止时间：12-13 22:00`、`结束时间：2026-12-20 23:55`。
     * **认不出回空串** —— 界面上就不显示这一行，不拿「还剩两天」去猜。
     */
    fun deadlineOf(content: String): String {
        val full = Regex("(?:截止|结束)时间\\s*[：:]\\s*(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2})")
        full.find(content)?.let { return it.groupValues[1] }
        val short = Regex("(?:截止|结束)时间\\s*[：:]\\s*(\\d{2}-\\d{2} \\d{2}:\\d{2})")
        short.find(content)?.let { return it.groupValues[1] }
        return ""
    }

    /** 未读数。 */
    fun unread(list: List<Notice>): Int = list.count { !it.read }

    /** 顶栏那一行汇总。空表也要说人话。 */
    fun summary(list: List<Notice>): String {
        if (list.isEmpty()) return "收件箱里没有取到通知"
        val work = list.count { it.kind == "作业" }
        val exam = list.count { it.kind == "考试" }
        return "共 " + list.size + " 条（作业 " + work + " · 考试 " + exam + " · 未读 " + unread(list) + "）"
    }

    /** 一行文字：`[作业] 标题 · 截止 …`。 */
    fun line(n: Notice): String {
        val head = "[" + n.kind + "] " + n.title
        return if (n.deadline.isBlank()) head else head + " · 截止 " + n.deadline
    }
}
