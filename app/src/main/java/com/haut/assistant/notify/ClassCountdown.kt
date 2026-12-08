package com.haut.assistant.notify

import com.haut.assistant.ui.timetable.WeekLayout

/**
 * 「下一节课还有多久」的**纯逻辑**（2026-11-08 用户要求「上课倒计时」进通知栏）。
 *
 * ## 为什么单独一层
 * 这段要回答的问题不少：今天是周几、现在在第几节、下一节几点开始、是不是正在上课、
 * 今天是不是没课了、跨天要不要算明天第一节。全都塞进服务里，就只能靠「装上去看通知对不对」来验；
 * 抽成纯函数之后，**每一种情况都能用固定时刻钉住**。
 *
 * ## 判据（三条，都是「不知道就说不知道」）
 * 1. 今天课表里没有格子 → [State.EMPTY]「今天没课」，**不说成「距离下课还有 0 分钟」**；
 * 2. 现在落在某一节的区间里（含「节间」到下一节开始前）→ [State.IN_CLASS]，报这节课还剩多久；
 * 3. 下一节的开始时刻算不出来（时间规则被用户改坏了）→ [State.UNKNOWN]，不猜。
 *
 * ## 跨天
 * 今天的课都上完了，**不去算明天第一节** —— 那需要知道「明天是周几」与「明天的课」，
 * 而现在这一层只吃「今天的格子」。界面上写「今天的课上完了」，明早服务自己会重算。
 */
object ClassCountdown {

    /** 现在处于什么状态。 */
    enum class State {
        /** 正在上课 */
        IN_CLASS,

        /** 下一节还没开始 */
        BEFORE_CLASS,

        /** 今天的课都上完了 */
        FINISHED_TODAY,

        /** 今天没课 */
        EMPTY,

        /** 时刻算不出来（时间规则坏了） */
        UNKNOWN
    }

    /**
     * 一节课（只留倒计时要用的字段）。
     *
     * @param start 今天这一节的开始时刻，`HH:mm`
     * @param end 结束时刻
     */
    data class Item(
        val startPeriod: Int,
        val endPeriod: Int,
        val name: String,
        val room: String,
        val start: String,
        val end: String
    )

    /** 倒计时结果。 */
    data class Result(
        val state: State,
        /** 下一节（或正在上的这一节）的名字；空串 = 没有 */
        val name: String = "",
        val room: String = "",
        /** 「第 3-4 节」 */
        val periodText: String = "",
        /** `HH:mm` */
        val atText: String = "",
        /** 距离开始（BEFORE_CLASS）或距离结束（IN_CLASS）还有多少分钟；其它状态为 0 */
        val minutes: Int = 0
    ) {
        /** 通知栏那一行标题。 */
        val title: String
            get() = when (state) {
                State.IN_CLASS -> "正在上：" + name
                State.BEFORE_CLASS -> "还有 " + minutes + " 分钟上课：" + name
                State.FINISHED_TODAY -> "今天的课上完了"
                State.EMPTY -> "今天没课"
                State.UNKNOWN -> "算不出下一节课的时刻"
            }

        /** 通知栏第二行。 */
        val text: String
            get() = when (state) {
                State.IN_CLASS -> periodText + (if (room.isBlank()) "" else " · " + room) +
                    " · " + atText + " 下课"
                State.BEFORE_CLASS -> periodText + (if (room.isBlank()) "" else " · " + room) +
                    " · " + atText + " 开始"
                State.FINISHED_TODAY -> "明天第一节会在明早重新算"
                State.EMPTY -> "课表里今天没有课"
                State.UNKNOWN -> "时间规则可能被改坏了，去课表页看一眼"
            }
    }

    /**
     * 算一次。
     *
     * @param items 今天有课的格子（按开始时刻升序；时刻算不出的会被跳过）
     * @param nowMinutes 现在距离零点的分钟数（`9:30` → 570）
     */
    fun of(items: List<Item>, nowMinutes: Int): Result {
        val valid = items.filter { it.start.isNotBlank() && it.end.isNotBlank() }
            .sortedBy { toMinutes(it.start) ?: Int.MAX_VALUE }
        if (items.isEmpty()) return Result(State.EMPTY)
        if (valid.isEmpty()) return Result(State.UNKNOWN)

        // ① 正在上课：now 落在 [start, end) 里
        for (it in valid) {
            val s = toMinutes(it.start) ?: continue
            val e = toMinutes(it.end) ?: continue
            if (nowMinutes >= s && nowMinutes < e) {
                return Result(
                    state = State.IN_CLASS,
                    name = it.name,
                    room = it.room,
                    periodText = periodText(it),
                    atText = it.end,
                    minutes = e - nowMinutes
                )
            }
        }

        // ② 下一节还没开始：找第一个 start > now
        for (it in valid) {
            val s = toMinutes(it.start) ?: continue
            if (s > nowMinutes) {
                return Result(
                    state = State.BEFORE_CLASS,
                    name = it.name,
                    room = it.room,
                    periodText = periodText(it),
                    atText = it.start,
                    minutes = s - nowMinutes
                )
            }
        }

        // ③ 都上完了
        return Result(State.FINISHED_TODAY)
    }

    /** 从课表格子里挑出「今天」的课。 */
    fun itemsOf(cells: List<WeekLayout.Cell>, todayColumn: Int): List<Item> =
        cells.filter { it.day == todayColumn }
            .map {
                Item(
                    startPeriod = it.startPeriod,
                    endPeriod = it.endPeriod,
                    name = it.course.name.ifBlank { "未命名课程" },
                    room = it.section.room.orEmpty(),
                    start = it.startText,
                    end = it.endText
                )
            }

    fun periodText(it: Item): String =
        if (it.startPeriod == it.endPeriod) "第 " + it.startPeriod + " 节"
        else "第 " + it.startPeriod + "-" + it.endPeriod + " 节"

    /** `HH:mm` → 距零点分钟；算不出回 null。 */
    fun toMinutes(hhmm: String): Int? {
        val s = hhmm.trim()
        val m = Regex("""^(\d{1,2}):(\d{2})$""").find(s) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val mi = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || mi !in 0..59) return null
        return h * 60 + mi
    }

    /** 通知要不要「响一下」：只有「还有 [ALERT_MINUTES] 分钟内上课」与「刚开始上」值得提醒。 */
    const val ALERT_MINUTES = 15
}
