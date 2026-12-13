package com.haut.assistant.campus

/**
 * 「校内检索」与「刷题宝典」两个自建网页工具的地址（2026-12-13 用户要求）。
 *
 * 两个都是本仓自己的静态站，挂在个人站上，**不需要登录**：
 *   · `hs/`   工大信息聚合检索：通知公告、教务处、图书馆、公众号一起搜
 *   · `tiku/` 刷题宝典：题库浏览与练习（题库格式见协议文档 09）
 *
 * 为什么不在应用里再写一套：这两个页面已经有完整的 Web 实现（搜索、分页、题型渲染），
 * 应用里再抄一遍等于两处维护、两处不一致。这里只负责**把地址固定下来**并交给浏览器。
 */
object StudyLinks {

    const val HOST = "https://XxxGBRCxxX.github.io"

    /** 河工大校内信息检索。 */
    const val SEARCH = "$HOST/hs/"

    /** 刷题宝典。 */
    const val TIKU = "$HOST/tiku/"

    /** 检索页的说明（界面上照这句话写，别各写一套）。 */
    const val SEARCH_NOTE = "通知公告、教务处、图书馆与公众号一起搜；每天抓一次。"

    /** 题库页的说明。 */
    const val TIKU_NOTE = "按题库刷题、看解析；题库格式见协议文档第 9 篇。"

    /** 两条都在个人站上，应用只负责打开浏览器。 */
    val ALL: List<Pair<String, String>> = listOf("校内检索" to SEARCH, "刷题宝典" to TIKU)
}
