package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CookieText] 的单测。
 *
 * 这一页显示的是等同于账号的东西，所以每个判据都钉死在测试里：**掩码不许泄露长度**、
 * **复制默认不许带原值**、**认不出的行不许猜**。改动这一页之前先看这些用例。
 *
 * 2026-10-15 第二批起这一页上还有图书馆那两个平台，那部分的用例在文件末尾：两行摘要
 * （有会话 / 没会话 / 有 token 没 Cookie）、**token 只露前 8 位且不足 8 位时不补省略号**、
 * Cookie 值默认遮住、空列表不画假的明细、以及「清掉图书馆登录」那几句文案。
 *
 * 造 dump 文本一律用 [line] 拼（`joinToString("\t")`），不手写制表符转义 ——
 * 手写容易把 `\t` 写成空格，那样测试反而会在「分隔符不对」这种错上变绿。
 */
class CookieTextTest {

    private fun line(
        domain: String = "jwglxt.haut.edu.cn",
        path: String = "/jwglxt",
        name: String = "JSESSIONID",
        value: String = "ABC123",
        expires: String = "1799999999999"
    ): String = listOf(domain, path, name, value, expires).joinToString("\t")

    private fun row(
        domain: String = "jwglxt.haut.edu.cn",
        path: String = "/jwglxt",
        name: String = "JSESSIONID",
        value: String = "ABC123"
    ): CookieText.Row = CookieText.Row(domain, path, name, value, CookieText.isCredential(name))

    // ---------------------------------------------------------------- rows 解析

    @Test
    fun rowsParsesFiveColumns() {
        val text = line(domain = "sso.haut.edu.cn", path = "/cas", name = "CASTGC", value = "TGT-1", expires = "123")
        val rows = CookieText.rows(text)
        assertEquals(1, rows.size)
        assertEquals("sso.haut.edu.cn", rows[0].domain)
        assertEquals("/cas", rows[0].path)
        assertEquals("CASTGC", rows[0].name)
        assertEquals("TGT-1", rows[0].value)
        assertTrue(rows[0].sensitive)
    }

    @Test
    fun rowsKeepsOrderAcrossDomains() {
        val text = listOf(
            line(domain = "sso.haut.edu.cn", path = "/cas", name = "CASTGC", value = "TGT-1"),
            line(domain = "jwglxt.haut.edu.cn", path = "/jwglxt", name = "JSESSIONID", value = "S1"),
            line(domain = "jwglxt.haut.edu.cn", path = "/jwglxt", name = "route", value = "N1")
        ).joinToString("\n")
        val rows = CookieText.rows(text)
        assertEquals(3, rows.size)
        assertEquals("CASTGC", rows[0].name)
        assertEquals("JSESSIONID", rows[1].name)
        assertEquals("route", rows[2].name)
    }

    @Test
    fun rowsDropsLinesWithTooFewColumns() {
        val text = listOf(
            line(name = "JSESSIONID", value = "KEEP"),
            listOf("jwglxt.haut.edu.cn", "/jwglxt", "route").joinToString("\t"),
            listOf("jwglxt.haut.edu.cn", "/jwglxt", "route", "N1").joinToString("\t")
        ).joinToString("\n")
        val rows = CookieText.rows(text)
        assertEquals(1, rows.size)
        assertEquals("JSESSIONID", rows[0].name)
    }

    @Test
    fun rowsKeepsLineWithEmptyExpiry() {
        val text = line(name = "route", value = "N1", expires = "")
        val rows = CookieText.rows(text)
        assertEquals(1, rows.size)
        assertEquals("route", rows[0].name)
        assertEquals("N1", rows[0].value)
    }

    @Test
    fun rowsDropsLinesWithEmptyDomain() {
        val text = listOf(
            line(domain = "", name = "JSESSIONID", value = "DROP"),
            line(domain = "   ", name = "route", value = "DROP2"),
            line(domain = "jwglxt.haut.edu.cn", name = "route", value = "KEEP")
        ).joinToString("\n")
        val rows = CookieText.rows(text)
        assertEquals(1, rows.size)
        assertEquals("KEEP", rows[0].value)
    }

    @Test
    fun rowsDropsLinesWithEmptyName() {
        val text = listOf(
            line(name = "", value = "DROP"),
            line(name = "route", value = "KEEP")
        ).joinToString("\n")
        val rows = CookieText.rows(text)
        assertEquals(1, rows.size)
        assertEquals("KEEP", rows[0].value)
    }

    @Test
    fun rowsOfBlankTextIsEmpty() {
        assertEquals(0, CookieText.rows("").size)
        assertEquals(0, CookieText.rows("   ").size)
        assertEquals(0, CookieText.rows("\n\n").size)
    }

    @Test
    fun rowsMarksCredentialByFlagNotByDomain() {
        val text = listOf(
            line(domain = "jwglxt.haut.edu.cn", name = "JSESSIONID", value = "A"),
            line(domain = "jwglxt.haut.edu.cn", name = "lang", value = "zh_CN"),
            line(domain = "jwglxt.haut.edu.cn", name = "_ga", value = "GA1.2.3")
        ).joinToString("\n")
        val rows = CookieText.rows(text)
        assertEquals(3, rows.size)
        assertTrue(rows[0].sensitive)
        assertFalse(rows[1].sensitive)
        assertFalse(rows[2].sensitive)
    }

    // ---------------------------------------------------------------- isCredential

    @Test
    fun isCredentialMatchesKnownNames() {
        val names = listOf("JSESSIONID", "route", "CASTGC", "JSESSIONID_JWGLXT", "SERVERID", "rememberMe")
        for (n in names) {
            assertTrue("应该算登录凭据：$n", CookieText.isCredential(n))
        }
    }

    @Test
    fun isCredentialIgnoresAnalyticsAndPreferenceCookies() {
        // 统计与偏好类 Cookie 清掉之后登录照样有效，显示成「登录凭据」会误导用户
        val names = listOf("_ga", "_gid", "lang", "theme", "Hm_lvt_123", "userId")
        for (n in names) {
            assertFalse("不该算登录凭据：$n", CookieText.isCredential(n))
        }
    }

    @Test
    fun isCredentialMatchesSessionAndTokenSubstring() {
        assertTrue(CookieText.isCredential("XSESSION"))
        assertTrue(CookieText.isCredential("my_session_id"))
        assertTrue(CookieText.isCredential("access_token"))
        assertTrue(CookieText.isCredential("TOKEN"))
    }

    @Test
    fun isCredentialIgnoresCaseAndSurroundingSpaces() {
        assertTrue(CookieText.isCredential(" jsessionid "))
        assertTrue(CookieText.isCredential("Route"))
        assertTrue(CookieText.isCredential("castgc"))
    }

    @Test
    fun isCredentialOfBlankNameIsFalse() {
        assertFalse(CookieText.isCredential(""))
        assertFalse(CookieText.isCredential("   "))
    }

    // ---------------------------------------------------------------- mask 与显示

    @Test
    fun maskLengthDoesNotDependOnValueLength() {
        val short = CookieText.mask("a")
        val long = CookieText.mask("z".repeat(200))
        assertEquals(10, short.length)
        assertEquals(short.length, long.length)
        assertEquals(short, long)
    }

    @Test
    fun maskOfEmptyValueIsEmpty() {
        assertEquals("", CookieText.mask(""))
    }

    @Test
    fun shownValueMasksWhenCollapsed() {
        val r = row(value = "REAL-VALUE-123")
        val shown = CookieText.shownValue(r, reveal = false)
        assertEquals(CookieText.mask("REAL-VALUE-123"), shown)
        assertFalse(shown.contains("REAL"))
    }

    @Test
    fun shownValueRevealsOriginal() {
        val r = row(value = "REAL-VALUE-123")
        assertEquals("REAL-VALUE-123", CookieText.shownValue(r, reveal = true))
    }

    @Test
    fun shownValueSaysEmptyWhenRevealedAndBlank() {
        val r = row(value = "")
        assertEquals("（空值）", CookieText.shownValue(r, reveal = true))
        // 收起时仍然是空串（不给空值画圆点）
        assertEquals("", CookieText.shownValue(r, reveal = false))
    }

    // ---------------------------------------------------------------- group 与 summary

    @Test
    fun groupKeepsFirstAppearanceOrder() {
        val rows = listOf(
            row(domain = "b.edu.cn", name = "JSESSIONID"),
            row(domain = "a.edu.cn", name = "CASTGC"),
            row(domain = "b.edu.cn", name = "route")
        )
        val groups = CookieText.group(rows)
        assertEquals(2, groups.size)
        assertEquals("b.edu.cn", groups[0].first)
        assertEquals("a.edu.cn", groups[1].first)
        assertEquals(2, groups[0].second.size)
        assertEquals("JSESSIONID", groups[0].second[0].name)
        assertEquals("route", groups[0].second[1].name)
    }

    @Test
    fun groupOfEmptyListIsEmpty() {
        assertEquals(0, CookieText.group(emptyList<CookieText.Row>()).size)
    }

    @Test
    fun summaryOfEmptyTableSaysNoCookie() {
        assertEquals("本机现在没有保存任何 Cookie", CookieText.summary(emptyList()))
    }

    @Test
    fun summaryCountsDomainsRowsAndCredentials() {
        val rows = listOf(
            row(domain = "sso.haut.edu.cn", name = "CASTGC", value = "T"),
            row(domain = "jwglxt.haut.edu.cn", name = "JSESSIONID", value = "S"),
            row(domain = "jwglxt.haut.edu.cn", name = "route", value = "N"),
            row(domain = "jwglxt.haut.edu.cn", name = "lang", value = "zh_CN"),
            row(domain = "jwglxt.haut.edu.cn", name = "JSESSIONID_JWGLXT", value = "S2")
        )
        val text = CookieText.summary(rows)
        assertTrue(text, text.contains("2 个域"))
        assertTrue(text, text.contains("5 条"))
        assertTrue(text, text.contains("4 条是登录凭据"))
    }

    @Test
    fun summarySaysNoCredentialWhenNoneIsSensitive() {
        val rows = listOf(
            row(name = "lang", value = "zh_CN"),
            row(name = "_ga", value = "GA1")
        )
        val text = CookieText.summary(rows)
        assertTrue(text, text.contains("没有登录凭据"))
        assertFalse(text, text.contains("是登录凭据"))
    }

    // ---------------------------------------------------------------- 复制

    @Test
    fun copyBlockCollapsedHasNoOriginalValue() {
        val rows = listOf(
            row(domain = "jwglxt.haut.edu.cn", path = "/jwglxt", name = "JSESSIONID", value = "SECRET-VALUE"),
            row(domain = "sso.haut.edu.cn", path = "/cas", name = "CASTGC", value = "TGT-SECRET")
        )
        val block = CookieText.copyBlock(rows, reveal = false)
        assertFalse(block, block.contains("SECRET-VALUE"))
        assertFalse(block, block.contains("TGT-SECRET"))
        assertTrue(block, block.contains(CookieText.mask("SECRET-VALUE")))
    }

    @Test
    fun copyBlockCollapsedSaysValueHidden() {
        val block = CookieText.copyBlock(listOf(row()), reveal = false)
        assertTrue(block, block.contains("值已隐藏"))
        assertTrue(block, block.contains("jwglxt.haut.edu.cn/jwglxt JSESSIONID = "))
    }

    @Test
    fun copyBlockRevealedHasOriginalValueAndWarning() {
        val rows = listOf(row(name = "JSESSIONID", value = "SECRET-VALUE"))
        val block = CookieText.copyBlock(rows, reveal = true)
        assertTrue(block, block.contains("SECRET-VALUE"))
        assertTrue(block, block.contains("值已显示，注意不要泄露"))
    }

    @Test
    fun copyBlockOfEmptyTableSaysNoCookie() {
        assertEquals("本机现在没有保存任何 Cookie", CookieText.copyBlock(emptyList(), reveal = true))
    }

    // ---------------------------------------------------------------- 固定文案

    @Test
    fun sensitiveHintMentionsIdentityAndDoNotShare() {
        val hint = CookieText.sensitiveHint()
        assertTrue(hint, hint.contains("登录状态"))
        assertTrue(hint, hint.contains("身份"))
        assertTrue(hint, hint.contains("不要截图"))
    }

    @Test
    fun exportNoteSaysNotExportedAndNotLogged() {
        val note = CookieText.exportNote()
        assertTrue(note, note.contains("导出"))
        assertTrue(note, note.contains("日志"))
        assertTrue(note, note.contains("剪贴板"))
    }

    // ---------------------------------------------------------------- 图书馆与智慧空间

    private val OPAC_DOMAIN = "libspace.haut.edu.cn"
    private val WSLIB_DOMAIN = "wslib.haut.edu.cn"

    /** `LibHttp.snapshot()` 那个形状：一行一条、四列、制表符分隔 */
    private fun libLine(
        domain: String = OPAC_DOMAIN,
        path: String = "/meta-local/opac",
        name: String = "meta-opac.session",
        value: String = "S1"
    ): String = listOf(domain, path, name, value).joinToString("\t")

    private fun opacFacts(loggedIn: Boolean, lines: List<String>): CookieText.Facts =
        CookieText.Facts(domain = OPAC_DOMAIN, loggedIn = loggedIn, lines = lines)

    private fun wslibFacts(loggedIn: Boolean, lines: List<String>, token: String): CookieText.Facts =
        CookieText.Facts(domain = WSLIB_DOMAIN, loggedIn = loggedIn, lines = lines, token = token)

    /** 时间串里的冒号不算说明句的冒号（与 `PlatformLoginTextTest` 同一套口径） */
    private fun noColon(text: String): Boolean =
        !text.replace(Regex("\\d{1,2}:\\d{2}"), "").contains(':') && !text.contains('：')

    @Test
    fun `两行站点顺序固定先书目系统后智慧空间`() {
        val sites = CookieText.sites(opacFacts(false, emptyList()), wslibFacts(false, emptyList(), ""))
        assertEquals(2, sites.size)
        assertEquals("图书馆书目系统", sites[0].name)
        assertEquals("智慧空间", sites[1].name)
        assertEquals(CookieText.SITE_OPAC_NAME, sites[0].name)
        assertEquals(CookieText.SITE_WSLIB_NAME, sites[1].name)
    }

    @Test
    fun `有会话时两行摘要报条数与名字`() {
        val sites = CookieText.sites(
            opacFacts(true, listOf(libLine(name = "meta-opac.session", value = "S1"))),
            wslibFacts(
                true,
                listOf(libLine(domain = WSLIB_DOMAIN, path = "/stage-api", name = "JSESSIONID", value = "J1")),
                token = "z".repeat(184)
            )
        )
        assertEquals("1 条会话 Cookie · meta-opac.session", sites[0].summaryLines[0])
        assertEquals("已登录", sites[0].statusText)
        assertEquals("1 条会话 Cookie · JSESSIONID", sites[1].summaryLines[0])
        assertTrue(sites[1].summaryLines[1].contains("有 token"))
        assertEquals("已登录", sites[1].statusText)
    }

    @Test
    fun `没会话时两行摘要只说没有不报零条`() {
        val sites = CookieText.sites(opacFacts(false, emptyList()), wslibFacts(false, emptyList(), ""))
        assertEquals("没有会话 Cookie", sites[0].summaryLines[0])
        assertEquals("没登录", sites[0].statusText)
        assertEquals("没有会话 Cookie", sites[1].summaryLines[0])
        assertEquals("没有 token", sites[1].summaryLines[1])
        assertEquals("没登录", sites[1].statusText)
        assertFalse(sites[1].summaryLines[0], sites[1].summaryLines[0].contains("0 条"))
    }

    @Test
    fun `智慧空间有 token 却没有 Cookie 时也算登上了`() {
        // 智慧空间是 bearer token 那一套：登录成功可能一条 Cookie 也不落，这时不许说成没登录
        val sites = CookieText.sites(opacFacts(false, emptyList()), wslibFacts(true, emptyList(), "abcdefgh12345678"))
        assertEquals("已登录", sites[1].statusText)
        assertEquals("没有会话 Cookie", sites[1].summaryLines[0])
        assertTrue(sites[1].summaryLines[1].contains("有 token"))
    }

    @Test
    fun `要重新登的时候库里那几条 Cookie 照列不误`() {
        // 会话过期多半是 Cookie 还在但服务端不认：状态说没登录，内容照实列（不藏、不假装没有）
        val sites = CookieText.sites(
            opacFacts(false, listOf(libLine(name = "meta-opac.session", value = "S1"))),
            wslibFacts(false, emptyList(), "")
        )
        assertEquals("没登录", sites[0].statusText)
        assertEquals("1 条会话 Cookie · meta-opac.session", sites[0].summaryLines[0])
    }

    @Test
    fun `摘要里只列本站点自己域的 Cookie`() {
        // 统一身份认证 mapp 的 Cookie 会被 LibCas 搬进同一个罐：那不是书目系统自己的东西，
        // 判「登录没登录」用的也是这个域口径（LibHttp.hasHostCookies），内容必须同口径。
        val lines = listOf(
            libLine(domain = "mapp.haut.edu.cn", path = "/cas", name = "JSESSIONID", value = "CAS1"),
            libLine(domain = ".libspace.haut.edu.cn", path = "/meta-local/opac", name = "meta-opac.session", value = "S1")
        )
        val sites = CookieText.sites(opacFacts(true, lines), wslibFacts(false, emptyList(), ""))
        assertEquals(1, sites[0].cookies.size)
        assertEquals("meta-opac.session", sites[0].cookies[0].name)
        assertEquals("1 条会话 Cookie · meta-opac.session", sites[0].summaryLines[0])
    }

    @Test
    fun `域名尾巴像的别的域不许混进来`() {
        // 与 LibHttp 内部那份判据同一个规矩：卡在点的边界上，
        // evil-libspace.haut.edu.cn 不许命中 libspace.haut.edu.cn
        val lines = listOf(libLine(domain = "evil-libspace.haut.edu.cn", name = "meta-opac.session", value = "X"))
        val sites = CookieText.sites(opacFacts(false, lines), wslibFacts(false, emptyList(), ""))
        assertEquals(0, sites[0].cookies.size)
        assertEquals("没有会话 Cookie", sites[0].summaryLines[0])
    }

    @Test
    fun `名字列表按排好的顺序一条一条列`() {
        // 罐里是 `ConcurrentHashMap`，两次读出来顺序可能不一样 ⇒ 摘要与明细都要**排过序**
        // 才不会自己换位置。这里故意按乱序喂进去，断言出来是按「域 → 路径 → 名字」排好的
        // （`SERVERID` 排最前：大写字母的码点小于小写）。
        val lines = listOf(
            libLine(name = "route", value = "N1"),
            libLine(name = "meta-opac.session", value = "S1"),
            libLine(name = "SERVERID", value = "W1")
        )
        val sites = CookieText.sites(opacFacts(true, lines), wslibFacts(false, emptyList(), ""))
        assertEquals("3 条会话 Cookie · SERVERID、meta-opac.session、route", sites[0].summaryLines[0])
        // 明细行也按同一顺序（域 → 路径 → 名字）
        assertEquals(
            listOf("SERVERID", "meta-opac.session", "route"),
            sites[0].cookies.map { it.name }
        )
    }

    // ---------------------------------------------------------------- token 只露前 8 位

    @Test
    fun `token 只露前八位`() {
        assertEquals("abcdefgh…", CookieText.tokenHead("abcdefgh12345678"))
    }

    @Test
    fun `token 不足八位时原样回不补省略号`() {
        assertEquals("abc", CookieText.tokenHead("abc"))
        assertEquals("abcdefgh", CookieText.tokenHead("abcdefgh"))
        assertEquals("", CookieText.tokenHead(""))
        assertEquals("", CookieText.tokenHead("   "))
    }

    @Test
    fun `token 那一行报长度与前八位而且不含全文`() {
        val token = "abcdefgh" + "z".repeat(176)
        assertEquals(184, token.length)
        val line = CookieText.tokenSummary(token)
        assertTrue(line, line.contains("有 token（184 字符）"))
        assertTrue(line, line.contains("abcdefgh…"))
        assertFalse(line, line.contains(token))
    }

    @Test
    fun `短 token 那一行照实报它自己的长度`() {
        val line = CookieText.tokenSummary("abc")
        assertTrue(line, line.contains("3 字符"))
        assertTrue(line, line.contains("前 3 位"))
        assertTrue(line, line.contains("abc"))
    }

    @Test
    fun `没有 token 时只说没有`() {
        assertEquals("没有 token", CookieText.tokenSummary(""))
        assertEquals("没有 token", CookieText.tokenSummary("   "))
    }

    // ---------------------------------------------------------------- 四列解析与遮罩

    @Test
    fun `四列的 Cookie 行解析得出名字与值`() {
        val rows = CookieText.libRows(listOf(libLine(name = "meta-opac.session", value = "V1")))
        assertEquals(1, rows.size)
        assertEquals(OPAC_DOMAIN, rows[0].domain)
        assertEquals("/meta-local/opac", rows[0].path)
        assertEquals("meta-opac.session", rows[0].name)
        assertEquals("V1", rows[0].value)
        assertTrue(rows[0].sensitive)
    }

    @Test
    fun `图书馆这边列数不足或名字为空的行一律丢掉`() {
        val lines = listOf(
            listOf(OPAC_DOMAIN, "/meta-local/opac", "meta-opac.session").joinToString("\t"),
            listOf("", "/meta-local/opac", "meta-opac.session", "v").joinToString("\t"),
            listOf(OPAC_DOMAIN, "/meta-local/opac", "", "v").joinToString("\t"),
            "",
            "   ",
            libLine(name = "route", value = "KEEP")
        )
        val rows = CookieText.libRows(lines)
        assertEquals(1, rows.size)
        assertEquals("KEEP", rows[0].value)
    }

    @Test
    fun `空列表不画假的 Cookie 明细`() {
        assertEquals(0, CookieText.libRows(emptyList()).size)
        val sites = CookieText.sites(opacFacts(true, emptyList()), wslibFacts(true, emptyList(), token = "t"))
        // 两行站点本身照画（那是这一页新增的两行），但底下一条明细都不许补
        assertEquals(2, sites.size)
        assertEquals(0, sites[0].cookies.size)
        assertEquals(0, sites[1].cookies.size)
    }

    @Test
    fun `Cookie 值默认遮住而展开是原文`() {
        val row = CookieText.libRows(listOf(libLine(name = "meta-opac.session", value = "REAL-VALUE-9")))[0]
        val hidden = CookieText.shownValue(row, reveal = false)
        assertEquals(CookieText.mask("REAL-VALUE-9"), hidden)
        assertFalse(hidden, hidden.contains("REAL"))
        assertEquals("REAL-VALUE-9", CookieText.shownValue(row, reveal = true))
    }

    // ---------------------------------------------------------------- 清掉图书馆登录那几句

    @Test
    fun `图书馆那几句给用户看的话都不写冒号`() {
        val sites = CookieText.sites(
            opacFacts(true, listOf(libLine())),
            wslibFacts(
                true,
                listOf(libLine(domain = WSLIB_DOMAIN, path = "/stage-api", name = "JSESSIONID", value = "J1")),
                token = "abcdefgh12345678"
            )
        )
        val texts = ArrayList<String>()
        for (s in sites) {
            texts += s.name
            texts += s.statusText
            texts += s.summaryLines
        }
        texts += CookieText.independenceNote()
        texts += CookieText.forgetNote()
        texts += CookieText.forgetButton()
        texts += CookieText.forgetTitle()
        texts += CookieText.forgetConfirm()
        texts += CookieText.forgetDone()
        texts += CookieText.noAccountNote()
        for (t in texts) assertTrue("这一句里出现了冒号：" + t, noColon(t))
    }

    @Test
    fun `图书馆那几句里没有半角双引号也没有加粗记号`() {
        val texts = listOf(
            CookieText.independenceNote(),
            CookieText.forgetNote(),
            CookieText.forgetButton(),
            CookieText.forgetTitle(),
            CookieText.forgetConfirm(),
            CookieText.forgetDone(),
            CookieText.noAccountNote(),
            CookieText.cookiesSummary(emptyList()),
            CookieText.tokenSummary("")
        )
        for (t in texts) {
            assertFalse("出现了半角双引号：" + t, t.contains(34.toChar()))
            assertFalse("出现了加粗记号：" + t, t.contains("**"))
        }
    }

    @Test
    fun `三件独立那句话与关于页同一个口径`() {
        val note = CookieText.independenceNote()
        assertTrue(note, note.contains("三件独立的东西"))
        assertTrue(note, note.contains("一份过期不会带着另外两份一起掉"))
        assertTrue(note, note.contains("按账号分开存在本机"))
        assertTrue(note, note.contains("智慧空间"))
    }

    @Test
    fun `清掉那颗按钮的说明与确认弹窗都说了该说的话`() {
        val note = CookieText.forgetNote()
        assertTrue(note, note.contains("只清图书馆这两套凭据"))
        assertTrue(note, note.contains("不动教务的会话"))
        assertTrue(note, note.contains("保险柜"))
        assertEquals("清掉图书馆登录", CookieText.forgetButton())
        assertEquals("清掉图书馆登录", CookieText.forgetTitle())
        val confirm = CookieText.forgetConfirm()
        assertTrue(confirm, confirm.contains("查书"))
        assertTrue(confirm, confirm.contains("不需要登录"))
        assertTrue(confirm, confirm.contains("智慧空间"))
        assertTrue(confirm, confirm.contains("约座位"))
        assertTrue(confirm, confirm.contains("重新登"))
        assertTrue(CookieText.forgetDone(), CookieText.forgetDone().contains("已经清掉"))
    }
}
