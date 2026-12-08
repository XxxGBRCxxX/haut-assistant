package com.haut.assistant.xxt

/**
 * **作业与课表对齐 + 考勤统计（本机日志）**（2026-11-30 用户要求）。
 *
 * ## 为什么考勤只能靠本机日志
 * 学习通的活动列表接口（`courseactivelist`）今天实测被限流：
 * `{"result":0,"code":"API_ACCESS_BLOCKED","errorMsg":"您已被限制访问，解除时间 2026-12-01 13:56:35"}`。
 * 也就是说「查全班的签到记录」这条路现在走不通，还会**加剧限流**。
 * 所以考勤统计只统计**这个 App 帮你签过的那些**（本机 `xxt_log.jsonl`），
 * 界面上把口径写清楚 —— 不把「本机签了几次」说成「你出勤了几次」。
 *
 * ## 作业与课表对齐的判据
 * 两边名字写法不一样（教务：`高等数学A`；学习通：`高等数学A(2026秋)`），所以：
 * 1. 先把两边的**括号内容、空白、全角空格**去掉；
 * 2. 去掉后再比：完全相等 → 一边包含另一边（长度差 ≤ 4 才算，避免「物理」包含「物理学」这种误配）；
 * 3. 还不行就回 null —— **宁可不显示，也不把作业挂到错的课上**。
 */
object XxtAlign {

    /** 归一化：去括号（含中文括号）内容、去空白、字母小写。 */
    fun normalize(name: String): String {
        var s = name.trim()
        s = s.replace(Regex("[（(][^）)]*[）)]"), "")
        s = s.replace(Regex("\\s+"), "")
        s = s.replace("\u3000", "")
        return s.lowercase()
    }

    /**
     * 在课表课程名里找与学习通课程名对应的那一个。
     *
     * @return 命中的下标；认不出回 null
     */
    fun matchIndex(xxtCourse: String, timetableNames: List<String>): Int? {
        val want = normalize(xxtCourse)
        if (want.isBlank()) return null
        val norm = timetableNames.map { normalize(it) }
        // ① 完全相同
        norm.indexOfFirst { it == want }.let { if (it >= 0) return it }
        // ② 一边包含另一边，且长度差 ≤ 4
        var best = -1
        var bestLen = Int.MAX_VALUE
        for ((i, n) in norm.withIndex()) {
            if (n.isBlank()) continue
            val contains = n.contains(want) || want.contains(n)
            if (!contains) continue
            val diff = Math.abs(n.length - want.length)
            // 阈值 3：命名法实测「材料专业导论」vs「材料专业导论A」差 1 要认，
            // 而「物理」vs「物理化学实验」差 4 必须不认（差 4 就不是同一门课了）
            if (diff > 3) continue
            if (n.length < bestLen) { best = i; bestLen = n.length }
        }
        return if (best >= 0) best else null
    }

    /** 一门课的作业概况：`未交 2 项 · 共 5 项`。 */
    fun courseTaskLine(tasks: List<XxtWorkText.Task>): String {
        if (tasks.isEmpty()) return "这门课没有作业/考试"
        val todo = tasks.count { it.todo }
        return if (todo > 0) "未交 " + todo + " 项 · 共 " + tasks.size + " 项"
        else "都交了（共 " + tasks.size + " 项）"
    }

    // ────────────────────────── 考勤（本机签到日志） ──────────────────────────

    /** 考勤统计结果。 */
    data class Attendance(
        /** 一共签过几场（本机记录的场次数）。 */
        val sessions: Int = 0,
        /** 成功人次（一场里帮 N 个人签就是 N）。 */
        val okCount: Int = 0,
        val failCount: Int = 0,
        /** 按课程分组：课程名 → 场次。 */
        val byCourse: List<Pair<String, Int>> = emptyList(),
        /** 最近一次签到的时刻（0 = 没有）。 */
        val lastAtMs: Long = 0L
    ) {
        val hasData: Boolean get() = sessions > 0
    }

    /**
     * 从本机签到日志汇总。
     *
     * @param fromMs 只看这个时刻之后的（一般给本学期开学）；0 = 全部
     */
    fun attendance(entries: List<XxtLog.Entry>, fromMs: Long = 0L): Attendance {
        val use = entries.filter { it.atMs >= fromMs }
        if (use.isEmpty()) return Attendance()
        val ok = use.sumOf { it.ok }
        val fail = use.sumOf { it.fail }
        val byCourse = use
            .filter { it.courseName.isNotBlank() }
            .groupBy { it.courseName }
            .map { (k, v) -> k to v.size }
            .sortedByDescending { it.second }
        return Attendance(
            sessions = use.size,
            okCount = ok,
            failCount = fail,
            byCourse = byCourse,
            lastAtMs = use.maxOf { it.atMs }
        )
    }

    /** 口径说明：**不许**把这句写成「你的出勤率」。 */
    const val ATTENDANCE_WHY =
        "只统计这个应用帮你签过的场次（本机日志）。学习通的活动列表接口这几天被限流，" +
            "查不到全班的签到记录，所以这里只报签过几场、成功几次，不折算成比例。"
}
