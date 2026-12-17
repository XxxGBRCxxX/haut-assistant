package com.haut.assistant.notify

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.haut.assistant.express.PickupStore

/** 取件码通知上的两个动作：复制取件码、标记已取走。都只在手机本地处理。 */
class PickupNotifyAction : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            ACTION_COPY -> {
                val code = intent.getStringExtra(EXTRA_CODE).orEmpty()
                if (code.isNotBlank()) {
                    val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    runCatching { cm?.setPrimaryClip(ClipData.newPlainText("取件码", code)) }
                    Toast.makeText(app, "取件码已复制", Toast.LENGTH_SHORT).show()
                }
            }
            ACTION_PICK -> {
                val id = intent.getLongExtra(EXTRA_ID, 0L)
                if (id > 0L) PickupStore.markPicked(app, id)
                NotificationManagerCompat.from(app).cancel(intent.getIntExtra(EXTRA_NOTIFY_ID, 0))
                Toast.makeText(app, "已标记取走", Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        const val ACTION_COPY = "com.haut.assistant.action.PICKUP_COPY"
        const val ACTION_PICK = "com.haut.assistant.action.PICKUP_PICKED"
        const val EXTRA_CODE = "pickup_code"
        const val EXTRA_ID = "pickup_id"
        const val EXTRA_NOTIFY_ID = "notify_id"
    }
}
