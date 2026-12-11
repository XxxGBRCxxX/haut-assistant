package com.haut.assistant.xxt

/**
 * 签到「到底算不算签上」的判据（**纯逻辑**，2026-12-11 用户要求「完善验证算法」）。
 *
 * ## 为什么不能只看回包
 *
 * `pptSign/stuSignajax` 的回包很杂：有时是 `success`、有时是 `1`、有时是一整句中文、
 * 有时是空。老代码只要 [com.haut.assistant.net.api.SignResult.ok] 为真就说「签上了」。
 * 实测里出现过两种假成功：
 *
 * 1. 回包说成功，但**列表里状态还是「待签到」**（服务端接受了请求却没落到活动上）；
 * 2. 回包说「已签到」，其实是**上一轮就签过**，这一次根本没提交。
 *
 * 所以这里改成「回包 + 列表状态」两路对照：两路都说签上了才算 [Verdict.CONFIRMED]。
 *
 * ## 状态文字从哪来
 *
 * 就是活动列表里那一行的人话（`已签到` / `待签到` / `未签到` …）。不同版本叫法不一样，
 * 判据只认字面包含，且**只认「已签」两个字**——「未签到」里也含「签到」，不能用 contains("签到")。
 */
object SignVerify {

    /** 一次签到的最终判据。 */
    enum class Verdict {
        /** 回包说成功，列表也变成了「已签」——真签上了。 */
        CONFIRMED,

        /** 回包说成功，但列表状态没变（或还是「待签到」）——**不敢说成功**。 */
        UNCONFIRMED,

        /** 回包没说成功，但列表显示已签——之前就签过。 */
        ALREADY,

        /** 两路都没签上。 */
        FAILED
    }

    /** 这一行状态算不算「已签到」。 */
    fun isSigned(status: String): Boolean = status.contains("已签")

    /**
     * 对照判据。
     *
     * @param replyOk 回包是否被判为成功（[com.haut.assistant.net.api.SignResult.ok]）
     * @param replyText 服务器原话（用于判「已签到」这种软成功）
     * @param statusBefore 签之前这一行的状态文字（可为空：列表里没这一行）
     * @param statusAfter 签之后重新拉到的那一行状态文字（可为空）
     */
    fun verdict(replyOk: Boolean, replyText: String, statusBefore: String, statusAfter: String): Verdict {
        val after = isSigned(statusAfter)
        val before = isSigned(statusBefore)
        return when {
            replyOk && after -> Verdict.CONFIRMED
            replyOk && !after -> Verdict.UNCONFIRMED
            !replyOk && (after || replyText.contains("已签到")) -> Verdict.ALREADY
            !before && !after && replyText.contains("已签到") -> Verdict.ALREADY
            else -> Verdict.FAILED
        }
    }

    /** 判据算不算「这次真的签上了」（界面上的绿勾）。 */
    fun counts(v: Verdict): Boolean = v == Verdict.CONFIRMED || v == Verdict.ALREADY

    /** 拼一句给人看的话；**不确定就说不知道**，不写成成功。 */
    fun line(v: Verdict, kindLabel: String): String = when (v) {
        Verdict.CONFIRMED -> kindLabel + "：已确认签上（服务器回包与签到列表两路都对上了）"
        Verdict.UNCONFIRMED -> kindLabel + "：服务器回了成功，但签到列表里还是「待签到」——" +
            "这次**不算签上**，过几秒再点一次；一直这样就说明服务端没把它记到这门课上"
        Verdict.ALREADY -> kindLabel + "：这条之前就签过了（列表里本来就是已签到）"
        Verdict.FAILED -> kindLabel + "：没签上"
    }
}
