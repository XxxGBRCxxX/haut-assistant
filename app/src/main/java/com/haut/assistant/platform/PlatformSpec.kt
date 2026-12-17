package com.haut.assistant.platform

/**
 * 各平台的协议「账本」（2026-12-14，纯逻辑，Alpha 9.78.13）。
 *
 * ## 为什么要它
 *
 * 协议层最容易出的不是崩溃，而是**说不清真假**：某个接口上一次实测 500，这次界面却写「没有课」；
 * 某个接口只是没试过，界面却像已经能用。前几批全是靠人记着「这条只验到 403」，
 * 换个人接手就丢了。所以把结论做成数据：**每条端点带一个验证状态与一句依据**，
 * 界面上照着印，谁都能复核。
 *
 * ## 状态的五种，边界写死
 *
 * - [Kind.VERIFIED]：实测过成功回包，认得出结构；
 * - [Kind.PARTIAL]：打通了但只验到一半（例如缺参数 500，齐参数没验）；
 * - [Kind.DENIED]：对面明确拒绝（403 / `permission denied` 一类）；
 * - [Kind.BLOCKED]：链路走到某步就断（换票 500、要它自己的会话）；
 * - [Kind.UNTRIED]：**只见过形态、没实际打过**，或参数契约还没试对。
 *
 * 规矩：**没实测过的一律 [Kind.UNTRIED]，不许写成 VERIFIED**；界面上也不许把 UNTRIED 说成「可用」。
 */
object PlatformSpec {

    /** 一条端点的验证状态。 */
    enum class Kind { VERIFIED, PARTIAL, DENIED, BLOCKED, UNTRIED }

    /** 一条端点：方法 + 路径 + 状态 + 依据一句话。 */
    data class Endpoint(
        val method: String,
        val path: String,
        val kind: Kind,
        val note: String
    )

    /** 一个平台：名字 + 主机 + 端点表 + 一句结论。 */
    data class Platform(
        val key: String,
        val name: String,
        val host: String,
        val conclusion: String,
        val endpoints: List<Endpoint>
    )

    /** 界面上画一行用的短标签（**不写「可用」这种含糊词**）。 */
    fun kindText(k: Kind): String = when (k) {
        Kind.VERIFIED -> "已验通"
        Kind.PARTIAL -> "只验到一半"
        Kind.DENIED -> "被拒绝"
        Kind.BLOCKED -> "走不通"
        Kind.UNTRIED -> "没打过"
    }

    /**
     * 结论句：一个平台里各状态各几条。
     *
     * 全是 [Kind.VERIFIED] 才说「这几条都通了」；有一条 [Kind.BLOCKED] 就明说哪条断在哪。
     */
    fun summary(p: Platform): String {
        val v = p.endpoints.count { it.kind == Kind.VERIFIED }
        val p2 = p.endpoints.count { it.kind == Kind.PARTIAL }
        val d = p.endpoints.count { it.kind == Kind.DENIED }
        val b = p.endpoints.count { it.kind == Kind.BLOCKED }
        val u = p.endpoints.count { it.kind == Kind.UNTRIED }
        val parts = ArrayList<String>()
        if (v > 0) parts.add("$v 条已验通")
        if (p2 > 0) parts.add("$p2 条只验到一半")
        if (d > 0) parts.add("$d 条被拒绝")
        if (b > 0) parts.add("$b 条走不通")
        if (u > 0) parts.add("$u 条没打过")
        return if (parts.isEmpty()) "还没有任何端点的记录" else parts.joinToString("，")
    }

    /** U校园：课程列表那条是唯一「拿得到真数据」的路（其余都靠一份课程 ID）。 */
    private val unipus = Platform(
        key = "unipus",
        name = "U校园（外研社）",
        host = "ucloud.unipus.cn",
        conclusion = "课程列表与课程元信息已验通，但都**必须先有一门课的 courseResourceId**；" +
            "「列出我所有课」的两个接口对学生身份一律拒绝。",
        endpoints = listOf(
            Endpoint(
                "POST", "/api/tla/courseStudy/courseList", Kind.VERIFIED,
                "带 courseResourceId 回 code=1 与课程数组；空体回 code=500 server error"
            ),
            Endpoint(
                "GET", "/api/cmgt/course/getCourseResourceInfoById/<ID>", Kind.VERIFIED,
                "只要 ID 就能拿课程元信息（code=1 SUCCESS）"
            ),
            Endpoint(
                "POST", "/api/tla/courseStudy/courseDetail", Kind.PARTIAL,
                "只带 courseResourceId 回 500；真实页面给的是五件套，齐了没验"
            ),
            Endpoint(
                "POST", "/api/tla/courseStudyStrategy/detail", Kind.PARTIAL,
                "缺 id 回 code=100「策略ID不能为空」；带 strategyId 没验"
            ),
            Endpoint(
                "GET", "/api/cmgt/course/getMyCourseList", Kind.DENIED,
                "code=6012 permission denied —— 学生没有这个权限"
            ),
            Endpoint(
                "GET", "/api/cmgt/course/getCourseList", Kind.DENIED,
                "同上（两个接口同一份拒绝）"
            ),
            Endpoint(
                "GET", "https://sso.unipus.cn/sso/login?service=…", Kind.VERIFIED,
                "登录后 302，Location 里带 ticket=ST-…"
            )
        )
    )

    /** iTEST：SSO 能给票，但旧平台换票接口直接 500 —— 这条路终端走不通。 */
    private val itest = Platform(
        key = "itest",
        name = "iTEST（外研社）",
        host = "uexercise.unipus.cn",
        conclusion = "SSO 能换出票，但旧平台换票接口回 500；新平台外壳页里抓不到任何接口线索。" +
            "所以继续走内嵌官方页，不编原生接口。",
        endpoints = listOf(
            Endpoint(
                "GET", "/itest/t/clsExam/list", Kind.BLOCKED,
                "未登录 302 到 sso；带票也没进到列表"
            ),
            Endpoint(
                "GET", "/itest/login?ticket=ST-…", Kind.BLOCKED,
                "HTTP 500、正文 3 字节 —— 票据换不出会话"
            ),
            Endpoint(
                "GET", "https://itestcloud.unipus.cn/", Kind.UNTRIED,
                "200 外壳页，正文里没有 /api/… 路径，接口还没找到"
            )
        )
    )

    /** 学堂在线：要登录态；公开列表只收 POST 且参数契约没试对。 */
    private val xuetang = Platform(
        key = "xuetang",
        name = "学堂在线",
        host = "www.xuetangx.com",
        conclusion = "「我的课程」要登录态（403）；公开列表只收 POST 且参数契约未解。" +
            "继续内嵌官方页。",
        endpoints = listOf(
            Endpoint(
                "GET", "/api/v1/lms/user/user-courses/", Kind.DENIED,
                "403 Authentication credentials were not provided"
            ),
            Endpoint(
                "GET", "/api/v1/lms/get_product_list/", Kind.DENIED,
                "405 Method not allowed —— 这条只收 POST"
            ),
            Endpoint(
                "POST", "/api/v1/lms/get_product_list/", Kind.UNTRIED,
                "试过两种体都回 error_code=60002，参数契约没试对"
            ),
            Endpoint(
                "GET", "/api/v1/lms/learner/course/list/", Kind.DENIED,
                "404 Not Found —— 这条路径不存在"
            )
        )
    )

    /** 学习通：只借 Cookie，原生接口一条都没验（页面里能看的都靠内嵌）。 */
    private val chaoxing = Platform(
        key = "chaoxing",
        name = "学习通（超星）",
        host = "office.chaoxing.com",
        conclusion = "只借登录 Cookie 给内嵌页用；原生接口没验过，界面里不冒充它已经通了。",
        endpoints = listOf(
            Endpoint(
                "GET", "https://office.chaoxing.com/", Kind.UNTRIED,
                "登录态来自 WebView 的 Cookie，原生协议没打过"
            )
        )
    )

    val ALL: List<Platform> = listOf(unipus, itest, xuetang, chaoxing)

    fun of(key: String): Platform? = ALL.firstOrNull { it.key == key }

    /** 全部端点里各状态几条（关于页/状态页的汇总行用）。 */
    fun totals(): Map<Kind, Int> {
        val out = LinkedHashMap<Kind, Int>()
        Kind.values().forEach { k ->
            val n = ALL.sumOf { p -> p.endpoints.count { it.kind == k } }
            if (n > 0) out[k] = n
        }
        return out
    }

    /** 所有「不许说成可用」的端点：被拒绝 + 走不通。界面上必须单独点出来。 */
    fun notUsable(): List<Pair<Platform, Endpoint>> = ALL.flatMap { p ->
        p.endpoints.filter { it.kind == Kind.DENIED || it.kind == Kind.BLOCKED }.map { p to it }
    }
}
