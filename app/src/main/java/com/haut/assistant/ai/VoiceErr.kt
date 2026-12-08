package com.haut.assistant.ai

/**
 * 语音识别的错误码判据（2026-12-08）。
 *
 * ## 为什么要单独一层
 *
 * 用户报的那张图上是「语音识别出错（代码 5），点麦克风再试」—— 代码 5 是
 * `ERROR_CLIENT`，意思是**系统那边认为调用方把这次识别取消了/重复启动了**，
 * 不是麦克风坏了、也不是没联网。把 5 说成「出错」等于让人以为手机坏了。
 *
 * ## 哪些能自己重来
 *
 * - `ERROR_NO_MATCH`(7) / `ERROR_SPEECH_TIMEOUT`(6)：没听清，重开一次就好；
 * - `ERROR_CLIENT`(5) / `ERROR_RECOGNIZER_BUSY`(8)：上一轮还没收干净，**先 cancel 再隔一会儿重开**；
 * - `ERROR_NETWORK`(2) / `ERROR_NETWORK_TIMEOUT`(1)：要联网，重开常常也没用，得说清；
 * - `ERROR_INSUFFICIENT_PERMISSIONS`(9)：没权限，重开一万次也一样。
 */
object VoiceErr {

    const val NETWORK_TIMEOUT = 1
    const val NETWORK = 2
    const val AUDIO = 3
    const val SERVER = 4
    const val CLIENT = 5
    const val SPEECH_TIMEOUT = 6
    const val NO_MATCH = 7
    const val RECOGNIZER_BUSY = 8
    const val INSUFFICIENT_PERMISSIONS = 9

    /**
     * 这个错能不能自己重开一次就过去。
     *
     * `CLIENT` 与 `BUSY` 都算「能」，但**必须先 cancel**（见 [needsCancel]），
     * 否则重开的瞬间又会被判成同一种错，看起来就是「一直出错」。
     */
    fun transient(code: Int): Boolean = code == NO_MATCH || code == SPEECH_TIMEOUT ||
        code == CLIENT || code == RECOGNIZER_BUSY

    /** 重开之前要不要先 cancel 掉上一轮。 */
    fun needsCancel(code: Int): Boolean = code == CLIENT || code == RECOGNIZER_BUSY

    /** 重开前等多久（毫秒）：上一轮还没收干净时给系统一点时间。 */
    fun retryDelayMs(code: Int): Long = if (needsCancel(code)) 250L else 80L

    /** 一句话解释（界面状态行用；不写「请重试」这种空话）。 */
    fun describe(code: Int): String = when (code) {
        NETWORK_TIMEOUT -> "语音识别超时了（网络慢），再点一次麦克风"
        NETWORK -> "语音识别要联网，这会儿连不上；也可以直接打字"
        AUDIO -> "没听到声音（麦克风被别的应用占着，或者离太远）"
        SERVER -> "语音服务那边出错了（不是手机的问题），过一会儿再试"
        CLIENT -> "上一轮识别还没收干净，已经替你重开；一直这样就用系统识别界面"
        SPEECH_TIMEOUT -> "你还没说话，我先收着了"
        NO_MATCH -> "没听清，再说一次"
        RECOGNIZER_BUSY -> "识别器正忙，已经替你重开"
        INSUFFICIENT_PERMISSIONS -> "没有麦克风权限，去「设置 → 应用 → 权限」开一下"
        else -> "语音识别出错（代码 " + code + "），也可以用系统识别界面"
    }
}
