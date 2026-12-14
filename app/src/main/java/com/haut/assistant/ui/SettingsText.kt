package com.haut.assistant.ui

/**
 * 设置页里那几行状态的**文字**（纯逻辑，JVM 单测直接钉）。
 *
 * 现在有两条：考试安排的「到底查没查」、成绩提醒的「到底查没查」。
 *
 * ## 为什么要专门说这一句
 * 用户看到的只有「没有收到通知」这一件事，而它有三种完全不同的原因：
 * 开关是关的、还没登录、以及真的没有新考试。
 * 分不清的时候，前两种会被当成「这个功能坏了」——
 * 所以这一行必须把原因说出来，而且**不许把「没查」说成「没有新考试」**。
 */
internal object SettingsText {

    /** 关掉时的一句话。 */
    const val OFF = "现在是关着的：不查也不通知。"

    /** 还没登录时的一句话。 */
    const val NO_ACCOUNT = "还没登录教务账号：登录之后它才会开始查。"

    /** 登录了、但还没跑过第一轮。 */
    const val NEVER = "还没检查过：装好之后每天自己跑一次。"

    /**
     * 「有新考试就通知」这一行的状态说明。
     *
     * @param notify 开关当前是不是开着
     * @param checkedAt 上次检查的时刻（0 = 从没检查过）
     * @param loggedIn 现在有没有登录着的教务账号
     * @param now 当前时刻（单测传固定值，界面上用默认值）
     */
    fun examCheckNote(
        notify: Boolean,
        checkedAt: Long,
        loggedIn: Boolean,
        now: Long = System.currentTimeMillis()
    ): String = when {
        !notify -> OFF
        !loggedIn -> NO_ACCOUNT
        checkedAt <= 0L -> NEVER
        else -> "最近一次检查：" + fetchedAgo(checkedAt, now) + "。"
    }

    /** 关掉成绩提醒时的一句话（措辞与考试那条刻意分开：两件事各有各的开关）。 */
    const val GRADE_OFF = "现在是关着的：不查也不通知。"

    /** 还没登录时的一句话。 */
    const val GRADE_NO_ACCOUNT = "还没登录教务账号：登录之后它才会开始查。"

    /** 登录了、但还没跑过第一轮。 */
    const val GRADE_NEVER = "还没检查过：装好之后每天自己跑一次。"

    /**
     * 「有新成绩就通知」这一行的状态说明。
     *
     * 与 [examCheckNote] 同一个理由：「没收到通知」有三种原因（开关关着 / 还没登录 /
     * 真的没有新成绩），不把原因说出来，前两种就会被当成「这个功能坏了」。
     *
     * @param notify 开关当前是不是开着
     * @param checkedAt 上次检查的时刻（0 = 从没检查过）
     * @param loggedIn 现在有没有登录着的教务账号
     * @param now 当前时刻（单测传固定值，界面上用默认值）
     */
    fun gradeCheckNote(
        notify: Boolean,
        checkedAt: Long,
        loggedIn: Boolean,
        now: Long = System.currentTimeMillis()
    ): String = when {
        !notify -> GRADE_OFF
        !loggedIn -> GRADE_NO_ACCOUNT
        checkedAt <= 0L -> GRADE_NEVER
        else -> "最近一次检查：" + fetchedAgo(checkedAt, now) + "。"
    }
}
