package com.haut.assistant.notify

import com.haut.assistant.net.api.XxtSession

/**
 * 「自动签到」的判定逻辑（**纯逻辑**，可单测）——2026-11-08。
 *
 * ## 它决定什么
 * 后台被闹钟叫醒之后，要不要真的去签：
 * 1. **开关关着** → 不做（[Decision.SKIP_OFF]）；
 * 2. **会话过期 / 没存过** → 不做，并且要**说清是哪种**（[Decision.SKIP_NO_SESSION] /
 *    [Decision.SKIP_SESSION_STALE]）—— 这两种的下一步动作完全不同（去登录 vs 不用管）；
 * 3. **距上次跑还不到间隔** → 不做（[Decision.SKIP_TOO_SOON]）；
 * 4. **在「不打扰」时段**（默认 23:00–07:00）→ 不做（[Decision.SKIP_QUIET_HOURS]）：
 *    签到的窗口通常有几分钟到几十分钟，半夜去签只会白跑一趟；
 * 5. 其余 → [Decision.RUN]。
 *
 * ## 为什么时段判定要单独一层
 * 「上课时间可能到晚上九点」，但「凌晨三点不该有任何网络动作」是常识。
 * 把这条写死在逻辑里、用固定输入钉住，比散在 Receiver 里靠感觉可靠。
 */
object AutoSign {

    /** 该不该跑。 */
    enum class Decision {
        RUN,
        SKIP_OFF,
        SKIP_NO_SESSION,
        SKIP_SESSION_STALE,
        SKIP_TOO_SOON,
        SKIP_QUIET_HOURS
    }

    /** 不打扰时段的起止（小时，含起不含止；默认 23 点到次日 7 点）。 */
    const val QUIET_FROM_HOUR = 23
    const val QUIET_TO_HOUR = 7

    /** 两次自动签到之间至少要隔多久（毫秒）—— 防止闹钟堆积时连发。 */
    const val MIN_GAP_MS = 60_000L

    /**
     * 算一次。
     *
     * @param enabled 用户开着开关吗
     * @param session 存下来的会话（null = 没存过）
     * @param lastRunAt 上次真正跑的时刻（0 = 从没跑过）
     * @param nowMs 现在
     * @param hourOfDay 现在几点（0–23）
     */
    fun decide(
        enabled: Boolean,
        session: XxtSession.Saved?,
        lastRunAt: Long,
        nowMs: Long,
        hourOfDay: Int
    ): Decision = when {
        !enabled -> Decision.SKIP_OFF
        session == null -> Decision.SKIP_NO_SESSION
        !XxtSession.usable(session, nowMs) -> Decision.SKIP_SESSION_STALE
        lastRunAt > 0 && nowMs - lastRunAt < MIN_GAP_MS -> Decision.SKIP_TOO_SOON
        inQuietHours(hourOfDay) -> Decision.SKIP_QUIET_HOURS
        else -> Decision.RUN
    }

    /** 是不是在不打扰时段（支持跨零点：23..6 都在里面）。 */
    fun inQuietHours(hour: Int): Boolean =
        if (QUIET_FROM_HOUR <= QUIET_TO_HOUR) hour in QUIET_FROM_HOUR until QUIET_TO_HOUR
        else hour >= QUIET_FROM_HOUR || hour < QUIET_TO_HOUR

    /** 每种判定给界面/日志的一句话。 */
    fun explain(d: Decision): String = when (d) {
        Decision.RUN -> "可以跑"
        Decision.SKIP_OFF -> "自动签到开关关着"
        Decision.SKIP_NO_SESSION -> "没有存下来的学习通会话，先去「账号」页登录一次"
        Decision.SKIP_SESSION_STALE -> "会话过期了（超过七天），去「账号」页重新登录一次"
        Decision.SKIP_TOO_SOON -> "离上一次还不到一分钟，跳过"
        Decision.SKIP_QUIET_HOURS -> "现在是不打扰时段（" + QUIET_FROM_HOUR + " 点到 " + QUIET_TO_HOUR + " 点）"
    }

    /**
     * 一次自动签到跑完之后，通知栏写什么。
     *
     * @param signed 真的签上了几条
     * @param found 这一轮找到几条待签
     * @param failure 失败原因（空串 = 没失败）
     */
    fun resultLine(signed: Int, found: Int, failure: String = ""): String = when {
        failure.isNotBlank() -> "自动签到没成功：" + failure
        found == 0 -> "这一轮没有新的签到活动"
        signed == 0 -> "找到 " + found + " 条待签，但一条也没签上（详情见App 里的记录）"
        else -> "自动签到成功 " + signed + " 条"
    }
}
