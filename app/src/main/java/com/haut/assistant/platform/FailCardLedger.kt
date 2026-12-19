package com.haut.assistant.platform

/**
 * 失败卡片账本（2026-12-14，Alpha 9.78.18，纯逻辑）。
 *
 * ## 为什么要有这本账
 *
 * 「失败卡片上给哪颗按钮」原先散在十来个页面里各写一遍，于是同一类失败在不同页面上
 * 能给出不同答案：登录没了有的给「重试」、有的干脆不给按钮；网络超时有的给「重试」、
 * 有的只把原因写在正文里。人看不出来，只有真断网、真掉登录时才踩到。
 *
 * 这本账把每一张失败卡片**登记一次**：它是哪个文件、失败来自哪、允许出现哪些动作。
 * `ui/FailCardLedgerTest` 双向核对 —— 页面上画了失败卡片却没登记会红，
 * 登记了却已经删掉的页面也会红。**加了新页面先来这本账登记一行**，
 * 这是 `platform/FailCardLedger` 存在的全部理由。
 *
 * ## 三条判据（与 [FailureAction] 同源）
 *
 * - 失败来自 [com.haut.assistant.net.NetResult] ⇒ 动作一律由 [FailureAction.of] 判，不许页面自己写死；
 * - 失败只是「本机没有这条数据」⇒ [FailureAction.Action.NONE]，**连重试都不给**；
 * - 失败是「拉一次网」的结果、且拿不到 `NetResult`（老页面还在用字符串）⇒ 只允许 RETRY。
 */
object FailCardLedger {

    /**
     * 一张失败卡片。
     *
     * @param where 源码路径（相对 `app/src/main/java/com/haut/assistant/`）
     * @param source 失败从哪来 —— 写清楚是「网」还是「本机」，日后改判据要靠它
     * @param actions 这张卡片允许出现的动作；空表示「一颗按钮都不给」
     * @param byFailureAction 是否由 [FailureAction.of] 判（真实 NetResult 才可能为 true）
     */
    /** 这张卡片用什么画出来的（9.78.19 起两类都进账）。 */
    enum class Kind(val marker: String) {
        /** `ui/common/GdUi.kt` 的 `GdError` —— 大多数页面用它。 */
        GD_ERROR("GdError("),

        /** U校园课程页自绘的 `State.Problem` 卡片（不是 `GdError`）。 */
        PROBLEM("State.Problem(")
    }

    /**
     * 同屏**并列**的第二类按钮（不是「失败动作」）。
     *
     * 典型是 `ui/lib/LibCommon.kt` 的资料库卡片：失败态下除了重试，还并排画着
     * 「去登录图书馆」（仅登录失效时）与「在浏览器里打开图书馆」。
     * 它们与「这次失败该怎么办」不是一回事 —— 登录/浏览是**去别处的路**，
     * 只有在失败原因正好是那条路时才出现。所以单列，不混进 [actions]。
     *
     * @param label 按钮上的字（源码里必须能找到）
     * @param onlyOnLogin 是否只在登录失效时才出现
     */
    data class SideButton(val label: String, val onlyOnLogin: Boolean)

    /**
     * 一张失败卡片。
     *
     * @param kind 用哪类组件画的；测试按它决定扫描哪个标记
     * @param where 源码路径（相对 `app/src/main/java/com/haut/assistant/`）
     * @param source 失败从哪来 —— 写清楚是「网」还是「本机」，日后改判据要靠它
     * @param actions 这张卡片允许出现的「失败动作」；空表示「一颗按钮都不给」
     * @param byFailureAction 是否由 [FailureAction.of] 判（真实 NetResult 才可能为 true）
     * @param sideButtons 同屏并列的其他按钮（见 [SideButton]）；大多数为空
     */
    data class FailCard(
        val where: String,
        val source: String,
        val actions: List<FailureAction.Action>,
        val byFailureAction: Boolean,
        val kind: Kind = Kind.GD_ERROR,
        val sideButtons: List<SideButton> = emptyList()
    )

    /** 学习通课程页：`NetResult` 直接落到界面。 */
    val XXT_COURSE = FailCard(
        where = "ui/XxtCourseScreen.kt",
        source = "学习通课程列表（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN, FailureAction.Action.CHECK_SPEC),
        byFailureAction = true
    )

    /** 教务菜单页：同样是 `NetResult`。 */
    val JW_MENU = FailCard(
        where = "ui/JwMenuScreen.kt",
        source = "教务菜单 HTML（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN, FailureAction.Action.CHECK_SPEC),
        byFailureAction = true
    )

    /** 校历：失败是 `NetResult`，9.78.20 起由 `FailureAction.of` 判。 */
    val CALENDAR = FailCard(
        where = "ui/CalendarScreen.kt",
        source = "教务区域五/六的校历（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN, FailureAction.Action.CHECK_SPEC),
        byFailureAction = true
    )

    /** 选课：列表拉取失败是 `NetResult`，9.78.20 起由 `FailureAction.of` 判。 */
    val GRAB = FailCard(
        where = "ui/GrabScreen.kt",
        source = "选课列表拉取（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN, FailureAction.Action.CHECK_SPEC),
        byFailureAction = true
    )

    /** 成绩：拉取失败是 `NetResult`，9.78.20 起由 `FailureAction.of` 判。 */
    val GRADES = FailCard(
        where = "ui/GradesScreen.kt",
        source = "成绩拉取（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN, FailureAction.Action.CHECK_SPEC),
        byFailureAction = true
    )

    /** 教务信息页正文：失败是 `NetResult`，9.78.20 起由 `FailureAction.of` 判。 */
    val INFO_DETAIL = FailCard(
        where = "ui/InfoDetailScreen.kt",
        source = "教务页面正文（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN, FailureAction.Action.CHECK_SPEC),
        byFailureAction = true
    )

    /** 全校检索。 */
    val SEARCH_AGG = FailCard(
        where = "ui/SearchAggScreen.kt",
        source = "全校索引（字符串）",
        actions = listOf(FailureAction.Action.RETRY),
        byFailureAction = false
    )

    /** 题库：站点 tiku/ 拉取。 */
    val TIKU = FailCard(
        where = "ui/TikuScreen.kt",
        source = "站点 tiku/ 拉取（字符串）",
        actions = listOf(FailureAction.Action.RETRY),
        byFailureAction = false
    )

    /** 资料库列表（`LibCommon` 里的共用卡片）：9.78.20 起失败动作由 `FailureAction` 判，另有浏览这条旁路。 */
    val LIB = FailCard(
        where = "ui/lib/LibCommon.kt",
        source = "资料库列表（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN, FailureAction.Action.CHECK_SPEC),
        byFailureAction = true,
        // 「去登录图书馆」与「在浏览器里打开图书馆」是同屏并列的路，不是失败动作
        sideButtons = listOf(
            SideButton("去登录图书馆", onlyOnLogin = true),
            SideButton("在浏览器里打开图书馆", onlyOnLogin = false)
        )
    )

    /** 课程编辑：读不到本机这条课程。 */
    val COURSE_EDIT = FailCard(
        where = "ui/CourseEditScreen.kt",
        source = "本机课程记录",
        actions = emptyList(),
        byFailureAction = false
    )

    /** 课程详情：本机没这条记录，顶栏有返回，不给按钮。 */
    val COURSE_DETAIL = FailCard(
        where = "ui/CourseDetailScreen.kt",
        source = "本机课程记录",
        actions = emptyList(),
        byFailureAction = false
    )

    /** 课程时间页：同 `COURSE_DETAIL`。 */
    val COURSE_TIME = FailCard(
        where = "ui/CourseTimeScreen.kt",
        source = "本机课程记录",
        actions = emptyList(),
        byFailureAction = false
    )

    /** 学工原生页（请假 / 违纪 / 节假日离校 / 荣誉称号）：失败是各协议客户端的字符串判据。 */
    val XGXT_NATIVE = FailCard(
        where = "ui/XgxtNativeScreen.kt",
        source = "学工原生协议（XgxtLeave / XgxtWjcf / XgxtHoliday / XgxtHonor；字符串判据）",
        actions = listOf(FailureAction.Action.RETRY),
        byFailureAction = false,
        sideButtons = listOf(SideButton("去学校官网办理", onlyOnLogin = false))
    )

    /** 单门学习通课程详情：只读作业/考试/任务点，失败由本页按 NetResult 判断。 */
    val XXT_COURSE_DETAIL = FailCard(
        where = "ui/XxtCourseDetailScreen.kt",
        source = "单门课程作业/考试/任务点（NetResult）",
        actions = listOf(FailureAction.Action.RETRY, FailureAction.Action.LOGIN),
        byFailureAction = false
    )

    /** 校园门户：公告与应用目录、信息公开页，失败来自字符串结果。 */
    val PORTAL = FailCard(
        where = "ui/PortalScreen.kt",
        source = "校园门户公告/应用目录与信息公开（字符串）",
        actions = listOf(FailureAction.Action.RETRY),
        byFailureAction = false
    )

    /** 全部登记项。 */
    val ALL: List<FailCard> = listOf(
        XXT_COURSE, JW_MENU, CALENDAR, GRAB, GRADES, INFO_DETAIL,
        SEARCH_AGG, TIKU, LIB, COURSE_EDIT, COURSE_DETAIL, COURSE_TIME,
        XGXT_NATIVE, XXT_COURSE_DETAIL, PORTAL
    )

    /** 按源码路径查登记项；没登记回 null（界面上就不该有它）。 */
    fun of(where: String): FailCard? = ALL.firstOrNull { it.where == where }
}
