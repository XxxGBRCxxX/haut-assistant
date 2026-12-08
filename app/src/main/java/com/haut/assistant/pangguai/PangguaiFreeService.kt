package com.haut.assistant.pangguai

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
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.PangguaiApi
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore

/**
 * 胖乖空闲看守（2026-12-08）。
 *
 * 每 [FreeWatch.POLL_MS] 问一次 `machine/detail`，`deviceWorkStatus` 变成 10 就记一条消息 +
 * 弹一条通知，然后**自己停** —— 用户要的是「空出来提醒一条」，不是持续播报。
 *
 * ## 三条边界
 *
 * 1. 没有 token / 没有设备编号 → 立刻停，不空转（界面那边已经挡过一次，这里再挡是不让
 *    「服务被系统拉起来」时白跑）。
 * 2. 超过 [FreeWatch.MAX_WATCH_MS]（3 小时）自动停，并记一条「没等到」的消息 ——
 *    不声不响地停掉，用户会一直以为还在盯。
 * 3. 查询失败**不清空看守**：一次网络抖动不代表机器空了，连续 5 次失败才停并说明原因。
 */
class PangguaiFreeService : Service() {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var fails = 0
    private var lastStatus: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFY_ID, buildNotification("正在盯胖乖的设备", "空出来会提醒你一次"))
        thread = HandlerThread("pangguai-free").also { it.start() }
        handler = Handler(thread!!.looper)
        handler?.post(loop)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!FreeWatch.isOn(this) || FreeWatch.machineId(this).isBlank() || FreeWatch.token(this).isBlank()) {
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
            if (!FreeWatch.isOn(this@PangguaiFreeService)) {
                stopSelf()
                return
            }
            val id = FreeWatch.machineId(this@PangguaiFreeService)
            val name = FreeWatch.machineName(this@PangguaiFreeService)
            if (id.isBlank()) {
                stopSelf()
                return
            }
            val api = PangguaiApi()
            val r = api.machineDetail(FreeWatch.token(this@PangguaiFreeService), id)
            val status = when (r) {
                is NetResult.Ok -> FreeWatch.statusOf(r.data)
                else -> null
            }
            step(status, name, id)
            if (!FreeWatch.isOn(this@PangguaiFreeService)) return
            handler?.postDelayed(this, FreeWatch.POLL_MS)
        }
    }

    /**
     * 一次轮询的结果处理。抽出来是为了能在单测里直接喂状态（真发 HTTP 的那层没法单测）。
     *
     * `free=true` 时：记消息 + 发通知 + 关掉开关 + 停服务。
     */
    fun step(status: Int?, name: String, id: String) {
        val now = System.currentTimeMillis()
        if (status == null) {
            fails++
            if (fails >= FAILS_TO_STOP) {
                MessageStore.post(
                    this, MessageFeed.Kind.PANG,
                    "胖乖的空闲提醒停了",
                    "连续 $fails 次没查到你那台设备的状态（多半是登录过期），点开胖乖重新登录后再打开提醒。",
                    target = OpenRoute.PANGGUAI
                )
                FreeWatch.stop(this)
                stopSelf()
            }
            return
        }
        fails = 0
        lastStatus = status
        if (FreeWatch.isFree(status)) {
            MessageStore.post(
                this, MessageFeed.Kind.PANG,
                FreeWatch.freeTitle(name),
                FreeWatch.freeBody(name, id),
                target = OpenRoute.PANGGUAI
            )
            notify(FreeWatch.freeBody(name, id))
            FreeWatch.stop(this)
            stopSelf()
            return
        }
        if (now - FreeWatch.startedAt(this) > FreeWatch.MAX_WATCH_MS) {
            MessageStore.post(
                this, MessageFeed.Kind.PANG,
                "胖乖的空闲提醒到点了",
                "盯了 3 小时「${name.ifBlank { id }}」也没空出来，先不盯了。要接着盯就再点一次。",
                target = OpenRoute.PANGGUAI
            )
            FreeWatch.stop(this)
            stopSelf()
        }
    }

    private fun notify(text: String) {
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFY_ID + 1, buildNotification("胖乖的设备空出来了", text).also { })
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        Notifications.ensureChannels(this)
        val open = PendingIntent.getActivity(
            this, 0,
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
        private const val NOTIFY_ID = 1301
        private const val FAILS_TO_STOP = 5

        fun start(ctx: Context) {
            runCatching { ctx.startForegroundService(Intent(ctx, PangguaiFreeService::class.java)) }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, PangguaiFreeService::class.java)) }
        }
    }
}
