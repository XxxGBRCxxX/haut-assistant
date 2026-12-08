package com.haut.assistant.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.haut.assistant.data.prefs.Prefs

/**
 * **事件到了怎么处理**（2026-12-01）：把命中的规则变成通知 / 待发提问 / 记忆。
 *
 * 三种动作都只做一件事，绝不偷偷执行写操作：
 * - `notify`：发一条通知（标题=规则里的文字）；
 * - `ask`：发一条通知，**点开才问**（后台不敢自动调 AI：可能没票、也可能烧额度）；
 * - `remember`：写进 `Prefs` 的 `mem_event_<事件>`，`memory.get` 能读到（只留最近 20 条）。
 */
object EventRunner {

    private const val CHANNEL = "haut_event"
    private const val NOTIFY_BASE = 7900

    /** 广播类事件统一入口：[detail] 是给人看的一句（例如「电量 12%」）。 */
    fun fire(ctx: Context, event: String, detail: String = "") {
        val list = EventRules.decode(Prefs.eventRules(ctx))
        val hits = list.filter { it.enabled && it.event == event }
        if (hits.isEmpty()) return
        var updated = list
        for (r in hits) {
            when (r.action) {
                EventRules.ACT_REMEMBER -> rememberEvent(ctx, event, detail.ifBlank { r.text })
                EventRules.ACT_ASK -> post(ctx, r, "到点了，替你问一句", r.text)
                else -> post(ctx, r, "事件提醒", r.text.ifBlank { detail }.ifBlank { event })
            }
            updated = EventRules.hit(updated, r.id)
        }
        Prefs.setEventRules(ctx, EventRules.encode(updated))
    }

    /** 通知类事件（来自 [HautNotificationListener]）。 */
    fun fireNotify(ctx: Context, appName: String, pkg: String, title: String, text: String) {
        val list = EventRules.decode(Prefs.eventRules(ctx))
        val hits = list.filter {
            it.enabled && EventRules.matchNotify(it, appName, pkg, title, text)
        }
        if (hits.isEmpty()) return
        var updated = list
        for (r in hits) {
            val body = if (title.isBlank()) text else title + "：" + text
            when (r.action) {
                EventRules.ACT_REMEMBER -> rememberEvent(ctx, EventRules.EV_NOTIFY, appName + " · " + body)
                EventRules.ACT_ASK -> post(ctx, r, "有条消息，要不要我看看", r.text)
                else -> post(ctx, r, appName + " 有新消息", body)
            }
            updated = EventRules.hit(updated, r.id)
        }
        Prefs.setEventRules(ctx, EventRules.encode(updated))
    }

    /**
     * **值守命中**（2026-12-02 用户要求「主动感知 / 后台值守」）。
     *
     * 与事件规则并行：事件规则是「响一下」，值守是「记下来」。
     * 由通知监听调用（[HautNotificationListener]），命中的写进 `Prefs.watchLog`，
     * 用户问「刚才有谁找我」时 `watch.report` 读它。
     *
     * 只记文字、不点开应用；**没有通知使用权就收不到**（工具里会直说）。
     */
    fun watchNotify(ctx: Context, appName: String, title: String, text: String) {
        val rules = com.haut.assistant.ai.WatchPlan.decodeRules(Prefs.watchRules(ctx))
        if (rules.isEmpty()) return
        val cal = java.util.Calendar.getInstance()
        val nowMin = com.haut.assistant.ai.WatchPlan.minuteOfDay(
            cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE)
        )
        val body = if (title.isBlank()) text else title + "：" + text
        val hit = rules.filter {
            com.haut.assistant.ai.WatchPlan.match(it, appName, body, nowMin)
        }
        if (hit.isEmpty()) return
        val log = com.haut.assistant.ai.WatchPlan.decodeLog(Prefs.watchLog(ctx))
        Prefs.setWatchLog(
            ctx,
            com.haut.assistant.ai.WatchPlan.encodeLog(
                com.haut.assistant.ai.WatchPlan.record(
                    log,
                    com.haut.assistant.ai.WatchPlan.Hit(System.currentTimeMillis(), appName, body)
                )
            )
        )
        Prefs.setWatchRules(
            ctx,
            com.haut.assistant.ai.WatchPlan.encodeRules(
                com.haut.assistant.ai.WatchPlan.bump(rules, hit.map { it.id }.toSet())
            )
        )
    }

    /** 记进记忆（只留最近 20 条，避免无限长）。 */
    private fun rememberEvent(ctx: Context, event: String, line: String) {
        val key = "event_" + event
        val old = Prefs.memoryGet(ctx, key)
        val stamp = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date())
        val rows = (old.split("\n").filter { it.isNotBlank() } + "$stamp $line").takeLast(20)
        Prefs.memorySet(ctx, key, rows.joinToString("\n"))
    }

    private fun post(ctx: Context, rule: EventRules.Rule, title: String, body: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, "事件提醒", NotificationManager.IMPORTANCE_DEFAULT)
            runCatching { nm.createNotificationChannel(ch) }
        }
        val open = Intent(ctx, Class.forName("com.haut.assistant.MainActivity")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (rule.action == EventRules.ACT_ASK) {
                putExtra("com.haut.assistant.extra.SCHEDULE_ASK", rule.text)
            }
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getActivity(ctx, rule.id.toInt() + 2000, open, flags)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(NOTIFY_BASE + rule.id.toInt(), n) }
    }
}
