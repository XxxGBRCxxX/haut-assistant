package com.haut.assistant.ai

import android.app.RemoteInput
import android.content.Context
import android.os.Bundle
import com.haut.assistant.schedule.RecentNotifications
import org.json.JSONObject

/**
 * **通知的点开与回复**（2026-12-02，D12）。
 *
 * 前提：用户已在系统里给本应用「通知使用权」，且**最近收到过通知**。
 * 句柄只在内存里（`PendingIntent` 不能落盘），进程重启后要等新通知 —— 工具会如实说。
 *
 * 隐私：列表只显示应用名、标题、正文前 40 字；**不导出、不落盘**。
 */
object NotifyTools {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = when (tool) {
        "device.notifyList" -> list()
        "device.notifyOpen" -> open(ctx, args)
        "device.notifyReply" -> reply(ctx, args)
        else -> null
    }

    private fun list(): AgentTools.Result {
        val all = RecentNotifications.all()
        if (all.isEmpty()) {
            return AgentTools.Result(
                false,
                "没有可操作的通知。两个原因：\n" +
                    "· 还没给「通知使用权」：设置 → 通知 → 通知使用权 → HAUT；\n" +
                    "· 或者进程刚重启：可点/可回的句柄只在内存里，要等一条新通知。"
            )
        }
        return AgentTools.Result(
            true,
            "最近 " + all.size + " 条（key 用于点开/回复）：\n" + all.joinToString("\n") { r ->
                "· [" + r.app + "] " + r.title.ifBlank { "(无标题)" } +
                    (if (r.text.isBlank()) "" else "：" + r.text.take(40)) +
                    "\n  key=" + r.key.take(24) + "…" +
                    (if (r.replyIntent != null) "（可回复）" else "")
            }
        )
    }

    private fun open(ctx: Context, args: JSONObject): AgentTools.Result {
        val key = args.optString("key").trim()
        val r = RecentNotifications.find(key)
            ?: return AgentTools.Result(false, "没有这条通知（key 要完整；先 device.notifyList 看）")
        val pi = r.contentIntent ?: return AgentTools.Result(false, "这条通知没有可点的入口")
        return runCatching {
            pi.send()
            AgentTools.Result(true, "已点开：" + r.app + " · " + r.title.take(30))
        }.getOrElse { AgentTools.Result(false, "点不开：" + (it.message ?: it.javaClass.simpleName)) }
    }

    private fun reply(ctx: Context, args: JSONObject): AgentTools.Result {
        val key = args.optString("key").trim()
        val text = args.optString("text").trim()
        if (text.isEmpty()) return AgentTools.Result(false, "要回什么？给 text")
        val r = RecentNotifications.find(key)
            ?: return AgentTools.Result(false, "没有这条通知（key 要完整；先 device.notifyList 看）")
        val pi = r.replyIntent ?: return AgentTools.Result(false, "这条通知不支持直接回复（没有 RemoteInput）")
        if (r.replyKey.isBlank()) return AgentTools.Result(false, "这条通知没给回复的 resultKey，回不了")
        return runCatching {
            val input = RemoteInput.Builder(r.replyKey).build()
            val fill = android.content.Intent()
            val bundle = Bundle().apply { putCharSequence(r.replyKey, text) }
            RemoteInput.addResultsToIntent(arrayOf(input), fill, bundle)
            pi.send(ctx, 0, fill)
            AgentTools.Result(true, "已回复 " + r.app + "：" + text.take(30))
        }.getOrElse { AgentTools.Result(false, "回复失败：" + (it.message ?: it.javaClass.simpleName)) }
    }
}
