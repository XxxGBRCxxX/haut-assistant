package com.haut.assistant.notify

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.content.ContextCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R
import com.haut.assistant.express.PickupCode
import com.haut.assistant.express.PickupCore
import com.haut.assistant.express.PickupStore
import com.haut.assistant.lib.QrImage
import java.io.File

/**
 * 消息中心的落盘与系统通知（2026-12-08）。
 *
 * 规矩三条：
 * 1. **先落盘、再发系统通知**。通知权限没给、渠道被关，收件箱里仍然有记录 ——
 *    用户回到 App 能看到，不会因为一条系统通知被静音就以为「什么都没发生」。
 * 2. **同一个渠道**（[Notifications.CHANNEL_MSG]）：消息中心是一类东西，
 *    用户想静音就一次静音掉，不用挨个关。
 * 3. 主线程安全：读写用 `synchronized`；`bump` 只是给 Compose 一个重绘信号。
 */
object MessageStore {

    private const val FILE = "messages.tsv"
    private const val KEY_NOTIFY = "msg_notify"
    private const val KEY_QUIET = "msg_rule_quiet"
    private const val KEY_QUIET_START = "msg_rule_quiet_start"
    private const val KEY_QUIET_END = "msg_rule_quiet_end"
    private const val KEY_WORDS = "msg_rule_words"
    private const val KEY_MUTE_LOW = "msg_rule_mute_low"

    /** 铃铛上的未读数（Compose 观察到它变化就重绘）。 */
    val unreadState = androidx.compose.runtime.mutableStateOf(0)

    /** 新消息到达的序号（消息页据此刷新）。 */
    val versionState = androidx.compose.runtime.mutableStateOf(0)

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    @Synchronized
    fun list(ctx: Context): List<MessageFeed.Item> = runCatching {
        val f = file(ctx)
        if (!f.isFile) emptyList() else MessageFeed.decode(f.readText())
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(ctx: Context, list: List<MessageFeed.Item>) {
        runCatching { file(ctx).writeText(MessageFeed.encode(list)) }
        unreadState.value = MessageFeed.unread(list)
        // 任何写入（新消息 / 已读 / 删除 / 清空）都推进版本号，消息页才会重读列表
        versionState.value = versionState.value + 1
    }

    /** 刷新铃铛角标（打开 App 时调一次）。 */
    fun refresh(ctx: Context) {
        unreadState.value = MessageFeed.unread(list(ctx))
    }

    /**
     * 记一条消息，并按需发系统通知。
     *
     * @param target 点开要去哪儿（路由名，见 [com.haut.assistant.ui.Route]），空则只读。
     * @param push 是否同时发系统通知（默认 true）。
     * @return 落盘后的这条（带分配好的 id）。
     */
    fun post(
        ctx: Context,
        kind: MessageFeed.Kind,
        title: String,
        body: String = "",
        target: String = "",
        push: Boolean = true
    ): MessageFeed.Item {
        val now = System.currentTimeMillis()
        val old = list(ctx)
        val item = MessageFeed.Item(
            id = MessageFeed.nextId(old, now),
            kind = kind,
            at = now,
            title = title,
            body = body,
            target = target
        )
        val next = MessageFeed.add(old, item, now)
        save(ctx, next)
        // 去重命中时列表里那条其实是被刷新的旧 id，按「标题+目标」找回真正落盘的那条
        val stored = next.firstOrNull { it.title == title && it.target == target } ?: item
        if (push && notifyOn(ctx) && MessageRules.decide(stored, now, rules(ctx)).push) push(ctx, stored)
        return stored
    }

    fun markRead(ctx: Context, id: Long) {
        save(ctx, MessageFeed.markRead(list(ctx), id))
    }

    fun markAllRead(ctx: Context) {
        save(ctx, MessageFeed.markAllRead(list(ctx)))
    }

    fun remove(ctx: Context, id: Long) {
        save(ctx, MessageFeed.remove(list(ctx), id))
    }

    fun clear(ctx: Context) {
        save(ctx, emptyList())
    }

    /** 系统通知总开关（设置里可关；关掉后消息仍在收件箱）。 */
    fun notifyOn(ctx: Context): Boolean =
        ctx.getSharedPreferences("gongda_prefs", Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIFY, true)

    fun setNotifyOn(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("gongda_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_NOTIFY, on).apply()
    }

    /** 消息中心规则：免打扰开关与起止时刻（按当天分钟数保存）。 */
    fun rules(ctx: Context): MessageRules.Config {
        val p = ctx.getSharedPreferences("gongda_prefs", Context.MODE_PRIVATE)
        return MessageRules.Config(
            quietEnabled = p.getBoolean(KEY_QUIET, true),
            quietStart = p.getInt(KEY_QUIET_START, 23 * 60),
            quietEnd = p.getInt(KEY_QUIET_END, 7 * 60),
            extraWords = MessageRules.splitWords(p.getString(KEY_WORDS, "").orEmpty()),
            muteLow = p.getBoolean(KEY_MUTE_LOW, false)
        )
    }

    fun setRules(ctx: Context, cfg: MessageRules.Config) {
        ctx.getSharedPreferences("gongda_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_QUIET, cfg.quietEnabled)
            .putInt(KEY_QUIET_START, cfg.quietStart)
            .putInt(KEY_QUIET_END, cfg.quietEnd)
            .putString(KEY_WORDS, cfg.extraWords.joinToString("、"))
            .putBoolean(KEY_MUTE_LOW, cfg.muteLow)
            .apply()
    }

    private fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }


    /** 只给取件码类通知挑一个待取件；没有就返回 null。 */
    private fun pickupOf(ctx: Context, item: MessageFeed.Item): PickupCode? {
        if (item.kind != MessageFeed.Kind.EXPRESS) return null
        val all = PickupStore.load(ctx)
        if (all.isEmpty()) return null
        val text = item.title + " " + item.body
        if (!text.contains("取件码") && !text.contains("出库码")) return null
        return all.firstOrNull { !it.picked && text.contains(it.code) }
            ?: PickupCore.firstOpen(all)
    }

    private fun push(ctx: Context, item: MessageFeed.Item) {
        if (!canPost(ctx)) return
        Notifications.ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val open = PendingIntent.getActivity(
            ctx,
            item.id.toInt(),
            Intent(ctx, MainActivity::class.java).apply {
                if (item.target.isBlank()) {
                    putExtra(com.haut.assistant.OpenRoute.EXTRA_MSG, true)
                } else {
                    putExtra(com.haut.assistant.OpenRoute.EXTRA, item.target)
                }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notifyId = (item.id % 100000).toInt() + 1000
        val b = NotificationCompat.Builder(ctx, Notifications.CHANNEL_MSG)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(item.kind.label + " · " + item.headline)
            .setContentText(MessageFeed.pushLine(item))
            .setAutoCancel(true)
            .setContentIntent(open)
        val pick = pickupOf(ctx, item)
        if (pick == null) {
            b.setStyle(NotificationCompat.BigTextStyle().bigText(MessageFeed.pushLine(item)))
        } else {
            val text = MessageFeed.pushLine(item) + "\n取件码：" + pick.code
            b.setStyle(NotificationCompat.BigTextStyle().bigText(text))
            b.setContentText("取件码 " + pick.code)
            val pic = runCatching { QrImage.bitmap(pick.code, 640) }.getOrNull()
            if (pic != null) b.setLargeIcon(pic).setStyle(NotificationCompat.BigPictureStyle().bigPicture(pic).setBigContentTitle("取件码 " + pick.code).setSummaryText(text))
            val copy = Intent(ctx, PickupNotifyAction::class.java).setAction(PickupNotifyAction.ACTION_COPY)
                .putExtra(PickupNotifyAction.EXTRA_CODE, pick.code)
            val done = Intent(ctx, PickupNotifyAction::class.java).setAction(PickupNotifyAction.ACTION_PICK)
                .putExtra(PickupNotifyAction.EXTRA_ID, pick.id)
                .putExtra(PickupNotifyAction.EXTRA_NOTIFY_ID, notifyId)
            val pf = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val copyPi = PendingIntent.getBroadcast(ctx, item.id.toInt() * 4 + 1, copy, pf)
            val donePi = PendingIntent.getBroadcast(ctx, item.id.toInt() * 4 + 2, done, pf)
            b.addAction(R.drawable.ic_notify_h, "复制取件码", copyPi)
                .addAction(R.drawable.ic_notify_h, "已取走", donePi)
        }
        val n = b.build()
        runCatching { nm.notify(notifyId, n) }
    }
}
