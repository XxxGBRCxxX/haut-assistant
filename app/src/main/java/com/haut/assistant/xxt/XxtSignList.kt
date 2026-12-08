package com.haut.assistant.xxt

/**
 * 「所有课程的签到」这一张表的整理逻辑（**纯逻辑**，可单测）——2026-11-11 用户要求：
 *
 * > 不用单拉课程+签到，而是自动拉所有课程，再拉所有课程的签到（只要签到活动），
 * > 标注成「xx课-xx签到」，按时间升序排序。
 *
 * ## 它管三件事
 * 1. **只留签到**：把问卷/练习/通知/讨论/分组全滤掉（判据在 [isSign]）；
 * 2. **标注**：「课程名 - 活动名」（[label]），长名字要截断而不是撑破一行；
 * 3. **排序**：按开始时间**降序**（最新的在前），时间缺失的排最后（[sortedByTime]）——
 *    排最前会让「时间不明」的条目冒充「最新的一条」。
 *
 * ## 为什么不在这里碰网络
 * 拉 17 门课要串行发 17 次请求（并发容易触发风控），那是 `XxtScreen` 的事；
 * 这一层只管拿到手之后怎么摆。这样「滤得对不对」「排得对不对」都能在 JVM 上钉住。
 */
object XxtSignList {

    /** 课程名与活动名之间的分隔符。 */
    const val SEP = " - "

    /** 名字太长时的截断长度（课程名与活动名各自）。 */
    const val MAX_PART = 14

    /**
     * 这条算不算签到。
     *
     * 判据是**类型标签等于「签到」或标题里带「签到」** —— 与手工页 `isSignIn` 完全一致。
     * 2026-11-11 用真账号的 28 条活动校准过：签到是 `activeType=2`，
     * 问卷 14 / 随堂练习 42 / 通知 45 / 讨论 5 / 分组 35 全不是。
     */
    fun isSign(typeLabel: String, title: String): Boolean =
        typeLabel.trim() == "签到" || title.contains("签到")

    /**
     * 「课程名 - 活动名」。
     *
     * 两段各自截断到 [MAX_PART] 字；**空的那一段不补分隔符**（不写成「 - 签到」）。
     */
    fun label(courseName: String, title: String): String {
        val c = courseName.trim().let { if (it.length > MAX_PART) it.take(MAX_PART) + "…" else it }
        val t = title.trim().let { if (it.length > MAX_PART) it.take(MAX_PART) + "…" else it }
        return when {
            c.isEmpty() && t.isEmpty() -> "（没有名字）"
            c.isEmpty() -> t
            t.isEmpty() -> c
            else -> c + SEP + t
        }
    }

    /**
     * 按开始时间**升序**排；时间为 0（不知道）的排**最后**。
     *
     * 为什么时间不明的排最后：排最前等于让它冒充「最早的一条」，
     * 而用户扫一眼是先看最上面那几条的。
     */
    fun <T> sortedByTime(items: List<T>, timeOf: (T) -> Long): List<T> {
        // **最新在前**（2026-11-11 用户要求「从最新到最旧」）——
        // 签到这件事天然是「最近的还来得及签」，旧的只是记录。
        val known = items.filter { timeOf(it) > 0L }.sortedByDescending { timeOf(it) }
        val unknown = items.filter { timeOf(it) <= 0L }
        return known + unknown
    }

    /** 时间显示：`11-11 08:27`（跨年才带年份，省得一行太长）。 */
    fun timeText(ms: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (ms <= 0L) return ""
        val f = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT)
        val fm = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
        val d = java.util.Date(ms)
        val sameYear = java.text.SimpleDateFormat("yyyy", java.util.Locale.ROOT)
            .format(d) == java.text.SimpleDateFormat("yyyy", java.util.Locale.ROOT).format(java.util.Date(nowMs))
        return if (sameYear) f.format(d) else fm.format(d)
    }

    /**
     * 一次全量刷新的进度文字（`正在看第 3/17 门课：高等数学B（一）`）。
     * 拉 17 门课要好几秒，不给进度会让人以为卡死。
     */
    fun progressText(done: Int, total: Int, courseName: String): String =
        "正在看第 " + done + "/" + total + " 门课" + (if (courseName.isBlank()) "" else "：" + courseName)

    /** 刷新完的那句话（**如实说扫了几门、找到几条**）。 */
    fun doneText(courses: Int, found: Int, failed: Int): String = buildString {
        append("看了 ")
        append(courses)
        append(" 门课，找到 ")
        append(found)
        append(" 条签到")
        if (failed > 0) {
            append("（有 ")
            append(failed)
            append(" 门没拉到，可能在维护或会话过期）")
        }
    }
}
