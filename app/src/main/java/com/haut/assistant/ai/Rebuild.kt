package com.haut.assistant.ai

/**
 * **一键重建上下文**（2026-12-04 用户要求「给会话加一键重建上下文」）。
 *
 * ## 为什么需要这个按钮
 * 会话在服务端那边出过事：id 还在、历史读不到；票换了人；或者用户在网页上把会话删了。
 * 这几种情况下 **id 是死的**，接着发只会一遍遍踢空——用户看到的还是「上下文丢了」，
 * 而界面又没法证明是服务端的问题。
 *
 * 这个按钮做的事很朴素：**在本地新开一条会话，把这条的聊天记录抄过去**。
 * 新会话的 key 是本机编的（`fork-…`），所以第一次发消息时
 * `AiText.contextBlock` 会把抄过来的几轮当「上文」带上——模型因此接得上话；
 * 拿到新的服务端 id 之后，又回到正常的会话记忆。
 *
 * ## 为什么不做成「删掉再建空会话」
 * 删空会话等于让用户重述一遍前面聊了什么；抄过去才是「重建」而不是「重开」。
 */
object Rebuild {

    /** 新会话名字的后缀（一眼能看出它是从哪来的）。 */
    const val SUFFIX = "（重建）"

    /** 新会话的名字最多留几个字（再长抽屉里一行放不下）。 */
    const val TITLE_MAX = 24

    data class Plan(val key: String, val title: String)

    /** 从原会话名推新名字：截短 + 后缀；原名是空的就叫「新会话」。 */
    fun title(original: String, max: Int = TITLE_MAX): String {
        val t = original.trim().ifBlank { "新会话" }
        return (if (t.length <= max) t else t.take(max) + "…") + SUFFIX
    }

    /**
     * 造一个计划：key 走 [ConvKey.fork]（撞了就换后缀），名字带上后缀。
     *
     * @param taken 已经用掉的会话 id（含服务端 id 与本机 key），只用来防撞
     */
    fun plan(original: String, now: Long, taken: Set<String> = emptySet()): Plan =
        Plan(ConvKey.fork(now, taken), title(original))

    /**
     * 抄完之后跟用户说的那句话。
     *
     * 必须说清两件事：抄了多少条、服务端那边是从零开始（否则用户会以为
     * 「重建」= 顺手把服务端也修好了，下一轮又怀疑人生）。
     */
    fun note(copied: Int): String = when {
        copied <= 0 -> "已新建一条空会话（这条本机没有记录可带过去）"
        else -> "已新建一条会话，带过去 " + copied +
            " 条本机记录：下一句会把它们当上文带上，服务端那边从零开始。"
    }
}
