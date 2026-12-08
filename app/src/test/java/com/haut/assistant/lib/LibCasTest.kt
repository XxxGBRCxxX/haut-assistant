package com.haut.assistant.lib

import com.haut.assistant.data.db.AccountEntity
import com.haut.assistant.net.LoginApi
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.SessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 图书馆那条**统一身份认证**（CAS）链路的纯逻辑（不联网）。
 *
 * 这些用例钉的是 `LibCas` 上四个能被单测的解析点：认表单（[LibCas.casFields]）、
 * 判页（[LibCas.looksLikeCasPage]）、要验证码（[LibCas.captchaRequired]）、
 * 抄学校的报错（[LibCas.errorText]），外加密码编码与地址解析。
 *
 * 样本照 `_work/zf/cas_form_dump.txt` 那张真页面写：一张 `form#fm1`，
 * action 是**相对地址**且带 `;jsessionid=…?service=…`，隐藏域里有 `execution` / `lt` / `_eventId`。
 * 学校换一版认证页这些用例会红，红了就重新抓一次页面再改，
 * **别把判据放宽到「认不出也行」**（那种宽松正是 1.81.0 那条「不许拿默认文案冒充事实」要挡的）。
 *
 * 最后那一段用 [LibHttp] 的**子类替身**把联网那一层换掉：`LibHttp` 的方法都不是 final，
 * 覆盖 `getPage` 就能看住「换手之前到底把哪些行交给了 Cookie 罐」，
 * 不用真的往 `mapp.haut.edu.cn` 发请求（JVM 单测里联网既慢又不可靠）。
 */
class LibCasTest {

    /**
     * CAS 登录页夹医（HTML 原样串是既有惯例，属性本来就带半角双引号）。
     *
     * 照 `_work/zf/cas_form_dump.txt` 里那张**真页面**写：`form#fm1` 的 action 是相对地址、
     * 带 `;jsessionid=<一串十六进制>?service=<url 编码>`，里面只有 username / password / remberPsd / lt。
     *
     * 这份夹医刻意**多写**了桌面版才有、真页面上没有的 `execution` / `_eventId` / `service`
     * （真页面那份 dump 实测只有 `lt`）：读得到的写法与缺省的写法都要钉住。
     */
    private val casLoginHtml = """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head><title>统一身份认证平台</title></head>
        <body>
        <div class="login-wrap">
          <form id="fm1" class="layui-form myui-login-form"
                action="/cas/login;jsessionid=ABC123?service=https%3A%2F%2Flibspace.haut.edu.cn%2Fmeta-local%2Fopac%2Fcas%2Frosetta"
                method="post">
            <input id="username" name="username" type="text" placeholder="请输入学号"/>
            <input id="password" name="password" type="password" placeholder="请输入密码"/>
            <input type="checkbox" name="checkbox1" id="remberPsd" value="1"/>
            <input type="hidden" name="execution" value="e1s1"/>
            <input type="hidden" name="lt" value="LT-123-xyz"/>
            <input type="hidden" name="_eventId" value="submit"/>
            <input type="hidden" name="service" value="https://libspace.haut.edu.cn/meta-local/opac/cas/rosetta"/>
            <input id="login_button" type="button" value="登录"/>
          </form>
        </div>
        </body>
        </html>
    """.trimIndent()

    /**
     * 真移动端认证页：`form#fm1` 里**只有** username / password / remberPsd / lt，没有 execution。
     *
     * 真页面 dump 里连「统一身份认证」这六个字都没有（实测），所以判页只能靠密码框 ——
     * 下面的 `looksLikeCasPage` 用例正是钉这一条。
     */
    private val realMobileCasHtml = """
        <html><body>
        <form id="fm1" action="/cas/login;jsessionid=16B22C7E9A1F?service=x" method="post">
          <input id="username" name="username" type="text"/>
          <input id="password" name="password" type="password"/>
          <input type="hidden" name="lt" value="LT-576807-abc"/>
        </form>
        </body></html>
    """.trimIndent()

    /** 连续输错密码之后学校会给这张加了验证码的认证页 */
    private val casCaptchaHtml = """
        <html><body>
        <form id="fm1" action="/cas/login" method="post">
          <input id="username" name="username" type="text"/>
          <input id="password" name="password" type="password"/>
          <input type="hidden" name="execution" value="e1s2"/>
          <input type="hidden" name="lt" value="LT-9"/>
          <input type="hidden" name="_eventId" value="submit"/>
          <img id="captchaImg" src="/cas/captcha.jpg?t=1" alt="验证码"/>
          <input id="captcha" name="captcha" type="text" placeholder="请输入验证码"/>
        </form>
        </body></html>
    """.trimIndent()

    /** 教务自带那张表单（字段叫 yhm / mm）：**不能**被当成认证页 */
    private val zfLoginHtml = """
        <html><body>
        <form id="loginForm" action="/jwglxt/xtgl/login_slogin.html" method="post">
          <input type="hidden" name="csrftoken" value="aaaa-1,aaaa1"/>
          <input name="yhm" type="text"/>
          <input id="mm" name="mm" type="password"/>
        </form>
        </body></html>
    """.trimIndent()

    /** 教务首页：既没有 CAS 的痕迹，也没有密码框 */
    private val jwglxtHomeHtml = """
        <html><body>
        <div class="index_menu">选课 / 信息查询 / 成绩查询</div>
        </body></html>
    """.trimIndent()

    private val casPageUrl =
        "https://mapp.haut.edu.cn/cas/login?service=https%3A%2F%2Flibspace.haut.edu.cn%2Fmeta-local%2Fopac%2Fcas%2Frosetta"

    private val casExpectedAction =
        "https://mapp.haut.edu.cn/cas/login;jsessionid=ABC123" +
            "?service=https%3A%2F%2Flibspace.haut.edu.cn%2Fmeta-local%2Fopac%2Fcas%2Frosetta"

    // ------------------------------------------------------------ 1. casFields

    @Test
    fun `casFields 取得表单要点且 action 含 query 的 service`() {
        val f = LibCas.casFields(casLoginHtml, casPageUrl)
        assertNotNull("这张表单有密码框，必须认得出来", f)
        assertEquals("action 必须还原成带 host 的绝对地址（含 query 里的 service）", casExpectedAction, f!!.action)
        assertEquals("e1s1", f.execution)
        assertEquals("LT-123-xyz", f.lt)
        assertEquals("submit", f.eventId)
        assertEquals("https://libspace.haut.edu.cn/meta-local/opac/cas/rosetta", f.service)
        // action 里的 jsessionid 与 service 一个字都不能被 Jsoup 规整掉
        assertTrue("action 要留住 jsessionid", f.action.contains(";jsessionid=ABC123"))
        assertTrue("action 要留住编码过的 service", f.action.contains("service=https%3A%2F%2F"))
    }

    @Test
    fun `casFields 在真移动端页面上认得出表单但 execution 是空串`() {
        val f = LibCas.casFields(realMobileCasHtml, casPageUrl)
        assertNotNull(f)
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login;jsessionid=16B22C7E9A1F?service=x",
            f!!.action
        )
        // 页面没给就是空串：兜底 e1s1 是登录那一步（login 里 ifBlank）干的，解析这一层不许自己编值
        assertEquals("", f.execution)
        assertEquals("", f.eventId)
        assertEquals("", f.service)
        // 判据落在密码框上，不能因为移动端没有 execution 就认不出来
        assertEquals("LT-576807-abc", f.lt)
    }

    @Test
    fun `casFields 认不出登录页时回 null`() {
        assertNull("教务自带那张表单不是认证页", LibCas.casFields(zfLoginHtml, casPageUrl))
        assertNull("教务首页不是认证页", LibCas.casFields(jwglxtHomeHtml, casPageUrl))
        // 有密码框但连 form 都没有：不能凭一个 password input 就编出一张表单
        assertNull(LibCas.casFields("<html><body><input name=password type=password/></body></html>", casPageUrl))
        assertNull(LibCas.casFields("", casPageUrl))
        assertNull(LibCas.casFields("   ", casPageUrl))
    }

    @Test
    fun `casFields 的表单边角与默认值口径`() {
        // action 完全不写：回空串（调用方用当前页地址兜底），不许编一个地址出来
        val noAction = """
            <html><body><form id="fm1" method="post">
            <input name="username" type="text"/>
            <input name="password" type="password"/>
            <input type="hidden" name="execution" value="e1s3"/>
            </form></body></html>
        """.trimIndent()
        val f1 = LibCas.casFields(noAction, casPageUrl)
        assertNotNull(f1)
        assertEquals("", f1!!.action)
        assertEquals("e1s3", f1.execution)

        // hidden 写在 form 外面：按 HTML 规矩浏览器不会带它，取到会污染提交体，所以口径是「看不见」
        val outside = """
            <html><body>
            <input type="hidden" name="execution" value="e1s9"/>
            <form id="fm1" action="/cas/login" method="post">
              <input name="username" type="text"/>
              <input name="password" type="password"/>
              <input type="hidden" name="_eventId" value="submit"/>
            </form></body></html>
        """.trimIndent()
        val f2 = LibCas.casFields(outside, casPageUrl)
        assertNotNull(f2)
        assertEquals("", f2!!.execution)
        assertEquals("submit", f2.eventId)

        // 没写 value 的隐藏域回空串（要提交时由调用方补默认值）
        val blankValues = """
            <html><body><form id="fm1" action="/cas/login" method="post">
            <input name="username" type="text"/>
            <input name="password" type="password"/>
            <input type="hidden" name="execution"/>
            </form></body></html>
        """.trimIndent()
        val f3 = LibCas.casFields(blankValues, casPageUrl)
        assertNotNull(f3)
        assertEquals("", f3!!.execution)

        // 默认值就写在这个常量上：e1s1（学校桌面版认证页上写的就是它，与 LoginApi 那份逐字相同）
        assertEquals("e1s1", LibCas.CAS_DEFAULT_EXECUTION)
        assertEquals(LoginApi.CAS_DEFAULT_EXECUTION, LibCas.CAS_DEFAULT_EXECUTION)
    }

    // ------------------------------------------------------------ 2. looksLikeCasPage / captchaRequired

    @Test
    fun `looksLikeCasPage 命中三种认证页写法`() {
        assertTrue("带 execution 的认证页", LibCas.looksLikeCasPage(casLoginHtml))
        assertTrue("真移动端页面上有密码框", LibCas.looksLikeCasPage(realMobileCasHtml))
        assertTrue("页面标题里写着统一身份认证也算", LibCas.looksLikeCasPage("<html><title>统一身份认证平台</title></html>"))
        assertTrue(
            "认证页被服务端包成错误页时只剩一句统一认证平台，也不能当成登上了",
            LibCas.looksLikeCasPage("<html><body>统一认证平台</body></html>")
        )
    }

    @Test
    fun `looksLikeCasPage 不命中时不认成认证页`() {
        assertFalse("教务首页既没有 CAS 痕迹也没有密码框", LibCas.looksLikeCasPage(jwglxtHomeHtml))
        assertFalse("空页面不当认证页（否则会把放行当成没登上）", LibCas.looksLikeCasPage(""))
        assertFalse("空白页面同理", LibCas.looksLikeCasPage("   "))
        // 这一条最容易写松：只出现统一两个字不算，必须整串
        assertFalse(LibCas.looksLikeCasPage("<html><body>统一门户</body></html>"))
        // 只有 execution 这个 input 名、没有密码框：**照样算认证页**。
        // 口径故意比 casFields 松（execution 是 Spring Security CAS 专有的隐藏域）：
        // 多认一页只会说「找不到登录表单」，少认却会把「还停在认证页」说成「不用登录就有权限」。
        assertTrue(
            "有 execution 就是认证页",
            LibCas.looksLikeCasPage("<html><body><input name=execution value=e1s1/></body></html>")
        )
        // 教务自带那张表单**会被认成认证页**，因为它的密码框是 input[type=password]。
        // 这是如实钉住当前口径（不是「应该如此」）：好在 casFields 对它是 null（见上面那条用例），
        // 所以 login 会在「停在认证页却没有表单」那一支如实报错，而不会往它上面硬提交账密。
        assertTrue("教务自带表单带密码框，当前口径就是这样", LibCas.looksLikeCasPage(zfLoginHtml))
    }

    @Test
    fun `captchaRequired 在带验证码图的认证页上为真`() {
        assertTrue("有验证码图 + 输入框", LibCas.captchaRequired(casCaptchaHtml))
        assertTrue(
            "只有验证码输入框也算",
            LibCas.captchaRequired("""<input id="validateCode" name="validateCode" type="text"/>""")
        )
        assertTrue("只有一句验证码提示也算", LibCas.captchaRequired("<html><body>请输入验证码</body></html>"))
    }

    @Test
    fun `captchaRequired 平页上为假`() {
        // 没验证码的认证页照样要能提交，不许把每张认证页都当成要验证码
        assertFalse(LibCas.captchaRequired(casLoginHtml))
        assertFalse(LibCas.captchaRequired(realMobileCasHtml))
        assertFalse(LibCas.captchaRequired(jwglxtHomeHtml))
        assertFalse(LibCas.captchaRequired(""))
        // 注意：判据里有一条 html.contains(验证码)，所以只要页面正文提到这三个字就为真
        // （下面的 errorText 用得到这个副作用，别以为它是多余的）
        assertTrue(LibCas.captchaRequired("<html><body>验证码错误</body></html>"))
    }

    @Test
    fun `captchaImageUrl 把验证码图地址还原成绝对地址`() {
        assertEquals(
            "https://mapp.haut.edu.cn/cas/captcha.jpg?t=1",
            LibCas.captchaImageUrl(casCaptchaHtml, casPageUrl)
        )
        assertEquals(
            "https://mapp.haut.edu.cn/cas/captcha.png",
            LibCas.captchaImageUrl("""<img id="captchaImg" src="/cas/captcha.png"/>""", casPageUrl)
        )
        // 认不出回空串：界面照实说这次要验证码，不编一个图地址
        assertEquals("", LibCas.captchaImageUrl(casLoginHtml, casPageUrl))
        assertEquals("", LibCas.captchaImageUrl("""<img id="captchaImg" src=""/>""", casPageUrl))
        assertEquals("", LibCas.captchaImageUrl("", casPageUrl))
        // 页面地址本身是空的（拿不到 baseUri）：回空串，不许拼出 /cas/captcha.png 这种没 host 的地址
        assertEquals("", LibCas.captchaImageUrl(casCaptchaHtml, ""))
    }

    // ------------------------------------------------------------ 3. errorText

    @Test
    fun `errorText 抄下学校自己写的那句人话`() {
        val msgBox = """
            <html><body>
            <form id="fm1" action="/cas/login" method="post">
              <input name="username" type="text"/>
              <input name="password" type="password"/>
              <input type="hidden" name="execution" value="e1s1"/>
            </form>
            <span id="msg" class="errors">用户名或密码不正确</span>
            </body></html>
        """.trimIndent()
        assertEquals("用户名或密码不正确", LibCas.errorText(msgBox))

        assertEquals(
            "用户名或密码不正确",
            LibCas.errorText("<div id=msg>用户名或密码不正确</div>")
        )
        assertEquals(
            "用户名或密码不正确",
            LibCas.errorText("""<div class="errors">用户名或密码不正确</div>""")
        )
    }

    @Test
    fun `errorText 没有报错盒子时从正文里认已知那句`() {
        // 页面上的报错样式换了、认不出盒子，但正文里那句是学校自己的话
        assertEquals("账号或密码错误", LibCas.errorText("<html><body>账号或密码错误，请重试</body></html>"))
        assertEquals("验证码错误", LibCas.errorText("<html><body>验证码错误</body></html>"))
    }

    @Test
    fun `errorText 取不到时回 null 口径钉住`() {
        // 认证页什么原因都没写：回 null，调用方用自己那句「统一认证说这次没登上」兜底
        assertNull(LibCas.errorText(casLoginHtml))
        assertNull(LibCas.errorText(jwglxtHomeHtml))
        assertNull(LibCas.errorText(""))
        assertNull(LibCas.errorText("   "))
        // 盒子里的字超过 60 个字就不当报错（那是页面正文，不是原因）
        val long = "<div id=msg>" + "啊".repeat(61) + "</div>"
        assertNull(LibCas.errorText(long))
        // 正好 60 个字仍然要取到
        val edge = "<div id=msg>" + "啊".repeat(60) + "</div>"
        assertEquals("啊".repeat(60), LibCas.errorText(edge))
        // 空盒子回 null，不能把空串当文案交出去
        assertNull(LibCas.errorText("<div id=msg>   </div>"))
        assertNull(LibCas.errorText("<html><body><ul><li>选课</li><li>信息查询</li></ul></body></html>"))
    }

    // ------------------------------------------------------------ 4. encodePassword

    @Test
    fun `encodePassword 逐字等于约定的盐加 Base64`() {
        assertEquals("{gilight}_YWJj", LibCas.encodePassword("abc"))
        // 与教务那套是同一个编码：两处实现必须逐字一致，不然图书馆这趟登录永远回密码不对
        assertEquals(LoginApi(sessionStub()).encodePassword("abc"), LibCas.encodePassword("abc"))
    }

    @Test
    fun `encodePassword 用 UTF-8 且密文里不出现明文`() {
        // 汉字按 UTF-8 编成 Base64（汉字是 3 字节）
        assertEquals("{gilight}_5rKz5Y2X", LibCas.encodePassword("河南"))
        // 非 ASCII 明文一个字都不许原样出现在编码结果里
        for (plain in listOf("河南", "pässwörd", "密码~|={}")) {
            val encoded = LibCas.encodePassword(plain)
            assertTrue("前缀必须逐字是 {gilight}_：$encoded", encoded.startsWith("{gilight}_"))
            // 明文**整串**不许原样出现；逐字符查是错的 —— Base64 字母表里本来就有 w / p / d 这些字母
            assertFalse("明文整串不许原样出现在编码结果里：$encoded", encoded.contains(plain))
        }
        // 非 ASCII 那串要跟标准 UTF-8 Base64 对得上，不能悄悄换成别的字符集
        assertEquals(
            "{gilight}_" + Base64.getEncoder().encodeToString("河南".toByteArray(Charsets.UTF_8)),
            LibCas.encodePassword("河南")
        )
        // 空口令也走同一条路（不许回 {gilight}_null —— 那正是 android.util.Base64 在单测里的坑）
        assertEquals("{gilight}_", LibCas.encodePassword(""))
        assertFalse(LibCas.encodePassword("").contains("null"))
        // 明文里的 ~ 与 = 不许被 URL 编码那类处理动到：与标准 Base64 逐字相同
        // （`~|>=` 是四个字节，标准 Base64 就是 `fnw+PQ==`，别再按三个字节手算）
        assertEquals(
            "{gilight}_" + Base64.getEncoder().encodeToString("~|>=".toByteArray(Charsets.UTF_8)),
            LibCas.encodePassword("~|>=")
        )
        assertFalse(LibCas.encodePassword("~|>=").contains("%2B"))
        assertFalse(LibCas.encodePassword("~|>=").contains(" "))
    }

    // ------------------------------------------------------------ 5. resolve

    @Test
    fun `resolve 拼相对路径与绝对地址`() {
        val base = "https://mapp.haut.edu.cn/cas/login?service=x"
        // 绝对地址原样返回（认证页的 action 有时就是这么写的）
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login;jsessionid=AB?service=x",
            LibCas.resolve(base, "https://mapp.haut.edu.cn/cas/login;jsessionid=AB?service=x")
        )
        // 以 / 开头的相对地址拼到 origin 上，base 自己的路径与 query 都要丢掉
        assertEquals("https://mapp.haut.edu.cn/cas/login", LibCas.resolve(base, "/cas/login"))
        // 不以 / 开头的相对地址拼到 origin 后面（认证页里的 captcha.jpg 这种写法）
        assertEquals("https://mapp.haut.edu.cn/cas/captcha.jpg", LibCas.resolve(base, "cas/captcha.jpg"))
        // 带 query 的地址一个字符都不许丢
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login?service=https%3A%2F%2Flibspace.haut.edu.cn%2Fx",
            LibCas.resolve(base, "/cas/login?service=https%3A%2F%2Flibspace.haut.edu.cn%2Fx")
        )
        assertEquals(
            "https://mapp.haut.edu.cn/meta-local/opac/cas/rosetta?service=abc",
            LibCas.resolve("https://mapp.haut.edu.cn", "/meta-local/opac/cas/rosetta?service=abc")
        )
        // href 前后有空白的要吃掉（真页面里换行缩进很常见）
        assertEquals("https://mapp.haut.edu.cn/cas/login", LibCas.resolve(base, "  /cas/login  "))
    }

    @Test
    fun `resolve 认出 http 与 https 两种协议开头`() {
        val base = "https://mapp.haut.edu.cn/cas/login?service=x"
        assertEquals("http://jwglxt.haut.edu.cn/sso/jhlogin", LibCas.resolve(base, "http://jwglxt.haut.edu.cn/sso/jhlogin"))
        assertEquals("https://libspace.haut.edu.cn/", LibCas.resolve(base, "https://libspace.haut.edu.cn/"))
        // 协议前缀大小写不认（HTTP:// 会被当成相对地址）：如实钉住这个口径，别当成支持大写
        assertEquals(
            "https://mapp.haut.edu.cn/HTTP://x/haut.edu.cn/a",
            LibCas.resolve(base, "HTTP://x/haut.edu.cn/a")
        )
    }

    /**
     * **已知缺陷（实现没改，这里按正确期望钉住）**：`LibCas.resolve` 处理 `//host/path`
     * 时取的是 `origin.substringBefore(':')`，只要 base 里带端口号（形如 `https://host:8443/...`），
     * 从这个字符串的第一个冒号切下去只会得到协议名加 host（`https://mapp.haut.edu.cn`），**端口被吃掉**。
     *
     * 正确期望是只取协议名那一段：`https:` + `//host:8443/path`。
     * 不带端口的 base 上两种写法结果相同，所以平时看不出来。
     */
    @Test
    fun `resolve 对协议相对地址只补协议名`() {
        val plain = "https://mapp.haut.edu.cn/cas/login?service=x"
        assertEquals(
            "https://mapp.haut.edu.cn/cas/login?service=x",
            LibCas.resolve(plain, "//mapp.haut.edu.cn/cas/login?service=x")
        )
        // 带端口的 base：段号写的是对的样子，跑起来会红（见上面 KDoc）
        assertEquals(
            "https://mapp.haut.edu.cn:8443/cas/login",
            LibCas.resolve("https://mapp.haut.edu.cn:8443/cas/login", "//mapp.haut.edu.cn:8443/cas/login")
        )
    }

    // ------------------------------------------------------------ 6. adoptCasCookies

    /** `LibHttp` 的替身：联网那一步换掉，其余（含 Cookie 罐）都用真实现 */
    private class ProbeHttp(origin: String, referer: String) : LibHttp(origin, referer) {
        /** 每次 `restore` 收到的行；`null` 表示这一趟压根没碰 Cookie 罐 */
        val restoreCalls = ArrayList<List<String>>()

        /**
         * 默认这一趟是**落在图书馆域**（`landed()` 只认 `LibCas.LIB_HOST`），
         * 所以默认答案的 url 必须写成图书馆地址，不能拿构造参数那份占位入口地址：
         * 用入口地址会让默认这一趟也报「最后还是停在 127.0.0.1」，成功那条用例就假红了。
         */
        var answer: NetResult<LibHttp.Page> = NetResult.Ok(
            LibHttp.Page(
                "https://libspace.haut.edu.cn/meta-local/opac/cas/rosetta",
                "<html><body>图书馆首页</body></html>"
            )
        )

        override fun restore(lines: List<String>) {
            restoreCalls.add(ArrayList(lines))
            super.restore(lines)
        }

        override fun getPage(path: String, headers: Map<String, String>): NetResult<LibHttp.Page> = answer
    }

    /**
     * `net/AccountCookieJar.dump()` 那种形态：**制表符分隔、5 段**（域 路径 名 值 过期时刻）。
     *
     * 入口地址用 `http://127.0.0.1:1/...` 只作占位 —— 下面所有用例的 `getPage` 都被替身换掉了，
     * 一个包都不会真发出去。
     */
    private val cookieDump = listOf(
        "mapp.haut.edu.cn\t/\tCASTGC\tTGT-1-abc\t1234567890",
        "libspace.haut.edu.cn\t/\tJSESSIONID\txyz\t1234567890",
        "jwglxt.haut.edu.cn\t/jwglxt\tJSESSIONID\tqqq\t1234567890"
    )

    private fun probe() = ProbeHttp("http://127.0.0.1:1", "http://127.0.0.1:1")

    @Test
    fun `adoptCasCookies 只把 CAS 域那条交给图书馆的 Cookie 罐`() {
        val http = probe()
        val r = LibCas.adoptCasCookies(http, cookieDump, "http://127.0.0.1:1/meta-local/opac/cas/rosetta")
        // 换手本身能不能成，要看图书馆有没有**真给会话 Cookie** —— 只有 CAS 那条时不算登上。
        // 2026-10-15 在真账号上实测过：把教务那份 TGT 递过去，CAS 会把它当无效清掉、
        // 图书馆一个 Cookie 都不发（`meta-opac.session` 没有），委托预约照样 401。
        // 老实现只看「终点地址含图书馆域名」（而 CAS 登录页的 service= 里就写着图书馆域名），
        // 于是一路说「书目系统登上了」—— 这条用例现在钉住新口径。
        assertTrue("只有 CAS 凭据时必须如实说没登上：$r", r is LibCas.Outcome.Error)
        assertTrue(
            "要说清是「图书馆没给会话 Cookie」而不是别的：${(r as LibCas.Outcome.Error).message}",
            r.message.contains("图书馆没给会话 Cookie")
        )
        // 但终点确实落在图书馆域（没被踢回 CAS）时，不许把它说成「停在认证页」
        assertFalse((r as LibCas.Outcome.Error).message.contains("最后还是停在"))

        // 交给 Cookie 罐的只有 mapp 那一条，另外两域一条都不许进去
        assertEquals(1, http.restoreCalls.size)
        assertEquals(listOf("mapp.haut.edu.cn\t/\tCASTGC\tTGT-1-abc\t1234567890"), http.restoreCalls[0])

        val store = http.snapshot()
        assertEquals("罐里只该有一条 Cookie：$store", 1, store.size)
        val kept = store[0]
        assertTrue("留下的是 mapp 域的：$kept", kept.startsWith("mapp.haut.edu.cn"))
        assertTrue("值也要原样带过来：$kept", kept.contains("CASTGC") && kept.contains("TGT-1-abc"))
        // 图书馆域与教务域一个都不许被收进来（收进来会让图书馆的 Cookie 罐里混进别的会话）
        assertFalse("教务域的 JSESSIONID 不许进来：$store", store.any { it.contains("jwglxt.haut.edu.cn") })
        assertFalse("图书馆域那条也不该从教务会话里搬：$store", store.any { it.contains("libspace.haut.edu.cn") })
        assertFalse(store.any { it.contains("qqq") })
    }

    @Test
    fun `adoptCasCookies 图书馆真给了会话 Cookie 才说登上`() {
        val http = probe()
        // 图书馆域那份会话（真登录时就是这条：`meta-opac.session`）已经躺在库里
        http.restore(listOf("libspace.haut.edu.cn\t/\tmeta-opac.session\tS1\t0"))
        val r = LibCas.adoptCasCookies(http, cookieDump, "http://127.0.0.1:1/meta-local/opac/cas/rosetta")
        assertTrue("图书馆给了自己的会话 Cookie 才算登上：$r", r is LibCas.Outcome.Ok)
        assertEquals(
            "https://libspace.haut.edu.cn/meta-local/opac/cas/rosetta",
            (r as LibCas.Outcome.Ok).finalUrl
        )
    }

    @Test
    fun `isLibHost 不许被 service 参数里的域名骗到`() {
        assertTrue(LibCas.isLibHost("https://libspace.haut.edu.cn/meta-local/opac/cas/rosetta"))
        assertTrue("带端口也要认：${LibCas.hostOf("https://libspace.haut.edu.cn:443/x")}",
            LibCas.isLibHost("https://libspace.haut.edu.cn:443/meta-local/x"))
        assertFalse(
            "CAS 登录页的 service= 里就写着图书馆域名，拿 contains 判会把它当成登上了",
            LibCas.isLibHost(
                "https://mapp.haut.edu.cn/cas/login?service=" +
                    "https%3A%2F%2Flibspace.haut.edu.cn%3A443%2Fmeta-local%2Fopac%2Fcas%2Frosetta"
            )
        )
        assertFalse("后缀相同但域名不同不算：", LibCas.isLibHost("https://libspace.haut.edu.cn.evil.example/x"))
        assertFalse(LibCas.isLibHost(""))
        assertEquals("libspace.haut.edu.cn", LibCas.hostOf("https://user@libspace.haut.edu.cn:8443/a?b=c"))
    }

    @Test
    fun `adoptCasCookies 空文本与只有别域时收不到且不崩`() {
        // 空行表：连 Cookie 罐都不碰，直接如实说没有凭据
        val empty = probe()
        val r1 = LibCas.adoptCasCookies(empty, emptyList(), "http://127.0.0.1:1/entry")
        assertTrue("没有 CAS 行时要如实说没有凭据：$r1", r1 is LibCas.Outcome.Error)
        assertEquals("教务那边没有统一身份认证的凭据", (r1 as LibCas.Outcome.Error).message)
        assertEquals("没有 CAS 行时不该碰 Cookie 罐", 0, empty.restoreCalls.size)
        assertTrue(empty.snapshot().isEmpty())

        // dump 拆出来的空白行（末行往往是个空串）
        val blank = probe()
        val r2 = LibCas.adoptCasCookies(blank, listOf("", "   "), "http://127.0.0.1:1/entry")
        assertTrue(r2 is LibCas.Outcome.Error)
        assertEquals("教务那边没有统一身份认证的凭据", (r2 as LibCas.Outcome.Error).message)
        assertEquals(0, blank.restoreCalls.size)

        // 教务域 + 图书馆域两条（就是上面那份 dump 去掉 mapp）：同样一条都不收
        val otherOnly = probe()
        val r3 = LibCas.adoptCasCookies(
            otherOnly,
            listOf(
                "jwglxt.haut.edu.cn\t/jwglxt\tJSESSIONID\tqqq\t1234567890\n",
                "libspace.haut.edu.cn\t/\tJSESSIONID\txyz\t1234567890\n"
            ),
            "http://127.0.0.1:1/entry"
        )
        assertTrue("只有别域时收不到：$r3", r3 is LibCas.Outcome.Error)
        assertEquals("教务那边没有统一身份认证的凭据", (r3 as LibCas.Outcome.Error).message)
        assertEquals(0, otherOnly.restoreCalls.size)
        assertTrue(otherOnly.snapshot().isEmpty())
    }

    @Test
    fun `adoptCasCookies 把没登上与非图书馆域如实说出来`() {
        // 换手之后被踢回登录页：把 LibHttp 那句话原样带出来
        val kicked = probe()
        kicked.answer = NetResult.NeedLogin("需要先登录图书馆")
        val r1 = LibCas.adoptCasCookies(kicked, cookieDump, "http://127.0.0.1:1/entry")
        assertTrue(r1 is LibCas.Outcome.Error)
        assertEquals("需要先登录图书馆", (r1 as LibCas.Outcome.Error).message)

        // 最后停在别处（还在 CAS 上）：不许说成成功，也不许编一句学校没说过的话
        val stuck = probe()
        stuck.answer = NetResult.Ok(LibHttp.Page("https://mapp.haut.edu.cn/cas/login?service=x", "<html/>"))
        val r2 = LibCas.adoptCasCookies(stuck, cookieDump, "http://127.0.0.1:1/entry")
        assertTrue("停在 CAS 上必须报失败：$r2", r2 is LibCas.Outcome.Error)
        val msg = (r2 as LibCas.Outcome.Error).message
        assertTrue("要说清是教务状态这条路的失败：$msg", msg.contains("教务的登录状态还能用"))
        assertTrue("要把停在哪个地址说出来：$msg", msg.contains("mapp.haut.edu.cn/cas/login"))
        assertTrue("地址里的 query 不该原样抛给用户：$msg", !msg.contains("?service=x"))
    }

    @Test
    fun `adoptCasCookies 只读不写：喂进去的 dump 不改也不清`() {
        val http = probe()
        val input = ArrayList(cookieDump)
        LibCas.adoptCasCookies(http, input, "http://127.0.0.1:1/entry")
        assertEquals("调用方那份 dump 一个字都不许被改", cookieDump, input)
        // 图书馆域与教务域那两条仍然在调用方手里（没有从 dump 里被挪走）
        assertEquals(3, input.size)
    }

    /** `LoginApi.encodePassword` 是实例方法，只为了让两边实现能对一次答案 */
    private fun sessionStub() = SessionStore().open(1L, "202300000000", AccountEntity.DEFAULT_HOST)
}
