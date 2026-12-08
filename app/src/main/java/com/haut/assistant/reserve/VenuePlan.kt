package com.haut.assistant.reserve

import java.util.Calendar

/**
 * 场地预约的「到点提醒」（2026-12-08，用户要的「场地自动预约」）。
 *
 * ## 这一层为什么只是提醒，不是「替你提交」
 *
 * 学校的场地预约在超星那套预约页里（`campus/XgxtPages.kt` 的 `SPORTS`），提交要过
 * 滑块/图形码与一次 POST。我们**没有那份提交协议的实证**（没有成功回包可以对照），
 * 硬写一个「自动提交」出来，最好的结果是静默失败、最坏的结果是替用户点出一堆
 * 占位不来的时段。所以这里只做三件确定做得到的事：
 *
 * 1. **到点提醒**：放号时刻前 N 秒响起（可提前 0 / 10 / 30 / 60 秒）。
 * 2. **一键直达**：通知上点一下直接落到「体育场地预约」那一页（`Route.WebEmbed("sports")`）。
 * 3. **记一条消息**：消息中心里留痕，事后能看出「哪天几点提醒过」。
 *
 * 界面上因此写的是「到点提醒并直接打开预约页」，**不写「自动预约成功」**。
 *
 * ## 计划表怎么存
 *
 * 一条计划 = 标题 + 星期几（1=周一 … 7=周日）+ 时:分 + 提前秒数 + 目标页 key + 开关。
 * 账本是一段 TSV（每行一条），字段用 `\t` 分隔；**标题里的 tab 会被清掉**，
 * 免得一条计划把整份账本读歪。认不出的行直接丢（见 [decode]），不猜。
 */
object VenuePlan {

    /** 提前量的可选档位（秒）。 */
    val LEAD_CHOICES = listOf(0, 10, 30, 60)

    /** 默认提前 30 秒：够解锁手机、把页面点开。 */
    const val DEFAULT_LEAD = 30

    /** 最多存几条。**上限是为了不让闹钟排成一片**，超过就提示先删一条。 */
    const val MAX_PLANS = 8

    /**
     * 一条计划。
     *
     * `days` 空表 = 每天。`hour/minute` 是**放号时刻**（不是提醒时刻），
     * 提醒时刻由 [triggerAt] 按 `leadSec` 倒推。
     */
    data class Plan(
        val id: Long,
        val title: String,
        val days: Set<Int> = emptySet(),
        val hour: Int = 12,
        val minute: Int = 0,
        val leadSec: Int = DEFAULT_LEAD,
        val enabled: Boolean = true,
        val pageKey: String = "sports",
        /** 到点时如果应用正在前台，直接把预约页推到眼前（2026-12-08）。 */
        val autoOpen: Boolean = true
    )

    /** 星期几的中文单字。下标 0 不用，1..7 对应周一到周日。 */
    private val DAY_CHARS = listOf("", "一", "二", "三", "四", "五", "六", "日")

    fun dayText(d: Int): String = DAY_CHARS.getOrNull(d) ?: "?"

    fun daysLabel(days: Set<Int>): String {
        if (days.isEmpty()) return "每天"
        if (days.size == 7) return "每天"
        return days.sorted().joinToString("、") { "周" + dayText(it) }
    }

    /** `12:00` 这种。 */
    fun clockText(hour: Int, minute: Int): String =
        "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    /** 提前量的说法。 */
    fun leadText(sec: Int): String = if (sec <= 0) "准点" else "提前 $sec 秒"

    /** 归一化：越界的时分夹回合法区间，提前量取最接近的档位。 */
    fun sane(p: Plan): Plan = p.copy(
        title = p.title.replace('\t', ' ').replace('\n', ' ').trim().take(40),
        days = p.days.filter { it in 1..7 }.toSet(),
        hour = p.hour.coerceIn(0, 23),
        minute = p.minute.coerceIn(0, 59),
        leadSec = LEAD_CHOICES.minByOrNull { kotlin.math.abs(it - p.leadSec) } ?: DEFAULT_LEAD
    )

    /**
     * 下一次「该提醒」的时刻（毫秒）。没有下一次（关闭 / 星期对不上且已过）回 null。
     *
     * 算法：从今天起看 8 天（今天也可能还赶得上），每天的放号时刻减去提前量，
     * 第一个 `> now` 的就是答案。用 [Calendar] 而不是 `java.time`：minSdk 24，
     * `java.time` 要靠 desugaring，这一层没必要为它加依赖。
     */
    fun nextAt(p: Plan, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long? {
        if (!p.enabled) return null
        val cal = Calendar.getInstance(zone)
        for (i in 0..8) {
            cal.timeInMillis = now
            cal.add(Calendar.DAY_OF_YEAR, i)
            cal.set(Calendar.HOUR_OF_DAY, p.hour)
            cal.set(Calendar.MINUTE, p.minute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val release = cal.timeInMillis
            val fire = release - p.leadSec * 1000L
            if (fire <= now) continue
            val dow = isoDayOfWeek(cal)
            if (p.days.isNotEmpty() && dow !in p.days) continue
            return fire
        }
        return null
    }

    /** Calendar 的 SUNDAY=1 … SATURDAY=7 换成 ISO 的 1..7（周一=1）。 */
    fun isoDayOfWeek(cal: Calendar): Int {
        val c = cal.get(Calendar.DAY_OF_WEEK)
        return if (c == Calendar.SUNDAY) 7 else c - 1
    }

    /** 界面第二行：「每周三 12:00 放号 · 提前 30 秒」。 */
    fun summary(p: Plan): String =
        "${daysLabel(p.days)} ${clockText(p.hour, p.minute)} 放号 · ${leadText(p.leadSec)}"

    /** 「还有 2 小时 13 分」。`at` 已经过去时说「已过」。 */
    fun countdown(at: Long?, now: Long): String {
        if (at == null) return "没有下一次"
        val d = at - now
        if (d <= 0) return "已过"
        val m = d / 60000
        val h = m / 60
        val day = h / 24
        return when {
            day >= 1 -> "${day} 天 ${h % 24} 小时"
            h >= 1 -> "${h} 小时 ${m % 60} 分"
            m >= 1 -> "$m 分钟"
            else -> "不到 1 分钟"
        }
    }

    /** 提醒那一刻的标题与正文。 */
    fun fireTitle(): String = "场地预约要放号了"

    fun fireBody(p: Plan): String =
        "「${p.title}」${clockText(p.hour, p.minute)} 放号，点一下直接进预约页。名额以学校页面为准。"

    /** 编码：每行一条，字段用 tab 分隔。标题里的 tab 在 [sane] 里已经清掉。 */
    fun encode(plans: List<Plan>): String = plans.joinToString("\n") { p ->
        listOf(
            p.id.toString(),
            p.title,
            p.days.sorted().joinToString(","),
            p.hour.toString(),
            p.minute.toString(),
            p.leadSec.toString(),
            if (p.enabled) "1" else "0",
            p.pageKey,
            if (p.autoOpen) "1" else "0"
        ).joinToString("\t")
    }

    /**
     * 解码。**认不出的行直接丢**：少一条计划比读出一堆乱七八糟的闹钟好。
     *
     * 字段少于 6 个的行当坏行（老的 6 字段格式仍能读，缺的两个补默认值）。
     */
    fun decode(raw: String?): List<Plan> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<Plan>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val f = line.split('\t')
            if (f.size < 6) continue
            val id = f[0].toLongOrNull() ?: continue
            val hour = f[3].toIntOrNull() ?: continue
            val minute = f[4].toIntOrNull() ?: continue
            val lead = f[5].toIntOrNull() ?: DEFAULT_LEAD
            val days = f[2].split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet()
            out.add(
                sane(
                    Plan(
                        id = id,
                        title = f[1],
                        days = days,
                        hour = hour,
                        minute = minute,
                        leadSec = lead,
                        enabled = f.getOrNull(6) != "0",
                        pageKey = f.getOrNull(7)?.ifBlank { "sports" } ?: "sports",
                        autoOpen = f.getOrNull(8) != "0"
                    )
                )
            )
        }
        return out.take(MAX_PLANS)
    }

    /** 新计划的编号：现有最大 + 1（不用时间戳，免得同一毫秒里点两次撞号）。 */
    fun nextId(plans: List<Plan>): Long = (plans.maxOfOrNull { it.id } ?: 0L) + 1
}
