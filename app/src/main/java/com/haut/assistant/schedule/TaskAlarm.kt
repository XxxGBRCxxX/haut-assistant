package com.haut.assistant.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.haut.assistant.data.prefs.Prefs

/**
 * **给定时任务排闹钟 / 取消闹钟**（2026-12-01）。
 *
 * 用 `setExactAndAllowWhileIdle`：锁屏、省电也在准点。
 * 没给「闹钟和提醒」权限（Android 12+ 的 `SCHEDULE_EXACT_ALARM`）时**退化成不精确**，
 * 并把这件事如实写在返回的说明里 —— 不让用户以为它会准点响。
 */
object TaskAlarm {

    /** 排一个任务的下一次（排完把 lastRunAt 顺手更新到「本次排的时刻」）。 */
    fun schedule(ctx: Context, task: ScheduleTasks.Task): String {
        val next = ScheduleTasks.nextRunOf(task)
            ?: return "这条任务算不出下一次（时间写成 " + task.at + " 可能不合法）"
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return "这台机器没有 AlarmManager，排不了"
        val pi = pending(ctx, task)
        val exact = canExact(am)
        val ok = runCatching {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            }
            true
        }.getOrDefault(false)
        if (!ok) return "闹钟没排上（系统拒绝）"
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        return "下次触发：" + fmt.format(java.util.Date(next)) + if (exact) "" else "（没给精确闹钟权限，可能晚几分钟）"
    }

    fun cancel(ctx: Context, task: ScheduleTasks.Task) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(pending(ctx, task)) }
    }

    /** 把所有「开着的」任务重排一遍（开机、改任务后调）。 */
    fun scheduleAll(ctx: Context): Int {
        val list = ScheduleTasks.decode(Prefs.scheduleTasks(ctx))
        var n = 0
        for (t in list.filter { it.enabled }) {
            val r = schedule(ctx, t)
            if (!r.startsWith("这条任务算不出") && !r.startsWith("闹钟没排上")) n++
        }
        return n
    }

    private fun pending(ctx: Context, task: ScheduleTasks.Task): PendingIntent {
        val i = Intent(ctx, TaskReceiver::class.java).apply {
            action = TaskReceiver.ACTION_FIRE
            putExtra(TaskReceiver.EXTRA_ID, task.id)
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(ctx, task.id.toInt(), i, flags)
    }

    private fun canExact(am: AlarmManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
}
