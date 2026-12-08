package com.haut.assistant.ui.timetable

import com.haut.assistant.core.time.TimeEngine

/**
 * 课间（两节之间的休息）的判据：哪两节之间有休息、算哪一档、界面上那一行写什么。
 *
 * ## 为什么不写一张死的时间表
 * 本校不同楼、不同学期的作息可以不一样，用户可以自己改 [TimeEngine.TimeRule]
 * （改上午基准时间、单节时长、两种课间分钟数）。所以课间**必须**从规则现算：
 * 拿 [TimeEngine.buildSlots] 里每一节的自然起止时刻相减，差多少就是多少。
 * 写死「第 2 节后有 5 分钟」在用户改过规则之后就会和左侧时间栏自相矛盾。
 *
 * ## 三档
 *   · [Kind.SHORT] 小课间 —— 同一半天段里两节之间那几分钟（默认 5 分钟）；
 *   · [Kind.LONG] 大课间 —— 空档够得上「不同课程之间」那档（默认 20 分钟）；
 *   · [Kind.REST] 长休息 —— 一小时以上，实际就是午休与晚饭。
 *
 * 判据用的是「上一节结束 → 下一节开始」的净空档，不是节次编号，
 * 所以用户把第 5 节往后挪半小时，那一段马上会从「午休」变成更长的午休，不需要改代码。
 */
object BreakPlan {

    /** 一档课间的类型。界面按它选行高（见 [WeekLayout.breakHeight]）。 */
    enum class Kind { SHORT, LONG, REST }

    /** 空档达到这个分钟数就算长休息（午休 / 晚饭 / 1 小时以上的大空档）。 */
    const val LONG_REST_MINUTES = 60

    /**
     * 一段课间。
     *
     * @param afterPeriod 这一段休息在**第几节之后**（插在它和下一节之间）
     * @param minutes 净空档分钟数（上一节结束 到 下一节开始）
     * @param kind 哪一档
     * @param label 这一行在课表上写什么，例如「小课间 5 分」
     */
    data class Gap(
        val afterPeriod: Int,
        val minutes: Int,
        val kind: Kind,
        val label: String
    ) {
        /**
         * 窄轴（32dp）上**分两行**写的字：「小课间」一行、「5 分」一行。
         *
         * 一行写「小课间 5 分」是六个字，在 32dp 里必被截成「小课…」（用户 2026-11-08 截图）；
         * 拆两行之后第一行三个字、第二行三个字，都放得下。
         * **不能写在主构造里** —— data class 的主构造参数不允许带自定义 getter。
         */
        val lines: List<String>
            get() {
                val i = label.indexOf(' ')
                return if (i <= 0 || i >= label.length - 1) listOf(label)
                else listOf(label.substring(0, i), label.substring(i + 1))
            }
    }

    /**
     * 这个空档算哪一档；不够一分钟（或算不出来）回 null —— **回 null 就不画课间行**。
     *
     * 大课间与小课间的界取两种课间分钟数里较大的那个：
     * 用户在设置里把「课程间休息」填得比「连堂休息」还小是可能的，
     * 直接拿 [TimeEngine.TimeRule.breakBetweenCourses] 当界会让 5 分钟的小课间被误判成大课间。
     */
    fun kindOf(minutes: Int, rule: TimeEngine.TimeRule): Kind? = when {
        minutes <= 0 -> null
        minutes >= LONG_REST_MINUTES -> Kind.REST
        minutes >= maxOf(rule.breakInCourse, rule.breakBetweenCourses) -> Kind.LONG
        else -> Kind.SHORT
    }

    /**
     * 整张表的课间，按节次升序。
     *
     * 只算第 1 节到第 [maxPeriod] 节**之间**的空档（最后一节后面没有下一节，不算）。
     * 时刻认不出（用户把基准时间写成乱码）的节次直接跳过：宁可这一段不画课间行，
     * 也不要拿 0 去凑一个「0 分钟课间」出来。
     */
    fun gaps(rule: TimeEngine.TimeRule, maxPeriod: Int = WeekLayout.MAX_PERIOD): List<Gap> {
        val n = maxPeriod.coerceAtLeast(1)
        val slots = TimeEngine.buildSlots(n, rule)
        val out = ArrayList<Gap>()
        for (p in 1 until n) {
            val endText = slots[p]?.second ?: continue
            val nextText = slots[p + 1]?.first ?: continue
            val end = TimeEngine.toMinutes(endText) ?: continue
            val nextStart = TimeEngine.toMinutes(nextText) ?: continue
            val minutes = nextStart - end
            val kind = kindOf(minutes, rule) ?: continue
            out.add(Gap(afterPeriod = p, minutes = minutes, kind = kind, label = label(p, minutes, kind, rule)))
        }
        return out
    }

    /**
     * 课间那一行的文字。
     *
     * 长休息按跨的是哪两段起名（上午→下午 = 午休、下午→晚上 = 晚饭），
     * 说不清就写「长休息」——**不许拿「大课间」糊过去**，那会让用户以为只有 20 分钟。
     */
    fun label(afterPeriod: Int, minutes: Int, kind: Kind, rule: TimeEngine.TimeRule): String {
        val name = when (kind) {
            Kind.SHORT -> "小课间"
            Kind.LONG -> "大课间"
            Kind.REST -> when {
                rule.blockOf(afterPeriod) == 0 && rule.blockOf(afterPeriod + 1) == 1 -> "午休"
                rule.blockOf(afterPeriod) == 1 && rule.blockOf(afterPeriod + 1) == 2 -> "晚饭"
                else -> "长休息"
            }
        }
        return "$name ${minutesText(minutes)}"
    }

    /** 分钟数怎么写。整小时也写成分钟：课表格子窄，`165 分` 比 `2 小时 45 分` 省地方。 */
    fun minutesText(minutes: Int): String = "$minutes 分"
}
