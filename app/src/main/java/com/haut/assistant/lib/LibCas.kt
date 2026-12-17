package com.haut.assistant.lib

import com.haut.assistant.net.NetResult
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.Base64

/**
 * 图书馆书目系统（libspace）的登录：走**统一身份认证**（与教务同一套 CAS）。
 *
 * ## 证据链
 * - `GET https://libspace.haut.edu.cn/meta-local/opac/cas/rosetta` → `302` 到
 *   `https://mapp.haut.edu.cn/cas/login?service=https%3A%2F%2Flibspace.haut.edu.cn%3A443%2Fmeta-local%2Fopac%2Fcas%2Frosetta`。
 * - 认证页那张表单与教务那套是**同一张**（正方 CAS：`username` / `password` / `lt`（隐藏）/
 *   `execution`（移动端页面上没有这个 input，服务端要，缺省补 `e1s1`）/ `_eventId`），
 *   密码编码是 `{gilight}_` + Base64(明文)。
 *
 * ## 为什么不直接调 `net/LoginApi.kt` 里那套
 * 那套是**绑在教务会话上的实例方法**（`LoginApi(session)` 内部拿 `SessionStore.Session` 造自己的
 * `ZfHttp`），复用它会让图书馆的 Cookie 落进教务的 CookieJar —— 正是 `_work/lib/notes_net.md`
 * 里那条「第二个域会把教务会话顶掉」的坑。所以这里只把**字段名与编码方式**照抄一遍，
 * 解析用 jsoup 重写（可单测、不依赖教务会话）。
 *
 * ## ⚠️ 还没在真账号上验过的一条
 * 「图书馆的 CAS 也用 `{gilight}_` 这个盐」是**照着教务实证推的**：万一第一次用真号登录时
 * 回「用户名或密码不正确」，先怀疑盐，再怀疑密码。
 */
object LibCas {

    sealed class Outcome {
        /** 登录成功，[finalUrl] 是最后落回的那个地址 */
        data class Ok(val finalUrl: String) : Outcome()

        /** 认证页这次要验证码（多次输错密码后学校会开）；[imageUrl] 是验证码图地址 */
        data class NeedCaptcha(val imageUrl: String) : Outcome()

        /** 账号或密码不对（也可能是密码编码方式变了，见类注释里那条警告） */
        data class BadCredential(val message: String) : Outcome()

        /** 连不上、页面结构变了 */
        data class Error(val message: String) : Outcome()
    }

    /** 认证页上那张表单的要点 */
    data class Fields(
        val action: String,
        val execution: String,
        val eventId: String,
        val lt: String,
        val service: String
    )

    /**
     * 把教务那套 CAS Cookie（`mapp.haut.edu.cn` 上的 CASTGC / CASPRIVACY / JSESSIONID）
     * 装进图书馆的 CookieJar，再打一次 rosetta，看能不能免密进去。
     *
     * ⚠️ **实测（2026-10-15）：这条路在这台服务器上过不去**。教务那份 CAS 凭据交给图书馆之后，
     * 链路又回到 `mapp.haut.edu.cn/cas/login`，**图书馆一条会话 Cookie 都没发**
     * （罐里只有搬进来的 mapp 那几条），此时 `item_copies` 依旧 HTTP 401。
     * 所以判成功的条件是两条都成立（[landed]）：终点在图书馆域 **并且**图书馆给了自己的会话 Cookie。
     * 从前只看 `page.url.contains("libspace.haut.edu.cn")` —— 而 CAS 登录页的地址恰好是
     * `…/cas/login?service=https%3A%2F%2Flibspace.haut.edu.cn…`，**查询参数里就写着图书馆域名**，
     * 于是「没登上」被说成了「登上了」。
     *
     * @param casCookieLines 教务会话 `AccountCookieJar.dump()` 拆出来的行
     *   （`域\t路径\t名\t值[\t过期]`），这里只挑 `mapp.haut.edu.cn` 那些；**只读不写**。
     */
    fun adoptCasCookies(http: LibHttp, casCookieLines: List<String>, entry: String): Outcome {
        val casOnly = casCookieLines.filter { it.startsWith(CAS_HOST) }
        if (casOnly.isEmpty()) return Outcome.Error("教务那边没有统一身份认证的凭据")
        http.restore(casOnly)
        return when (val r = http.getPage(entry)) {
            is NetResult.Ok -> landed(http, r.data, "教务的登录状态还能用")
            is NetResult.NeedLogin -> Outcome.Error(r.hint)
            is NetResult.Rejected -> Outcome.Error(r.message)
            is NetResult.Failed -> Outcome.Error(r.message)
        }
    }

    /**
     * 用学号 + 统一认证密码登录图书馆。
     *
     * 全程走图书馆自己的 [LibHttp]（Cookie 落在图书馆那一套里），**不碰教务会话**。
     */
    fun login(
        http: LibHttp,
        entry: String,
        studentNo: String,
        password: String,
        /**
         * 终点判定：默认按图书馆那套（[landed]）。别的系统借用同一张 CAS 表单时
         * 传自己的（学工系统见 [com.haut.assistant.campus.XgxtCas]）——
         * 2026-12-14 之前这里写死图书馆域名，学工的登录明明过了 CAS 也会被判失败。
         */
        accept: ((LibHttp, LibHttp.Page, String) -> Outcome)? = null
    ): Outcome {
        val no = studentNo.trim()
        if (no.isEmpty() || password.isEmpty()) return Outcome.BadCredential("学号和密码都要填")

        val page = when (val r = http.getPage(entry)) {
            is NetResult.Ok -> r.data
            is NetResult.NeedLogin -> return Outcome.Error(r.hint)
            is NetResult.Rejected -> return Outcome.Error(r.message)
            is NetResult.Failed -> return Outcome.Error(r.message)
        }

        // 没停在认证页 ⇒ 学校直接放行了（会话还在），这一趟就算登上了
        val fields = casFields(page.body, page.url)
            ?: return if (looksLikeCasPage(page.body)) {
                Outcome.Error("打开了统一身份认证页，但页面上找不到登录表单，学校可能换过页面了")
            } else {
                landed(http, page, "不用登录就有权限")
            }

        // 要验证码就如实说 —— 绝不猜、也绝不说成「密码不对」
        if (captchaRequired(page.body)) {
            return Outcome.NeedCaptcha(captchaImageUrl(page.body, page.url))
        }

        val form = LinkedHashMap<String, String>()
        form["username"] = no
        form["password"] = encodePassword(password)
        if (fields.lt.isNotBlank()) form["lt"] = fields.lt
        form["execution"] = fields.execution.ifBlank { CAS_DEFAULT_EXECUTION }
        form["_eventId"] = fields.eventId.ifBlank { "submit" }

        // fields.action 已经由 casFields 还原成绝对地址；页面没写 action 才退回当前页地址
        val action = fields.action.ifBlank { page.url }
        val after = when (val r = http.postFormPage(action, form)) {
            is NetResult.Ok -> r.data
            is NetResult.NeedLogin -> return Outcome.Error(r.hint)
            is NetResult.Rejected -> return Outcome.Error(r.message)
            is NetResult.Failed -> return Outcome.Error(r.message)
        }

        // 又回到认证页 ⇒ 这一趟没登上：有错误文案就照抄，没有就如实说
        if (looksLikeCasPage(after.body)) {
            val why = errorText(after.body)
            return Outcome.BadCredential(why ?: "统一认证说这次没登上（账号或密码不对）")
        }
        return accept?.invoke(http, after, "统一认证通过了") ?: landed(http, after, "统一认证通过了")
    }

    // ------------------------------------------------------------ 校外走 WebVPN 的登录
    //
    // 2026-10-15 实测（记录见 `_work/lib/WEBVPN_NOTES.md`）：
    //   · WebVPN 自己没有「本地账号」登录（`getLoginParam` 回 `isLocalUser=false`、
    //     `auth.chain=[cas,sys]`），所以要登**同一套统一身份认证**，只是 `service` 指向
    //     `…/rump_frontend/loginFromCas/`；
    //   · 那张 CAS 表单与我们登图书馆用的是**同一张**（`username` / `password` / `lt` /
    //     `execution` / `_eventId`，密码编码同样是 `{gilight}_` + Base64），所以这里只把
    //     **入口地址**与**判成功的判据**换掉，表单那一段照旧；
    //   · 实测页面上**没有验证码也没有滑块**，一次 POST 就拿到了 302 + `ticket=ST-…`，
    //     跟一跳落了 `my_client_ticket`（JWT，Domain=`haut.edu.cn`，Max-Age=3540 ≈ 59 分钟）。
    //
    // ## 什么时候会再登一次
    // **只由调用方（界面上的按钮 / 设置页）触发**，本函数**自己绝不重试**：
    // 一次调用只提交一次密码，CAS 说不对就停手（撞多了会锁号，这是本工程的老规矩）。
    // 票据过期（约 59 分钟）之后由界面提示再登一次，不在后台偷偷重登。

    /**
     * 用学号 + 统一认证密码登录**学校 WebVPN**（校外走代理那一套的入场券）。
     *
     * ⚠️ 必须配合 [LibHttp.inWebVpnJar] 用：票据要落进 WebVPN 那个罐，
     * 落在直连那个罐里的话代理请求反而带不上它。
     *
     * 成功判据是**拿到 `my_client_ticket` 这张票据**（认名字，不认「罐里有没有
     * `haut.edu.cn` 的东西」—— CAS 那几步会往同一个罐里放 `CASTGC` / `CASPRIVACY`，
     * 粗判据会把「只过了 CAS」说成「WebVPN 登上了」）。
     *
     * 失败一律回 [Outcome]，**不抛异常、不重试**；要验证码就如实回 [Outcome.NeedCaptcha]，
     * 由界面引导用户去浏览器里登一次。
     */
    fun loginWebVpn(http: LibHttp, studentNo: String, password: String): Outcome {
        val no = studentNo.trim()
        if (no.isEmpty() || password.isEmpty()) return Outcome.BadCredential("学号和密码都要填")

        val page = when (val r = http.getPage(WebVpn.CAS_ENTRY)) {
            is NetResult.Ok -> r.data
            is NetResult.NeedLogin -> return Outcome.Error(r.hint)
            is NetResult.Rejected -> return Outcome.Error(r.message)
            is NetResult.Failed -> return Outcome.Error(r.message)
        }

        // 没停在认证页：可能会话还在（学校直接放行），那就看票据在不在
        val fields = casFields(page.body, page.url)
            ?: return if (looksLikeCasPage(page.body)) {
                Outcome.Error("打开了统一身份认证页，但页面上找不到登录表单，学校可能换过页面了")
            } else {
                webVpnLanded(http, page)
            }

        if (captchaRequired(page.body)) {
            return Outcome.NeedCaptcha(captchaImageUrl(page.body, page.url))
        }

        val form = LinkedHashMap<String, String>()
        form["username"] = no
        form["password"] = encodePassword(password)
        if (fields.lt.isNotBlank()) form["lt"] = fields.lt
        form["execution"] = fields.execution.ifBlank { CAS_DEFAULT_EXECUTION }
        form["_eventId"] = fields.eventId.ifBlank { "submit" }

        val action = fields.action.ifBlank { page.url }
        val after = when (val r = http.postFormPage(action, form)) {
            is NetResult.Ok -> r.data
            is NetResult.NeedLogin -> return Outcome.Error(r.hint)
            is NetResult.Rejected -> return Outcome.Error(r.message)
            is NetResult.Failed -> return Outcome.Error(r.message)
        }

        // 又回到认证页 ⇒ 这一趟没登上：有错误文案就照抄，没有就如实说。**不重试。**
        if (looksLikeCasPage(after.body)) {
            val why = errorText(after.body)
            return Outcome.BadCredential(why ?: "统一认证说这次没登上（账号或密码不对）")
        }
        return webVpnLanded(http, after)
    }

    /**
     * 终点算不算「WebVPN 登上了」：只看**有没有那张票据**。
     *
     * 与 [landed] 那个图书馆的判断不同（那边还要终点在图书馆域）：WebVPN 登录链的终点是
     * `webvpn.haut.edu.cn` 自己，而票据的域是 `haut.edu.cn`，所以**认名字最准**。
     */
    private fun webVpnLanded(http: LibHttp, page: LibHttp.Page): Outcome =
        if (http.hasWebVpnTicket()) {
            Outcome.Ok(page.url)
        } else {
            Outcome.Error("统一认证过了，但 WebVPN 没给会话票据，这条路这次没进去")
        }

    // ------------------------------------------------------------ 解析（都能单测）

    /**
     * 认证页上那张表单：**必须是一张统一身份认证的表单**才算（老版页面没有 execution，不能拿它当判据）。
     *
     * 光看「有没有密码框」不够：教务自己那张登录页也有密码框（字段叫 `yhm` / `mm`），
     * 认了它就会把统一认证口令提交到 jwglxt 上去。所以表单本身得长得像认证页那张
     * （`id="fm1"` / action 里有 `/cas/` / 有 `username` 输入框，见 [isCasForm]）。
     *
     * [Fields.action] 已还原成**带 host 的绝对地址**：页面上写的是相对地址，
     * 不还原就会把账密提交到当前 host 上而不是认证主机。
     *
     * ⚠️ 这里的口径比 [looksLikeCasPage] **紧**（那个只要见到密码框就算），
     * 有意如此：判页宁可多认（多认只会说「找不到登录表单」），
     * 认表单必须够严（认错就会把口令交出去）。
     */
    fun casFields(html: String, pageUrl: String): Fields? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html, pageUrl)
        // 找那**一张**认证表单，而不是「第一张 form」：教务自带那张密码框叫 `mm`、提交到
        // `/jwglxt/xtgl/login_slogin.html`，按「有密码框」把它认下来就会把口令交到教务自带登录页上
        val form = doc.select("form").firstOrNull { isCasForm(it) } ?: return null
        val hasPassword = form.selectFirst("input[type=password]") != null ||
            form.selectFirst("input[name=password]") != null
        if (!hasPassword) return null
        fun hidden(name: String): String =
            form.selectFirst("input[name=" + name + "]")?.attr("value").orEmpty()
        val raw = form.attr("action").trim()
        return Fields(
            // 页面没写 action 就回空串（调用方用当前页地址兜底），不许凭空编一个地址
            action = if (raw.isBlank()) "" else resolve(pageUrl, raw),
            execution = hidden("execution"),
            eventId = hidden("_eventId"),
            lt = hidden("lt"),
            service = hidden("service")
        )
    }

    /**
     * 这张表单是不是统一身份认证那张。
     *
     * 与 `net/LoginApi.kt` 的 `parseLoginFields` 同一口径（那边是照着 2026-10-13 抓下来的
     * 真页面写的）：`id="fm1"`、action 里有 `/cas/`、或者有 `username` 输入框，命中一个就算。
     */
    private fun isCasForm(form: Element): Boolean {
        if (form.id() == "fm1") return true
        // action 是相对地址时只有 absUrl 才还原得出 `/cas/`，所以两种写法都试
        val action = form.attr("action") + " " + form.absUrl("action")
        if (action.contains("/cas/", ignoreCase = true)) return true
        return form.selectFirst("input[name=username]") != null ||
            form.selectFirst("input#username") != null
    }

    /**
     * 这一页看起来像不像统一身份认证页（没停在这儿就说明放行了）。
     *
     * 口径**故意比 [casFields] 松**：认页只影响一句提示（多认顶多说「找不到登录表单」），
     * 少认却会把「还停在认证页」说成「不用登录就有权限」—— 那是谎话。
     * 所以密码框、CAS 专有的 `execution` 隐藏域、学校自己那六个字，命中一个就算。
     */
    fun looksLikeCasPage(html: String): Boolean {
        if (html.isBlank()) return false
        val doc = Jsoup.parse(html)
        if (doc.selectFirst("input[name=execution]") != null) return true
        if (doc.selectFirst("input[type=password]") != null) return true
        return html.contains("统一身份认证") || html.contains("统一认证平台")
    }

    /** 认证页要不要验证码（多次输错密码后学校会开） */
    fun captchaRequired(html: String): Boolean {
        if (html.isBlank()) return false
        val doc = Jsoup.parse(html)
        if (doc.selectFirst("img[id=captchaImg]") != null) return true
        if (doc.selectFirst("input[name=captcha]") != null) return true
        if (doc.selectFirst("input[name=validateCode]") != null) return true
        return html.contains("验证码")
    }

    /** 认证页上的验证码图地址（认不出回空串，界面照实说「这次要验证码」） */
    fun captchaImageUrl(html: String, pageUrl: String): String {
        if (html.isBlank()) return ""
        // 连当前页地址都没拿到：回空串，不许拼出 `/cas/captcha.jpg` 这种没 host 的地址
        // （那种地址贴到 ImageView 上只会加载失败，还会让人以为「学校不给图」）
        if (pageUrl.isBlank()) return ""
        val doc = Jsoup.parse(html, pageUrl)
        val el = doc.selectFirst("img[id=captchaImg]")
            ?: doc.selectFirst("img[name=captchaImg]")
            ?: return ""
        val src = el.attr("src").trim()
        return if (src.isBlank()) "" else resolve(pageUrl, src)
    }

    /**
     * 认证页上那句错误文案（照抄学校的话，**不自己编**）。
     *
     * 认不出回 null —— 调用方用自己那句「统一认证说这次没登上」兜底。
     */
    fun errorText(html: String): String? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)
        val node = doc.selectFirst("div#msg") ?: doc.selectFirst("span#msg") ?: doc.selectFirst("div.errors")
        val t = node?.text()?.trim().orEmpty()
        if (t.isNotBlank() && t.length <= 60) return t
        for (key in KNOWN_ERRORS) {
            if (html.contains(key)) return key
        }
        return null
    }

    /**
     * CAS 那套的密码编码：`{gilight}_` + Base64(UTF-8 明文)。
     *
     * 与 `net/LoginApi.kt` 的 `encodePassword` 逐字相同（那里有实测证据：
     * 认证页自己那段 JS 就是这么拼的）。用 `java.util.Base64` 而不是
     * `android.util.Base64` —— 后者在 JVM 单测里只会回 null，于是
     * `{gilight}_null` 这种编码会一路被提交而没人发现。
     */
    fun encodePassword(plain: String): String {
        val b64 = Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
        return "{gilight}_$b64"
    }

    /**
     * 相对地址变绝对地址（认证页会用到的三种写法：`http(s)://…`、`//host/…`、`/path` 或 `path`）。
     *
     * 不引 `java.net.URI`：这两个站的地址里带编码过的 `service=` 参数，字符串拼接更保险。
     */
    fun resolve(base: String, href: String): String {
        val h = href.trim()
        if (h.startsWith("http://") || h.startsWith("https://")) return h
        val afterScheme = base.indexOf("://").let { if (it < 0) 0 else it + 3 }
        val slash = base.indexOf('/', afterScheme)
        val origin = if (slash < 0) base else base.substring(0, slash)
        if (origin.isBlank()) return h
        return when {
            // 协议相对地址（`//host:port/path`）只补协议名那一截：**端口在 href 里**，
            // 早先用 `origin.substringBefore(':')` 会把 base 的端口一起吃掉
            // （`https://host:8443` 只回 `https`），带端口的部署会拼出坏地址。
            h.startsWith("//") -> {
                val scheme = when {
                    base.startsWith("https://") -> "https"
                    base.startsWith("http://") -> "http"
                    else -> return h
                }
                "$scheme:$h"
            }
            h.startsWith("/") -> origin + h
            else -> origin + "/" + h
        }
    }

    /**
     * 终点是不是「真的登上了图书馆」。
     *
     * 两条都要成立：
     * 1. 终点地址的 **host** 是图书馆（用 [isLibHost]，不许用 `contains`：CAS 登录页的
     *    `service=` 参数里就写着图书馆的域名，拿 `contains` 判会把「又回到认证页」说成登上了）；
     * 2. 图书馆给了**自己的**会话 Cookie（`meta-opac.session` 那种，见 [LibHttp.hasHostCookies]）。
     */
    private fun landed(http: LibHttp, page: LibHttp.Page, note: String): Outcome {
        if (!isLibHost(page.url)) {
            return Outcome.Error(note + "，但最后还是停在 " + page.url.substringBefore('?'))
        }
        if (!http.hasHostCookies(LIB_HOST)) {
            return Outcome.Error(
                "过了统一认证，但图书馆没给会话 Cookie（要登录才能做的事还是做不了），" +
                    "这条路这次没能免密进去"
            )
        }
        return Outcome.Ok(page.url)
    }

    /**
     * 这个地址的 host 是不是图书馆。
     *
     * 见 [landed]：**不能**用 `url.contains(LIB_HOST)`。
     */
    fun isLibHost(url: String): Boolean {
        val h = hostOf(url)
        return h == LIB_HOST || h.endsWith(".$LIB_HOST")
    }

    /**
     * 从地址里抠出 host（`scheme://user@host:port/path?query`）。
     *
     * 不用 `java.net.URI`：图书馆这两个站的地址里带**编码过的** `service=` 参数，
     * 字符串切一刀比 URI 更保险（本类 [resolve] 也是同一个理由）。
     */
    fun hostOf(url: String): String {
        val i = url.indexOf("://")
        val rest = if (i < 0) url else url.substring(i + 3)
        val cut = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        var host = if (cut < 0) rest else rest.substring(0, cut)
        val at = host.lastIndexOf('@')
        if (at >= 0) host = host.substring(at + 1)
        val colon = host.lastIndexOf(':')
        if (colon >= 0) host = host.substring(0, colon)
        return host.trim().lowercase()
    }

    /** 教务那套 Cookie 里属于统一身份认证（mapp）的那部分 */
    const val CAS_HOST = "mapp.haut.edu.cn"

    const val LIB_HOST = "libspace.haut.edu.cn"

    /** Spring Security CAS 的流程执行键兜底值（学校桌面版认证页上写的是 e1s1） */
    const val CAS_DEFAULT_EXECUTION = "e1s1"

    private val KNOWN_ERRORS = listOf(
        "用户名或密码不正确",
        "用户名或密码错误",
        "账号或密码错误",
        "密码错误",
        "用户名不存在",
        "验证码错误",
        "验证码不正确"
    )
}
