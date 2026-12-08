package com.haut.assistant.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager

/**
 * **系统广播 → 事件规则**（2026-12-01）。
 *
 * 只做转发：判断「有没有人配了这条事件」在 [EventRunner] 里做。
 * 一次广播只处理一件事，不联网、不弹窗 —— 广播里干活久了会被系统杀。
 */
class EventReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BATTERY_LOW -> EventRunner.fire(ctx, EventRules.EV_BATTERY_LOW, "电量低")
            Intent.ACTION_POWER_CONNECTED ->
                EventRunner.fire(ctx, EventRules.EV_CHARGING, "插上电了")
            Intent.ACTION_POWER_DISCONNECTED -> {
                // charging 规则分 on/off，这里自己筛一遍 mode=off 的
                val list = EventRules.decode(com.haut.assistant.data.prefs.Prefs.eventRules(ctx))
                if (list.any { it.enabled && it.event == EventRules.EV_CHARGING && it.mode == "off" }) {
                    fireChargingOff(ctx)
                }
            }
            Intent.ACTION_SCREEN_ON -> EventRunner.fire(ctx, EventRules.EV_SCREEN_ON)
            Intent.ACTION_SCREEN_OFF -> EventRunner.fire(ctx, EventRules.EV_SCREEN_OFF)
            Intent.ACTION_BOOT_COMPLETED -> {
                EventRunner.fire(ctx, EventRules.EV_BOOT)
                // 开机后把定时任务的闹钟重排一遍（AlarmManager 里的闹钟开机就没了）
                runCatching { TaskAlarm.scheduleAll(ctx) }
            }
            android.net.ConnectivityManager.CONNECTIVITY_ACTION ->
                EventRunner.fire(ctx, EventRules.EV_NET, netName(intent))
        }
    }

    /** 拔电只给「mode=off」的规则用：临时把它们当成一条独立事件跑一遍。 */
    private fun fireChargingOff(ctx: Context) {
        val list = EventRules.decode(com.haut.assistant.data.prefs.Prefs.eventRules(ctx))
        var updated = list
        for (r in list.filter { it.enabled && it.event == EventRules.EV_CHARGING && it.mode == "off" }) {
            EventRunner.fire(ctx, EventRules.EV_CHARGING, "拔掉充电器了")
            updated = EventRules.hit(updated, r.id)
        }
        com.haut.assistant.data.prefs.Prefs.setEventRules(ctx, EventRules.encode(updated))
    }

    private fun netName(intent: Intent): String {
        val b = intent.extras?.get("networkInfo") as? android.net.NetworkInfo ?: return ""
        return when (b.type) {
            android.net.ConnectivityManager.TYPE_WIFI -> "WiFi"
            android.net.ConnectivityManager.TYPE_MOBILE -> "移动数据"
            else -> ""
        }
    }
}
