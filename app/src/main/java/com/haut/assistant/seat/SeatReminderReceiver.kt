package com.haut.assistant.seat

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
import com.haut.assistant.R

/**
 * 座位预约提醒到点之后发通知的那一环。
 *
 * **这个接收器 `exported=false`**（见 AndroidManifest.xml）：它没有 intent-filter，
 * 只有本应用排的显式 `PendingIntent` 唤得起来，外部应用伪造不出一条座位提醒。
 *
 * ## 为什么 Intent 里只带一个预约编号
 * [SeatReminder] 排闹钟时只把预约编号塞进 Intent，座位名与开始时刻**从账本里取**
 * （[SeatReminder.find]）。这样文案只有一处实现：标题与正文都走
 * [SeatReminder.titleOf] / [SeatReminder.textOf]，不会出现「通知里说的和设置页里说的不一样」。
 * 编号取不到、或账本里已经没有这一条（用户撤了预约）时，**安静地什么都不发**，绝不崩。
 *
 * ## 权限
 * API 33+ 通知要运行时权限 `POST_NOTIFICATIONS`。没有权限时什么都不发、也不崩，
 * 只写 logcat；账本上这一条**故意不摘**，免得下次重排时以为它已经提醒过了。
 *
 * ## 渠道
 * 渠道 id 只从 [Notifications.CHANNEL_SEAT] 取，先用 [Notifications.ensureChannels] 确保它存在，
 * **不在这里新建渠道** —— 渠道 id 一变，用户已经调过的提醒偏好就全没了。
 *
 * ## 两次提醒，发完之后的处理不一样
 * 这个 Intent 里多带一项 [SeatReminder.EXTRA_KIND]：`start` 是「快到点了」那一响、`end` 是
 * 「快结束了」那一响（常量见 [SeatReminder.KIND_START] / [SeatReminder.KIND_END]）。
 * 升级之前排进系统里的闹钟没有这一项，那**一律按 start 认** —— 它们本来就是开始提醒，
 * 新版本不能因为是老 Intent 就把它们当结束提醒发出去。
 *
 * - start 响完**不能整条摘掉**：结束那一次还等着响。只调 [SeatReminder.consumeStart] 记下
 *   「这条的开始已经消费过」；不记的话下一次重排又会把这一个已经过去的闹钟排上，
 *   用户每进一次「我的」就多收一条重复通知。
 * - end 响完调 [SeatReminder.remove] 把这一条摘掉（同时撤掉它的两个闹钟、重排剩下的）。
 *   不摘的话下一次重排会再排一次，用户第二天还会收到同一条。
 *
 * 通知编号也分成两套（[SeatReminder.requestCodeOf] / [SeatReminder.endRequestCodeOf]）：
 * 两个 `PendingIntent`、两条通知各用各的号，先响的那条不会被后响的顶掉。
 */
class SeatReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Notifications.ensureChannels(context)

        val bookingId = intent.getStringExtra(SeatReminder.EXTRA_BOOKING_ID)?.trim().orEmpty()
        if (bookingId.isEmpty()) {
            Log.w(TAG, "收到一条没带预约编号的座位提醒闹钟（action=${intent.action}），什么都不发")
            return
        }

        val item = SeatReminder.find(context, bookingId)
        if (item == null) {
            Log.w(TAG, "账本里已经没有预约 $bookingId 这一条了（用户撤了、或提醒已经发过），这条不发")
            return
        }

        // 老 Intent 没有这一项，一律当开始那一次。
        val kind = intent.getStringExtra(SeatReminder.EXTRA_KIND) ?: SeatReminder.KIND_START
        val ending = kind == SeatReminder.KIND_END
        val requestCode = if (ending) {
            SeatReminder.endRequestCodeOf(bookingId)
        } else {
            SeatReminder.requestCodeOf(bookingId)
        }
        val title = if (ending) SeatReminder.endTitleOf(item) else SeatReminder.titleOf(item)
        val now = System.currentTimeMillis()
        val text = if (ending) SeatReminder.endTextOf(item, now) else SeatReminder.textOf(item, now)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                TAG,
                "没有通知权限（POST_NOTIFICATIONS 未授予），预约 $bookingId 这条座位提醒（$kind，" +
                    "$text）发不出去；这一条不从账本里摘，免得下次重排以为它已经提醒过了"
            )
            return
        }

        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_SEAT)
            // 通知栏小图标统一用品牌那枚（白 H + 四角星，`res/drawable/ic_notify_h.xml`），
            // 与课前提醒、抢课结果保持一致。
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, requestCode))
            .build()

        try {
            NotificationManagerCompat.from(context).notify(requestCode, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "发座位提醒时被系统拒绝：预约 $bookingId（${e.message}）", e)
            return
        }

        // 顺序必须是「先发出去、再改账本」：改早了就等于把发失败的那次当成已提醒丢掉；
        // 不改又会重复提醒。两类各自怎么收尾见类注释（start 只记记号，end 整条摘掉）。
        try {
            if (ending) {
                SeatReminder.remove(context, bookingId)
            } else {
                SeatReminder.consumeStart(context, bookingId)
            }
        } catch (e: Exception) {
            Log.w(TAG, "座位提醒（$kind）发出去了，但账本没能收尾干净：预约 $bookingId（${e.message}）", e)
        }
    }

    /**
     * 点通知进 App。这里**只开首页、不带路由 extra**：图书馆那几页在 OpenRoute 里
     * 没有登记路由名（现有只有课表与抢课两条），硬编一个不存在的名字只会让点击落到
     * 「认不出的路由」上；带不了就老老实实把 App 打开。
     */
    private fun openApp(context: Context, requestCode: Int): PendingIntent {
        val open = Intent(context, MainActivity::class.java)
        return PendingIntent.getActivity(
            context,
            requestCode,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private companion object {
        const val TAG = "SeatReminderReceiver"
    }
}
