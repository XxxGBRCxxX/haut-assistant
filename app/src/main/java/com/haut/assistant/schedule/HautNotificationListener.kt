package com.haut.assistant.schedule

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * **读别人的通知**（2026-12-01 用户要求「有人给我发消息时」）。
 *
 * 前提：用户在「设置 → 通知 → 通知使用权」里给本应用授权（系统不允许应用自己开）。
 * 没授权时这个服务根本不会被系统绑定，等于规则里的 `notify` 不会触发 —— 界面上会如实提示。
 *
 * ## 只做三件事
 * 1. 跳过本应用自己的通知（否则「AI 的通知 → 触发规则 → 又发通知」会自己套自己）；
 * 2. 跳过 `ongoing`（前台服务、下载进度这些一直在的通知）；
 * 3. 交给 [EventRunner] 去匹配规则（应用名/包名/关键字）。
 *
 * 隐私边界：**只读标题与正文**，不写日志、不落盘，除非用户配了 `remember` 动作。
 */
class HautNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val s = sbn ?: return
        if (s.packageName == packageName) return
        val n = s.notification ?: return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val ctx: Context = applicationContext
        val appName = runCatching {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(s.packageName, 0)).toString()
        }.getOrDefault(s.packageName)
        // 留一个「可点/可回」的句柄（D12）：点开与回复要用 PendingIntent，只能放内存
        runCatching { RecentNotifications.put(RecentNotifications.from(s, appName, title, text)) }
        EventRunner.fireNotify(ctx, appName, s.packageName, title, text)
        // 值守（2026-12-02）：与事件规则并行，命中的记进 watchLog，供 watch.report 读
        runCatching { EventRunner.watchNotify(ctx, appName, title, text) }
    }
}
