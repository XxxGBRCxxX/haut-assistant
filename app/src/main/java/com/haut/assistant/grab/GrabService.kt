package com.haut.assistant.grab

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.OpenRoute
import com.haut.assistant.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 抢课的前台服务。
 *
 * ## 为什么必须是前台服务
 * 抢课要在用户切出去、锁屏的时候继续跑。普通后台线程随时会被系统掐掉，
 * 而抢课被掐掉的后果是「用户以为在抢，其实早就停了」—— 这是最不能接受的一种失败。
 * 前台服务会挂一条常驻通知，让用户始终知道它在干活、也随时能进来停掉它。
 *
 * ## 一条克制的话
 * 前台服务**不是保票**：手机厂商的省电策略、用户手动「强行停止」都能把它掐掉。
 * 所以这里如实说「正在抢课」，不说「一定会抢到」，也不假装自己掐不死。
 */
class GrabService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var engine: GrabEngine? = null

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // 第一步就把通知挂上：Android 要求 startForegroundService 之后 5 秒内必须 startForeground，
        // 在它之前插任何可能慢的活（读数据库、建通知渠道）都会踩线。
        running = true
        startForeground(NOTIFY_ID, buildNotification("正在准备抢课"))
        acquireWakeLock()
        Notifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (engine == null) {
            val e = GrabEngine(this)
            engine = e
            scope.launch {
                try {
                    e.run { text -> updateNotification(text) }
                } catch (t: Throwable) {
                    // 引擎整个崩了也要如实说，不许静悄悄地把通知留着骗人
                    updateNotification("抢课引擎出错了，任务已停下")
                } finally {
                    // 没有可跑的任务了 —— 收工，把常驻通知也收掉
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        engine?.stop()
        engine = null
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    // ── 常驻通知 ────────────────────────────────────────────────────────────

    private fun buildNotification(text: String): Notification {
        val body = text.ifBlank { "正在抢课" }
        return NotificationCompat.Builder(this, Notifications.CHANNEL_TASK)
            .setSmallIcon(R.drawable.ic_notify_h)
            .setContentTitle("HAUT正在抢课")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp())
            .addAction(0, "停下抢课", stopIntent())
            .build()
    }

    private fun updateNotification(text: String) {
        try {
            val nm = android.app.NotificationManager::class.java
            val manager = getSystemService(nm) as? android.app.NotificationManager ?: return
            manager.notify(NOTIFY_ID, buildNotification(text))
        } catch (t: Throwable) {
            // 通知刷不出去不影响抢课本身
        }
    }

    private fun openApp(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(OpenRoute.EXTRA, OpenRoute.GRAB)
        }
        return PendingIntent.getActivity(
            this,
            901,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopIntent(): PendingIntent {
        val intent = Intent(this, GrabService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(
            this,
            902,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // ── 唤醒锁 ──────────────────────────────────────────────────────────────

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gongda:grab")
            // 给个上限：就算这个服务因为系统原因没走到 onDestroy，锁也不会永远握着
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
            wakeLock = lock
        } catch (t: Throwable) {
            // 拿不到锁只是可能被系统睡掉，抢课本身照跑
        }
    }

    private fun releaseWakeLock() {
        try {
            val lock = wakeLock
            wakeLock = null
            if (lock != null && lock.isHeld) lock.release()
        } catch (t: Throwable) {
            // 释放失败不值得再抛
        }
    }

    companion object {
        /** 常驻通知的 id。抢到课的那条通知 id 在 [GrabEngine] 里另算一段（2100 起）。 */
        const val NOTIFY_ID = 1001

        private const val ACTION_STOP = "com.haut.assistant.action.STOP_GRAB"

        private const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L

        /**
         * 服务到底在不在跑。
         *
         * **只由服务的 onCreate / onDestroy 维护**，别处一律不准写 —— 与既有工程里
         * 「状态只由生命周期维护」是同一条规矩。界面拿它决定按钮上写「开始」还是「停下」。
         */
        @Volatile
        var running: Boolean = false
            private set

        fun start(ctx: Context) {
            val intent = Intent(ctx, GrabService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(ctx, intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, GrabService::class.java))
            } catch (t: Throwable) {
                // 服务本来就没跑
            }
        }

        /** 服务在不在跑。界面据此显示按钮，**不谎报运行中**。 */
        fun isRunning(ctx: Context): Boolean = running
    }
}
