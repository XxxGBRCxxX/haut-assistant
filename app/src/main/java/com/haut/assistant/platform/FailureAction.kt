package com.haut.assistant.platform

import com.haut.assistant.net.NetResult

/**
 * 失败之后该给用户哪颗按钮（2026-12-14，Alpha 9.78.15，纯逻辑）。
 *
 * ## 为什么按钮也要判一次
 *
 * 失败卡片上挂「重试」看着无害，但**在两类失败上是骗人的**：
 *
 * - 登录态没了（401 / 回登录页）：重试一万次也是同样结果，该给的是「去登录」；
 * - 协议变了（字段认不出）：对面没坏、我们没登出，是**我们跟不上它**，该给的是「看协议账本」。
 *
 * 于是把「失败 → 动作」也收成一处，界面只负责照着画。判据同 [PlatformFailure]，一律不猜。
 */
object FailureAction {

    /** 失败卡片上可能出现的动作。 */
    enum class Action {
        /** 什么按钮都不给（成功，或不知道该让人干什么时宁可不说）。 */
        NONE,

        /** 网络/服务端问题：给「重试」。 */
        RETRY,

        /** 登录态失效：给「去登录」。 */
        LOGIN,

        /** 协议对不上：给「看协议账本」，**不给重试**。 */
        CHECK_SPEC,

        /** 本地缺参数（例如还没有课程 ID）：给「去网页里做一次」。 */
        FIX_ID
    }

    /**
     * 按返回结果判动作。
     *
     * `Failed` 分两种：**带异常**的是网络类（超时/DNS/证书，重试有意义），
     * **不带异常**的是我们自己判出来的形状问题（字段变了、不是 JSON 之外的怪包）——
     * 后者重试没用，让人去看协议账本。
     */
    fun of(r: NetResult<*>): Action = when (r) {
        is NetResult.Ok -> Action.NONE
        is NetResult.NeedLogin -> Action.LOGIN
        is NetResult.Rejected -> if (r.code >= 500) Action.RETRY else Action.CHECK_SPEC
        is NetResult.Failed -> if (r.cause != null) Action.RETRY else Action.CHECK_SPEC
    }

    /** 按钮上的字；[Action.NONE] 回 null（界面据此不画按钮）。 */
    fun label(a: Action): String? = when (a) {
        Action.NONE -> null
        Action.RETRY -> "重试"
        Action.LOGIN -> "去登录"
        Action.CHECK_SPEC -> "看协议账本"
        Action.FIX_ID -> "去网页进一次课程"
    }
}
