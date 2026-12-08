package com.haut.assistant.ui

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * 账号相关的纯文案逻辑。**不含任何 Android API**，所以能直接跑 JVM 单测。
 *
 * ## 为什么要单独一个文件
 * 「上次登录」这句话看起来随便拼就能拼出来，但边界多得离谱：
 * 时钟被人改过（`lastLoginAt` 比现在还大）、昨天是上个月甚至是去年、
 * 只差 40 分钟但已经跨了一天。这些全在单测里逐个钉住，界面里只负责调用。
 *
 * ## 为什么按「日历天」算而不是按 24 小时算
 * 用户说「昨天」指的是日历上的昨天。凌晨 1:30 打开 App，看到「今天 00:30」
 * 才符合直觉；如果按 24 小时算，00:30 会被说成「今天」而 23:50（40 分钟前）
 * 反而被说成「昨天」，那是反的。
 */
object AccountText {

    /** `lastLoginAt` 为 0 或负数时的说法：这个账号从来没登录成功过。 */
    const val NEVER: String = "还没登录过"

    /**
     * 时间戳落在未来时的说法。
     *
     * 这**不是**假数据：用户手动把手机时钟往前拨之后，盘上的登录时刻就会「来自未来」。
     * 那时候算出「-3 小时前」这种负数是明显的 bug，统一说「刚刚」是唯一说得通的话。
     */
    const val JUST_NOW: String = "刚刚"

    /**
     * 把「上次登录时刻」说成人话。
     *
     * 今天 = `今天 HH:mm`；昨天 = `昨天 HH:mm`；更早 = `M月d日`；
     * 0 或负数 = [NEVER]；晚于 [now] = [JUST_NOW]。
     *
     * 更早的**不写年份**：这是账号列表里的一行小字，位置很挤；
     * 真想知道哪年，个人主页那边有完整日期。
     *
     * @param now 当前时刻。做成参数是为了能在单测里喂固定的「现在」，
     *   默认值让界面直接调用。
     */
    fun lastLoginText(at: Long, now: Long = System.currentTimeMillis()): String {
        if (at <= 0L) return NEVER
        if (at > now) return JUST_NOW

        val zone = ZoneId.systemDefault()
        val then = Instant.ofEpochMilli(at).atZone(zone)
        val ref = Instant.ofEpochMilli(now).atZone(zone)
        // 单位是「日历天」：2 月 28 日 23:50 到 3 月 1 日 08:00 只差 8 小时，
        // 但日历上跨了一个月，这里算出来正好是 1 天，落进「昨天」那一支。
        val days = ChronoUnit.DAYS.between(then.toLocalDate(), ref.toLocalDate())
        return when {
            days <= 0L -> "今天 " + hhmm(then)
            days == 1L -> "昨天 " + hhmm(then)
            else -> "${then.monthValue}月${then.dayOfMonth}日"
        }
    }

    /**
     * `HH:mm`，**个位数要补零**。
     *
     * 用 [Locale.US] 是为了躲开某些地区的数字形态（阿拉伯语系会把 08 写成别的字形），
     * 这里只想要两个 ASCII 数字。
     */
    private fun hhmm(t: ZonedDateTime): String =
        String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
}
