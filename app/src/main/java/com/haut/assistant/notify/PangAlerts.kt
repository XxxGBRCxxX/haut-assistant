package com.haut.assistant.notify

import android.content.Context

/**
 * 「预约的设备空出来了」这条提醒（2026-12-08）。
 *
 * ## 只在进程活着时有效 —— 这一点必须说清楚
 * 这里靠的是**页面上那次刷新前后的人数对比**：上次刷新时该店空闲 0 台、这次 >0，
 * 就记一条消息。进程被系统杀掉以后没有后台轮询，自然也不会有提醒。
 * 真要长期盯着，得做成 WorkManager 定时查 + 通知，那是另一件事（会耗流量、也会被限流）。
 * 所以 [onDevices] 的 KDoc 与界面文案都不承诺「关掉软件也会提醒」。
 *
 * 为什么不用偏好落盘：跨进程重启保留上一次的「0 台」没有意义 ——
 * 那可能是几小时前的状态，拿它当基线会把「一直有空闲」误报成「刚空出来」。
 * 内存里记一份，重启就重新建立基线。
 */
object PangAlerts {

    /** 上一次看到的空闲数（按店名）。 */
    private val lastFree = HashMap<String, Int>()

    /** 上一次已经提醒过的时刻（同一家店 10 分钟内不重复提醒）。 */
    private val lastAt = HashMap<String, Long>()

    private const val GAP_MS = 10 * 60 * 1000L

    /**
     * 刷新完设备列表后调用。
     *
     * @param free 这次看到的空闲台数
     * @param total 这家店这类设备的总台数（<=0 表示不知道，不提醒）
     */
    fun onDevices(ctx: Context, shop: String, free: Int, total: Int) {
        val name = shop.trim()
        if (name.isEmpty() || total <= 0 || free < 0) return
        val before = lastFree[name]
        lastFree[name] = free
        // 第一次看到这家店只建立基线：用户刚打开页面时本来就知道有几台空着
        if (before == null) return
        if (before > 0 || free <= 0) return
        val now = System.currentTimeMillis()
        val prev = lastAt[name] ?: 0L
        if (now - prev < GAP_MS) return
        lastAt[name] = now
        val body = name + " 现在有 " + free + "/" + total + " 台空着，要预约就趁现在。"
        MessageStore.post(
            ctx,
            MessageFeed.Kind.PANG,
            "设备空出来了：" + name,
            body,
            target = com.haut.assistant.OpenRoute.PANGGUAI
        )
    }

    /** 退出登录/换店时清掉基线（测试也用它）。 */
    fun reset() {
        lastFree.clear()
        lastAt.clear()
    }
}
