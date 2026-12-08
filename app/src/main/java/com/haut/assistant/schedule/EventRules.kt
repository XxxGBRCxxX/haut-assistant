package com.haut.assistant.schedule

/**
 * **事件触发规则**（2026-12-01 用户要求「有人给我发消息 / 有通知 / 电量低时…」）。
 *
 * 与 [ScheduleTasks] 的分工：那个是「到点」，这个是「发生某件事」。
 *
 * ## 支持的事件（都靠系统广播 / 通知监听，不需要 root）
 * | key | 什么时候触发 | 来源 |
 * |---|---|---|
 * | `notify` | 别的应用弹通知（可以按应用名或关键字筛） | `NotificationListenerService`（要用户授「通知使用权」） |
 * | `battery_low` | 电量低（系统阈值 15%）| `ACTION_BATTERY_LOW` |
 * | `charging` | 插上电 / 拔掉电（`mode=on` / `off`） | `ACTION_POWER_CONNECTED` / `DISCONNECTED` |
 * | `screen_on` / `screen_off` | 亮屏 / 熄屏 | `ACTION_SCREEN_ON` / `OFF` |
 * | `boot` | 开机完成 | `ACTION_BOOT_COMPLETED` |
 * | `net` | 网络切换（WiFi ↔ 移动数据） | `CONNECTIVITY_CHANGE`（旧 API 的广播仍可用） |
 *
 * ## 动作只有三种（够用且不会失控）
 * - `notify`：发一条本应用通知；
 * - `ask`：发一条「点开就问」的通知（点通知 → AI 页把那句话发出去）；
 * - `remember`：把事件写进 AI 记忆（`memory.get` 能读到），适合「谁给我发过消息」这种流水。
 *
 * 本文件**零 android 依赖**，编解码与匹配都能单测。
 */
object EventRules {

    const val EV_NOTIFY = "notify"
    const val EV_BATTERY_LOW = "battery_low"
    const val EV_CHARGING = "charging"
    const val EV_SCREEN_ON = "screen_on"
    const val EV_SCREEN_OFF = "screen_off"
    const val EV_BOOT = "boot"
    const val EV_NET = "net"

    const val ACT_NOTIFY = "notify"
    const val ACT_ASK = "ask"
    const val ACT_REMEMBER = "remember"

    /** 一条规则。 */
    data class Rule(
        val id: Long,
        val event: String,
        /** `notify` 用：要匹配的应用名/包名（空 = 任何应用）。 */
        val app: String = "",
        /** `notify` 用：正文关键字（空 = 不筛）。 */
        val keyword: String = "",
        /** `charging` 用：`on` / `off`；其它事件留空。 */
        val mode: String = "",
        val action: String = ACT_NOTIFY,
        val text: String = "",
        val enabled: Boolean = true,
        val count: Int = 0,
        val lastAt: Long = 0L
    )

    fun encode(list: List<Rule>): String = list.joinToString("\n") { r ->
        listOf(
            r.id.toString(), r.event, r.app, r.keyword, r.mode, r.action,
            if (r.enabled) "1" else "0", r.count.toString(), r.lastAt.toString(),
            r.text.replace("\n", " ")
        ).joinToString("\u0001")
    }

    fun decode(raw: String): List<Rule> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val f = line.split("\u0001")
            if (f.size < 10) return@mapNotNull null
            val id = f[0].toLongOrNull() ?: return@mapNotNull null
            Rule(
                id = id, event = f[1], app = f[2], keyword = f[3], mode = f[4],
                action = f[5].ifBlank { ACT_NOTIFY }, enabled = f[6] == "1",
                count = f[7].toIntOrNull() ?: 0, lastAt = f[8].toLongOrNull() ?: 0L, text = f[9]
            )
        }
    }

    /** 事件 key 是否合法（模型给错就回 false，别静默建一条永不触发的规则）。 */
    fun isValidEvent(e: String): Boolean = e in setOf(
        EV_NOTIFY, EV_BATTERY_LOW, EV_CHARGING, EV_SCREEN_ON, EV_SCREEN_OFF, EV_BOOT, EV_NET
    )

    fun isValidAction(a: String): Boolean = a in setOf(ACT_NOTIFY, ACT_ASK, ACT_REMEMBER)

    /**
     * 一条通知该不该触发 [Rule]。
     *
     * @param appName 通知来自哪个应用（人看的名字）
     * @param pkg 包名
     * @param title 标题
     * @param text 正文
     */
    fun matchNotify(rule: Rule, appName: String, pkg: String, title: String, text: String): Boolean {
        if (rule.event != EV_NOTIFY) return false
        val app = rule.app.trim()
        if (app.isNotEmpty() &&
            !appName.contains(app, true) && !pkg.contains(app, true)
        ) return false
        val kw = rule.keyword.trim()
        if (kw.isEmpty()) return true
        return title.contains(kw, true) || text.contains(kw, true)
    }

    /** 人话描述。 */
    fun describe(r: Rule): String {
        val whenText = when (r.event) {
            EV_NOTIFY -> "有通知时" + (if (r.app.isBlank()) "" else "（来自 " + r.app + "）") +
                (if (r.keyword.isBlank()) "" else "（含「" + r.keyword + "」）")
            EV_BATTERY_LOW -> "电量低时"
            EV_CHARGING -> if (r.mode == "off") "拔掉充电器时" else "插上电时"
            EV_SCREEN_ON -> "亮屏时"
            EV_SCREEN_OFF -> "熄屏时"
            EV_BOOT -> "开机后"
            EV_NET -> "网络切换时"
            else -> "未知事件(" + r.event + ")"
        }
        val what = when (r.action) {
            ACT_ASK -> "让我回答：" + r.text
            ACT_REMEMBER -> "记下来：" + r.text
            else -> "提醒：" + r.text
        }
        val state = if (r.enabled) "" else "（已暂停）"
        val times = if (r.count > 0) "  已触发 " + r.count + " 次" else ""
        return whenText + " → " + what + state + times
    }

    fun nextId(list: List<Rule>): Long = (list.maxOfOrNull { it.id } ?: 0L) + 1L

    fun add(list: List<Rule>, r: Rule, max: Int = 20): List<Rule> {
        val out = list + r
        return if (out.size <= max) out else out.takeLast(max)
    }

    fun remove(list: List<Rule>, id: Long): List<Rule> = list.filterNot { it.id == id }

    fun toggle(list: List<Rule>, id: Long, enabled: Boolean): List<Rule> =
        list.map { if (it.id == id) it.copy(enabled = enabled) else it }

    /** 记一次触发（次数 +1、时间更新）。 */
    fun hit(list: List<Rule>, id: Long, at: Long = System.currentTimeMillis()): List<Rule> =
        list.map { if (it.id == id) it.copy(count = it.count + 1, lastAt = at) else it }
}
