package com.haut.assistant.core.time

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 学期时间轴：开学第一天到学期结束的进度。日期认不出时回 null，不猜。 */
object TermTimeline {
    data class Progress(
        val totalDays: Int,
        val elapsedDays: Int,
        val leftDays: Int,
        val week: Int,
        val totalWeeks: Int,
        val percent: Int
    ) {
        val barText: String get() = "第 " + week + " / " + totalWeeks + " 周 · 已过 " + percent + "%"
        val line: String get() = "还剩 " + leftDays + " 天（不含今天）"
    }

    fun progress(startIso: String, endIso: String, today: LocalDate = LocalDate.now()): Progress? {
        val start = runCatching { LocalDate.parse(startIso.trim()) }.getOrNull() ?: return null
        val end = runCatching { LocalDate.parse(endIso.trim()) }.getOrNull() ?: return null
        val total = ChronoUnit.DAYS.between(start, end).toInt()
        if (total <= 0) return null
        val done = ChronoUnit.DAYS.between(start, today).toInt().coerceIn(0, total)
        val left = ChronoUnit.DAYS.between(today, end).toInt().coerceAtLeast(0)
        val weeks = (total + 6) / 7
        val week = (done / 7 + 1).coerceIn(1, weeks)
        return Progress(total, done, left, week, weeks, (done * 100L / total).toInt())
    }
}
