package com.haut.assistant.exam

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.R
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.Notifications
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * **考试倒计时与考前提醒**（2026-11-30 用户要求）。
 *
 * ## 与 [ExamCheck] 的分工
 * `ExamCheck` 管的是「教务又新出了几场考试」——只在**第一次见到**时提醒一次。
 * 这里管的是「**已经排上的那几场，还剩几天**」，以及**前一天/当天各提醒一次**。
 * 两件事的触发条件完全不同：一个看「新」，一个看「日期」。
 *
 * ## 从教务那页的原始行里抠日期
 * 教务给的是一行压平的文本（`高等数学 · 2026-01-10 · 08:00-10:00 · 教三楼305`），
 * 没有结构化字段。所以这里做**容错解析**：
 * - 日期认 `2026-01-10` / `2026/1/10` / `2026年1月10日` / `1月10日`（补当前年）；
 * - 时间认 `08:00-10:00` 或 `08:00—10:00`；
 * - 认不出日期的**不编**：它仍然出现在列表里，但 `date = null`，不参与倒计时也不提醒。
 *
 * ## 提醒去重
 * 每场考试按「那一天该提醒哪一种」记一个键（`指纹|D1` 或 `指纹|D0`）写进偏好；
 * 同一天重复跑检查不会重复弹。**过期的不清**（量很小，留着能看出提醒过什么）。
 */
object ExamCountdown {

    /** 考前提醒的两种时机。 */
    const val KIND_DAY_BEFORE = "D1"
    const val KIND_SAME_DAY = "D0"

    /** 一场考试。 */
    data class Exam(
        /** 原始指纹（与 [ExamPlan.Item.key] 同一个值，用来去重与写偏好）。 */
        val key: String,
        /** 课程/科目名（取不到就用整行）。 */
        val name: String,
        /** 考试日期；**认不出就 null**，不猜。 */
        val date: LocalDate?,
        /** `08:00-10:00` 这种时段文本，认不出就空串。 */
        val timeText: String,
        /** 考场（认不出空串）。 */
        val room: String,
        /** 整行原文，界面上兜底显示。 */
        val raw: String
    )

    private val RE_DATE = Regex("(\\d{4})\\s*[-/.年]\\s*(\\d{1,2})\\s*[-/.月]\\s*(\\d{1,2})")
    private val RE_DATE_NO_YEAR = Regex("(?<!\\d)(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日")
    // 分隔符要连**全角**的破折号/波浪线一起认：教务导出的文本里常见「14：00－16：00」
    private val RE_TIME = Regex("(\\d{1,2}[:：]\\d{2})\\s*[-—–－~～至到]\\s*(\\d{1,2}[:：]\\d{2})")

    /** 一行压平文本 → 一场考试（尽量认，认不出就留空）。 */
    fun parseItem(item: ExamPlan.Item, today: LocalDate = LocalDate.now()): Exam {
        val text = item.text
        val parts = text.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        val date = parseDate(text, today)
        val time = RE_TIME.find(text)?.let {
            it.groupValues[1].replace('：', ':') + "-" + it.groupValues[2].replace('：', ':')
        }.orEmpty()
        // 考场：含「楼/室/教/机房/考场」的那一格
        val room = parts.firstOrNull {
            it.contains("楼") || it.contains("室") || it.contains("机房") || it.contains("考场")
        }.orEmpty()
        // 课程名：第一格通常就是；如果第一格是序号（纯数字）就取第二格
        val name = parts.firstOrNull { !it.matches(Regex("\\d+")) } ?: text
        return Exam(key = item.key, name = name, date = date, timeText = time, room = room, raw = text)
    }

    /** 从一段文本里认日期；认不出回 null。 */
    fun parseDate(text: String, today: LocalDate = LocalDate.now()): LocalDate? {
        RE_DATE.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val d = m.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
        }
        RE_DATE_NO_YEAR.find(text)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull() ?: return@let
            val d = m.groupValues[2].toIntOrNull() ?: return@let
            // 没写年份：按「今年」算；如果已经过去一个月以上，认为是明年的（跨年学期）
            val thisYear = runCatching { LocalDate.of(today.year, mo, d) }.getOrNull() ?: return@let
            return if (ChronoUnit.DAYS.between(today, thisYear) < -30)
                runCatching { LocalDate.of(today.year + 1, mo, d) }.getOrNull()
            else thisYear
        }
        return null
    }

    /** 全部解析出来（保持教务顺序）。 */
    fun parse(items: List<ExamPlan.Item>, today: LocalDate = LocalDate.now()): List<Exam> =
        items.map { parseItem(it, today) }

    /** 还没考的那几场，按日期从近到远；同一天按原顺序。 */
    fun upcoming(exams: List<Exam>, today: LocalDate = LocalDate.now()): List<Exam> =
        exams.filter { it.date != null && !it.date.isBefore(today) }
            .sortedBy { it.date }

    /** 距考试还有几天（今天考 = 0；已过 = 负数）。 */
    fun daysLeft(exam: Exam, today: LocalDate = LocalDate.now()): Int? =
        exam.date?.let { ChronoUnit.DAYS.between(today, it).toInt() }

    /** 一行字：`还有 3 天 · 01-10 08:00-10:00 · 教三楼305`。 */
    fun lineOf(exam: Exam, today: LocalDate = LocalDate.now()): String {
        val left = daysLeft(exam, today)
        val whenText = exam.date?.let { d ->
            String.format(java.util.Locale.US, "%02d-%02d", d.monthValue, d.dayOfMonth)
        }.orEmpty()
        val head = when {
            left == null -> ""
            left == 0 -> "今天考"
            left == 1 -> "明天考"
            else -> "还有 " + left + " 天"
        }
        return listOf(head, whenText, exam.timeText, exam.room)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    /**
     * 今天该提醒哪几场（**纯判定**，不碰通知）。
     *
     * @return 每个元素是 `(要提醒的那场, 时机)`；时机是 [KIND_SAME_DAY] 或 [KIND_DAY_BEFORE]
     */
    fun remindersDue(exams: List<Exam>, today: LocalDate = LocalDate.now()): List<Pair<Exam, String>> {
        val out = ArrayList<Pair<Exam, String>>()
        for (e in exams) {
            val left = daysLeft(e, today) ?: continue
            when (left) {
                0 -> out.add(e to KIND_SAME_DAY)
                1 -> out.add(e to KIND_DAY_BEFORE)
            }
        }
        return out
    }

    // ────────────────────────── 侧效：写偏好 + 发通知 ──────────────────────────

    /** 把提醒键拿去重：返回这次**真的**要发的那些。 */
    fun freshReminders(done: Set<String>, due: List<Pair<Exam, String>>): List<Pair<Exam, String>> =
        due.filter { (e, kind) -> !done.contains(e.key + "|" + kind) }

    /**
     * 发考前提醒（同一场同一种时机只发一次）。
     *
     * @return 真的发出去了几条
     */
    fun notifyDue(ctx: Context, items: List<ExamPlan.Item>, accountId: Long, today: LocalDate = LocalDate.now()): Int {
        if (!Prefs.examNotify(ctx)) return 0
        if (items.isEmpty()) return 0
        val exams = parse(items, today)
        val due = remindersDue(exams, today)
        if (due.isEmpty()) return 0
        val done = HashSet<String>(Prefs.examReminded(ctx, accountId).split("\n").filter { it.isNotBlank() })
        val fresh = freshReminders(done, due)
        if (fresh.isEmpty()) return 0
        if (!canPost(ctx)) return 0

        Notifications.ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return 0
        var sent = 0
        val newly = ArrayList<String>()
        for ((e, kind) in fresh) {
            val title = if (kind == KIND_SAME_DAY) "今天有考试" else "明天有考试"
            val body = lineOf(e, today)
            val id = NOTIFY_BASE + (e.key.hashCode() and 0xFFFF) + if (kind == KIND_SAME_DAY) 1 else 0
            val open = PendingIntent.getActivity(
                ctx, id, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_EXAM)
                .setSmallIcon(R.drawable.ic_notify_h)
                .setContentTitle(title + "：" + e.name)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            runCatching { nm.notify(id, n) }.onSuccess {
                sent++
                newly.add(e.key + "|" + kind)
            }
        }
        if (newly.isNotEmpty()) {
            Prefs.setExamReminded(ctx, accountId, (done + newly).joinToString("\n"))
        }
        return sent
    }

    /** Android 13 起要有通知权限才发得出去（与 ExamCheck 同一判据）。 */
    private fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private const val NOTIFY_BASE = 7300
}
