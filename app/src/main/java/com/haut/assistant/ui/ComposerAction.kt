package com.haut.assistant.ui

/**
 * **输入条右下角那颗圆按钮这一下点下去算什么**（2026-12-03 用户图 2）。
 *
 * 以前那里并排四颗图标：暂停 / 停止 / 会话列表 / 发送。用户要求「打断和发送共用一个按钮」：
 *  · 没字、AI 在干活 → 停止；
 *  · 有字、AI 空闲 → 发送；
 *  · 有字、AI 在干活 → **打断上一轮，然后把这句话发出去**（排到队首，收尾时自动发）。
 *
 * 这条判断只有纯逻辑，放这里是为了能单测 —— 界面里再算一遍很容易算错
 * （比如「没票又有字」时按钮该禁用还是该停）。
 */
object ComposerAction {

    enum class Kind {
        /** 没字也没在干活：按钮暗着，点了没反应。 */
        DISABLED,

        /** 没字、AI 在干活：画方块，点一下停。 */
        STOP,

        /** 有字、AI 空闲：画箭头，点一下发。 */
        SEND,

        /** 有字、AI 在干活：画箭头，点一下「打断并发送」。 */
        INTERRUPT_SEND,
    }

    /**
     * @param busy    **当前这条会话**在回答（不是全局忙 —— 别的会话在跑不该影响本会话）
     * @param text    输入框里的字（两端空白不算内容）
     * @param canSend 有没有资格发：有票，或者这句话命中本地快答（不需要票）
     */
    fun of(busy: Boolean, text: String, canSend: Boolean): Kind = when {
        text.isBlank() -> if (busy) Kind.STOP else Kind.DISABLED
        !canSend -> Kind.DISABLED
        busy -> Kind.INTERRUPT_SEND
        else -> Kind.SEND
    }

    /** 这颗按钮现在画什么：方块还是箭头。 */
    fun isStop(kind: Kind): Boolean = kind == Kind.STOP

    /** 点下去要不要先停一轮（只有 INTERRUPT_SEND 与 STOP 需要）。 */
    fun stopsFirst(kind: Kind): Boolean = kind == Kind.STOP || kind == Kind.INTERRUPT_SEND
}
