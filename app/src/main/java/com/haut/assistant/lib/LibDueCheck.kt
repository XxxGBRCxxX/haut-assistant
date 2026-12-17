package com.haut.assistant.lib

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R
import com.haut.assistant.data.prefs.Prefs
import java.util.concurrent.TimeUnit

/**
 * **还书提醒的通知**（2026-11-30）。
 *
 * 每天跑一次，读本机登记的借阅，**到期前两天（含已过期）**就发一条通知。
 * 同一天只发一次（`libDueNotifiedDay`），改了登记内容也不会重复刷屏。
 *
 * 三处如实：
 * - 没登记过书 → 不查、不发（不发「你没有要还的书」这种噪声）
 * - 没有通知权限 → 什么都不发，也**不写「今天提醒过」**（否则以后永久漏报）
 * - 只在算出「真的要还」时才发，不发空提醒
 */
object LibDueCheck {

    private const val WORK_NAME = "lib_due_daily"

    /** 查一次；[notify] 为 false 时只算不发。 */
    fun checkOnce(ctx: Context, notify: Boolean = true): Boolean {
        val loans = LibDue.decode(Prefs.libLoans(ctx))
        if (loans.isEmpty()) return false
        val due = LibDue.dueSoon(loans, days = Prefs.libRemindDays(ctx))
        if (due.isEmpty()) return false
        if (!notify) return false
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
            .format(java.util.Date())
        if (Prefs.libDueNotifiedDay(ctx) == today) return false
        if (!canPost(ctx)) return false

        Notifications.ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val body = LibDue.reminderText(loans, days = Prefs.libRemindDays(ctx))
        val open = PendingIntent.getActivity(
            ctx, NOTIFY_ID, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_TASK)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle("该还书了")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        val ok = runCatching { nm.notify(NOTIFY_ID, n) }.isSuccess
        if (ok) Prefs.setLibDueNotifiedDay(ctx, today)
        return ok
    }

    private fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** 排「每天一次」；App 每次启动都调，KEEP 保证不越排越多。 */
    fun schedule(ctx: Context) {
        try {
            val req = PeriodicWorkRequestBuilder<LibDueWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req
            )
        } catch (e: Exception) {
            // 排不上不影响手动看页面
        }
    }

    private const val NOTIFY_ID = 7701
}

/** 后台每天跑一次。**不需要网络**：书是用户自己登记的。 */
class LibDueWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        LibDueCheck.checkOnce(applicationContext, notify = true)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}
