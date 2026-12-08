package com.haut.assistant.net

import com.haut.assistant.net.SessionStore.Session
import okhttp3.FormBody
import org.json.JSONObject
import org.jsoup.Jsoup
import java.nio.charset.StandardCharsets

/**
 * 教务登录。
 *
 * ## 主路径是学校统一身份认证（CAS），正方自带登录页只作回落
 *
 * 2026-10-13 用真实账号（2026 级）实测，河工大能登录的只有统一身份认证这一条：
 *
 * 1. **统一身份认证（主路径）**：`GET /sso/jhlogin` 回 302 到
 *    `mapp.haut.edu.cn/cas/login?service=…`，页面上是 `form#fm1`，
 *    字段 `username` / `password` / `lt`（隐藏）/ `execution`（移动端页面**没有**这个 input，
 *    但服务端要，所以缺省补 `e1s1`，见 [CAS_DEFAULT_EXECUTION]）/ `_eventId`
 *    / `rememberPsd`。密码是 `{gilight}_` + Base64(明文)，**与认证页自己那段 JS 逐字一致**
 *    （`isLoginIdsAndCas1 == false` 那个分支）。提交后 302 到
 *    `…/sso/jhlogin?ticket=ST-…` → `…/jwglxt/ticketlogin?uid=…&verify=…`
 *    → `…/xtgl/login_slogin.html` → `…/xtgl/index_initMenu.html?jsdm=xs&echarts=1`。
 *    这几跳里有 `;jsessionid=…` 这种 URL 重写形态，**必须自己跟跳转**
 *    （[ZfHttp.followManual]）：OkHttp 默认跟跳转会把每一跳的 Location 交给系统，
 *    而我们还要把 `http://` 的那几跳升级成 https（targetSdk 34 的明文策略会拦）。
 * 2. **正方自带登录页（回落，河工大已经用不了）**：
 *    `GET /jwglxt/xtgl/login_slogin.html` 回 200 + 一张「教学管理信息服务平台」表单，
 *    字段 `yhm`（用户名）、`mm`（密码）、`csrftoken`（隐藏）、`language`，
 *    外加一整套隐藏开关（`mmsfjm`、`xxdm` = 10463、`dlsbsdsj`、`dlsfbxyzm`、`yzcskz`…），
 *    密码用教务下发的 RSA 公钥加密（[ZfLoginCrypto]），密文同时塞进 `#mm` 与 `#hidMm`。
 *    **但这条路现在对任何输入都回同一句「用户名或密码不正确」**：错口令 / 真口令 /
 *    不存在的学号 / 空 body / 乱写 `csrftoken` 八个用例响应逐字节相同（见 README 第五节第 6 条）。
 *    留着它是因为「哪天学校换回自带页」这件事真发生过。
 *
 * 靠 [casFields] 判页面自动选路：**先走 CAS 入口**，落不到认证页就 [tryZfLoginPage]。
 *
 * ## 一条纪律
 * `csrftoken` / `execution` / `lt` / 公钥 **每次登录都要重新取**，绝对不要缓存：
 * 它们和会话是一对一的，复用上一次的值会得到「提交看起来成功了但立刻跳回登录页」这种怪现象。
 */
class LoginApi(private val session: Session) {

    private val http = ZfHttp(session)

    data class Input(
        val studentNo: String,
        val password: String,
        /** 手工指定登录入口（换域名/自建部署时用），空字符串表示用默认的统一身份认证入口 `/sso/jhlogin` */
        val casUrl: String = ""
    )

    sealed class Outcome {
        /** 登录成功 */
        data class Ok(val finalUrl: String, val route: String, val cookieNames: List<String>) : Outcome()

        /** 账号密码错（或密码编码方式不对） */
        data class BadCredential(val message: String) : Outcome()

        /** 连不上、页面结构变了、被 WAF 挡了 */
        data class Error(val message: String, val cause: Throwable? = null) : Outcome()
    }

    /**
     * 登录走到哪一步了。
     *
     * 只报「正在做什么」，不报进度百分比 —— 这几步各自要多久完全看学校服务器，
     * 编一个 40%、80% 出来就是骗人。界面按这个枚举换成中文（文案在 ui 层）。
     */
    enum class Stage {
        /** 正在打开登录页（统一身份认证；打不开才退回教务自带那张表单） */
        PAGE,

        /** 正在取 RSA 公钥（只有退回教务自带表单那条路才走这一步） */
        KEY,

        /** 正在提交账号密码 */
        SUBMIT,

        /** 提交完了，正在真打一次教务首页确认会话可用 */
        VERIFY
    }

    fun login(input: Input, onStage: (Stage) -> Unit = {}): Outcome {
        val no = input.studentNo.trim()
        if (no.isEmpty() || input.password.isEmpty()) {
            return Outcome.BadCredential("学号和密码都要填")
        }
        onStage(Stage.PAGE)

        // —— 主路径：统一身份认证 ——
        // 教务自带那张密码表单实测对**任何**输入都回同一句「用户名或密码不正确」
        // （真密码 / 错密码 / 不存在的学号 / 空 body，回的都是同一页），把它当主路径
        // 只会让每个人（包括密码明明是对的）都以为密码错了。
        // 链路与证据见 ZfHttp.SSO_ENTRY_PATH 的 KDoc。
        val casEntry = input.casUrl.trim().ifBlank {
            // 会话一定带 baseUrl；只有极端情况（宿主域没配）才用需求文档里那条常量兜底
            if (session.baseUrl.isNotBlank()) {
                "${session.baseUrl}${ZfHttp.SSO_ENTRY_PATH}"
            } else {
                CAS_SERVICE
            }
        }
        when (val casPage = http.followManual(casEntry, referer = session.baseUrl)) {
            is NetResult.Ok -> {
                val page = casPage.data
                val fields = casFields(page.body, page.url)
                if (fields != null) {
                    return submitCas(page.url, casEntry, fields, Input(no, input.password, input.casUrl), onStage)
                }
                if (!looksLikeCasPage(page.body)) {
                    // 压根没停在这个认证页上（学校有时直接放行）：交给收口去判会话
                    return finish(NetResult.ok(page.body))
                }
                // 停在认证页却没有认得出的表单：如实说，别硬提交
                return Outcome.Error("打开了统一身份认证页，但页面上找不到登录表单，学校可能换过页面了")
            }
            is NetResult.NeedLogin -> return Outcome.Error(casPage.hint.ifBlank { "打不开统一身份认证页" })
            is NetResult.Rejected -> return Outcome.Error(casPage.message)
            is NetResult.Failed -> {
                // 统一认证这条路连不上：退回教务自带登录页再试一次，尽量让用户还能登进去
                return tryZfLoginPage(input, onStage) ?: Outcome.Error(casPage.message, casPage.cause)
            }
        }
    }

    /** 走教务自带登录页（现在只当兜底用）；返回 null 表示这条路也走不通 */
    private fun tryZfLoginPage(input: Input, onStage: (Stage) -> Unit): Outcome? {
        val loginUrl = "${session.baseUrl}${ZfHttp.LOGIN_PATH}"
        val html = http.get(loginUrl, referer = session.baseUrl, expectLoginPage = true).valueOrNull()
            ?: return null
        val cas = casFields(html, loginUrl)
        return if (cas != null) {
            submitCas(loginUrl, loginUrl, cas, input, onStage)
        } else {
            submitZf(loginUrl, html, input, onStage)
        }
    }

    // ------------------------------------------------------------ 正方自带登录页

    /**
     * 正方自带的登录页：取公钥 → 加密密码 → 提交。
     *
     * 提交目标就是登录页自己（前端也是把 form 的 action 指向它，再挂一个 `?time=` 防缓存）。
     */
    private fun submitZf(
        loginUrl: String,
        html: String,
        input: Input,
        onStage: (Stage) -> Unit
    ): Outcome {
        val csrf = parseCsrf(html)
            ?: return Outcome.Error("教务登录页里没找到 csrftoken 字段，学校可能换了新版教务")

        // 要验证码的时候，这一版认不了图，但**绝不能说成「密码不对」** ——
        // 那会把用户支使去反复改密码，越改错得越多，最后真把账号锁了。
        if (captchaRequired(html)) {
            return Outcome.Error(
                "教务这次要求填验证码（多次输错密码之后学校会开这个限制），" +
                    "小助手还认不了验证码。请先在手机上用浏览器登录一次教务，或过一会儿再试。"
            )
        }
        val limitHint = failureLimitHint(html)

        onStage(Stage.KEY)
        val keyRes = http.get(
            "${session.baseUrl}${ZfHttp.PUBLIC_KEY_PATH}?time=${System.currentTimeMillis()}",
            referer = loginUrl,
            expectLoginPage = true
        )
        val keyBody = keyRes.valueOrNull()
            ?: return Outcome.Error("没拿到教务的加密公钥：" + keyRes.message("公钥接口没有响应"))
        val modulus = jsonValue(keyBody, "modulus")
        val exponent = jsonValue(keyBody, "exponent")
        if (modulus.isBlank() || exponent.isBlank()) {
            return Outcome.Error("教务的公钥内容看不懂，学校可能换了新版教务")
        }

        val mm = try {
            ZfLoginCrypto.encrypt(input.password, modulus, exponent)
        } catch (e: Exception) {
            return Outcome.Error("密码加密失败：" + (e.message ?: "未知错误"), e)
        }

        // 和页面保持一致地提交表单：
        //   · 页面上每个隐藏开关都带上一份（它们其实在 <form> 外面，浏览器不会自动带，
        //     但它们是服务端自己的口径，带上更靠近「页面一致」，实测无副作用）；
        //   · `mm` 要提交**两次** —— 这张页面里有两个 `name="mm"` 的输入框
        //     （`#hidMm` 那个 display:none 的、和用户真正填的那个），login.js 把它们都设成 RSA 密文，
        //     浏览器因此会发两个同名字段（Tomcat 取第一个）。Map 装不下重复 key，所以这里手工拼 FormBody。
        val form = LinkedHashMap<String, String>()
        form.putAll(hiddenFields(html))
        form.remove("mm")
        form["yhm"] = input.studentNo.trim()
        form["csrftoken"] = csrf
        if (form["language"].isNullOrBlank()) form["language"] = "zh_CN"
        val fb = FormBody.Builder()
        for ((k, v) in form) fb.add(k, v)
        fb.add("mm", mm)
        fb.add("mm", mm)
        onStage(Stage.SUBMIT)
        val post = http.postBody(
            url = "$loginUrl?time=${System.currentTimeMillis()}",
            body = fb.build(),
            referer = loginUrl,
            ajax = true,
            timeoutSeconds = 30,
            expectLoginPage = true
        )
        return when (post) {
            is NetResult.Ok -> afterZfPost(post.data, onStage, limitHint)
            // 提交时被回 901 / 登录页：这次提交教务没受理（会话或 csrftoken 已经不算数了）。
            // 文案要跟「密码不对」区分开 —— 它们是两件事，一个该重试、一个该去核对密码。
            is NetResult.NeedLogin ->
                Outcome.BadCredential("这次提交教务没受理（回的是「会话已过期」），重新点一次登录通常就好")
            is NetResult.Rejected -> Outcome.Error(post.message)
            is NetResult.Failed -> Outcome.Error(post.message, post.cause)
        }
    }

    /**
     * 提交之后到底成没成。
     *
     * **不能靠「有没有会话 Cookie」判断**：正方在登录页上就已经发了 `/jwglxt` 的 JSESSIONID，
     * 登录失败时那个 Cookie 照样在。所以按这个顺序判：
     *   1. 页面上有没有明写的报错（有就一定失败，把原文交给用户）；
     *   2. 真去打一次教务首页，首页不像登录页才算成功。
     */
    private fun afterZfPost(body: String, onStage: (Stage) -> Unit, limitHint: String? = null): Outcome {
        failureTextOf(body)?.let { return Outcome.BadCredential(withLimit(it, limitHint)) }
        onStage(Stage.VERIFY)
        return when (val check = verifyBusinessSession()) {
            is NetResult.Ok -> finish(check)
            is NetResult.NeedLogin ->
                Outcome.BadCredential(
                    withLimit(
                        "没登录上：教务不认这个会话（账号密码不对会这样，" +
                            "学校要求统一身份认证或要验证码也会这样）",
                        limitHint
                    )
                )
            is NetResult.Rejected -> Outcome.Error(check.message)
            is NetResult.Failed -> Outcome.Error(check.message, check.cause)
        }
    }

    /** 把「连错几次会锁多久」这句拼到失败原因后面；没有这个信息就原样返回 */
    private fun withLimit(message: String, limitHint: String?): String =
        if (limitHint.isNullOrBlank()) message else "$message（教务规定：$limitHint）"

    /** 从登录页里取 `csrftoken`（正方的新版登录页用它防跨站提交） */
    fun parseCsrf(html: String): String? {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return null
        val v = doc.selectFirst("input[name=csrftoken]")?.attr("value")?.trim().orEmpty()
        return v.ifBlank { null }
    }

    /**
     * 登录页里所有 `input[type=hidden]` 的键值（同名取第一个）。
     *
     * **实测（2026-10-13，抓下来的是真页面）**：河工大这张登录页把一批隐藏开关放在
     * `<form>` **外面**（`<body>` 之后、表单之前），按 HTML 规矩浏览器提交表单时**不会**自动带上它们。
     * 字段有 `dlmmsfknt`、`ydappsfbldlzt`、`yzcskz`(最多错几次=3)、`mmsfjm`、`mmsrddcshkzfs`、
     * `dlsfbxyzm`(要不要验证码)、`dlsbsdsj`(锁几分钟=3)、`sfxswechatlogin`、`scene_id`、
     * `authJwglxtLoginURL`、`rzzxxs`、`rzys`、`sfzywqh`、`xxdm`(学校代码 10463)、`userPolicyOn`、
     * `dxsyrz`，以及表单里的 `csrftoken` / `language` / `ydType`。
     *
     * 那为什么还要一起提交：这些是**服务端自己的开关**，页面上的 JS 也在读它们，
     * 少带等于在猜服务端还看不看它们。已经实测过「带上它们」不会改变结果
     * （同一句「用户名或密码不正确」），所以这不是绕路，是把「碰巧能用」换成「和页面一致」。
     */
    fun hiddenFields(html: String): Map<String, String> {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (input in doc.select("input[type=hidden][name]")) {
            val name = input.attr("name").trim()
            if (name.isEmpty()) continue
            if (out.containsKey(name)) continue
            out[name] = input.attr("value")
        }
        return out
    }

    /**
     * 这一页是不是要先填验证码。
     *
     * 判据只认页面自己写的东西：`dlsfbxyzm=1`，或者页面上真有一个验证码输入框 / 图片。
     * **不做任何猜测** —— 认不出来就当不需要，别把「可能要验证码」当结论告诉用户。
     */
    fun captchaRequired(html: String): Boolean {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return false
        val flag = doc.selectFirst("input[name=dlsfbxyzm]")?.attr("value")?.trim().orEmpty()
        if (flag == "1") return true
        if (doc.selectFirst("input[name=yzm],input[name=validateCode],input[id=yzm]") != null) return true
        for (img in doc.select("img[src]")) {
            val src = img.attr("src")
            if (src.contains("yzm", ignoreCase = true) || src.contains("kaptcha", ignoreCase = true)) return true
        }
        return false
    }

    /**
     * 「连错几次会锁多久」这句提醒，值全部来自登录页自己的字段；
     * 页面没写（或写 0）就回 null —— 宁可不说，也不许编一个数字出来。
     */
    fun failureLimitHint(html: String): String? {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return null
        fun valueOf(id: String): Int =
            doc.selectFirst("input[id=$id],input[name=$id]")?.attr("value")?.trim()?.toIntOrNull() ?: 0
        val times = valueOf("yzcskz")
        val minutes = valueOf("dlsbsdsj")
        if (times <= 0) return null
        return if (minutes > 0) "密码连错 $times 次会锁 $minutes 分钟" else "密码连错 $times 次会被锁"
    }

    private fun jsonValue(body: String, key: String): String {
        val json = runCatching { JSONObject(body.trim()) }.getOrNull() ?: return ""
        return json.optString(key, "").trim()
    }

    /**
     * 登录页上明写的失败原因。取到就照原样交给用户 —— 「失败路径必须说失败」，
     * 而且要说清是哪种失败（密码错、账号锁了、要验证码，处理方式完全不同）。
     */
    fun failureTextOf(body: String): String? {
        if (body.isBlank()) return null
        val doc = runCatching { Jsoup.parse(body) }.getOrNull()
        val tip = doc?.selectFirst("#tips")?.text()?.trim().orEmpty()
        if (tip.isNotEmpty() && FAIL_WORDS.any { tip.contains(it) }) return clipText(tip)
        FAIL_WORDS.firstOrNull { body.contains(it) }?.let { return it }
        return null
    }

    private fun clipText(s: String): String {
        val flat = s.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= 120) flat else flat.take(117) + "…"
    }

    // ------------------------------------------------------------ CAS / 统一身份认证

    /** 从登录页上抠下来的字段。`internal` 是为了让单测能钉住「action 必须是绝对地址」这一条 */
    internal data class LoginFields(
        val action: String,
        val execution: String,
        val eventId: String,
        val lt: String,
        val service: String
    )

    /**
     * 页面上有 `execution` 隐藏字段 ⇒ 这是统一身份认证（CAS）那一套。
     *
     * [pageUrl] 必须是**取到这一页时用的地址**：认证页的 action 写作
     * `/cas/login;jsessionid=…?service=…`（相对地址），只有给了 baseUri，
     * Jsoup 的 `absUrl("action")` 才能还原成绝对地址；不给的话提交会打到一个
     * 没有 host 的地址上，报的是「Expected URL scheme」。
     */
    internal fun casFields(html: String, pageUrl: String): LoginFields? =
        parseLoginFields(html, pageUrl) ?: parseModernFields(html, pageUrl)

    /** 老版 CAS：一张 form，input[type=hidden] 里有 execution / lt / _eventId */
    private fun parseLoginFields(html: String, pageUrl: String): LoginFields? {
        return try {
            val doc = Jsoup.parse(html, pageUrl)
            // 真页面（2026-10-13 实测，`_work/zf/cas_form_dump.txt`）：`<form id="fm1" action="/cas/login;jsessionid=…?service=…">`
            // 里只有 username / password / remberPsd / lt —— **没有 execution**。
            // 所以判据必须落在「这张 form 里有密码框」上；execution 只当可选字段读，
            // 不能当识别条件（要求 execution 会让真页面认不出来，表现是「页面上找不到登录表单」）。
            val form = doc.select("form").firstOrNull { f ->
                f.id() == "fm1" ||
                    f.attr("action").contains("/cas/", ignoreCase = true) ||
                    f.absUrl("action").contains("/cas/", ignoreCase = true) ||
                    f.selectFirst("input[name=username]") != null ||
                    f.selectFirst("input#username") != null
            } ?: return null
            val hasPassword = form.selectFirst("input[type=password]") != null ||
                form.selectFirst("input[name=password]") != null
            if (!hasPassword) return null
            val action = form.absUrl("action").ifBlank { form.attr("action") }
            fun hidden(name: String): String {
                form.selectFirst("input[name=$name]")?.let { return it.attr("value") }
                doc.selectFirst("input[name=$name]")?.let { return it.attr("value") }
                return ""
            }
            LoginFields(
                action = action,
                execution = hidden("execution").ifBlank { CAS_DEFAULT_EXECUTION },
                eventId = hidden("_eventId").ifBlank { "submit" },
                lt = hidden("lt"),
                service = hidden("service")
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 新版统一身份认证（有的学校换成了这套）：页面上是 JS 读取的 `casLoginForm`，
     * 字段名不固定，退回「把所有 hidden 字段都抓下来」的宽松做法。
     */
    private fun parseModernFields(html: String, pageUrl: String): LoginFields? {
        return try {
            val doc = Jsoup.parse(html, pageUrl)
            if (doc.select("input[name=execution]").isEmpty()) return null
            val exec = doc.selectFirst("input[name=execution]")?.attr("value").orEmpty()
            if (exec.isBlank()) return null
            LoginFields(
                action = doc.selectFirst("form")?.let { it.absUrl("action").ifBlank { it.attr("action") } }.orEmpty(),
                execution = exec,
                eventId = doc.selectFirst("input[name=_eventId]")?.attr("value").orEmpty().ifBlank { "submit" },
                lt = doc.selectFirst("input[name=lt]")?.attr("value").orEmpty(),
                service = doc.selectFirst("input[name=service]")?.attr("value").orEmpty()
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 这一页是不是统一身份认证的登录页。
     *
     * 用来区分两件完全不同的事：**还停在认证页**（没登进去，要报原因）与
     * **已经进教务了**（登录成功，交给 `finish` 判会话）。
     */
    fun looksLikeCasPage(html: String): Boolean {
        if (html.isBlank()) return false
        return html.contains("id=\"fm1\"") ||
            html.contains("id='fm1'") ||
            html.contains("统一身份认证") ||
            html.contains("name=\"execution\"") ||
            html.contains("name=execution") ||
            html.contains("loginIdsAndCas") ||
            html.contains("loginSucess") ||
            (html.contains("id=\"username\"") && html.contains("type=\"password\""))
    }

    /**
     * 认证页上自己写的报错原文（登录没通过时给用户看的就是这一句）。
     *
     * 拿不到就回 null：界面退回到「用户名或密码不对」这句保守话即可，
     * **绝不编一句教务没说过的话**（1.81.0 那条「不许拿默认文案冒充事实」的同一条规矩）。
     */
    fun casErrorText(html: String): String? {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return null
        val selectors = listOf(
            "div.errors", "div#msg", "div#errorMsg", "span.errors", "p.errors",
            ".alert-danger", ".alert-error", ".login-error", "#errormsg",
            // 教务自带那张登录页的报错盒子：它的原文最长这样一整句，比正则抠出来的片段完整
            "#tips", "p#tips"
        )
        for (s in selectors) {
            val t = doc.selectFirst(s)?.text()?.trim().orEmpty()
            if (t.isNotBlank() && t.length <= 120) return clipText(t)
        }
        val flat = clipText(doc.text())
        val hit = Regex(
            "[^。！？；]{0,40}(?:用户名|密码|账号|账户|学号)[^。！？；]{0,40}(?:错误|不对|不正确|失败|锁定|过期|无效)[^。！？；]{0,20}"
        ).find(flat)?.value?.trim()
        return hit?.takeIf { it.length in 4..80 }
    }

    /**
     * CAS 那套的密码编码：`{gilight}_` + Base64(UTF-8 明文)。
     *
     * 用 `java.util.Base64` 而不是 `android.util.Base64`：minSdk 是 26，Java 8 的这套本来就有，
     * 而且**它在 JVM 单测里能跑**（`android.util.Base64` 在单测里靠 `returnDefaultValues`
     * 只会回 null，于是 `{gilight}_null` 这种编码会一路被提交到教务而没人发现）。
     */
    fun encodePassword(plain: String): String {
        val b64 = java.util.Base64.getEncoder()
            .encodeToString(plain.toByteArray(StandardCharsets.UTF_8))
        return "{gilight}_$b64"
    }

    /**
     * 统一身份认证提交。
     *
     * 提交的字段**就是页面上那几个**：`username` / `password` / `lt` / `execution` / `_eventId`
     * （2026-10-13 用真浏览器抓到的 POST body 就是这五个，值逐个对得上）。
     * 以前这里还多塞了 `service` / `geolocation` / `rememberPsd`：service 本来就在 action 的
     * query 里（重复塞没有好处），另两个是「记住密码」那个勾的附属品，多塞只是多一个判断点。
     */
    private fun submitCas(
        pageUrl: String,
        entry: String,
        fields: LoginFields,
        input: Input,
        onStage: (Stage) -> Unit
    ): Outcome {
        val action = fields.action.ifBlank { entry }
        val form = FormBody.Builder()
            .add("username", input.studentNo.trim())
            .add("password", encodePassword(input.password))
            .apply { if (fields.lt.isNotBlank()) add("lt", fields.lt) }
            // `execution` 必须发：真认证页（移动端那版）上没有这个 input，但 Spring Security
            // 那套要它 —— 实测不发这个字段时，POST 完还是停在认证页（回 200 + 同一张登录页）。
            // 页面给了就用页面的值，没给用 [CAS_DEFAULT_EXECUTION]（学校桌面版页面上写的就是 e1s1）。
            .add("execution", fields.execution.ifBlank { CAS_DEFAULT_EXECUTION })
            .add("_eventId", fields.eventId.ifBlank { "submit" })
            .build()

        onStage(Stage.SUBMIT)
        // 不能交给 OkHttp 的自动重定向：CAS 会 302 到 http://jwglxt…/sso/jhlogin?ticket=…，
        // Android 上那一跳会被明文策略拦住。followManual 把每一跳都升级成 https 再走。
        val r = http.followManual(action, referer = pageUrl, post = form, timeoutSeconds = 30)
        val page = when (r) {
            is NetResult.Ok -> r.data
            is NetResult.NeedLogin -> return Outcome.BadCredential(
                "这次登录没被受理（服务端回的是「会话已过期」），再点一次登录通常就好"
            )
            is NetResult.Rejected -> return Outcome.BadCredential(
                // 2026-10-28 网络日志（#5）：POST 到 `mapp.haut.edu.cn/cas/login?service=…` 回 **404**。
                // 同一地址 GET 是 200（拿到表单），只有 POST 打不通 —— 说明这台网络到不了统一认证的登录端点
                // （校外/热点常见）。原样念「HTTP 404」用户没法行动，这里给两条能照做的路。
                if (r.code == 404) {
                    "统一认证的登录入口这次打不开（HTTP 404）：换校园网再试，" +
                        "或者先用浏览器登一次统一认证，再回来点登录。"
                } else {
                    r.message
                }
            )
            is NetResult.Failed -> return Outcome.Error(r.message, r.cause)
        }
        // 还停在认证页 = 没登进去；被退回教务**自带那张**登录表单 = ticket 没换成会话
        // （这两种都必须判失败：教务登录页也会下发 /jwglxt 的 JSESSIONID，
        //  光看 Cookie 会把「没登进去」错判成成功，见 finish() 里那段说明）。
        val backToLogin = looksLikeCasPage(page.body) ||
            page.url.contains("login_slogin") ||
            page.body.contains("id=\"loginForm\"")
        if (backToLogin) {
            return Outcome.BadCredential(
                casErrorText(page.body) ?: failureTextOf(page.body)
                    ?: "统一身份认证没有通过（页面没写原因）。如果密码是刚改过的，先在浏览器里登一次再回来试。"
            )
        }
        return finish(NetResult.ok(page.body))
    }

    // ------------------------------------------------------------ 收口

    private fun finish(page: NetResult<String>): Outcome = when (page) {
        is NetResult.Ok -> {
            val names = session.cookieJar.names()
            if (!session.cookieJar.hasJwglxtSession()) {
                // 有 Cookie 未必算登录成功（登录页也发 /jwglxt 的 JSESSIONID），
                // 但没有这一支就一定失败：业务请求会全部被踢回登录页。
                // 判据在 AccountCookieJar.hasJwglxtSession()：域名命中教务域 + path 命中业务路径
                // + 名字是 JSESSIONID + 值非空。
                Outcome.Error("登录之后教务域没有下发会话 Cookie，业务请求会全部失败")
            } else {
                session.loggedIn = true
                session.loginAt = System.currentTimeMillis()
                Outcome.Ok(
                    finalUrl = "${session.baseUrl}/jwglxt/",
                    route = session.route,
                    cookieNames = names
                )
            }
        }
        is NetResult.NeedLogin -> Outcome.BadCredential("用户名或密码错误")
        is NetResult.Rejected -> Outcome.Error(page.message)
        is NetResult.Failed -> Outcome.Error(page.message, page.cause)
    }

    /**
     * 登录之后立刻验一次：能打开教务首页并且**页面不像登录页**，才算真的进去了。
     *
     * 判据必须落在内容上：正方登录失败时回的是 200 + 登录页，而不是 401。
     */
    fun verifyBusinessSession(): NetResult<String> {
        val url = ZfHttp.businessUrl(session.baseUrl, session.route, "/xtgl/index_initMenu.html")
        val r = http.get(url)          // 注意这里 expectLoginPage 保持 false：回到登录页就是失败信号
        if (r is NetResult.Ok) {
            val body = r.data
            if (body.contains("没有找到") || body.contains("404")) {
                return NetResult.reject(404, "教务首页打不开，可能学校换了新版教务")
            }
        }
        return r
    }

    /**
     * 伴生里放的都是**链路常数**：它们是「这条链路长什么样」的文档，其中
     * [CAS_DEFAULT_EXECUTION] 还被单测钉着（真认证页上没有这个 input，但服务端要），
     * 所以它不能是 private。其余的仍然收在本类里，不外传。
     */
    companion object {
        /**
         * 统一身份认证登录成功后要回到哪里（需求文档第三节给的常量）。
         *
         * 正常路径不用它：入口按 [ZfHttp.SSO_ENTRY_PATH] 从会话域拼（学校换域名也不用改代码）。
         * 它只在会话连域名都没有这种极端情况下兜底，另外也当「这条链路长什么样」的文档用。
         *
         * 学校自己在 302 里给的是 `http://jwglxt.haut.edu.cn/sso/jhlogin`（明文），
         * 本工程每一跳都升级成 https（实测照样登录成功），所以这里写 https：
         * 写 http 的话 targetSdk 34 默认禁明文，反而会在这一跳报错。
         *
         * ## 关于 `X-Follow: 1` 与 `X-Forward-Cookie` / `X-Forward-Referer`
         * 需求文档里这几个头是给**本地代理**那条路用的（代理替你跟随重定向、代理替你带 Cookie）。
         * 本工程是**直连**：OkHttp 的 `followRedirects` / [ZfHttp.followManual] 负责跟 302，
         * Cookie 由 `AccountCookieJar` 按 (domain, path, name) 管理并走标准 `Cookie` 头，
         * `Referer` 走标准 `Referer` 头。所以这里**故意不加**那三个头 ——
         * 加了反而会让学校那边看到一个来历不明的请求。
         */
        private const val CAS_SERVICE = "https://jwglxt.haut.edu.cn/sso/jhlogin"

        /**
         * Spring Security CAS 的流程执行键（`execution`）兜底值。
         *
         * 学校桌面版认证页上写的是 `execution=e1s1`（`_work/zf/cas_login.html` 实测），
         * 移动端那版页面上**没有**这个 input，但服务端照样要 ——
         * 实测（2026-10-14）不发这个字段时 POST 完还是停在认证页，
         * 带上 `e1s1` 就能一路 302 回到教务首页。所以缺省就用它。
         */
        internal const val CAS_DEFAULT_EXECUTION = "e1s1"

        /**
         * 正方登录页上的失败措辞（照抄页面上的字符串，不做同义改写）。
         *
         * 只挑**明确表示失败**的整句，避免把成功页面里「修改密码」这类菜单项误判成失败。
         */
        val FAIL_WORDS = listOf(
            "用户名或密码不正确",
            "用户名或密码错误",
            "用户名不存在",
            "用户不存在",
            "密码输入错误",
            "密码错误次数过多",
            "账户已被锁定",
            "账号已被锁定",
            "用户已锁定",
            "验证码错误",
            "验证码不正确",
            "登录失败"
        )
    }
}
