package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.CourseSection

/**
 * 课块上的第二行字（学分 · 学时）与「每周学时」的算法。
 *
 * ## 为什么是纯逻辑
 * 课表上一门课写「几学分、多少学时」是会被抄下来给同学看的，算错一次就是错一学期；
 * 所以这里的每一句都能在 JVM 单测里钉住（本文件零 Android 依赖，只 import [WeekParser]）。
 *
 * ## 学时是从哪来的：本地算的，不是教务给的
 * 教务的课表接口（`kbList`）里**没有学时字段**，只有 `xf`（学分）。所以：
 *   · 学分：用教务给的那个数（[creditText] 只负责把它写成「5 学分」这种样子）；
 *   · 学时：按**「一节 = 1 学时」**折算成**每周**学时 —— 见 [hoursText] 的 KDoc。
 * 我们不把「学分 × 16 周」那种推算出来的学期总学时当成事实写出去（那是编数据）。
 *
 * ## 跨周次的分段怎么算
 * 同一门课可能有「周一 1-2 节 1-8 周」和「周一 1-2 节 9-16 周」两段，
 * 也可能前八周每周 4 节、后八周每周 2 节。所以不是简单地把各段节数相加，
 * 而是**先按周算出每一周各有多少节**（见 [weeklyLoads]），再取其中的最少/最多：
 *   · 每周都一样 → 「4 学时/周」
 *   · 不一样     → 「2–4 学时/周」（如实给出区间，不取平均、不四舍五入）
 * 认不出周次的分段（[WeekParser] 解析失败）按**每周都上**参与计算 ——
 * 这与课表本身的行为一致（[WeekLayout.occursIn] 就是这么处理的），
 * 界面上的话不能比格子里的画法更好听。
 */
object CourseBlockText {

    /** 区间用的连接号（不是减号）：`2–4 学时/周` */
    private const val RANGE_DASH = "–"

    /**
     * 学分的人话：`"5.0"` → `5 学分`、`"3.5"` → `3.5 学分`、空串 → 空串。
     *
     * · 已经是「…学分」的原文原样返回（不写第二遍「学分」）；
     * · 认不出是数字的（教务偶尔给「5.0(考查)」这种）就原样加上「学分」，
     *   宁可难看一点，也不把不确定的东西悄悄丢掉。
     */
    fun creditText(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        if (t.contains("学分")) return t
        return numberOf(t)?.let { it + " 学分" } ?: (t + " 学分")
    }

    /**
     * 数字的美化：`"5.0"` → `"5"`、`"3.50"` → `"3.5"`、`"05"` → `"5"`。
     * 认不出是数字时回 null（调用方决定怎么兜底）。
     */
    fun numberOf(raw: String): String? {
        val v = raw.trim().toDoubleOrNull() ?: return null
        if (v <= 0.0) return null
        val hundredths = kotlin.math.round(v * 100).toLong()
        val whole = hundredths / 100
        val frac = (hundredths % 100).toInt()
        if (frac == 0) return whole.toString()
        // 3.50 与 3.5 是同一个数，都写成「3.5」；两位小数的（3.25）原样保留
        if (frac % 10 == 0) return whole.toString() + "." + (frac / 10)
        return whole.toString() + "." + frac.toString().padStart(2, '0')
    }

    /**
     * 每一周这门课有多少节（下标 = 周号，1..[WeekParser.MAX_WEEKS]）。
     * 无效分段（[CourseSection.valid] 为假）不参与 —— 它在课表上根本画不出来。
     */
    fun weeklyLoads(sections: List<CourseSection>): IntArray {
        val per = IntArray(WeekParser.MAX_WEEKS + 1)
        for (s in sections) {
            if (!s.valid) continue
            val span = s.endPeriod - s.startPeriod + 1
            if (span <= 0) continue
            val weeks = WeekParser.weeks(s.weeks)
            if (weeks.isEmpty()) {
                // 空串/认不出 = 每周都上（与课表格子的画法一致）
                for (k in 1..WeekParser.MAX_WEEKS) per[k] += span
            } else {
                for (k in weeks) if (k in 1..WeekParser.MAX_WEEKS) per[k] += span
            }
        }
        return per
    }

    /**
     * 每周学时的区间（最少, 最多）。算不出（没有可用分段）时回 null。
     * 只看**这门课真的会上的那些周**，没课的周不算 0 学时。
     */
    fun weeklyHours(sections: List<CourseSection>): Pair<Int, Int>? {
        val used = weeklyLoads(sections).drop(1).filter { it > 0 }
        if (used.isEmpty()) return null
        return used.min() to used.max()
    }

    /**
     * 每周学时的人话：`4 学时/周`、`2–4 学时/周`；算不出时回空串
     * （界面上什么都不写，而不是写「学时 —」）。
     */
    fun hoursText(sections: List<CourseSection>): String {
        val (lo, hi) = weeklyHours(sections) ?: return ""
        val core = if (lo == hi) "$hi" else "$lo$RANGE_DASH$hi"
        return "$core 学时/周"
    }

    /**
     * 课块第二行的整串：`5 学分 · 4 学时/周`。
     * 两样都没有就回空串（这一行整个不显示，不留一行空行把课名顶上去）。
     */
    fun subtitle(credit: String, sections: List<CourseSection>): String {
        val parts = ArrayList<String>(2)
        val c = creditText(credit)
        if (c.isNotEmpty()) parts.add(c)
        val h = hoursText(sections)
        if (h.isNotEmpty()) parts.add(h)
        return parts.joinToString(" · ")
    }

    /** 详情页上「每周学时」那一行必须带的口径说明：把「本地算的」这件事说清。 */
    fun hoursNote(): String =
        "每周学时是按「一节 = 1 学时」数出来的：教务的课表接口不给学时字段，" +
            "这里不拿「学分 × 周数」那种推算当事实。跨周次的分段（比如前八周每周四节、" +
            "后八周每周两节）会写成区间。"
}
