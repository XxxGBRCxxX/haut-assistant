package com.haut.assistant.reserve

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.OpenRoute
import com.haut.assistant.R
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore
import androidx.core.app.NotificationCompat

/**
 * 场地预约到点的广播（2026-12-08）。
 *
 * 做三件事，顺序不能换：
 * 1. **记消息**（消息中心留痕）—— 先记，后面通知被系统拦掉也还有记录。
 * 2. **弹通知**：点一下直接落到「体育场地预约」网页（`Route.WebEmbed("sports")`）。
 * 3. **续订下一次**：同一条计划每周自己续上，排完这条就不再管。
 *
 * 计划在响之前被删掉 / 关掉 → 什么都不做（账本里找不到就是没有）。
 */
class VenueReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != VenueStore.ACTION_FIRE) return
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        val plans = VenueStore.load(context)
        val index = plans.indexOfFirst { it.id == id }
        if (index < 0) return
        val plan = plans[index]
        if (!plan.enabled) return

        MessageStore.post(
            context, MessageFeed.Kind.UTILITY,
            VenuePlan.fireTitle(), VenuePlan.fireBody(plan),
            target = OpenRoute.RESERVE
        )
        notify(context, plan)
        // 应用正在前台时（用户就守着这一页），把预约页直接推到眼前，省掉一次点通知（2026-12-08）。
        // 后台不这么做：Android 10 起后台启动 Activity 会被拦，硬来只会「什么都没发生」。
        if (plan.autoOpen && com.haut.assistant.core.AppVisible.inForeground) {
            runCatching {
                context.startActivity(
                    Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        putExtra(OpenRoute.EXTRA, plan.pageKey.ifBlank { OpenRoute.SPORTS })
                    }
                )
            }
        }
        // 续订：把这一条的下一次排上（其余计划不受影响）。
        VenueStore.rescheduleOne(context, index, plan)
    }

    private fun notify(ctx: Context, plan: VenuePlan.Plan) {
        runCatching {
            Notifications.ensureChannels(ctx)
            val go = PendingIntent.getActivity(
                ctx, 0,
                Intent(ctx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(OpenRoute.EXTRA, OpenRoute.SPORTS)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_MSG)
                .setSmallIcon(R.drawable.ic_notify_h)
                .setContentTitle(VenuePlan.fireTitle())
                .setContentText("「${plan.title}」现在去约")
                .setStyle(NotificationCompat.BigTextStyle().bigText(VenuePlan.fireBody(plan)))
                .setAutoCancel(true)
                .setContentIntent(go)
                .build()
            ctx.getSystemService(NotificationManager::class.java).notify(NOTIFY_ID, n)
        }
    }

    companion object {
        const val EXTRA_ID = "com.haut.assistant.venue.PLAN_ID"
        private const val NOTIFY_ID = 1320
    }
}
