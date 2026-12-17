package com.haut.assistant.notify

import java.time.Instant
import java.time.ZoneId

/**
 * 消息中心规则引擎（纯逻辑）。
 *
 * 规则顺序：先判优先级，再判免打扰。高优先级（取件码/出库码、外卖即将送达、电费欠费）
 * 夜间照常提醒；普通与低优先级在免打扰时段只写入收件箱，不弹系统通知。
 * 课中延迟等需要实时课表的规则不在这一层假装判断，留给调用方显式传入状态。
 */
object MessageRules {

    enum class Priority(val label: String) {
        HIGH("高"),
        NORMAL("普通"),
        LOW("低")
    }

    data class Config(
        val quietEnabled: Boolean = true,
        val quietStart: Int = 23 * 60,
        val quietEnd: Int = 7 * 60,
        /** 用户自己加的关键词，命中的消息按高优先级处理。 */
        val extraWords: List<String> = emptyList(),
        /** 低优先级消息只进收件箱，不发系统通知。 */
        val muteLow: Boolean = false
    )

    data class Decision(
        val push: Boolean,
        val priority: Priority,
        val reason: String
    )

    private val urgentWords = listOf(
        "取件码", "出库码", "已送达", "代收", "快递柜", "预计将于", "即将送达", "已到楼下",
        "骑手", "已接单", "欠费", "余额不足", "停电", "紧急通知"
    )

    fun priority(item: MessageFeed.Item, extra: List<String> = emptyList()): Priority =
        priority(item.kind, item.title, item.body, extra)

    fun priority(kind: MessageFeed.Kind, title: String, body: String, extra: List<String> = emptyList()): Priority {
        val all = title + " " + body
        if (urgentWords.any { all.contains(it) }) return Priority.HIGH
        if (extra.any { it.isNotBlank() && all.contains(it.trim()) }) return Priority.HIGH
        return when (kind) {
            MessageFeed.Kind.DOWNLOAD, MessageFeed.Kind.SYSTEM -> Priority.LOW
            else -> Priority.NORMAL
        }
    }

    /** 判断分钟数是否落在跨午夜的免打扰区间；起止相等视为不启用。 */
    fun inQuiet(minuteOfDay: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> minuteOfDay in start until end
        else -> minuteOfDay >= start || minuteOfDay < end
    }

    fun decide(item: MessageFeed.Item, now: Long, config: Config, zone: ZoneId = ZoneId.systemDefault()): Decision {
        val p = priority(item, config.extraWords)
        if (p == Priority.LOW && config.muteLow) return Decision(false, p, "低优先级消息只进收件箱")
        if (!config.quietEnabled) return Decision(true, p, "未开启免打扰")
        val z = Instant.ofEpochMilli(now).atZone(zone)
        val minute = z.hour * 60 + z.minute
        if (!inQuiet(minute, config.quietStart, config.quietEnd)) return Decision(true, p, "不在免打扰时段")
        if (p == Priority.HIGH) return Decision(true, p, "高优先级，免打扰时段仍提醒")
        return Decision(false, p, "免打扰时段，只写入收件箱")
    }

    /** 把用户输入的一行/多行关键词拆开：逗号、顿号、分号、换行都认，去重、每条最多 12 个字。 */
    fun splitWords(raw: String): List<String> = raw
        .split('，', ',', '、', ';', '；', '\n')
        .map { it.trim().take(12) }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(20)

    fun clock(minute: Int): String {
        val m = ((minute % 1440) + 1440) % 1440
        return (m / 60).toString().padStart(2, '0') + ":" + (m % 60).toString().padStart(2, '0')
    }
}
