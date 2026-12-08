package com.haut.assistant.ai

/**
 * **常用应用的深链速查**（2026-12-02，D15）。
 *
 * `phone.deeplink` 本来就要用户/模型自己写 `weixin://` 这类串，记不住也容易写错。
 * 这里给一张小表：说「微信扫一扫」就能翻成 `weixin://scanqrcode`。
 *
 * 只收**公开、稳定**的入口；认不出就回 null（再由调用方按包名兜底），不猜。
 *
 * 纯逻辑，零 android 依赖。
 */
object DeepLinkPlan {

    data class Link(val app: String, val url: String, val pkg: String = "")

    /** 名字 → 深链。键都是小写，查的时候统一小写。 */
    private val TABLE = listOf(
        Link("微信扫一扫", "weixin://scanqrcode", "com.tencent.mm"),
        Link("微信", "weixin://", "com.tencent.mm"),
        Link("支付宝扫一扫", "alipays://platformapi/startapp?appId=10000007", "com.eg.android.AlipayGphone"),
        Link("支付宝", "alipays://", "com.eg.android.AlipayGphone"),
        Link("学习通", "unipus://", "com.chaoxing.mobile"),
        Link("学习通签到", "chaoxing://", "com.chaoxing.mobile"),
        Link("QQ", "mqq://", "com.tencent.mobileqq"),
        Link("淘宝", "taobao://", "com.taobao.taobao"),
        Link("高德地图", "androidamap://", "com.autonavi.minimap"),
        Link("百度地图", "baidumap://", "com.baidu.BaiduMap"),
        Link("腾讯地图", "qqmap://", "com.tencent.map"),
        Link("哔哩哔哩", "bilibili://", "tv.danmaku.bili"),
        Link("网易云音乐", "orpheus://", "com.netease.cloudmusic"),
        Link("知乎", "zhihu://", "com.zhihu.android"),
        Link("微博", "sinaweibo://", "com.sina.weibo"),
        Link("钉钉", "dingtalk://", "com.alibaba.android.rimet"),
        Link("企业微信", "wxwork://", "com.tencent.wework")
    )

    /** 按名字或别名找（包含匹配、大小写不敏感）。 */
    fun resolve(name: String): Link? {
        val q = name.trim().lowercase()
        if (q.isEmpty()) return null
        return TABLE.firstOrNull { it.app.lowercase() == q }
            ?: TABLE.filter { it.app.lowercase().contains(q) || q.contains(it.app.lowercase()) }
                .minByOrNull { it.app.length }
    }

    /** 全部条目（给提示词/界面列）。 */
    fun all(): List<Link> = TABLE

    /** 一行：`微信扫一扫 → weixin://scanqrcode`。 */
    fun line(l: Link): String = l.app + " → " + l.url
}
