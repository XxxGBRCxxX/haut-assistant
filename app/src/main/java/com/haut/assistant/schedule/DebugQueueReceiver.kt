package com.haut.assistant.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.haut.assistant.BuildConfig

/** 调试用：`adb shell am broadcast -a com.haut.assistant.DEBUG_QUEUE --es text "测试排队"`。 */
class DebugQueueReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val text = intent.getStringExtra("text")?.trim().orEmpty()
        if (text.isEmpty()) return
        com.haut.assistant.ai.DebugHooks.queueText = text
        runCatching {
            ctx.startActivity(
                Intent(ctx, Class.forName("com.haut.assistant.MainActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
