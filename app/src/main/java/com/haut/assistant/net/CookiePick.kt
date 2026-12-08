package com.haut.assistant.net

/**
 * 一条 Cookie 的四元组（domain / path / name / value），外加过期时刻。
 *
 * [path] 一律是归一过的写法（以斜杠开头；认不出来时是 `/`），见 [CookiePick.pickEntry]。
 * [domain] 只在有 `Domain=` 属性可读时才有值，否则是空串 —— 光看一条 Set-Cookie 头是不知道
 * 「它是哪个域下发的」，要放进 [CookiePick.sortForRequest] 的条目请由调用方自己补上域；
 * 而空串的 domain 在 [CookiePick.domainMatches] 里谁都不匹配，这是故意的：不知道属于哪个域，
 * 就宁可一条都不发，也不能把别人的会话发到另一个域上去。
 * [expiresAt] 是毫秒时间戳，`0L` 表示「没解析出来」（会话 Cookie）。本文件里的函数
 * **一律不看这个字段**：同一个输入必须算出同一个结果，过不过期交给调用方按当下的时间判。
 */
data class Entry(
    val domain: String,
    val path: String,
    val name: String,
    val value: String,
    val expiresAt: Long = 0L,
)

/**
 * 从 Set-Cookie 头里挑出「这一次请求该用的那一条 Cookie」，以及 domain / path 的匹配规则。
 *
 * ## 为什么值得单独一个纯函数文件
 * 正方教务的登录跨两个域、两套路径：
 *   · `sso.haut.edu.cn` 上的 CAS，`Path=/sso`
 *   · `jwglxt.haut.edu.cn` 上的教务，`Path=/jwglxt`
 * 两边**都叫 `JSESSIONID`**。挑错那一份的表现不是报错，而是「登录转了两圈又跳回登录页」：
 * 带着 CAS 的 JSESSIONID 去请求教务接口，教务只当你没登录，302 回登录页，
 * 于是整条登录流程看起来「成功过，但没进去」。所以「挑哪一条」必须是可以单测钉死的纯函数，
 * 而不是散在 CookieJar 里的一段 if。
 *
 * 本文件**不 import 任何 Android 或 okhttp 的东西**：只吃字符串、只吐字符串，
 * 因此能在纯 JVM 单测里跑 —— 河工大这两套域名与路径不用真连教务就能验。
 */
object CookiePick {

    private const val ATTR_PATH = "path"
    private const val ATTR_DOMAIN = "domain"

    /**
     * 请求的主机名是否落在 Cookie 的 domain 里。
     *
     * 判定只有两条：把 [cookieDomain] 的前导点去掉之后，请求 [host] **完全等于**它，
     * 或者**以「点 + 它」结尾**（大小写不敏感）。
     *
     * 为什么这么判（两处最容易写错的地方）：
     *  · 前导点只是「本域及其子域」的一种写法。去掉点之后 `haut.edu.cn` 对 `.haut.edu.cn`
     *    仍然算命中 —— 学校下发的域 Cookie 两种写法混着来，死认前导点会把「主域自己
     *    下发的 Cookie」判成不匹配，会话就丢了。
     *  · **绝不能写成 host 以 domain 结尾就算命中**：那样 `evil-haut.edu.cn` 会命中
     *    `haut.edu.cn`，等于把别人的域名当成自己的子域，钓鱼站就能读到你的教务会话。
     *    必须带上那个点才算，`evil-haut.edu.cn` 才落在外面（它 `haut` 前面是减号不是点）。
     *
     * 传进来的 [host] 必须是纯主机名（没有端口、没有协议）：`ZfHttp` 取的是 `HttpUrl.host`，
     * 本来就不带端口。这里不替调用方剥端口，免得把 IPv6 的方括号形式剥坏。
     * 空的 host 或空的 domain 一律回 false：空 domain 谁都不匹配，否则它就成了万能通配符。
     */
    fun domainMatches(host: String, cookieDomain: String): Boolean {
        val h = host.trim().lowercase()
        val d = cookieDomain.trim().lowercase().removePrefix(".")
        if (h.isEmpty() || d.isEmpty()) return false
        if (h == d) return true
        return h.endsWith(".$d")
    }

    /**
     * 请求的 path 是否落在 Cookie 的 path 里：**请求 path 以 Cookie path 开头就算命中**。
     *
     * [requestPath] 为空按 `/` 算，[cookiePath] 为空也按 `/` 算（规格如此，也是 RFC 6265
     * 默认路径的保守化写法：真的按响应 URL 去推默认路径，就得知道那条 Set-Cookie 是哪次
     * 请求回的，而这个函数只拿到头的文字）。取 `/` 而不是「什么都不匹配」还有一个好处：
     * 它最宽但只在同域内生效 —— 域这一层已经把关了，多带一条会话 Cookie 不会漏到别的域去。
     *
     * 少写前导斜杠的畸形值（`Path=jwglxt`）会被补上一个斜杠：请求 path 一定以斜杠开头，
     * 不补的话这条 Cookie 永远匹配不上，等于静默丢会话。
     *
     * 这里是**纯前缀**，不是 RFC 6265 第 5.1.4 节那条更严的「前缀且后面紧跟斜杠」：
     * 按更严的写法 `/jwglxt` 不会匹配 `/jwglxt2`。规矩取纯前缀是因为正方这边
     * `/jwglxt` 与 `/jwglxt` 开头的相邻路径不会互相抢会话（抢的是 `/sso` 与 `/jwglxt`
     * 这种完全不同的分支），而纯前缀更好预测、更好测。
     */
    fun pathMatches(requestPath: String, cookiePath: String): Boolean {
        val r = normPath(requestPath)
        val c = normPath(cookiePath)
        return r.startsWith(c)
    }

    /**
     * 过滤出这一次请求该带的 Cookie，并给出**确定的顺序**：path 长的在前，同长度按 name 升序。
     *
     * 为什么 path 长的排前面 —— 同一域下同名两套 JSESSIONID 时（`Path=/sso` 与 `Path=/jwglxt`），
     * **排在前面的就是最长匹配的那一套**，调用方取第一条即可，[headerFor] 也是靠这个顺序
     * 把最该用的那条放在最前面。
     * 同长度按 name 升序是为了结果稳定：入参顺序不该影响输出，否则同一份 Cookie 换个存法
     * 就会换一条 JSESSIONID 出来，问题还只在真机上偶发。
     *
     * [Entry.expiresAt] 不参与过滤（见 [Entry] 的说明）。
     */
    fun sortForRequest(entries: List<Entry>, host: String, path: String): List<Entry> =
        entries
            .filter { domainMatches(host, it.domain) && pathMatches(path, it.path) }
            .sortedWith(compareByDescending<Entry> { normPath(it.path).length }.thenBy { it.name })

    /**
     * 拼出请求要带的 `Cookie` 头内容：`name=value; name2=value2`；一条都挑不出来时回 null。
     *
     * 为什么回 null 而不是空串：空串会被拼成 `Cookie: ` 发出去，白白发一次注定 302 回登录页的
     * 请求；回 null 调用方一眼就知道「这次没有可用 Cookie」，该去重新登录而不是硬发。
     */
    fun headerFor(entries: List<Entry>, host: String, path: String): String? {
        val picked = sortForRequest(entries, host, path)
        if (picked.isEmpty()) return null
        return picked.joinToString("; ") { "${it.name}=${it.value}" }
    }

    /**
     * 只要值：从一组 Set-Cookie 头里挑出名为 [name] 的那一条，回它的 value；一条都没有时回 null。
     *
     * ## 为什么必须收 [pathHint]
     * `JSESSIONID` 在 `Path=/sso`（CAS）与 `Path=/jwglxt`（教务）**各有一份**。业务请求要的是
     * 教务那份；取错那一份的表现就是「登录转了两圈又跳回登录页」。所以发业务请求时一定要把
     * `/jwglxt` 作为 [pathHint] 传进来，由这里按 path 把它挑出来，而不是「数组里最后一条」这种
     * 靠运气取法。
     *
     * 挑选规则见 [pickEntry]（本函数与它永远一致：就是同一次挑选少要几个字段）。
     * **绝不编一个空串值**：挑不到就回 null —— 一个空的 JSESSIONID 交给调用方，只会让它带着空
     * Cookie 去发请求然后被踢回登录页，还不如直接说「没取到，请重新登录」。
     */
    fun pick(setCookies: List<String>, name: String, pathHint: String? = null): String? =
        pickEntry(setCookies, name, pathHint)?.value

    /**
     * 同 [pick]，但回整条 [Entry]（path 认不出来时是 `/`）。
     *
     * 挑选规则（顺序固定，每一步都有理由）：
     *  1. 先按名字收集候选。Cookie **名区分大小写**（RFC 6265 如此，`JSESSIONID` 与
     *     `jsessionid` 是两条不同的 Cookie）；属性名（Path / Domain）才是不区分大小写的。
     *  2. 给了 [pathHint] 时：先找 path **完全等于**它的，取**最后**一条 —— 同一个路径上
     *     服务端重新下发过就以后发的为准，这也是浏览器覆盖同 (域, 路径, 名) Cookie 的规矩。
     *  3. 没有完全相等的，再找 path **以它开头**的，同样取最后一条（`/jwglxt` 的 hint 命中
     *     `Path=/jwglxt/xtgl`，正方把会话放在更深的子路径上时就是这种）。
     *  4. 都不匹配就退回「path 最长的那一条」，而不是回 null：hint 是调用方按业务写的
     *     （比如 `/login`），实际路径换了样子时，「最长的那条」通常仍是最贴近这次请求的那条；
     *     真的一条候选都没有时才回 null。
     *  5. 没给 [pathHint] 就只按「path 最长」取一条（长度一样时取先出现的，见 [longestPath]）。
     */
    fun pickEntry(setCookies: List<String>, name: String, pathHint: String? = null): Entry? {
        if (name.isEmpty()) return null
        val candidates = ArrayList<Entry>(2)
        for (raw in setCookies) {
            val e = parseOne(raw) ?: continue
            if (e.name == name) candidates.add(e)
        }
        if (candidates.isEmpty()) return null
        if (pathHint == null) return longestPath(candidates)
        val hint = normPath(pathHint)
        val exact = candidates.filter { it.path == hint }
        if (exact.isNotEmpty()) return exact.last()
        val prefix = candidates.filter { it.path.startsWith(hint) }
        if (prefix.isNotEmpty()) return prefix.last()
        return longestPath(candidates)
    }

    /**
     * 把 Path 归一成「一定以斜杠开头」的写法；空串（Set-Cookie 里根本没写 Path 属性）算 `/`。
     *
     * 补前导斜杠的理由见 [pathMatches]；空串算 `/` 的理由同上：请求 path 一定以斜杠开头，
     * 若保留空串，这条 Cookie 就会因为「空前缀其实什么都匹配」而匹配一切，
     * 那还不如显式写成 `/`，让人一眼看出它的范围是「本域全部路径」。
     */
    private fun normPath(raw: String): String {
        val p = raw.trim()
        if (p.isEmpty()) return "/"
        return if (p.startsWith("/")) p else "/$p"
    }

    /**
     * 路径最长的那一条；长度一样时取**先出现**的那一条。
     *
     * 为什么同长取先出现的：没有别的信息可用时，至少要让结果只由输入顺序决定 ——
     * 同一个输入跑两遍必须一模一样，否则偶发的「有时取到这条有时取到那条」根本没法查。
     */
    private fun longestPath(list: List<Entry>): Entry? = list.maxByOrNull { it.path.length }

    /**
     * 解析一条 Set-Cookie 头；认不出（没有等号、名字为空、值为空）就回 null，不猜。
     *
     * 几处刻意的取法：
     *  · 值按**第一个等号**切开：`JSESSIONID=YWJjZA==` 的值就是 `YWJjZA==`。
     *    按最后一个等号切会把值切掉一半，而正方的会话值真的出现过带等号（base64 补位）的形态。
     *  · 属性名大小写不敏感：`Path` / `path` / `PATH` 都认（真实响应里三种都见过），
     *    属性的值两边空格一律去掉（`Path = /jwglxt` 也要认）。
     *  · 同一个属性出现多次时**后出现的覆盖先出现的**：按头从左到右顺序处理，
     *    后写的那个才是服务端最后的意思。
     *  · **值是空串的整条丢掉**：`JSESSIONID=; Path=/jwglxt; Max-Age=0` 是服务端在下发
     *    「删掉这条 Cookie」，不是「JSESSIONID 的值是空」。把它当有效值取出来，
     *    调用方就会拿着空 JSESSIONID 去请求然后被踢回登录页。
     *  · `Expires` 与 `Max-Age` 不解析（[Entry.expiresAt] 留 0）：Expires 的日期格式五花八门
     *    还带时区，而这个函数的唯一任务是回答「该用哪一份 JSESSIONID」，算不算过期与这个答案
     *    无关 —— 真按当下时间算过期，同一个输入就会因为「现在几点」给出两种结果，测不住。
     */
    private fun parseOne(raw: String): Entry? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val segments = text.split(';')
        val head = segments[0]
        val eq = head.indexOf('=')
        if (eq <= 0) return null
        val name = head.substring(0, eq).trim()
        val value = head.substring(eq + 1).trim()
        if (name.isEmpty() || value.isEmpty()) return null
        var path = ""
        var domain = ""
        for (i in 1 until segments.size) {
            val seg = segments[i]
            val p = seg.indexOf('=')
            if (p <= 0) continue
            val key = seg.substring(0, p).trim()
            val v = seg.substring(p + 1).trim()
            if (key.equals(ATTR_PATH, ignoreCase = true)) path = v
            else if (key.equals(ATTR_DOMAIN, ignoreCase = true)) domain = v
        }
        return Entry(domain = domain, path = normPath(path), name = name, value = value)
    }
}
