package com.haut.assistant.utilities

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.api.WanxiaoApi

/**
 * **宿舍电费低余额提醒**（2026-11-30 用户要求）。
 *
 * ## 什么时候提醒
 * 每次「查房间详情」成功之后比一次：余额低于用户设的阈值就发一条通知。
 * **同一个房间、同一天只发一次** —— 反复点刷新不该反复响；但第二天还低就再响一次
 * （很多人就是靠第二条去充钱的）。
 *
 * ## 三条不糊弄
 * 1. **余额读不到（null）不提醒**，也不当成 0：那是「这次没读到」，不是「没钱了」；
 * 2. 阈值是用户设的，**默认 10 元**（够撑两三天电，夏天一晚空调就是这个量级）；
 * 3. 通知里写明**房间 + 余额 + 阈值**，不写「请及时充值」这种没信息量的话。
 */
object UtilityAlert {

    /** 默认阈值（元）。 */
    const val DEFAULT_THRESHOLD = 10.0

    /** 判断要不要提醒（纯逻辑，可单测）。 */
    fun shouldWarn(remainYuan: Double?, threshold: Double): Boolean {
        if (remainYuan == null) return false      // 没读到 ≠ 没钱
        if (threshold <= 0.0) return false        // 关了
        return remainYuan < threshold
    }

    /** 通知正文：`6 号楼 305 · 剩 3.20 元（低于你设的 10 元）`。 */
    fun lineOf(room: String, remainYuan: Double, threshold: Double): String =
        room.trim().ifBlank { "宿舍" } + " · 剩 " +
            String.format(java.util.Locale.US, "%.2f", remainYuan) + " 元（低于你设的 " +
            trimNum(threshold) + " 元）"

    /** 阈值文本：整数不带小数点。 */
    fun trimNum(v: Double): String =
        if (v == Math.floor(v) && Math.abs(v) < 1e6) v.toInt().toString()
        else String.format(java.util.Locale.US, "%.1f", v)

    // ────────────────────────── 偏好：阈值 + 今天提醒过谁 ──────────────────────────

    /** 用户在界面上设的阈值（0 = 关掉提醒）。 */
    fun threshold(ctx: Context): Double = Prefs.utilityAlertYuan(ctx)

    fun setThreshold(ctx: Context, yuan: Double) = Prefs.setUtilityAlertYuan(ctx, yuan)

    /** 今天已经提醒过的房间（`verify` 值），用来做「同一天只响一次」。 */
    fun warnedToday(ctx: Context, day: String): String =
        Prefs.utilityWarned(ctx).takeIf { it.startsWith(day + "|") }?.substring(day.length + 1).orEmpty()

    private fun saveWarned(ctx: Context, day: String, rooms: Set<String>) =
        Prefs.setUtilityWarned(ctx, if (rooms.isEmpty()) "" else day + "|" + rooms.joinToString(","))

    // ────────────────────────── 主入口 ──────────────────────────

    /**
     * 查完水电之后调一次。
     *
     * @param day 当天日期串（`2026-11-30`），由调用方给，便于单测
     * @return 真的发出去了没有
     */
    fun checkAndNotify(
        ctx: Context,
        water: WanxiaoApi.Water,
        day: String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
            .format(java.util.Date())
    ): Boolean {
        val threshold = threshold(ctx)
        val remain = water.remainYuan
        if (!shouldWarn(remain, threshold)) return false
        val already = warnedToday(ctx, day).split(",").filter { it.isNotBlank() }.toHashSet()
        if (already.contains(water.verify)) return false
        if (!canPost(ctx)) return false

        val body = lineOf(water.room, remain!!, threshold)
        Notifications.ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val open = PendingIntent.getActivity(
            ctx, NOTIFY_ID, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_TASK)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle("宿舍电费快用完了")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        val ok = runCatching { nm.notify(NOTIFY_ID, n) }.isSuccess
        if (ok) {
            runCatching {
                com.haut.assistant.notify.MessageStore.post(
                    ctx,
                    com.haut.assistant.notify.MessageFeed.Kind.UTILITY,
                    "宿舍电费快用完了",
                    body,
                    target = "utilities"
                )
            }
            already.add(water.verify)
            saveWarned(ctx, day, already)
        }
        return ok
    }

    private fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private const val NOTIFY_ID = 7401
}
