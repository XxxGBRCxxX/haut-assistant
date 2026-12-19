package com.haut.assistant.exam

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.time.LocalDate
import java.time.ZoneId

/**
 * 考证日历的本机提醒：报名/准考证/考试/成绩节点前 7 天和当天 9:00 各提醒一次。
 *
 * 日程是“参考时间”时，通知正文必须写“参考日程”；用户自定义事件则写“我添加的日期”。
 * 只存在本机 SharedPreferences，不联网、不云同步。系统清理闹钟后，下次启动
 * （[com.haut.assistant.GongdaApp]）会按已开启的 id 全部重排。
 */
object ExamReminder {
    const val PREF = "exam_calendar"
    const val KEY_ENABLED = "enabled_ids"
    const val KEY_CUSTOM = "custom_events"
    const val KEY_CODES = "scheduled_codes"
    const val ACTION = "com.haut.assistant.exam.CALENDAR_REMIND"
    const val EXTRA_CODE = "code"
    const val EXTRA_TITLE = "title"
    const val EXTRA_TEXT = "text"
    private const val TAG = "ExamReminder"

    private fun pref(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun enabledIds(ctx: Context): Set<String> =
        ExamCalendar.decodeIds(pref(ctx).getString(KEY_ENABLED, "").orEmpty())

    fun customEvents(ctx: Context): List<ExamCalendar.Event> =
        ExamCalendar.decodeCustom(pref(ctx).getString(KEY_CUSTOM, "").orEmpty())

    fun allEvents(ctx: Context): List<ExamCalendar.Event> =
        (ExamCalendar.builtIn() + customEvents(ctx)).sortedBy { it.date }

    fun enabledEvents(ctx: Context): List<ExamCalendar.Event> {
        val ids = enabledIds(ctx)
        return allEvents(ctx).filter { it.id in ids }
    }

    fun setEnabled(ctx: Context, eventId: String, on: Boolean) {
        val ids = enabledIds(ctx).toMutableSet()
        if (on) ids.add(eventId) else ids.remove(eventId)
        pref(ctx).edit().putString(KEY_ENABLED, ExamCalendar.encodeIds(ids)).apply()
        sync(ctx)
    }

    fun addCustom(ctx: Context, title: String, dateText: String, cat: ExamCalendar.Cat): ExamCalendar.Event? {
        val e = ExamCalendar.customEvent(title, dateText, cat) ?: return null
        val list = (customEvents(ctx).filter { it.id != e.id } + e).sortedBy { it.date }
        pref(ctx).edit().putString(KEY_CUSTOM, ExamCalendar.encodeCustom(list)).apply()
        return e
    }

    fun removeCustom(ctx: Context, eventId: String) {
        val list = customEvents(ctx).filter { it.id != eventId }
        val ids = enabledIds(ctx) - eventId
        pref(ctx).edit()
            .putString(KEY_CUSTOM, ExamCalendar.encodeCustom(list))
            .putString(KEY_ENABLED, ExamCalendar.encodeIds(ids))
            .apply()
        sync(ctx)
    }

    /**
     * 全量重排：先撤销上次记下的所有 requestCode，再为当前开启且日期未过的事件排新闹钟。
     * 每次开关/增删/启动都调用，调用开销很小（几十个内置节点，只排用户开启的）。
     */
    fun sync(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val p = pref(ctx)
        // 先撤销上一次排下的（按 KEY_CODES 记录的 id）
        val old = p.getString(KEY_CODES, "").orEmpty().split('\n').mapNotNull { it.trim().toIntOrNull() }
        for (code in old) {
            val i = Intent(ctx, ExamReminderReceiver::class.java).setAction(ACTION)
            val pi = PendingIntent.getBroadcast(ctx, code, i,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
        val now = System.currentTimeMillis()
        val codes = ArrayList<Int>()
        val ids = enabledIds(ctx)
        val events = allEvents(ctx).filter { it.id in ids }
        for (e in events) {
            val times = listOf(
                e.date.minusDays(7).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    to ("还有 7 天"),
                e.date.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    to ("就是今天")
            )
            times.forEachIndexed { idx, (at, dayLabel) ->
                if (at <= now + 60_000L) return@forEachIndexed
                val code = ((e.id + "#" + idx).hashCode() and 0x7fffffff).coerceAtLeast(1)
                val i = Intent(ctx, ExamReminderReceiver::class.java).setAction(ACTION).apply {
                    putExtra(EXTRA_CODE, code)
                    putExtra(EXTRA_TITLE, "${e.cat.label} · ${e.stage.label}")
                    putExtra(EXTRA_TEXT, "${e.title}：$dayLabel（${e.date}）" +
                        if (e.estimated) " · 参考日程，以官方通知为准" else " · 我添加的日期")
                }
                val pi = PendingIntent.getBroadcast(ctx, code, i,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                try {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                    }
                    codes.add(code)
                } catch (e: Throwable) {
                    Log.w(TAG, "排考证提醒失败：${e.message}", e)
                }
            }
        }
        p.edit().putString(KEY_CODES, codes.joinToString("\n")).apply()
    }

    fun today(): LocalDate = LocalDate.now()
}
