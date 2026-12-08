package com.haut.assistant.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.launch

/**
 * **定时任务到点时**（2026-12-01）：
 * 1. 发一条通知（标题=任务文字）；
 * 2. 点通知 → 打开 App 的 AI 页（`kind=ask` 时把那句话填进去直接问）；
 * 3. 把这个任务的 `lastRunAt` 记下来，并**排下一次**（AlarmManager 是一次性的）。
 */
class TaskReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        val list = ScheduleTasks.decode(Prefs.scheduleTasks(ctx))
        val task = list.firstOrNull { it.id == id } ?: return
        if (!task.enabled) return

        // 定时跑 Agent（C9）：到点直接调工具，结果写进通知；不再只是提醒
        if (task.kind == ScheduleTasks.KIND_AGENT && task.tool.isNotBlank()) {
            runAgentTask(ctx, task)
        } else {
            notifyUser(ctx, task)
        }
        Prefs.setScheduleTasks(
            ctx,
            ScheduleTasks.encode(list.map { if (it.id == id) it.copy(lastRunAt = System.currentTimeMillis()) else it })
        )
        TaskAlarm.schedule(ctx, task)
    }

    /**
     * 在后台跑一个工具并把结果发成通知（C9）。
     *
     * 限制：60 秒超时；只跑**一个工具**（不做多步推理 —— 那要模型在线，锁屏时不可靠）。
     * 失败也照实写进通知，不假装成功。
     */
    private fun runAgentTask(ctx: Context, task: ScheduleTasks.Task) {
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val r = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                    com.haut.assistant.ai.AgentTools.run(ctx, task.tool, task.args)
                }
            }.getOrNull()
            val title = if (r?.ok == true) "定时任务完成：" + task.tool else "定时任务失败：" + task.tool
            val body = r?.text?.take(300) ?: "60 秒没跑完（或没有结果）"
            postText(ctx, task.id.toInt() + 2000, title, body)
            runCatching { pending.finish() }
        }
    }

    /** 发一条纯文本通知（结果用；点开进 AI 页）。 */
    private fun postText(ctx: Context, notifyId: Int, title: String, body: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "定时任务", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
        }
        val open = Intent(ctx, Class.forName("com.haut.assistant.MainActivity")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getActivity(ctx, notifyId + 1, open, flags)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(NOTIFY_BASE + notifyId, n) }
    }

    private fun notifyUser(ctx: Context, task: ScheduleTasks.Task) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL, "定时任务", NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "你设的定时提醒与定时提问" }
            runCatching { nm.createNotificationChannel(ch) }
        }
        val open = Intent(ctx, Class.forName("com.haut.assistant.MainActivity")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (task.kind == ScheduleTasks.KIND_ASK) putExtra(EXTRA_ASK, task.text)
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getActivity(ctx, task.id.toInt() + 1000, open, flags)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(if (task.kind == ScheduleTasks.KIND_ASK) "到点了，替你问一句" else "提醒")
            .setContentText(task.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(task.text))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(NOTIFY_BASE + task.id.toInt(), n) }
    }

    companion object {
        const val ACTION_FIRE = "com.haut.assistant.schedule.FIRE"
        const val EXTRA_ID = "com.haut.assistant.schedule.ID"
        /** 定时任务带过来的问题（MainActivity 会读它发出去）。 */
        const val EXTRA_ASK = "com.haut.assistant.extra.SCHEDULE_ASK"
        private const val CHANNEL = "haut_schedule"
        private const val NOTIFY_BASE = 7800
    }
}
