package com.haut.assistant.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone

/**
 * 把 [ReminderPlan] 算出来的提醒真正落成 [AlarmManager] 闹钟的那一层。
 * 这里只有「读课表、撤旧闹钟、排新闹钟、记账」四件事，**不含任何排程判断** ——
 * 判断全在纯逻辑的 [ReminderPlan] 里，那一层有单测。
 *
 * ## 为什么先全撤再全排
 * 课表、时间规则、提前分钟数、周次任何一样改了，旧的闹钟都是错的。
 * 逐条 diff 需要一套「哪条变了」的判据，而判错的后果是**旧闹钟留在系统里、
 * 到点响一条已经删掉的课**。全撤全排最多是白排一遍（几十个闹钟，开销可以忽略）。
 * 撤的时候**逐个 `AlarmManager.cancel(pendingIntent)`**（没有 cancelAll 这种 API），
 * 依据是记在 `gongda_reminders` 偏好里的 requestCode 清单。
 *
 * ## 记账
 * 排过的 requestCode 以逗号分隔写进 `gongda_reminders` 的 `pending_codes` 键。
 * **不引入新的 DataStore 文件**（偏好这一块工程里已经有明确的边界）。
 * 记不下账的后果是下次 sync 撤不掉旧闹钟，所以这一份清单必须和真正排下去的闹钟一致：
 * 排失败的条目一条都不记。
 *
 * ## 精确闹钟
 * API 31+ 起 `setExactAndAllowWhileIdle` 需要 `SCHEDULE_EXACT_ALARM`（或
 * `USE_EXACT_ALARM`）。这里先用 `canScheduleExactAlarms()` 问一次，
 * 没权限就降级成 `setAndAllowWhileIdle`（可能晚几分钟，但一定不崩）；
 * 即使问了之后系统仍然拒绝（个别 ROM 会），也再兜一层 [SecurityException]。
 */
object ClassReminder {

    private const val TAG = "ClassReminder"

    /** 已排闹钟的账本文件名。**只放这一个键**，用户偏好仍归 [Prefs]。 */
    const val PREF_FILE = "gongda_reminders"

    /** 已排过的 requestCode，逗号分隔。 */
    const val KEY_PENDING_CODES = "pending_codes"

    // ---- 闹钟 Intent 的 extra 名。接收器**不许再查库**：通知要在几毫秒内出来，
    //      而进程可能已经被系统杀掉、Room 打开要时间，查库失败就整条提醒丢了。
    const val EXTRA_KEY = "com.haut.assistant.extra.REMIND_KEY"
    const val EXTRA_COURSE_ID = "com.haut.assistant.extra.REMIND_COURSE_ID"
    const val EXTRA_COURSE_NAME = "com.haut.assistant.extra.REMIND_COURSE_NAME"
    const val EXTRA_DAY = "com.haut.assistant.extra.REMIND_DAY"
    const val EXTRA_START_PERIOD = "com.haut.assistant.extra.REMIND_START_PERIOD"
    const val EXTRA_END_PERIOD = "com.haut.assistant.extra.REMIND_END_PERIOD"
    const val EXTRA_START_TEXT = "com.haut.assistant.extra.REMIND_START_TEXT"
    const val EXTRA_END_TEXT = "com.haut.assistant.extra.REMIND_END_TEXT"
    const val EXTRA_ROOM = "com.haut.assistant.extra.REMIND_ROOM"
    const val EXTRA_TRIGGER_AT = "com.haut.assistant.extra.REMIND_TRIGGER_AT"
    const val EXTRA_AHEAD_MINUTES = "com.haut.assistant.extra.REMIND_AHEAD_MINUTES"
    const val EXTRA_REQUEST_CODE = "com.haut.assistant.extra.REMIND_REQUEST_CODE"

    /**
     * 一次同步的结果。放在返回值里是为了让失败**有个去处**：
     * 界面可以照着提示，开机重排可以照着写日志。调用方不在意就直接当语句调用。
     *
     * @param scheduled 真正排下去的闹钟条数
     * @param cancelled 撤掉的旧闹钟条数
     * @param exactAlarms true 表示全部用了精确闹钟；false 表示降级成了不精确的
     * @param troubles 排不出来 / 排失败的原因原文（含 [ReminderPlan.Trouble] 的说法）
     */
    data class Report(
        val scheduled: Int,
        val cancelled: Int,
        val exactAlarms: Boolean,
        val troubles: List<String>
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 重排这个账号的全部课前提醒。**调用方不必是协程**：内部自己在 IO 线程上跑完。
     *
     * 需要「排完了再往下走 / 想知道排了几条」的调用方请用挂起版 [syncNow]
     * （开机重排走的就是它，那样 `goAsync()` 的 finish 时机才准）。
     */
    fun sync(ctx: Context, accountId: Long) {
        val app = ctx.applicationContext
        scope.launch {
            try {
                syncNow(app, accountId)
            } catch (t: Throwable) {
                Log.w(TAG, "重排课前提醒失败（账号 $accountId）：${t.message}", t)
            }
        }
    }

    /**
     * 挂起版：读课表 -> 算计划 -> 先撤掉全部旧闹钟 -> 再排新的 -> 记账。
     * 整个流程在 IO 线程上执行，可以在主线程直接调。
     */
    suspend fun syncNow(ctx: Context, accountId: Long): Report = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val courses = AppRepository.get(app).timetable.courses(accountId)
        val rule = Prefs.loadTimeRule(app)
        val zone = TimeZone.getDefault()
        val now = System.currentTimeMillis()
        val week = weekFor(app, accountId, now, zone)

        val schedule = ReminderPlan.schedule(courses, week, rule, now, zone)
        val troubles = ArrayList<String>()
        for (t in schedule.troubles) {
            troubles.add("${t.courseName}（课程 ${t.courseId}）：${t.reason}")
            Log.w(TAG, "课前提醒排不出来：${t.courseName}（课程 ${t.courseId}）：${t.reason}")
        }

        val cancelled = cancelPending(app)

        var scheduled = 0
        var exact = true
        val armedCodes = ArrayList<Int>(schedule.items.size)
        for (item in schedule.items) {
            val arming = arm(app, item)
            if (!arming.armed) {
                troubles.add("${item.courseName}（课程 ${item.courseId}）：${item.startText} 这一条的闹钟没能排上（系统拒绝了）")
                continue
            }
            armedCodes.add(item.requestCode)
            scheduled += 1
            if (!arming.exact) exact = false
        }
        savePendingCodes(app, armedCodes)

        Log.i(
            TAG,
            "课前提醒重排完成：第 $week 教学周，排了 $scheduled 条，撤了 $cancelled 条，精确闹钟 = $exact"
        )
        Report(scheduled, cancelled, exact, troubles)
    }

    /**
     * 撤掉全部已排的课前提醒（退出登录 / 用户关掉全部提醒时用）。
     * 返回撤掉的条数，便于调用方判断「本来有没有东西可撤」。
     */
    fun cancel(ctx: Context): Int {
        val app = ctx.applicationContext
        val n = cancelPending(app)
        savePendingCodes(app, emptyList())
        Log.i(TAG, "已撤掉 $n 条课前提醒")
        return n
    }

    /** 现在账上记着的 requestCode（只读，给界面显示「排了几条」或排查用）。 */
    fun pendingCodes(ctx: Context): List<Int> = readPendingCodes(ctx.applicationContext)

    // ---------------------------------------------------------------- 内部实现

    /**
     * 这一次排程按第几教学周过滤。取值优先级：
     *   1. 用户在课表页手选的周次（`Prefs.currentWeek`）在 1..30 之间 -> 就用它；
     *   2. 否则拿「开学第一周周一」（先看本机那份，来自校历算出来的周一；没有才退回学期里那份）推今天第几周；
     *   3. 推不出来、或推出来的周次不在 1..30 -> **0，也就是不按周次过滤**。
     *
     * 为什么第 3 步宁可不过滤：周次过滤会把「这一周不上的分段」整段排除掉，
     * 一旦开学日期是旧的（上学期留下的），算出来的周次会让**全部课**都被排除，
     * 表现是「用户开着提醒，一条都收不到」。不过滤最多是「本该停课的周也提醒了」，
     * 少响一次的代价远小于永久不响。
     */
    private fun weekFor(ctx: Context, accountId: Long, now: Long, zone: TimeZone): Int {
        val explicit = Prefs.currentWeek(ctx)
        if (explicit in 1..WeekParser.MAX_WEEKS) return explicit

        // 优先用「本机那份第一周周一」（由校历里的学期起止算出来的那个周一），
        // 与课表页保持同一个先后顺序：用户 m09842 第 2 项要求以校历算出来的周一为准。
        val startText = Prefs.firstMonday(ctx).ifBlank { Prefs.semester(ctx, accountId).startDate }
        val startMillis = parseYmd(startText, zone)
        if (startMillis == null) {
            Log.i(TAG, "没有可用的开学第一周周一（偏好里是「$startText」），这一轮不按周次过滤")
            return 0
        }
        val days = ((startOfDay(now, zone) - startOfDay(startMillis, zone)) / DAY_MS).toInt()
        val week = days / 7 + 1
        if (week !in 1..WeekParser.MAX_WEEKS) {
            Log.i(TAG, "按开学日期 $startText 推出来是第 $week 周，超出 1..${WeekParser.MAX_WEEKS}，这一轮不按周次过滤")
            return 0
        }
        return week
    }

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    /** `yyyy-MM-dd` -> 当天 00:00 的 epoch 毫秒；认不出一律 null（不猜）。 */
    private fun parseYmd(text: String, zone: TimeZone): Long? {
        val parts = text.trim().split('-')
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (y < 1970 || y > 3000 || m !in 1..12 || d !in 1..31) return null
        val c = Calendar.getInstance(zone)
        c.clear()
        c.set(y, m - 1, d, 0, 0, 0)
        return c.timeInMillis
    }

    private fun startOfDay(millis: Long, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** 一条闹钟的落点。extras 里带齐通知要用的每一个字段，接收器不用查库。 */
    private fun pendingIntent(ctx: Context, item: ReminderPlan.Item): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_KEY, item.key)
            putExtra(EXTRA_COURSE_ID, item.courseId)
            putExtra(EXTRA_COURSE_NAME, item.courseName)
            putExtra(EXTRA_DAY, item.day)
            putExtra(EXTRA_START_PERIOD, item.startPeriod)
            putExtra(EXTRA_END_PERIOD, item.endPeriod)
            putExtra(EXTRA_START_TEXT, item.startText)
            putExtra(EXTRA_END_TEXT, item.endText)
            putExtra(EXTRA_ROOM, item.room)
            putExtra(EXTRA_TRIGGER_AT, item.triggerAt)
            putExtra(EXTRA_AHEAD_MINUTES, item.aheadMinutes)
            putExtra(EXTRA_REQUEST_CODE, item.requestCode)
        }
        return PendingIntent.getBroadcast(
            ctx,
            item.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private data class Arming(val armed: Boolean, val exact: Boolean)

    /** 排一条闹钟。API 31+ 没给精确闹钟权限时降级，**任何情况都不抛给调用方**。 */
    private fun arm(ctx: Context, item: ReminderPlan.Item): Arming {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am == null) {
            Log.w(TAG, "拿不到 AlarmManager，这一条排不上：${item.courseName} ${item.startText}")
            return Arming(false, false)
        }
        val pi = pendingIntent(ctx, item)
        if (canScheduleExact(am)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAt, pi)
                return Arming(true, true)
            } catch (e: SecurityException) {
                Log.w(
                    TAG,
                    "系统拒绝了精确闹钟（多半是没给 SCHEDULE_EXACT_ALARM 权限），降级成不精确闹钟：" +
                        "${item.courseName} ${item.startText}",
                    e
                )
            } catch (e: Exception) {
                Log.w(TAG, "setExactAndAllowWhileIdle 失败，改试不精确闹钟：${item.courseName} ${item.startText}", e)
            }
        }
        return try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAt, pi)
            Arming(true, false)
        } catch (e: Exception) {
            Log.w(TAG, "闹钟排不上：${item.courseName} ${item.startText}（${e.message}）", e)
            Arming(false, false)
        }
    }

    private fun canScheduleExact(am: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

    /** 撤掉账上记着的全部闹钟，返回真正撤掉的条数。 */
    private fun cancelPending(ctx: Context): Int {
        val codes = readPendingCodes(ctx)
        if (codes.isEmpty()) return 0
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return 0
        var n = 0
        for (code in codes) {
            // FLAG_NO_CREATE：只要系统里没有这一条就回 null，不会顺手新建一个空闹钟。
            // 比对的只是组件与 action/filterEquals，extras 不参与，所以这里不必重放 extras。
            val pi = PendingIntent.getBroadcast(
                ctx,
                code,
                Intent(ctx, ReminderReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi == null) continue
            try {
                am.cancel(pi)
                pi.cancel()
                n += 1
            } catch (e: Exception) {
                Log.w(TAG, "撤不掉提醒编号 $code 的闹钟：${e.message}", e)
            }
        }
        return n
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)

    private fun readPendingCodes(ctx: Context): List<Int> {
        val raw = prefs(ctx).getString(KEY_PENDING_CODES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(',').mapNotNull { it.trim().toIntOrNull() }
    }

    private fun savePendingCodes(ctx: Context, codes: List<Int>) {
        prefs(ctx).edit().putString(KEY_PENDING_CODES, codes.joinToString(",")).apply()
    }
}
