package com.haut.assistant.notify

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.R

/**
 * 「正在跑」的前台服务（2026-11-08 用户要求「校园跑刷跑倒计时」）。
 *
 * ## 它干什么
 * 跑步页每上报一次进度，就调 [update] 把「已跑 / 目标 / 还剩 / 配速」写进通知栏。
 * 用户切出去回微信、看别的应用时，状态栏那条还在走 —— 这就是它的全部价值。
 *
 * ## 为什么是「被动更新」而不是自己算
 * 距离与耗时**只有跑步页知道**（它是轨迹生成 + 上传的那一端）。服务如果自己按时间推，
 * 就会和页面上的数对不上（真实轨迹有快慢、有暂停）。所以这里只做一件事：**把页面给的数画出来**。
 *
 * ## 何时起停
 * - 起跑成功后 [start]（页面调）；
 * - 跑步结束 / 失败 / 用户取消 → [stop]（页面调）；
 * - **服务自己不会超时退出** —— 跑步可能跑 20 分钟，中途不能让通知栏那条自己消失。
 *   但它在 `onDestroy` 里会清掉通知，避免「跑完了还挂着正在跑」。
 */
class RunProgressService : Service() {

    companion object {
        /** 通知 id（固定值才会「更新」而不是「再发一条」）。 */
        const val NOTIFY_ID = 2002

        /** 更新进度的 intent action。 */
        const val ACTION_UPDATE = "com.haut.assistant.action.RUN_PROGRESS_UPDATE"
        const val ACTION_STOP = "com.haut.assistant.action.RUN_PROGRESS_STOP"

        /** 诊断用标签：`adb shell dumpsys power | grep haut` 能看到这把锁。 */
        private const val WAKE_TAG = "haut:run-submit"
        /** 30 分钟上限：一次提交十几分钟，留够余量又能兜住忘了 stop 的泄漏。 */
        private const val WAKE_TIMEOUT_MS = 30L * 60L * 1000L

        const val EXTRA_DONE = "done_m"
        const val EXTRA_TARGET = "target_m"
        const val EXTRA_ELAPSED = "elapsed_sec"

        /** 开跑：起服务并放一条「刚开始」。 */
        fun start(ctx: Context, targetM: Double) {
            runCatching {
                Notifications.ensureChannels(ctx)
                val i = Intent(ctx, RunProgressService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_DONE, 0.0)
                    putExtra(EXTRA_TARGET, targetM)
                    putExtra(EXTRA_ELAPSED, 0)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
                else ctx.startService(i)
            }
        }

        /** 上报一次进度（幂等：服务没起就顺手起）。 */
        fun update(ctx: Context, doneM: Double, targetM: Double, elapsedSec: Int) {
            runCatching {
                val i = Intent(ctx, RunProgressService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_DONE, doneM)
                    putExtra(EXTRA_TARGET, targetM)
                    putExtra(EXTRA_ELAPSED, elapsedSec)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
                else ctx.startService(i)
            }
        }

        /** 结束（跑完 / 失败 / 取消）。 */
        fun stop(ctx: Context) {
            runCatching {
                ctx.startService(Intent(ctx, RunProgressService::class.java).apply { action = ACTION_STOP })
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
        // **锁住 CPU**（2026-11-20 用户要求「锁后台防杀死」）。
        //
        // 提交要按真实节奏真的等十来分钟，这期间如果屏幕灭了、系统进 Doze，
        // 那些本该每 15 秒发一次的轨迹点会被一并挂起 —— 时间线立刻对不上，
        // 服务端那边就是又一次 1112。前台服务只管「不被杀」，**不管「CPU 不被睡」**，
        // 两件事得分开做。
        //
        // PARTIAL_WAKE_LOCK：屏幕照常可以灭（省电），只保 CPU 与网络。
        // 给 30 分钟上限：正常一次提交十几分钟，留够余量又能兜住「忘了 stop」的泄漏。
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_TAG).also {
                it.setReferenceCounted(false)
                it.acquire(WAKE_TIMEOUT_MS)
            }
        }
        // Android 14 起 startForeground 必须 5 秒内调用
        startForeground(NOTIFY_ID, build("正在准备跑步", "起跑中…", -1))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }
        val done = intent?.getDoubleExtra(EXTRA_DONE, 0.0) ?: 0.0
        val target = intent?.getDoubleExtra(EXTRA_TARGET, 0.0) ?: 0.0
        val elapsed = intent?.getIntExtra(EXTRA_ELAPSED, 0) ?: 0
        val text = RunProgress.of(RunProgress.Input(doneM = done, targetM = target, elapsedSec = elapsed))
        // **通知栏进度条**（2026-11-20 用户要求「增加水平进度条」）：
        // `setProgress` 会在正文下面画一条横条（Android 通知的标准做法）。
        // 目标未知时传 0/0 = 真·不确定进度（不画条），不拿 0% 冒充。
        val pct = if (target > 1.0) {
            ((done / target) * 100.0).coerceIn(0.0, 100.0).toInt()
        } else -1
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { nm?.notify(NOTIFY_ID, build(text.title, text.full, pct)) }
        runCatching { nm?.notify(NOTIFY_ID, build(text.title, text.full, pct)) }
        return START_STICKY
    }

    override fun onDestroy() {
        // 释放 CPU 锁（2026-11-20）：不释放的话它会一直撑到 30 分钟超时才松手，
        // 期间用户手机就是「屏幕灭了也掉电快」。
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFY_ID)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 提交期间握着的那把 CPU 锁；服务销毁时释放。 */
    private var wakeLock: PowerManager.WakeLock? = null

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun build(title: String, body: String, pct: Int): Notification {

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, Notifications.CHANNEL_TASK)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle(title)
            .setContentText(body.replace("\n", " · "))
            // 进度条：pct < 0 表示「目标未知」，这时传 0/0 让系统不画条
            .setProgress(if (pct < 0) 0 else 100, pct.coerceAtLeast(0), pct < 0)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)            // 跑步没结束就划不掉
            .setOnlyAlertOnce(true)      // 每次更新不响
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
    }
}
