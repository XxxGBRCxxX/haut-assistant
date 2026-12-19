package com.haut.assistant.exam

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.OpenRoute
import com.haut.assistant.R

/** 考证日历闹钟到点后发一条本机通知；点通知进入考证日历页。 */
class ExamReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notifications.ensureChannels(context)
        val code = intent.getIntExtra(ExamReminder.EXTRA_CODE, 0)
        val title = intent.getStringExtra(ExamReminder.EXTRA_TITLE).orEmpty()
        val text = intent.getStringExtra(ExamReminder.EXTRA_TEXT).orEmpty()
        if (title.isBlank() || text.isBlank()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("ExamReminderReceiver", "没有通知权限，考证提醒发不出去：$title")
            return
        }
        val open = Intent(context, MainActivity::class.java).apply {
            putExtra(OpenRoute.EXTRA, OpenRoute.EXAM_CALENDAR)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, code, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_EXAM_CALENDAR)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(code.coerceAtLeast(1), notification)
        } catch (e: SecurityException) {
            Log.w("ExamReminderReceiver", "考证提醒被系统拒绝：${e.message}", e)
        }
    }
}
