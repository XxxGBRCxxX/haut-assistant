package com.haut.assistant.campus

/**
 * 学习平台那三家的「凭据怎么交给用户」（2026-12-14）。
 *
 * ## 为什么是「复制」，不是「自动填表」
 *
 * ITEST / U校园 / 学堂在线 的登录都在自家的 SSO 页上，带验证码或加密参数 ——
 * 应用既没有可调用的公开接口，也不该去猜对方页面的 DOM 结构。硬做「自动填表」
 * 的结果是：对面一改版就静默失败，用户还以为自己登进去了。
 *
 * 所以这里只做一件事：**把统一登录里已经存下的手机号与密码复制到剪贴板**，
 * 由用户自己在官方页面上粘贴。三步都看得见、失败也看得出来。
 *
 * ## 密码进剪贴板是有代价的
 *
 * 剪贴板对全机可读。所以复制之后 [CLEAR_MS] 毫秒自动清掉 —— 但**只清我们放进去的那串**
 * （[shouldClear] 的三条判据）：用户自己后来又复制了别的东西，绝不能被我们抹掉。
 *
 * 纯逻辑，零 Android 依赖，可单测。
 */
object PlatformCred {

    /** 复制后多少毫秒自动清剪贴板。60 秒够粘贴两三次，又不至于一直躺在全机可读的地方。 */
    const val CLEAR_MS: Long = 60_000L

    /**
     * 复制后到时间了、且剪贴板里**还是我们放的那串**，才该清。
     *
     * @param placedAt 我们把文字放进剪贴板的时刻（毫秒）
     * @param now 当前时刻
     * @param current 剪贴板现在的文字
     * @param mine 我们放进去的那串
     */
    fun shouldClear(placedAt: Long, now: Long, current: String, mine: String): Boolean {
        if (mine.isEmpty()) return false
        if (current != mine) return false
        val waited = now - placedAt
        // 时钟被往回拨（now < placedAt）时 waited 是负数：不等到期就不清，避免「一复制就没」
        return waited >= CLEAR_MS
    }

    /**
     * 按钮上方那句提示。
     *
     * 三种状态分开说：两样都没存 ⇒ 去统一登录输；只存了手机号 ⇒ 密码还得自己输；
     * 两样都有 ⇒ 复制的用法。
     */
    fun hint(hasPhone: Boolean, hasPwd: Boolean): String = when {
        !hasPhone && !hasPwd -> "还没存账号：先到「统一登录」填手机号与这个平台的密码。"
        !hasPhone -> "只存了密码，没存手机号：先到「统一登录」填手机号。"
        !hasPwd -> "只存了手机号：这个平台的密码还没存，到「统一登录」补一条。"
        else -> "官方登录页要手输：点下面的按钮复制，再粘到页面里。密码 60 秒后自动从剪贴板清掉。"
    }

    /** 复制成功后的那句话。[what] 是「手机号」或「ITEST 的密码」这种。 */
    fun copiedNote(what: String): String = "已复制$what，60 秒后自动从剪贴板清掉。"
}
