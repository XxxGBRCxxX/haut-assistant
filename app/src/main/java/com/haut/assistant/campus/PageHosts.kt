package com.haut.assistant.campus

/**
 * 「这一页允许在应用内跳到哪些域名」（2026-12-14）。
 *
 * ## 为什么需要它
 *
 * [com.haut.assistant.ui.EmbeddedWebScreen] 里原来把「自家的域名」写死成
 * `haut.edu.cn` / `chaoxing.com` / `chaoxing.cn` 三个后缀。学习平台那三家（ITEST、
 * U校园、学堂在线）**一个都不在里面**，于是登录那一跳（页面 → SSO 登录页 → 回课程页）
 * 全被判成外站、被踢到系统浏览器：用户刚输完密码，应用就跳回自己首页，看起来像「登录不了」。
 *
 * 现在每页自己声明 [XgxtPages.Page.inAppHosts]，这里只做两件纯事：
 * **后缀匹配**（`sso.unipus.cn` 命中 `unipus.cn`）与**把 URL 里的主机名取出来**。
 *
 * ## 判据写死的两条
 *
 * - **按「点」分界做后缀匹配**，不做 `endsWith` 裸比较：裸比较下 `evil-unipus.cn`
 *   会被 `unipus.cn` 命中，等于给钓鱼域名开了后门。
 * - 页面没声明就退回 [DEFAULT_HOSTS]（学校与超星那三套），**不是「谁都能进」**。
 *   宽进在这一页上是错的方向：这页带着用户的 Cookie。
 */
object PageHosts {

    /** 学校自家的两套 + 超星。没写 [XgxtPages.Page.inAppHosts] 的页一律按这三条判。 */
    val DEFAULT_HOSTS: List<String> = listOf("haut.edu.cn", "chaoxing.com", "chaoxing.cn")

    /**
     * 学习平台的域名。ITEST 与 U校园同属外研社 `unipus.cn`（登录在 `sso.unipus.cn`），
     * 学堂在线是 `xuetangx.com`（`www.` 与 `www.xuetangx.com` 都命中）。
     */
    val UNIPUS: List<String> = listOf("unipus.cn")
    val XUETANGX: List<String> = listOf("xuetangx.com")

    /**
     * [host] 是否落在 [hosts] 里。
     *
     * - [hosts] 为空 ⇒ 用 [DEFAULT_HOSTS]（旧行为，别的页一个字都不用改）；
     * - [host] 为空 ⇒ false（`Uri.host` 拿不到时不许当自己人）；
     * - 都是小写比较，`Host` 头里带端口的情况由调用方先去掉（[hostOf] 已经不去端口，
     *   因为 `Uri.host` 本身不含端口）。
     */
    fun allows(hosts: List<String>, host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.isEmpty()) return false
        val list = if (hosts.isEmpty()) DEFAULT_HOSTS else hosts
        return list.any { raw ->
            val suffix = raw.trim().lowercase()
            suffix.isNotEmpty() && (h == suffix || h.endsWith(".$suffix"))
        }
    }

    /**
     * 从 URL 里取主机名；取不到回空串。
     *
     * 不用 `java.net.URI`：官方页面里常带 `#/` 前端路由与中文查询串，`URI` 会抛
     * `URISyntaxException`，而这一层只需要「哪台机器」。
     */
    fun hostOf(url: String): String {
        val s = url.trim()
        val at = s.indexOf("://")
        if (at < 0) return ""
        val rest = s.substring(at + 3)
        val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val hostPort = if (end < 0) rest else rest.substring(0, end)
        val colon = hostPort.indexOf(':')
        val host = if (colon < 0) hostPort else hostPort.substring(0, colon)
        return host.trim().lowercase()
    }
}
