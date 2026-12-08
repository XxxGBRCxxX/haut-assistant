package com.haut.assistant.campusnet

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import com.haut.assistant.MainActivity
import com.haut.assistant.Notifications
import com.haut.assistant.OpenRoute
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore

/**
 * 校园网掉线看守（2026-12-08）。
 *
 * 只在前台服务里做一件事：每隔一段时间发一次探针（见 [Reconnect]），
 * 连续失败就记一条消息 + 弹一条通知，恢复时再记一条。
 *
 * **服务本身不发认证请求** —— 原因写在 [Reconnect] 顶上，别改文案。
 *
 * 服务只在用户打开「校园网掉线提醒」开关时才起（默认关），关掉立刻停。
 */
class ReconnectService : Service() {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var fails = 0
    private var oks = 0
    private var downAtMs = 0L
    private var announcedDown = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFY_ID, buildNotification("正在看校园网", "掉线会提醒你"))
        thread = HandlerThread("campus-reconnect").also { it.start() }
        handler = Handler(thread!!.looper)
        handler?.post(loop)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 开关关着就自己停（与 FloatingBallService 同一道闸：被系统拉起来也不许乱跑）
        if (!Prefs.netAutoReconnect(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        super.onDestroy()
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!Prefs.netAutoReconnect(this@ReconnectService)) {
                stopSelf()
                return
            }
            val ok = Reconnect.probe()
            step(ok)
            val gap = if (ok) Reconnect.gapMs(1) else Reconnect.gapMs(fails.coerceAtLeast(1))
            handler?.postDelayed(this, gap)
        }
    }

    /**
     * 状态机：连续 [Reconnect.FAILS_TO_DOWN] 次失败算断，连续 [Reconnect.OKS_TO_UP] 次成功算恢复。
     *
     * 抽成函数是为了能在单测里直接喂结果 —— 真发 HTTP 的探针只在模拟器/真机上才有意义。
     */
    fun step(ok: Boolean) {
        if (ok) {
            oks++
            fails = 0
            if (announcedDown && oks >= Reconnect.OKS_TO_UP) {
                val took = if (downAtMs > 0) (System.currentTimeMillis() - downAtMs) / 1000 else 0
                MessageStore.post(
                    this,
                    MessageFeed.Kind.UTILITY,
                    "校园网恢复了",
                    Reconnect.upText(took),
                    target = OpenRoute.UTILITIES
                )
                announcedDown = false
                downAtMs = 0
                notify(Reconnect.upText(took))
            }
        } else {
            fails++
            oks = 0
            if (fails >= Reconnect.FAILS_TO_DOWN) {
                if (!announcedDown) {
                    announcedDown = true
                    downAtMs = System.currentTimeMillis()
                    MessageStore.post(
                        this,
                        MessageFeed.Kind.UTILITY,
                        "校园网掉线了",
                        Reconnect.downText(fails),
                        target = OpenRoute.UTILITIES
                    )
                }
                notify(Reconnect.downText(fails))
            }
        }
    }

    private fun notify(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching { nm.notify(NOTIFY_ID, buildNotification("校园网", text)) }
    }

    private fun buildNotification(title: String, text: String): Notification {
        Notifications.ensureChannels(this)
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(OpenRoute.EXTRA_MSG, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return androidx.core.app.NotificationCompat.Builder(this, Notifications.CHANNEL_MSG)
            .setSmallIcon(com.haut.assistant.R.drawable.ic_notify_h)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val NOTIFY_ID = 1201

        /** 开关打开时调用；重复调用无副作用。 */
        fun start(ctx: Context) {
            runCatching {
                ctx.startForegroundService(Intent(ctx, ReconnectService::class.java))
            }
        }

        /** 开关关掉时调用。 */
        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, ReconnectService::class.java)) }
        }
    }
}
