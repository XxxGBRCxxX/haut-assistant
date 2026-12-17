package com.haut.assistant.lib

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * **到期前还书提醒**（2026-11-30）。
 *
 * ## 为什么是「自己登记」而不是自动拉
 * 「我的借阅」在 OPAC 的 `/opac/requests/` 下面，要单独 CAS 会话；这一版没接通
 * （`OpacApi` 里只实现了查书那几条公开接口）。所以先做**手动登记**：
 * 书名 + 到期日，到期前两天提醒。
 *
 * 手动登记并不比自动差多少 —— 你借书时本来就知道还书日期，登记一次顶一学期。
 */
object LibDue {

    /** 一本借着的书。 */
    data class Loan(val title: String, val due: String) {
        fun dueDate(): LocalDate? = parseDate(due)

        /** 还有几天到期（今天 = 0，已过期 = 负数）。认不出日期回 null。 */
        fun daysLeft(today: LocalDate = LocalDate.now()): Int? =
            dueDate()?.let { ChronoUnit.DAYS.between(today, it).toInt() }

        fun line(today: LocalDate = LocalDate.now()): String {
            val d = daysLeft(today) ?: return title + " · " + due + "（日期认不出）"
            val tail = when {
                d > 1 -> "还有 " + d + " 天"
                d == 1 -> "明天到期"
                d == 0 -> "今天到期"
                else -> "已过期 " + (-d) + " 天"
            }
            return title + " · " + due + "（" + tail + "）"
        }
    }

    /** 提醒阈值：到期前两天开始提醒。 */
    const val REMIND_DAYS = 2

    /** `2026-12-03` / `2026/12/3` / `12-03`（补当前年）。 */
    fun parseDate(text: String, today: LocalDate = LocalDate.now()): LocalDate? {
        val s = text.trim()
        if (s.isEmpty()) return null
        Regex("^(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?$").find(s)?.let { m ->
            val y = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            val d = m.groupValues[3].toInt()
            return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
        }
        Regex("^(\\d{1,2})[-/.月](\\d{1,2})日?$").find(s)?.let { m ->
            val mo = m.groupValues[1].toInt()
            val d = m.groupValues[2].toInt()
            val thisYear = runCatching { LocalDate.of(today.year, mo, d) }.getOrNull() ?: return null
            // 已经过去一个月以上 → 认为明年
            return if (ChronoUnit.DAYS.between(today, thisYear) < -30)
                runCatching { LocalDate.of(today.year + 1, mo, d) }.getOrNull()
            else thisYear
        }
        return null
    }

    /** 该提醒的那几本：到期前 [REMIND_DAYS] 天内（含已过期）。 */
    fun dueSoon(loans: List<Loan>, today: LocalDate = LocalDate.now(), days: Int = REMIND_DAYS): List<Loan> =
        loans.filter { l -> (l.daysLeft(today) ?: return@filter false) <= days }
            .sortedBy { it.daysLeft(today) ?: 0 }

    /** 存偏好：一行一本 `书名\u0001到期日`。 */
    fun encode(loans: List<Loan>): String =
        loans.joinToString("\n") { it.title.replace("\n", " ") + "\u0001" + it.due }

    fun decode(raw: String): List<Loan> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Loan>()
        for (line in raw.split("\n")) {
            val f = line.split("\u0001")
            if (f.size < 2) continue
            val t = f[0].trim()
            if (t.isEmpty()) continue
            out.add(Loan(t, f[1].trim()))
        }
        return out
    }

    /** 加一本（同名同到期日不重复）。 */
    fun add(loans: List<Loan>, loan: Loan): List<Loan> =
        if (loans.any { it.title == loan.title && it.due == loan.due }) loans else loans + loan

    /** 一句总结：`2 本要还：高等数学（明天到期）、大学英语（已过期 1 天）`。 */
    fun reminderText(loans: List<Loan>, today: LocalDate = LocalDate.now(), days: Int = REMIND_DAYS): String {
        val due = dueSoon(loans, today, days)
        if (due.isEmpty()) return ""
        return "有 " + due.size + " 本书要还：" + due.joinToString("、") { l ->
            l.title + "（" + (l.daysLeft(today)?.let { d ->
                if (d > 0) "还有 " + d + " 天" else if (d == 0) "今天到期" else "已过期 " + (-d) + " 天"
            } ?: "日期认不出") + "）"
        }
    }
}
