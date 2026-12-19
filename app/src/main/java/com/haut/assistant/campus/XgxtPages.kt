package com.haut.assistant.campus

/**
 * 学校几个「只在网页上才有」的页面：请假、违纪、体育场地预约（2026-12-08 用户要求）。
 *
 * ## 为什么是内嵌网页，而不是自己写一套表单
 *
 * 这三件事的**写入**动作都有学校自己的审批流（请假要辅导员批、违纪有申诉期、
 * 场地预约要占名额）。自己造一套表单发请求，等于绕过审批流，出了问题在学校那边
 * 查不到记录 —— 所以这里只做「把官方页面装进应用」，**不替用户提交任何东西**。
 *
 * 用户原话（m04427）：「参考下面请假网页 融合进HAUT **不要真实请假请求**」。
 * 这条要求写在 [Page.readOnly] 上，界面据此在顶部挂一句说明，并且**不提供任何
 * 自动填表、自动提交的按钮**。
 *
 * ## 地址是从哪来的
 *
 * 用户给的原样三个链接。`*default/index.do#/wdqj` 里的 `*` 是学校系统自己的
 * 通配段，原样保留 —— 换掉它反而 404。
 */
object XgxtPages {

    /** 一个内嵌页。 */
    data class Page(
        /** 路由里用的短名，进 `Route.WebEmbed(key)`。 */
        val key: String,
        /** 顶部标题。 */
        val title: String,
        /** 完整地址（含 `#` 后面的前端路由）。 */
        val url: String,
        /** 一句话说明「这页能干什么、要注意什么」。 */
        val note: String,
        /** 只读：界面不提供任何提交入口，并在顶部如实说明。 */
        val readOnly: Boolean = true,
        /**
         * 要不要带上「教务那套 Cookie」。
         *
         * `xgxt.haut.edu.cn` 与教务同在 `.haut.edu.cn` 下，登录态是同一套 CAS；
         * `office.chaoxing.com` 是超星的域名，要带的是**学习通**的 Cookie，不是教务的。
         */
        val needJwCookie: Boolean = true,
        /**
         * 允许在应用内继续跳转的域名（后缀匹配，判据见 [PageHosts.allows]）。
         *
         * 留空 = 学校与超星那三套（[PageHosts.DEFAULT_HOSTS]）；学习平台必须自己声明，
         * 否则登录跳到 `sso.unipus.cn` 时会被当成外站踢去浏览器。
         */
        val inAppHosts: List<String> = emptyList(),
        /**
         * 统一登录里这份密码的后缀（`<手机号>.<credKey>`）；null = 这页不需要凭据按钮。
         * 学习平台三家各一份，账号都是手机号。
         */
        val credKey: String? = null,
        /**
         * `needJwCookie = false` 的那些页，要不要顺带把**学习通**的 Cookie 喂过去。
         *
         * `office.chaoxing.com` 要（它就是超星自己的站）；学习平台那三家是外研社与
         * 学堂在线，把 `_uid / fid / uf` 送过去既没用、又是白给一串身份 —— 所以填 false。
         */
        val sendXxtCookie: Boolean = true
    ) {
        /** 只读页顶部的那句话。 */
        val banner: String
            get() = if (readOnly) {
                "这一页只是把学校官网装进来：能看、能查，应用不会替你提交任何申请。"
            } else {
                "这一页只是把学校官网装进来，提交动作都在学校自己的系统里完成。"
            }
    }

    /** 请假（我的请假）。用户 m04427 明确要求不要真实请假请求。 */
    val LEAVE = Page(
        key = "leave",
        title = "请假",
        url = "https://xgxt.haut.edu.cn/xsxt/sys/xsqjapp/*default/index.do#/wdqj",
        note = "看自己的请假记录与审批进度；要提交新请假，请到学校官方系统办理。"
    )

    /** 违纪查询。用户要求「融合进个人信息」，入口同时摆在「我的」页。 */
    val DISCIPLINE = Page(
        key = "discipline",
        title = "违纪查询",
        url = "https://xgxt.haut.edu.cn/xsxt/sys/wjcf/*default/index.do#/violate_examine",
        note = "看有没有违纪记录与处理状态；有异议请按学校流程到官方系统申诉。"
    )

    /**
     * 体育场地预约（乒乓球 / 羽毛球场）。用的是学习通账号密码，走超星的预约页。
     *
     * 地址里的 `enc` / `fidEnc` / `wfwEnc` / `code` 都是**用户给的那一份**，
     * 这些都是能变的短票：过期了页面会自己跳登录，把新地址再填进来即可。
     */
    val SPORTS = Page(
        key = "sports",
        title = "体育场地预约",
        url = "https://office.chaoxing.com/front/third/apps/reserve/item/index" +
            "?reserveId=11781&resvAppId=11781" +
            "&enc=ed4bbe621c1e2193178e837be67e4b05" +
            "&fidEnc=eec1ce5d85da99f1" +
            "&uid=467410769" +
            "&mappIdEnc=6b009f8920fcc84f64beb3b5bd66e471" +
            "&formid=11781" +
            "&wfwEnc=BF82BCEA9C4CD636FD68DB40E6A81FD4" +
            "&mappId=8446895" +
            "&appId=5d8026f143444925aa7794241a4e0745" +
            "&appKey=hy32kN05tq1qZ27p" +
            "&code=OzYWUkKK&state=2237",
        note = "乒乓球 / 羽毛球场在这里约；名额与时段以学校页面为准。",
        needJwCookie = false
    )


    // ---------------------------------------------------------------- 学工系统（xgxt）

    /** 节假日离校（`jjrlfxapp`）：放假前登记去向，返校后销假。 */
    val HOLIDAY = Page(
        key = "holiday",
        title = "节假日离校",
        url = "https://xgxt.haut.edu.cn/xsxt/sys/jjrlfxapp/*default/index.do#/register",
        note = "查看当前需要注意的登记状态与历次节假日离校记录；登记、销假请到学校官方系统办理。"
    )

    /** 荣誉称号（`rychapp`）：评选通知、申报与结果都在这页。 */
    val HONOR = Page(
        key = "honor",
        title = "荣誉称号",
        url = "https://xgxt.haut.edu.cn/xsxt/sys/rychapp/*default/index.do#/apply",
        note = "查看自己的荣誉称号申请与可申报项目；申报、撤回请到学校官方系统办理。"
    )

    // ---------------------------------------------------------------- 学工个人档案（只读）

    /** 学工「我的信息」：个人基本档案。 */
    val PERSONAL_BASIC = Page(
        key = "sg-jbxx",
        title = "我的信息",
        url = "https://xgxt.haut.edu.cn/xsxt/sys/jbxxapp/*default/index.do#/wdxx",
        note = "学工系统里的个人基本信息；只读查看，修改请到学校官方系统。"
    )

    /** 学工「个人画像」。 */
    val PERSONAL_HONOR = Page(
        key = "sg-grhx",
        title = "个人画像",
        url = "https://xgxt.haut.edu.cn/xsxt/sys/grhxapp/*default/index.do#/grhxx",
        note = "个人画像与成长记录；只读查看，以学校页面为准。"
    )

    /** 学工「工作证明 / 事项证明」。 */
    val PERSONAL_WORK = Page(
        key = "sg-gzzm",
        title = "工作证明",
        url = "https://xgxt.haut.edu.cn/xsxt/sys/xggzptapp/*default/index.do?min=1#/gzzm",
        note = "学生工作相关证明与记录；只读查看，开具请到学校官方系统。"
    )

    // ---------------------------------------------------------------- 校园门户与信息公开

    val PORTAL = Page(
        key = "portal-home",
        title = "校园门户",
        url = "https://portal.haut.edu.cn/portal-pc/index.html",
        note = "学校统一门户首页；各系统入口以学校页面为准。"
    )

    val XXGK = Page(
        key = "xxgk",
        title = "信息公开",
        url = "https://xzbgs.haut.edu.cn/xxgk.htm",
        note = "校长办公室信息公开栏目；公开网页，只读查看。",
        readOnly = true,
        needJwCookie = false,
        sendXxtCookie = false
    )

    // ---------------------------------------------------------------- 图书馆读者中心（libspace）

    val LIB_HOME = Page(
        key = "lib-reader-home",
        title = "读者首页",
        url = "https://libspace.haut.edu.cn/space/reader/readerHome",
        note = "图书馆读者中心首页；只读查看，续借、预约等以学校页面为准。",
        sendXxtCookie = false
    )

    val LIB_CERT = Page(
        key = "lib-reader-cert",
        title = "读者证书",
        url = "https://libspace.haut.edu.cn/space/reader/certificateInfo",
        note = "读者证书与身份信息；只读查看。",
        sendXxtCookie = false
    )

    val LIB_LEND = Page(
        key = "lib-reader-lend",
        title = "借阅列表",
        url = "https://libspace.haut.edu.cn/space/reader/lendList",
        note = "当前借阅的书与应还日期；只读查看。",
        sendXxtCookie = false
    )

    val LIB_EXPIRING = Page(
        key = "lib-reader-expiring",
        title = "即将到期",
        url = "https://libspace.haut.edu.cn/space/reader/expiring",
        note = "即将到期的借阅；只读查看。",
        sendXxtCookie = false
    )

    val LIB_HIST = Page(
        key = "lib-reader-hist",
        title = "借阅历史",
        url = "https://libspace.haut.edu.cn/space/reader/histList",
        note = "历年借阅记录；只读查看。",
        sendXxtCookie = false
    )

    val LIB_VIOLATION = Page(
        key = "lib-reader-violation",
        title = "违规记录",
        url = "https://libspace.haut.edu.cn/space/reader/violation",
        note = "图书馆违规记录；只读查看，申诉以学校页面为准。",
        sendXxtCookie = false
    )

    // ---------------------------------------------------------------- 教务系统（jwglxt）
    //
    // 这八页都是教务自己的前端页：地址里的 `gnmkdm` 是功能模块码，**换掉就报无权限**，
    // 所以整条照抄。它们和「教务」页共用同一套 Cookie（`.haut.edu.cn` 的 CAS）。

    private fun jw(key: String, title: String, path: String, note: String) = Page(
        key = key,
        title = title,
        url = "https://jwglxt.haut.edu.cn/jwglxt/$path",
        note = note
    )

    val JW_MSG = jw(
        "jw-msg", "教务消息",
        "xtgl/index_cxDbsy.html?flag=1",
        "教务推给你的待办与通知，和学校网页里的一致。"
    )
    val JW_INFO = jw(
        "jw-info", "个人信息查询",
        "xsxxxggl/xsgrxxwh_cxXsgrxx.html?gnmkdm=N100801&layout=default",
        "学籍、班级、政治面貌这些档案字段。"
    )
    val JW_PLAN = jw(
        "jw-plan", "执行方案查询",
        "xjyj/xjyj_cxXjyjIndex.html?gnmkdm=N105505&layout=default",
        "你这一届的培养方案：该修哪些课、多少学分。"
    )
    val JW_WARN = jw(
        "jw-warn", "学业预警查询",
        "xyyjjk/xyyjclcx_cxXyyjclcxxsIndex.html?gnmkdm=N305516&layout=default",
        "学分不够或挂科触发的预警，以教务为准。"
    )
    val JW_GRAD = jw(
        "jw-grad", "毕业设计成绩",
        "xsbysjgl/cjck_cxCjckIndex.html?gnmkdm=N532560&layout=default",
        "毕设的分数与评语；没到那一学期就是空的。"
    )
    val JW_CHOOSE = jw(
        "jw-choose", "选课名单查询",
        "xkcx/xkmdcx_cxXkmdcxIndex.html?gnmkdm=N255010&layout=default",
        "这学期选了哪些课、任课老师是谁。"
    )
    val JW_SCORE = jw(
        "jw-score", "学生成绩查询",
        "cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005&layout=default",
        "按学期查分数、学分与绩点。"
    )
    val JW_EXAM = jw(
        "jw-exam", "考试信息查询",
        "kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105&layout=default",
        "考试时间、地点、座位号。"
    )
    val JW_RANK = jw(
        "jw-rank", "历年成绩排名",
        "cjpmtj/cjpmtj_cxLnCjpmtjIndex.html?gnmkdm=N309110&layout=default",
        "往年排名走势；有排名才有数，没有就是没有。"
    )
    val JW_BOOK = jw(
        "jw-book", "教材预定",
        "xsxk/tjxkyzb_cxXkResultTjxkYzb.html?gnmkdm=N253520&layout=default",
        "教材征订结果；要不要买、多少钱都以这页为准。"
    )


    // ── 学习平台（2026-12-14）────────────────────────────────────────────
    //
    // 用户给了三家平台的登录/课程页。**这三家都不是学校的 CAS**，各自要自己的账号，
    // 而且都还没有可调用的公开接口（登录要验证码/加密参数），所以这里只做到
    // 「把官方页面装进应用 + 进页面自己登一次」，进度与作业都在官方页面里看。
    // `needJwCookie = false`：带教务 Cookie 过去只会让对面拒得更干脆。
    // `sendXxtCookie = false`：它们也不是超星的站，把学习通的 `_uid / fid / uf` 送过去
    // 既没用、又是白给一串身份 —— 一个 Cookie 都不带。

    val ITEST = Page(
        key = "platform-itest",
        title = "ITEST 考试",
        url = "https://itestcloud.unipus.cn/utest/itest/s/exam",
        note = "在外研社 ITEST 上看考试安排；登录走 sso.unipus.cn，账号是手机号，页顶可一键复制。",
        readOnly = true,
        needJwCookie = false,
        inAppHosts = PageHosts.UNIPUS,
        credKey = "itest",
        sendXxtCookie = false
    )

    val XUETANG = Page(
        key = "platform-xuetang",
        title = "学堂在线课程",
        url = "https://www.xuetangx.com/my-courses/current",
        note = "学堂在线当前学期课程；进度与视频都在官方页面里，账号是手机号，页顶可一键复制。",
        readOnly = true,
        needJwCookie = false,
        inAppHosts = PageHosts.XUETANGX,
        credKey = "xt",
        sendXxtCookie = false
    )

    val UNIPUS = Page(
        key = "platform-unipus",
        title = "U校园",
        url = "https://u.unipus.cn/",
        note = "U校园只读追踪：在这里登录一次，再回课程追踪页保存 Resource ID 读取课程列表。",
        readOnly = true,
        needJwCookie = false,
        inAppHosts = PageHosts.UNIPUS,
        credKey = "unipus",
        sendXxtCookie = false
    )

    /** 学习平台：ITEST 与 U校园（只读追踪需要其网页登录态）。 */
    val PLATFORM_LIST: List<Page> = listOf(ITEST, UNIPUS)

    /** 学工系统那几页（同一套 CAS，同一个 Cookie）。 */
    val XGXT_LIST: List<Page> = listOf(LEAVE, HOLIDAY, DISCIPLINE, HONOR)

    /** 学工个人档案（只读网页）。 */
    val PERSONAL_LIST: List<Page> = listOf(PERSONAL_BASIC, PERSONAL_HONOR, PERSONAL_WORK)

    /** 校园门户与信息公开。 */
    val PORTAL_LIST: List<Page> = listOf(PORTAL, XXGK)

    /** 图书馆读者中心（libspace）。 */
    val LIB_LIST: List<Page> = listOf(LIB_HOME, LIB_CERT, LIB_LEND, LIB_EXPIRING, LIB_HIST, LIB_VIOLATION)

    /** 教务系统那几页（`gnmkdm` 一起照抄，改了就无权限）。 */
    val JW_LIST: List<Page> = listOf(
        JW_MSG, JW_INFO, JW_PLAN, JW_WARN, JW_GRAD,
        JW_CHOOSE, JW_SCORE, JW_EXAM, JW_RANK, JW_BOOK
    )

    /** 按 key 取一页；认不出回 null（路由里就不该出现别的 key）。 */
    fun of(key: String): Page? = ALL.firstOrNull { it.key == key }

    /** 这个 key 有没有原生 App 页（学工四页：请假 / 节假日离校 / 违纪 / 荣誉称号）。 */
    fun hasNativeView(key: String): Boolean = XGXT_LIST.any { it.key == key }

    /** 全部内嵌页，顺序就是「更多」页里的摆放顺序。 */
    val ALL: List<Page> = XGXT_LIST + JW_LIST + listOf(SPORTS) + PLATFORM_LIST +
        PERSONAL_LIST + PORTAL_LIST + LIB_LIST
}
