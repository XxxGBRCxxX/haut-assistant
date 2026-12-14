package com.haut.assistant.grab

import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course

/**
 * **选课冲突预演**（2026-11-30 用户要求）。
 *
 * ## 解决什么
 * 选课那几天最怕的是：看上一门课，点下去才发现和自己已经选的时间撞了；
 * 或者周次错开（第 1-8 周撞、第 9-16 周不撞）—— 那种「部分周才撞」的情况
 * 教务的提示往往一句话带过，容易看漏。这里在**点之前**把冲突按周列清楚。
 *
 * ## 判据
 * 撞课要**同时**满足两条：
 * 1. **同一天**且**节次区间有交叠**（`[a1,a2]` 与 `[b1,b2]` 有交集）；
 * 2. **周次集合有交集**（空周次按「每周」算，与课表网格同一口径）。
 *
 * 只有一条不算冲突：周次错开的课表完全可以排在同一节。
 *
 * ## 为什么单独一层
 * 判定是纯计算（课表 → 冲突列表），抽出来能单测；界面上只负责把结果画成几行。
 */
object ConflictPreview {

    /** 一次撞课。 */
    data class Hit(
        /** 撞上的那门课。 */
        val courseName: String,
        val day: Int,
        /** 已有课占的节次。 */
        val startPeriod: Int,
        val endPeriod: Int,
        /** 真正重叠的周次（升序）；空表示「每周」都撞，或者周次认不出（看 [weeksUnknown]）。 */
        val weeks: List<Int>,
        /** 教室（拿不到就空串）。 */
        val room: String,
        /**
         * 这次撞击里有一边的周次**认不出**（2026-12-14）。
         *
         * 判据照旧按「撞」算（宁可多提醒一次），但总结那句不能再说
         * 「只是这几周撞，其余周次可以上」—— 我们根本不知道是哪些周。
         */
        val weeksUnknown: Boolean = false
    )

    /** 节次区间有没有交叠。 */
    fun overlap(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Boolean =
        aStart <= bEnd && bStart <= aEnd

    /** 周次集合有没有交集；任一边为空集合（表示「每周」）就算撞。 */
    fun weeksOverlap(a: Set<Int>, b: Set<Int>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return true
        return a.any { b.contains(it) }
    }

    /**
     * 预演：把「某天某节某周次」这门待选课，与已有课表逐段比。
     *
     * @param weeks 待选课的周次原文（`1-8,10-16`），空串 = 每周
     */
    fun check(
        existing: List<Course>,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: String
    ): List<Hit> {
        if (day !in 1..7 || startPeriod < 1 || endPeriod < startPeriod) return emptyList()
        val wantWeeks = WeekParser.weeks(weeks)
        val wantUnknown = weeks.isNotBlank() && wantWeeks.isEmpty()
        val out = ArrayList<Hit>()
        for (c in existing) {
            for (s in c.sections) {
                if (s.day != day) continue
                if (!overlap(startPeriod, endPeriod, s.startPeriod, s.endPeriod)) continue
                val haveWeeks = WeekParser.weeks(s.weeks)
                val haveUnknown = s.weeks.isNotBlank() && haveWeeks.isEmpty()
                if (!weeksOverlap(wantWeeks, haveWeeks)) continue
                // 真正重叠的周次：两边都有具体周次时给交集；任一边是「每周」就给空（表示每周）
                val common = if (wantWeeks.isEmpty() || haveWeeks.isEmpty()) emptyList()
                else wantWeeks.intersect(haveWeeks).sorted()
                out.add(
                    Hit(
                        courseName = c.name,
                        day = s.day,
                        startPeriod = s.startPeriod,
                        endPeriod = s.endPeriod,
                        weeks = common,
                        room = s.room,
                        weeksUnknown = wantUnknown || haveUnknown
                    )
                )
            }
        }
        return out
    }

    /** 一行字：`高等数学（1-2 节 · 第 1-8 周 · 教三楼305）`。 */
    fun lineOf(hit: Hit): String {
        val period = hit.startPeriod.toString() + "-" + hit.endPeriod + " 节"
        val weeks = when {
            hit.weeks.isNotEmpty() -> "第 " + compactWeeks(hit.weeks) + " 周"
            hit.weeksUnknown -> "周次认不出，按每周撞算"
            else -> "每周"
        }
        return hit.courseName + "（" + period + " · " + weeks +
            (if (hit.room.isBlank()) "" else " · " + hit.room) + "）"
    }

    /** 把周次压成 `1-8,10` 这种紧凑写法（连续三段以上才用短横）。 */
    fun compactWeeks(weeks: List<Int>): String {
        if (weeks.isEmpty()) return ""
        val sorted = weeks.distinct().sorted()
        val sb = StringBuilder()
        var i = 0
        while (i < sorted.size) {
            var j = i
            while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
            if (sb.isNotEmpty()) sb.append(',')
            if (j - i >= 2) sb.append(sorted[i]).append('-').append(sorted[j])
            else for (k in i..j) {
                if (k > i) sb.append(',')
                sb.append(sorted[k])
            }
            i = j + 1
        }
        return sb.toString()
    }

    /**
     * 一句总结：没有冲突 / 撞了几门 / 只在某几周撞。
     *
     * 2026-12-14 修掉的那句谎：旧实现只要**有一条**给出了具体重叠周次，就说
     * 「只是这几周撞，其余周次可以上」—— 而同一个列表里可能还有一条是**每周都撞**，
     * 或者周次根本认不出。现在按三种情况分开说，不含糊。
     */
    fun summary(hits: List<Hit>, wantWeeks: String): String {
        if (hits.isEmpty()) return "没有冲突：这段时间是空的。"
        val head = "撞了 " + hits.size + " 段：" + hits.joinToString("；") { lineOf(it) }
        val everyWeek = hits.any { it.weeks.isEmpty() && !it.weeksUnknown }
        val someUnknown = hits.any { it.weeksUnknown }
        val tail = StringBuilder()
        if (everyWeek) tail.append("其中有的课每周都上 —— 换掉它整学期都撞。")
        if (someUnknown) tail.append("有的周次教务写得认不出，按会撞算，点之前先在课表里核一眼。")
        if (!everyWeek && !someUnknown) tail.append("只是这几周撞，其余周次可以上。")
        return head + "。" + tail
    }
}
