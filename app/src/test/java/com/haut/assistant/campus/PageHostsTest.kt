package com.haut.assistant.campus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学习平台三家（ITEST / U校园 / 学堂在线）这一批的纯逻辑：
 * 域名白名单 [PageHosts] 与凭据复制 [PlatformCred]。
 *
 * 这两块原来都是「写着但没人用」或者「根本没写」：
 * ①内嵌页只认 `haut.edu.cn` / `chaoxing.com` / `chaoxing.cn`，学习平台登录一跳
 * 去 `sso.unipus.cn` 就被踢进系统浏览器；
 * ②三页在 [XgxtPages.PLATFORM_LIST] 里定义好了，界面上一个入口都没有。
 * 第二条没法单测（是「有引用」这种结构事实），所以用一个源码扫描钉住。
 */
class PageHostsTest {

    // ── 域名白名单 ────────────────────────────────────────────────────────

    @Test
    fun defaultHostsApplyWhenPageDeclaresNothing() {
        assertTrue(PageHosts.allows(emptyList(), "xgxt.haut.edu.cn"))
        assertTrue(PageHosts.allows(emptyList(), "office.chaoxing.com"))
        assertTrue(PageHosts.allows(emptyList(), "chaoxing.cn"))
        assertFalse(PageHosts.allows(emptyList(), "itestcloud.unipus.cn"))
    }

    @Test
    fun pageHostsReplaceDefaultsInsteadOfAddingToThem() {
        // 学习平台页只声明 unipus：学校域名不该在这页里算自己人
        assertTrue(PageHosts.allows(PageHosts.UNIPUS, "itestcloud.unipus.cn"))
        assertTrue(PageHosts.allows(PageHosts.UNIPUS, "sso.unipus.cn"))
        assertTrue(PageHosts.allows(PageHosts.UNIPUS, "uai.unipus.cn"))
        assertFalse(PageHosts.allows(PageHosts.UNIPUS, "xgxt.haut.edu.cn"))
    }

    @Test
    fun suffixMatchRespectsDotBoundary() {
        // evil-unipus.cn 与 unipus.cn 只是前缀相像，绝不能放行
        assertFalse(PageHosts.allows(PageHosts.UNIPUS, "evil-unipus.cn"))
        assertFalse(PageHosts.allows(PageHosts.UNIPUS, "unipus.cn.evil.com"))
        assertTrue(PageHosts.allows(PageHosts.UNIPUS, "unipus.cn"))
        assertTrue(PageHosts.allows(PageHosts.XUETANGX, "www.xuetangx.com"))
        assertFalse(PageHosts.allows(PageHosts.XUETANGX, "xuetangx.com.cn"))
    }

    @Test
    fun emptyHostIsNeverOurs() {
        assertFalse(PageHosts.allows(emptyList(), ""))
        assertFalse(PageHosts.allows(PageHosts.UNIPUS, "   "))
    }

    @Test
    fun hostComparisonIsCaseInsensitive() {
        assertTrue(PageHosts.allows(PageHosts.UNIPUS, "SSO.UNIPUS.CN"))
        assertTrue(PageHosts.allows(listOf("XueTangX.com"), "www.xuetangx.com"))
    }

    @Test
    fun blankEntryInListIsIgnored() {
        // 空串在裸 endsWith 下会命中一切，这里必须被跳过
        assertFalse(PageHosts.allows(listOf("", "  "), "anything.example.com"))
    }

    // ── 从 URL 里取主机名 ─────────────────────────────────────────────────

    @Test
    fun hostOfHandlesPortRouteAndPath() {
        assertEquals("sso.unipus.cn", PageHosts.hostOf("https://sso.unipus.cn/sso/login?x=1"))
        assertEquals("itestcloud.unipus.cn", PageHosts.hostOf("https://itestcloud.unipus.cn:8443/itest/s/exam"))
        assertEquals("www.xuetangx.com", PageHosts.hostOf("https://www.xuetangx.com/my-courses/current#/a/b"))
        assertEquals("xgxt.haut.edu.cn", PageHosts.hostOf("http://XGXT.haut.edu.cn/xsqj"))
    }

    @Test
    fun hostOfReturnsEmptyWhenThereIsNoScheme() {
        assertEquals("", PageHosts.hostOf(""))
        assertEquals("", PageHosts.hostOf("itestcloud.unipus.cn/itest"))
        assertEquals("", PageHosts.hostOf("about:blank"))
    }

    // ── 剪贴板自动清理 ────────────────────────────────────────────────────

    @Test
    fun clearOnlyOwnTextAfterTtl() {
        val mine = "114514Abgr"
        assertTrue(PlatformCred.shouldClear(0L, PlatformCred.CLEAR_MS, mine, mine))
        assertFalse(PlatformCred.shouldClear(0L, PlatformCred.CLEAR_MS - 1, mine, mine))
    }

    @Test
    fun clearLeavesForeignClipboardAlone() {
        val at = 1_000L
        // 用户中途复制了别的东西：不能被我抹掉
        assertFalse(PlatformCred.shouldClear(at, at + PlatformCred.CLEAR_MS, "别的文字", "114514Abgr"))
        assertFalse(PlatformCred.shouldClear(at, at + PlatformCred.CLEAR_MS, "", "114514Abgr"))
    }

    @Test
    fun clearIsSkippedWhenNothingWasCopiedOrClockWentBack() {
        assertFalse(PlatformCred.shouldClear(0L, PlatformCred.CLEAR_MS, "", ""))
        // 时钟被往回拨：不能一复制就清
        assertFalse(PlatformCred.shouldClear(10_000L, 5_000L, "abc", "abc"))
    }

    // ── 文案 ─────────────────────────────────────────────────────────────

    @Test
    fun hintDistinguishesFourStates() {
        val none = PlatformCred.hint(false, false)
        val phoneOnly = PlatformCred.hint(true, false)
        val pwdOnly = PlatformCred.hint(false, true)
        val ready = PlatformCred.hint(true, true)
        assertEquals(4, setOf(none, phoneOnly, pwdOnly, ready).size)
        assertTrue(none.contains("统一登录"))
        assertTrue(phoneOnly.contains("密码还没存") || phoneOnly.contains("这个平台的密码"))
        assertTrue(ready.contains("60 秒"))
    }

    @Test
    fun copiedNoteNamesTheThingAndTheTtl() {
        val a = PlatformCred.copiedNote("手机号")
        val b = PlatformCred.copiedNote("密码")
        assertTrue(a.contains("手机号"))
        assertTrue(b.contains("密码"))
        assertTrue(a.contains("60 秒") && b.contains("60 秒"))
    }

    // ── 结构事实：三页真接上了 ────────────────────────────────────────────

    @Test
    fun twoRemainingPlatformPagesDeclareHostsAndCredKey() {
        val src = source("app/src/main/java/com/haut/assistant/campus/XgxtPages.kt")
        assertEquals(3, countOf(src, "inAppHosts = PageHosts."))
        assertEquals(3, countOf(src, "credKey = \""))
        listOf("credKey = \"itest\"", "credKey = \"xt\"", "credKey = \"unipus\"")
            .forEach { assertTrue("缺 $it", src.contains(it)) }
        assertTrue(src.contains("inAppHosts = PageHosts.UNIPUS"))
        // 只数「赋值行」：KDoc 里也写了这个字段名，带空格的都算会把注释数进来。
        // 源文件是 CRLF，先把行尾归一化再按行数，否则 "false\n" 一条也匹配不上。
        assertEquals(10, countOf(src.replace("\r\n", "\n"), "sendXxtCookie = false\n"))
        assertTrue(src.contains("inAppHosts = PageHosts.XUETANGX"))
    }

    @Test
    fun webViewUsesThePageHostsInsteadOfHardcodedSuffixes() {
        val src = source("app/src/main/java/com/haut/assistant/ui/EmbeddedWebScreen.kt")
        assertTrue("内嵌页必须走 PageHosts.allows", src.contains("PageHosts.allows(page.inAppHosts, h)"))
        // 写死的三个后缀必须已经删干净，否则学习平台还是会被踢出去
        assertFalse(src.contains("h.endsWith(\"haut.edu.cn\")"))
        assertFalse(src.contains("h.endsWith(\"chaoxing.com\")"))
        assertTrue("凭据栏要接上", src.contains("CredBar("))
        // 学习平台的页不许把学习通 Cookie 喂过去（Shell 里按 sendXxtCookie 分路）
        val shell = source("app/src/main/java/com/haut/assistant/ui/Shell.kt")
        assertTrue(shell.contains("page.sendXxtCookie"))
    }

    @Test
    fun schoolWebScreenListsThePlatforms() {
        val src = source("app/src/main/java/com/haut/assistant/ui/SchoolWebScreen.kt")
        assertTrue(
            "「校内网页」必须给学习平台一组，否则三页没有入口",
            src.contains("\"学习平台\" to XgxtPages.PLATFORM_LIST")
        )
    }

    // ── 工具 ─────────────────────────────────────────────────────────────

    private fun countOf(text: String, needle: String): Int {
        var i = 0
        var n = 0
        while (true) {
            val at = text.indexOf(needle, i)
            if (at < 0) return n
            n += 1
            i = at + needle.length
        }
    }

    /** 读仓库里的源码。测试的工作目录是 `app/` 或仓库根，往上一直找到文件为止。 */
    private fun source(rel: String): String {
        var d: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (d != null) {
            val f = File(d, rel)
            if (f.isFile) return f.readText()
            d = d.parentFile
        }
        throw AssertionError("找不到源码：$rel")
    }
}
