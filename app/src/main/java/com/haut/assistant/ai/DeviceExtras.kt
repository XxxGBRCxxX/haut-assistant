package com.haut.assistant.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * **AutoX.js 风格的设备小工具**（2026-12-02）：
 * `toast` / `vibrate` / `notifyPost` / `speak` / `keepScreen`。
 *
 * 选的都是**不需要无障碍、不需要 root**、权限已经在清单里的那几个：
 * - toast：主线程弹一条；
 * - vibrate：`VibrationEffect`（API 26+），时长夹在 20–2000ms；
 * - notifyPost：发一条本地通知（`POST_NOTIFICATIONS` 清单里已有，Android 13+ 用户可拒）；
 * - speak：复用 [Voice] 的 TTS；
 * - keepScreen：`PowerManager` 屏幕唤醒锁，最长 10 分钟，用完自动释放。
 */
object DeviceExtras {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = withContext(Dispatchers.IO) {
        when (tool) {
            "device.toast" -> toast(ctx, args)
            "device.vibrate" -> vibrate(ctx, args)
            "device.notifyPost" -> notifyPost(ctx, args)
            "device.speak" -> speak(ctx, args)
            "device.keepScreen" -> keepScreen(ctx, args)
            else -> null
        }
    }

    private fun toast(ctx: Context, args: JSONObject): AgentTools.Result {
        val text = args.optString("text").ifBlank { args.optString("msg") }
        if (text.isBlank()) return AgentTools.Result(false, "要提示什么？给 text")
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { Toast.makeText(ctx, text.take(200), Toast.LENGTH_SHORT).show() }
        }
        return AgentTools.Result(true, "已弹提示：" + text.take(60))
    }

    private fun vibrate(ctx: Context, args: JSONObject): AgentTools.Result {
        val ms = args.optInt("ms", 200).coerceIn(20, 2000)
        val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            ?: return AgentTools.Result(false, "这台机器没有振动器")
        if (!v.hasVibrator()) return AgentTools.Result(false, "这台机器没有振动器")
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(ms.toLong())
            }
            AgentTools.Result(true, "已振动 " + ms + "ms")
        }.getOrElse { AgentTools.Result(false, "振不了：" + (it.message ?: it.javaClass.simpleName)) }
    }

    private fun notifyPost(ctx: Context, args: JSONObject): AgentTools.Result {
        val title = args.optString("title").trim().ifBlank { "HAUT" }
        val text = args.optString("text").trim()
        if (text.isEmpty()) return AgentTools.Result(false, "通知正文不能空：给 text")
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return AgentTools.Result(false, "拿不到通知服务")
        val ch = "haut_agent_note"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { nm.createNotificationChannel(NotificationChannel(ch, "AI 通知", NotificationManager.IMPORTANCE_DEFAULT)) }
        }
        val n = androidx.core.app.NotificationCompat.Builder(ctx, ch)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.take(40))
            .setContentText(text.take(120))
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text.take(600)))
            .setAutoCancel(true)
            .build()
        return runCatching {
            nm.notify((System.currentTimeMillis() % 100000).toInt() + 8000, n)
            AgentTools.Result(true, "已发通知：" + title)
        }.getOrElse {
            AgentTools.Result(false, "发不出通知（可能没给通知权限）：" + (it.message ?: it.javaClass.simpleName))
        }
    }

    private fun speak(ctx: Context, args: JSONObject): AgentTools.Result {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return AgentTools.Result(false, "要念什么？给 text")
        return if (Voice.speak(ctx, text.take(2000))) AgentTools.Result(true, "开始朗读")
        else AgentTools.Result(false, "朗读不可用（系统 TTS 没装或正在播别的）")
    }

    private fun keepScreen(ctx: Context, args: JSONObject): AgentTools.Result {
        val on = args.optBoolean("on", true)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return AgentTools.Result(false, "拿不到电源服务")
        if (!on) {
            runCatching { ScreenLock.release() }
            return AgentTools.Result(true, "已取消常亮")
        }
        val minutes = args.optInt("minutes", 5).coerceIn(1, 10)
        @Suppress("DEPRECATION")
        val lock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "haut:agent-screen")
        return runCatching {
            lock.acquire(minutes * 60_000L)
            ScreenLock.hold(lock)
            AgentTools.Result(true, "屏幕将常亮 " + minutes + " 分钟（到点自动释放）")
        }.getOrElse {
            AgentTools.Result(false, "拿不到常亮锁：" + (it.message ?: it.javaClass.simpleName))
        }
    }

    /** 只留一个屏幕锁，重复申请时先释放旧的。 */
    private object ScreenLock {
        private var lock: PowerManager.WakeLock? = null
        @Synchronized
        fun hold(l: PowerManager.WakeLock) {
            runCatching { lock?.takeIf { it.isHeld }?.release() }
            lock = l
        }
        @Synchronized
        fun release() {
            runCatching { lock?.takeIf { it.isHeld }?.release() }
            lock = null
        }
    }
}
