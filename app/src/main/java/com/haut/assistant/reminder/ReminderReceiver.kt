package com.haut.assistant.reminder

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

/**
 * 闹钟到点之后发通知的那一环。
 *
 * ## 为什么通知内容全靠 Intent 里的 extras，不去查库
 * 闹钟响的时候应用进程多半已经被系统回收了。为了发一条通知去打开 Room、
 * 查课程、再算一遍「还有几分钟」，中间任何一步失败（库还没打开、账号已经不是当前账号、
 * 用户在闹钟响前把课删了）都会让**这条提醒彻底消失**。所以 [ClassReminder] 在排闹钟时
 * 就把通知要用到的字段全部塞进 Intent，这里只做「拼字符串 + 发」两件事。
 *
 * ## 权限
 * API 33+ 通知需要运行时权限 `POST_NOTIFICATIONS`。没有权限时**什么都不发，
 * 但也不崩**，并且把原因写进 logcat（用户看不到通知，至少排查的人能看到为什么）。
 *
 * ## 渠道
 * 渠道由 [Notifications] 统一注册（`gongda_class_remind`），这里只确保它存在，
 * **不新建渠道** —— 渠道的 id 一变，用户已经调过的提醒偏好就全没了。
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Notifications.ensureChannels(context)

        val item = itemOf(intent)
        if (item == null) {
            Log.w(TAG, "收到一条没带课程内容的课前提醒闹钟（action=${intent.action}），什么都不发")
            return
        }

        val text = ReminderPlan.textOf(item)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                TAG,
                "没有通知权限（POST_NOTIFICATIONS 未授予），「${item.courseName}」这条课前提醒" +
                    "（$text）发不出去；去系统的应用通知设置里打开之后，下一次课前提醒才会出现"
            )
            return
        }

        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_CLASS)
            // 通知栏小图标统一用品牌那枚（白 H + 四角星，`res/drawable/ic_notify_h.xml`）：
            // 系统那枚 android.R.drawable.ic_dialog_info 是灰色方块，与本应用其余通知不一致。
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(ReminderPlan.titleOf(item))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openTimetable(context, item))
            .build()

        try {
            NotificationManagerCompat.from(context).notify(item.requestCode, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "发课前提醒时被系统拒绝：${item.courseName}（${e.message}）", e)
        }
    }

    /**
     * 点通知跳课表页。路由名与 extra 名走 [OpenRoute] 里的常量
     * （与通知点击、AppWidget 共用同一套名字，避免两处各写一份字符串）。
     */
    private fun openTimetable(context: Context, item: ReminderPlan.Item): PendingIntent {
        val open = Intent(context, MainActivity::class.java).apply {
            putExtra(OpenRoute.EXTRA, OpenRoute.TIMETABLE)
        }
        return PendingIntent.getActivity(
            context,
            item.requestCode,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * 把 [ClassReminder] 排闹钟时塞进来的 extras 拼回一个 [ReminderPlan.Item]，
     * 好让标题与正文只用 [ReminderPlan.titleOf] / [ReminderPlan.textOf] 一处实现
     * （两处各写一遍文案，迟早出现「通知里的说法和设置页里的说法不一样」）。
     *
     * 必须有的只有 key、课程名、开始时刻；缺了就直接放弃发通知（**不猜内容** ——
     * 猜出来的通知等于撒谎）。节次、结束时刻、地点缺失都只影响正文的完整度。
     */
    private fun itemOf(intent: Intent): ReminderPlan.Item? {
        val key = intent.getStringExtra(ClassReminder.EXTRA_KEY) ?: return null
        val courseName = intent.getStringExtra(ClassReminder.EXTRA_COURSE_NAME) ?: return null
        val startText = intent.getStringExtra(ClassReminder.EXTRA_START_TEXT) ?: return null
        if (courseName.isBlank() || startText.isBlank()) return null
        val requestCode = intent.getIntExtra(ClassReminder.EXTRA_REQUEST_CODE, 0)
            .let { if (it == 0) ReminderPlan.requestCodeOf(key) else it }
        return ReminderPlan.Item(
            courseId = intent.getLongExtra(ClassReminder.EXTRA_COURSE_ID, 0L),
            courseName = courseName,
            day = intent.getIntExtra(ClassReminder.EXTRA_DAY, 0),
            startPeriod = intent.getIntExtra(ClassReminder.EXTRA_START_PERIOD, 0),
            endPeriod = intent.getIntExtra(ClassReminder.EXTRA_END_PERIOD, 0),
            startText = startText,
            endText = intent.getStringExtra(ClassReminder.EXTRA_END_TEXT) ?: "",
            room = intent.getStringExtra(ClassReminder.EXTRA_ROOM) ?: "",
            triggerAt = intent.getLongExtra(ClassReminder.EXTRA_TRIGGER_AT, 0L),
            aheadMinutes = intent.getIntExtra(ClassReminder.EXTRA_AHEAD_MINUTES, ReminderPlan.DEFAULT_AHEAD_MINUTES),
            requestCode = requestCode,
            key = key
        )
    }

    private companion object {
        const val TAG = "ReminderReceiver"
    }
}
