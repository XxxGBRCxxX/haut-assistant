package com.haut.assistant.net

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * 每个账号一份的内存 CookieJar，**按 (domain, path, name) 三元组存**。
 *
 * ## 为什么不能用简单的 Map<String, String>
 * 正方教务的登录要跨两个域（实测 2026-10-13/14）：
 *   · `mapp.haut.edu.cn` 上的统一身份认证，路径是 `/cas`（登录入口是教务的 `/sso/jhlogin` 跳过去的）
 *   · `jwglxt.haut.edu.cn` 上的教务，路径是 `/jwglxt`
 * 两个域都会下发**同名**的 `JSESSIONID`。如果按名字存，第二步拿到的
 * 教务 JSESSIONID 会把第一步的 CAS JSESSIONID 顶掉，于是回到 CAS 再请求
 * 任何接口都变成未登录 —— 表现为「登录转了两圈又跳回登录页」。
 * 所以这里必须按 path 分开存，并且发请求时**只带上路径匹配的那些**。
 *
 * 另外：业务请求必须使用 `/jwglxt` 路径下的 JSESSIONID（见需求文档第 1、8 节），
 * [jwglxtCookieHeader] 就是给业务请求用的取法。
 */
class AccountCookieJar : CookieJar {

    private val lock = Any()
    private val store = LinkedHashMap<String, Cookie>()

    private fun key(c: Cookie): String = "${c.domain}|${c.path}|${c.name}"

    /**
     * **会话自动刷新**（需求文档第 4 节）在这里自动发生：
     * 每次响应回来 `OkHttp` 都会调 [saveFromResponse]，同一个 (domain, path, name) 直接覆盖，
     * 所以教务中途换了 JSESSIONID 时下一次请求自然带上新的，不需要另一套「比对 state.jsid」的逻辑。
     * 换句话说：**同一个 key 覆盖是刻意的**，别改成「已存在就跳过」。
     */
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(lock) {
            for (c in cookies) {
                // 会话 Cookie（没有 expires）在 OkHttp 里 expiresAt 是 Long.MAX_VALUE，
                // 它不会自己过期，所以这里不做过期清理，靠账号删除时整体丢弃。
                store[key(c)] = c
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        synchronized(lock) {
            // **不要在这里用 `c.matches(url)` 预筛**（2026-10-14 真账号登录失败追出来的）：
            // 它按 RFC 6265 判 path —— 「cookie path 是请求 path 的前缀，且紧跟其后那个字符是 `/`」。
            // 而正方的跳转链会把会话号写进路径重写：`/sso/jhlogin;jsessionid=471BD505…`，
            // 服务端在那一跳下发的 Cookie 是 `Path=/sso/jhlogin`，紧跟其后的是 `;` 不是 `/`，
            // 于是 `matches` 回 false、这条会话 Cookie 被丢掉 —— 服务端每跳都当成新会话，
            // 拿到 ticket 之后照样把用户弹回统一身份认证页（症状：密码是对的，登录就是不成）。
            // 该带哪几条、按什么顺序，**只留一份实现**：`net/CookiePick.kt`（29 条单测钉着），
            // 判据是「domain 命中 + path 纯前缀」，顺序是 path 长的在前、同长度按 name 升序 ——
            // 同名 Cookie 在 `/sso` 与 `/jwglxt` 各一份时，最前面的就是最长匹配那条，
            // 而有些服务端只认 Cookie 头里的第一个同名项。
            val now = System.currentTimeMillis()
            val alive = store.values.filter { c -> c.expiresAt > now && (!c.secure || url.isHttps) }
            val byKey = alive.associateBy { key(it) }
            return CookiePick.sortForRequest(alive.map { it.toEntry() }, url.host, url.encodedPath)
                .mapNotNull { e -> byKey["${e.domain}|${e.path}|${e.name}"] }
        }
    }

    private fun Cookie.toEntry(): Entry =
        Entry(domain = domain, path = path, name = name, value = value, expiresAt = expiresAt)

    /** 该域下所有 Cookie 名的快照，用于「开发者诊断」页面确认登录到底成没成 */
    fun names(): List<String> = synchronized(lock) { store.values.map { "${it.domain}${it.path} ${it.name}" } }

    fun isEmpty(): Boolean = synchronized(lock) { store.isEmpty() }

    fun clear() = synchronized(lock) { store.clear() }

    /** 只要某个域下的（用于登录后确认 CASTGC 拿到了） */
    fun has(domain: String, name: String): Boolean = synchronized(lock) {
        store.values.any { it.domain.contains(domain, ignoreCase = true) && it.name == name }
    }

    /**
     * 业务请求要带的 Cookie 头：**域名命中教务域、路径命中业务路径**的那些，最长的 path 排最前。
     *
     * 与旧版的区别（是有意改的）：旧版只留 `path` 以 `/jwglxt` 开头的那几条，
     * 于是**把 `route` 丢了** —— 正方下发 `route` 时写的是 `Path=/`，
     * 而负载均衡正是靠这个粘住会话（见 `ZfHttp.businessUrl`）。
     * 现在按「domain 命中 + path 是请求路径的前缀」取，`Path=/jwglxt` 的 JSESSIONID 仍然排在
     * `Path=/` 前面（最长匹配优先），`route` 跟在后面一起发出去。
     *
     * 取不到回 null（调用方应据此判断「需要重新登录」，而不是硬着头皮发请求）。
     * 注意：**这里只说明「能拼出哪个头」，不能用它判断登录成没成** —— 只有 `route` 也会拼出非空。
     * 判「登录到底成没成」用 [hasJwglxtSession]。
     */
    /**
     * 把罐里**所有域**的 Cookie 拼成一段（2026-12-01）。
     *
     * 用途：App 里直接 POST CAS 用户名密码不被认（只回 JSESSIONID），但**教务登录是成功的**，
     * 那次登录在罐里留下了 CAS 的 CASTGC。把这段 Cookie 交给 AiLogin.loginByCookies，
     * 就能凭同一个 TGC 去要 chat 的票 —— 与电脑探针跑通的那一步完全一样，且**不需要用户再粘贴凭证**。
     */
    fun allCookieHeader(): String = synchronized(lock) {
        store.values.joinToString("; ") { it.name + "=" + it.value }
    }

    fun jwglxtCookieHeader(): String? = synchronized(lock) {
        CookiePick.headerFor(store.values.map { it.toEntry() }, JWGLXT_HOST, BUSINESS_PATH)
    }

    /**
     * 教务域下到底有没有 `/jwglxt` 那一支的 JSESSIONID（登录成功了才有）。
     *
     * 判据按需求文档第 3、4 节：域名命中 `jwglxt.haut.edu.cn` + path 命中 `/jwglxt` + 名字是
     * `JSESSIONID` + 值非空。**不能只看「jar 里有没有东西」**：正方在登录页上就已经发了
     * `Path=/jwglxt` 的 JSESSIONID，所以还得拿到会话之后再看一次（`LoginApi` 的
     * `verifyBusinessSession` 就是干这个的）。
     */
    fun hasJwglxtSession(): Boolean = synchronized(lock) {
        store.values.any { c ->
            c.name == "JSESSIONID" &&
                CookiePick.domainMatches(JWGLXT_HOST, c.domain) &&
                CookiePick.pathMatches(BUSINESS_PATH, c.path) &&
                c.value.isNotBlank()
        }
    }

    /** 把当前所有 Cookie 序列化成可落盘的字符串（多账号切换时恢复现场用） */
    fun dump(): String = synchronized(lock) {
        store.values.joinToString("\n") { "${it.domain}\t${it.path}\t${it.name}\t${it.value}\t${it.expiresAt}" }
    }

    /** 从 [dump] 的字符串恢复。认不出的行**直接丢**，不猜。 */
    fun restore(text: String, hostOnly: Boolean = false) {
        if (text.isBlank()) return
        synchronized(lock) {
            for (line in text.split('\n')) {
                val p = line.split('\t')
                if (p.size < 5) continue
                val expires = p[4].toLongOrNull() ?: continue
                val builder = Cookie.Builder()
                    .path(p[1])
                    .name(p[2])
                    .value(p[3])
                if (hostOnly) builder.hostOnlyDomain(p[0].removePrefix(".")) else builder.domain(p[0].removePrefix("."))
                builder.expiresAt(if (expires <= 0L) Long.MAX_VALUE else expires)
                runCatching { store[key(builder.build())] = builder.build() }
            }
        }
    }

    companion object {
        /**
         * 教务域（不带 scheme）。判断「业务请求该带哪些 Cookie」时用它当 host。
         *
         * 与 `SessionStore` 里的 base 不同：那里存的是用户可改的完整 base（含协议与端口），
         * 这里只用于 **Cookie 的域匹配**，所以只需要主机名。
         */
        const val JWGLXT_HOST = "jwglxt.haut.edu.cn"

        /**
         * 用来判断「Cookie 的 path 命不命中业务路径」的代表路径。
         *
         * 取登录后的首页而不是 `/jwglxt/`：正方下发教务会话时 path 写的是 `/jwglxt`，
         * 而业务请求全在 `/jwglxt/xtgl/...` 下面，用首页最能代表真实请求。
         */
        const val BUSINESS_PATH = "/jwglxt/xtgl/index_initMenu.html"
    }
}
