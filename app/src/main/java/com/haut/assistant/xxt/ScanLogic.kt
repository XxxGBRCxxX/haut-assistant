package com.haut.assistant.xxt

/**
 * 实时扫码的判定逻辑（**纯逻辑**，可单测）——2026-11-11。
 *
 * ## 它管三件事
 * 1. **帧节流**：相机/屏幕每帧都解一次太费电（30 帧/秒 × zxing ≈ 烧电池），
 *    按 [FRAME_INTERVAL_MS] 隔开，一秒解四次足够 —— 二维码不会在 250ms 里飞走；
 * 2. **认不认这串**：只有「能提取出 enc」的才算签到二维码（[isSignQr]），
 *    其它二维码（公众号、名片、网址）一律不打断预览；
 * 3. **去重与停止**：同一个 enc 只交一次；交完就停（[shouldStop]）——
 *    用户要的是「扫到了停止」，不是「一直扫」。
 *
 * ## 为什么不把解码放这里
 * 解码要 `Bitmap`/`ImageProxy`，那是 Android 的东西；这一层只做判定，
 * 这样「节流间隔」「什么算命中」「什么时候停」都能在 JVM 上钉住。
 */
object ScanLogic {

    /** 两次解码之间至少隔这么久。一秒四次，够用又不烤电池。 */
    const val FRAME_INTERVAL_MS = 250L

    /** 连续解这么久还没命中就提示用户「换个角度」——不是错误，是提醒。 */
    const val HINT_AFTER_MS = 6000L

    /**
     * 这一帧该不该解。
     *
     * @param nowMs 现在
     * @param lastDecodeAtMs 上次解码的时刻（0 = 从没解过）
     */
    fun shouldDecode(nowMs: Long, lastDecodeAtMs: Long): Boolean =
        lastDecodeAtMs <= 0L || nowMs - lastDecodeAtMs >= FRAME_INTERVAL_MS

    /**
     * 这串是不是签到二维码。
     *
     * 判据是**能提取出 enc** —— 这是唯一硬标准：学习通的签到二维码一定有 enc，
     * 而公众号/名片/网址没有。宁可漏（用户再扫一次），不可错（把名片当成签到码）。
     */
    fun isSignQr(text: String): Boolean = QrEnc.extract(text).isNotBlank()

    /** 解析成签到三件套；不是签到二维码就回 null。 */
    fun parse(text: String): QrImage.SignQr? {
        val enc = QrEnc.extract(text)
        if (enc.isBlank()) return null
        return QrImage.SignQr(
            activeId = QrEnc.activeIdOf(text),
            enc = enc,
            candidate = QrEnc.candidateOf(text),
            raw = text
        )
    }

    /**
     * 扫到了要不要停。
     *
     * **一律停**：用户要的是「扫到了停止」。继续扫只会让同一串反复命中、
     * 把界面刷成一片绿。
     */
    fun shouldStop(sign: QrImage.SignQr?): Boolean = sign != null

    /** 扫到之后给界面的一句话。 */
    fun hitText(sign: QrImage.SignQr): String = buildString {
        append("扫到了：enc ")
        append(sign.enc.length)
        append(" 位")
        if (sign.activeId.isNotBlank()) {
            append("，活动 ")
            append(sign.activeId)
        }
        append("。去签到页点「签到」就好")
    }

    /** 还没扫到时的提示（按已扫时长分两档，不假装在努力）。 */
    fun idleText(elapsedMs: Long): String =
        if (elapsedMs >= HINT_AFTER_MS) {
            "还没解出来 —— 把二维码放正、占满画面中间的取景框，或者离近一点"
        } else {
            "对准二维码，解到就自动停"
        }

    /** 权限/环境不满足时的固定说法（避免各处自己编）。 */
    fun cameraDeniedText(): String = "没有相机权限。去系统设置里允许本应用使用相机，再回来扫。"
    fun overlayDeniedText(): String = "没有悬浮窗权限。没有它就没法在别的应用上读屏幕。"
    fun projectionDeniedText(): String = "不授权屏幕录制就没法读屏幕上的二维码。这一点绕不过去。"
}
