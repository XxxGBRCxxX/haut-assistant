package com.haut.assistant.schedule

import android.app.PendingIntent
import android.service.notification.StatusBarNotification

/**
 * **最近通知的「可操作句柄」**（2026-12-02，D12）。
 *
 * 为什么放在内存里：点开与回复要 `PendingIntent`，而它**不能序列化落盘**（跨进程重建后失效）。
 * 所以这里只留最近 [MAX] 条，进程被杀就清空 —— 工具回话里会如实说「重启后要等新通知」。
 *
 * 隐私：只存应用名、标题、正文摘要，不落盘、不导出；`notifyList` 只显示标题与正文前 40 字。
 */
object RecentNotifications {

    data class Recent(
        val key: String,
        val pkg: String,
        val app: String,
        val title: String,
        val text: String,
        val at: Long,
        val contentIntent: PendingIntent?,
        val replyIntent: PendingIntent?,
        /** 回复要带的 RemoteInput 结果 key（每个应用不一样）。 */
        val replyKey: String
    )

    const val MAX = 10

    private val list = java.util.concurrent.CopyOnWriteArrayList<Recent>()

    @Synchronized
    fun put(r: Recent) {
        list.removeAll { it.key == r.key }
        list.add(0, r)
        while (list.size > MAX) list.removeAt(list.size - 1)
    }

    fun all(): List<Recent> = list.toList()

    fun find(key: String): Recent? = list.firstOrNull { it.key == key }

    fun clear() = list.clear()

    /** 从一条状态栏通知里抠出能点/能回的东西；抠不到就只存文本。 */
    fun from(sbn: StatusBarNotification, appName: String, title: String, text: String): Recent {
        val n = sbn.notification
        val content = n.contentIntent
        var reply: PendingIntent? = null
        var replyKey = ""
        for (a in n.actions.orEmpty()) {
            val inputs = a.remoteInputs
            if (inputs.isNullOrEmpty()) continue
            reply = a.actionIntent
            replyKey = inputs.firstOrNull()?.resultKey.orEmpty()
            if (reply != null) break
        }
        return Recent(
            key = sbn.key,
            pkg = sbn.packageName,
            app = appName,
            title = title,
            text = text,
            at = sbn.postTime,
            contentIntent = content,
            replyIntent = reply,
            replyKey = replyKey
        )
    }
}
