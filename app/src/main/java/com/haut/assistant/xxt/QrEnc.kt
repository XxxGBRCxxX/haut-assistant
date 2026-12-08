package com.haut.assistant.xxt

/**
 * 从「二维码签到」的扫码结果里**自动挑出 enc**（2026-11-11，纯逻辑，可单测）。
 *
 * ## 为什么要它
 * 老师放的二维码扫出来通常是一整条 URL：
 * ```
 * https://mobilelearn.chaoxing.com/widget/sign/efficientSign?activeId=123456&enc=AB12CD34EF56...
 * https://mobilelearn.chaoxing.com/pptSign/stuSignajax?activeId=123456&enc=AB12...
 * ```
 * 让用户自己去那串里找 `enc=` 后面那 32 位，既慢又容易漏字符 —— 这个函数替他挑。
 *
 * ## 真实样本（2026-11-11 从教室大屏照片解出来的，逐字）
 * ```
 * https://mobilelearn.chaoxing.com/widget/sign/e?id=2000180021958&c=519814&enc=0E6DE1D130FED1A16FD2D1A41B2642F0&DB_STRATEGY=PRIMARY_KEY&STRATEGY_PARA=id
 * ```
 * 四张照片里 `c` 与 `enc` 都成对变化：519814/0E6DE1D1…、297849/0E4294AA…、
 * 597257/EE95C370…、915209/7F9A62C8…。`enc` 固定 **32 位大写 hex**（16 字节），
 * 看起来是服务端算的（与 `c` 一起变），**从样本反推不出生成规则**（16 字节输出、密钥在服务端）。
 *
 * ## 换得多快：**会过期，而且不是被活动结束带走的**（2026-11-11 第二轮实测）
 *
 * 用户后来又发了一张大屏照片，解出第五组样本（`c=916373` / `enc=A1368A7D…`）。
 * 趁**活动还在期内**（08:27:10 → 09:57:10，试的时候 09:48，还剩 8 分钟）打了八种变体：
 *
 * | 变体 | 结果 |
 * |---|---|
 * | `stuSignajax?activeId&enc&fid` | 签到失败，请重新扫描 |
 * | 再加 `Code` / `c` / `rcode` / 全都加（共 6 种） | 同上 |
 * | `pptSign/sign?activeId&enc` | HTTP 500 |
 * | `POST widget/sign/e` | 302（只认 GET 的跳转） |
 * | 先走 302 再签 | 同上 |
 *
 * 三个确定的否定：**不是「活动结束」导致**（活动还在）；**enc 会过期**（81 分钟前的码已失效）；
 * **不缺口令参数**（Code / c / rcode 全试过）。
 *
 * 所以「活动期内存一个码反复用」也走不通。只能**当场取、当场签** ——
 * 这也是相机扫码与读屏那两条路存在的理由。
 *
 * **界面上那句话保持「扫到就立刻签」**：不是因为我们测出了具体秒数，而是因为**唯一确定的是它会失效**。
 *
 * **注意活动号在这里叫 `id=`，不叫 `activeId=`** —— 早先只认后者，扫码这条路上永远填不进活动号。
 *
 * ## 认得的四种形态
 * 1. `enc=XXXX`（最常见，URL 参数）；
 * 2. `"enc":"XXXX"`（JSON 里）；
 * 3. 整串就是 32 位 hex（有人只贴了那段值）；
 * 4. `encXXXX`（少数页面把它拼在路径里）。
 *
 * ## 认不出就回空串
 * 不猜、不截断、不拿 activeId 冒充 enc —— 拿错值去签，服务端只会回一句含糊的失败，
 * 比直接说「认不出」难查得多。
 */
object QrEnc {

    /** 扫码文本 → enc；认不出回空串。 */
    fun extract(text: String): String {
        val s = text.trim()
        if (s.isEmpty()) return ""

        // ① URL / query 里的 enc=XXXX
        Regex("""[?&]enc=([A-Za-z0-9%._-]{8,64})""").find(s)?.let {
            return java.net.URLDecoder.decode(it.groupValues[1], "UTF-8")
        }
        // ② JSON 里的 "enc":"XXXX"
        Regex(""""enc"\s*:\s*"([A-Za-z0-9+/=._-]{8,64})"""").find(s)?.let {
            return it.groupValues[1]
        }
        // ③ 整串就是一个值（32 位 hex 或带连字符的 uuid 形态）
        Regex("""^[A-Za-z0-9+/=_-]{16,64}$""").find(s)?.let {
            // 但要排除「这串看起来是 activeId（纯数字）」的情况：纯数字不是 enc
            return if (s.all { c -> c.isDigit() }) "" else s
        }
        // ④ 路径里的 encXXXX
        Regex("""/enc([A-Za-z0-9]{8,64})""").find(s)?.let {
            return it.groupValues[1]
        }
        return ""
    }

    /**
     * 顺带把 `activeId` 也挑出来（粘贴二维码文本时可能连活动 id 一起填好）。
     * 认不出回空串。
     */
    fun activeIdOf(text: String): String {
        val s = text.trim()
        // ① 扫码 URL 里的 id=（widget/sign/e?id=…）—— 2026-11-11 实测就是这个形状
        Regex("""[?&]id=(\d{4,})""").find(s)?.let { return it.groupValues[1] }
        // ② 老形状 activeId=
        Regex("""(?:[?&]|^)activeId=(\d{4,})""").find(s)?.let { return it.groupValues[1] }
        return ""
    }

    /**
     * 扫码 URL 里那个 `c`（六位数字，与 enc 成对变化）。
     *
     * 只提取、不猜用途：四组真实样本里它和 enc 总是一起变，但服务端怎么用它是它的事。
     * 认不出回空串。
     */
    fun candidateOf(text: String): String =
        Regex("""[?&]c=(\d{3,12})""").find(text.trim())?.groupValues?.get(1).orEmpty()

    /** 给界面的一句判断结果（空串 = 认不出）。 */
    fun describe(text: String): String = when {
        text.isBlank() -> ""
        extract(text).isNotBlank() -> "已认出 enc（" + extract(text).length + " 位）" +
            (if (candidateOf(text).isNotBlank()) "与 c=" + candidateOf(text) else "") + "，可以签了"
        else -> "这段里没认出 enc。二维码内容通常是 …stuSignajax?activeId=..&enc=.. 这样的地址；" +
            "也可以点上面「取签到要求」看服务端有没有直接下发"
    }
}
