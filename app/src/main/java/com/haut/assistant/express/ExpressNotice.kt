package com.haut.assistant.express

/**
 * 「快递动了」要不要记一条消息（2026-12-08，用户说「消息中心也可以显示快递」之后补的）。
 *
 * ## 什么时候值得打扰
 *
 * 校园里等快递的人只关心三件事：**到了派送点**、**签收了**、**出问题了**。
 * 其余「已揽收 / 在途」一天要变七八次，条条都记会把消息中心淹掉，
 * 所以判据只放这三档；而且**同一档不会重复记**（`last` 与 `now` 相同就不记）。
 *
 * ## 为什么不记「在途」
 *
 * 「在途」是最容易变的中间态，记下来对用户没有任何决定价值；而「派送中」不同 ——
 * 它意味着今天会到，值得提醒一次。
 */
object ExpressNotice {

    /** 值得记一条消息的那几档。 */
    fun worthy(stage: Stage): Boolean =
        stage == Stage.DELIVERING || stage == Stage.DELIVERED || stage == Stage.PROBLEM

    /**
     * 这次要不要记。
     *
     * `last` 是本机记住的上一次状态（第一次查是 null）。
     * 状态没变就不记 —— 用户连点两次「查询」不该出现两条一样的消息。
     */
    fun shouldNotify(last: Stage?, now: Stage): Boolean {
        if (!worthy(now)) return false
        return last != now
    }

    /** 一条消息的标题：签收与出问题要一眼区分开。 */
    fun title(r: ExpressResult): String = when (r.stage) {
        Stage.DELIVERED -> "快递已签收"
        Stage.DELIVERING -> "快递到派送点了"
        Stage.PROBLEM -> "快递出问题了"
        else -> "快递有更新"
    }

    /** 正文：单号 + 平台 + 最新一条轨迹。 */
    fun body(r: ExpressResult): String {
        val tail = r.latest?.text?.takeIf { it.isNotBlank() }
        val head = "${r.carrier.label} ${r.number}"
        return if (tail == null) head else "$head：$tail"
    }
}
