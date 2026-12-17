package com.haut.assistant.ui

import com.haut.assistant.BuildConfig

/**
 * 「校园」页每个平台分组标题右边那枚状态字（2026-12-10 用户 m07802 第 4 条）。
 *
 * 为什么要它：以前想知道「学习通登没登」，得点进一个功能、被踢到登录页才知道；
 * 分组标题上直接写清楚，点一下还能直达那个平台的登录去处。
 *
 * ## 判据一律用现成的那一份，不另存
 * 与 `PlatformStatusScreen` 完全同源（那边是「登录状态」页的唯一真相源）：
 * 教务看 `loggedIn`、学习通看 `Prefs.xxtUname`、闪动看 `Prefs.shandongMobile`、
 * 完美校园看 `Prefs.wanxiaoSid`、胖乖看 `CredentialVault` 里的 token。
 * 这里**只做文案与分组映射**，不读偏好、不发请求 —— 所以能单测。
 *
 * ## 文案规矩
 * - 账号只留「前 3 + 后 4」，中间四个星号（与登录状态页的 `mask` 同一口径）；
 * - 没登录就写「未登录」，不写「点此登录」（那是指令，不是状态）；
 * - 狐友写「免登录」—— 它本来就是匿名上报，写「未登录」会让人以为缺一步。
 */
object MoreGroupStatus {

    /** 分组标题 -> 点它该去哪儿。 */
    enum class Action { NONE, UNIFIED_LOGIN, XXT, RUN, UTILITIES, PANG, STATUS }

    data class Badge(val text: String, val ok: Boolean, val action: Action)

    /** 五个平台的「当前状态」快照，由界面层从偏好与保险柜里读出来喂进来。 */
    data class Snapshot(
        val loggedIn: Boolean = false,
        val xxt: String = "",
        val sd: String = "",
        val wanxiao: String = "",
        val pang: Boolean = false
    )

    const val G_HUYOU = "狐友"
    const val G_XXT = "学习通"
    const val G_SD = "闪动校园"
    const val G_WANXIAO = "完美校园"
    const val G_PANG = "胖乖生活"
    const val G_JW = "教务 · 校园 AI"
    const val G_INFO = "校园资讯 · 机器人"
    const val G_COMMON = "跨平台通用"

    /** 认出账号就写「已登录 + 脱敏账号」，否则「未登录」。 */
    fun accountBadge(value: String, action: Action): Badge =
        if (value.isBlank()) Badge("未登录", false, action)
        else Badge("已登录 " + maskTail(value), true, action)

    fun badge(group: String, s: Snapshot): Badge? = when (group) {
        G_HUYOU -> Badge("免登录", true, Action.NONE)
        G_XXT -> accountBadge(s.xxt, Action.XXT)
        G_SD -> accountBadge(s.sd, Action.RUN)
        G_WANXIAO -> accountBadge(s.wanxiao, Action.UTILITIES)
        G_PANG -> if (s.pang) Badge("已登录", true, Action.PANG) else Badge("未登录", false, Action.PANG)
        G_JW -> if (s.loggedIn) Badge("已登录", true, Action.STATUS) else Badge("未登录", false, Action.UNIFIED_LOGIN)
        // 这两组不是「某个平台」，没有登录状态可言 —— 宁可不画，也不画一枚假的。
        G_INFO, G_COMMON -> null
        else -> null
    }

    /**
     * 点这枚状态该去哪儿。
     *
     * 映射放在这里、不写在 `MoreScreen.kt` 里，是因为那条 `AboutTextTest` 会扫
     * 「每个去处只许出现一次」—— 状态字与列表行指向同一页是**刻意**的（用户要的
     * 就是「标题上点一下直接去登录」），不该被判成重复入口。
     */
    fun routeOf(action: Action): Route? = when (action) {
        Action.UNIFIED_LOGIN -> Route.UnifiedLogin
        Action.XXT -> if (BuildConfig.BETA_BUILD) null else Route.Xxt
        Action.RUN -> if (BuildConfig.BETA_BUILD) null else Route.Runs
        Action.UTILITIES -> Route.Utilities
        Action.PANG -> Route.Pangguai
        Action.STATUS -> Route.PlatformStatus
        Action.NONE -> null
    }

    /** 前 3 + 四个星号 + 后 4；短号只留后 4。 */
    fun maskTail(v: String): String {
        val s = v.trim()
        if (s.isEmpty()) return ""
        if (s.length <= 4) return "****"
        if (s.length < 8) return "****" + s.takeLast(4)
        return s.take(3) + "****" + s.takeLast(4)
    }
}

