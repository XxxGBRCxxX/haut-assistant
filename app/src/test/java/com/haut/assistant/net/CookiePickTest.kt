package com.haut.assistant.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CookiePick 的对照测试。
 *
 * 这里刻意把河工大真实的两套 Cookie 写死在常量里（CAS 的 `/sso` 与教务的 `/jwglxt`
 * 各一份同名 JSESSIONID），因为这套逻辑出错时的表现不是崩，是「登录转了两圈又跳回登录页」，
 * 现场根本看不出是哪一条 Cookie 挑错了 —— 只能靠单测把它钉死在这里。
 */
class CookiePickTest {

    /** CAS 那份：域与业务域不同，路径也短 */
    private val sso = "JSESSIONID=sso-token; Path=/sso; HttpOnly"

    /** 教务那份：业务请求要的就是它 */
    private val jwglxt = "JSESSIONID=jw-token; Path=/jwglxt; HttpOnly"

    // ---------- 一、domainMatches ----------

    @Test
    fun `domainMatches 命中同域与子域`() {
        assertTrue(CookiePick.domainMatches("jwglxt.haut.edu.cn", ".haut.edu.cn"))
        assertTrue(CookiePick.domainMatches("jwglxt.haut.edu.cn", "jwglxt.haut.edu.cn"))
        assertTrue(CookiePick.domainMatches("sso.haut.edu.cn", ".haut.edu.cn"))
        // 本文件写明的说法：去掉前导点后与 host 完全相等，也算命中
        assertTrue(CookiePick.domainMatches("haut.edu.cn", ".haut.edu.cn"))
    }

    @Test
    fun `domainMatches 大小写不敏感`() {
        assertTrue(CookiePick.domainMatches("Jwglxt.HAUT.edu.CN", ".haut.EDU.cn"))
        assertTrue(CookiePick.domainMatches("jwglxt.haut.edu.cn", "JWGLXT.HAUT.EDU.CN"))
        assertTrue(CookiePick.domainMatches("  jwglxt.haut.edu.cn  ", " .haut.edu.cn "))
    }

    @Test
    fun `domainMatches 不吃后缀骗子`() {
        assertFalse(CookiePick.domainMatches("evil-haut.edu.cn", ".haut.edu.cn"))
        assertFalse(CookiePick.domainMatches("evil-haut.edu.cn", "haut.edu.cn"))
        assertFalse(CookiePick.domainMatches("evilhaut.edu.cn", ".haut.edu.cn"))
        assertFalse(CookiePick.domainMatches("haut.edu.cn.evil.com", ".haut.edu.cn"))
    }

    @Test
    fun `domainMatches 不吃别的域`() {
        assertFalse(CookiePick.domainMatches("sso.haut.edu.cn", ".jwglxt.haut.edu.cn"))
        assertFalse(CookiePick.domainMatches("haut.edu.cn", ".jwglxt.haut.edu.cn"))
        assertFalse(CookiePick.domainMatches("haut.edu.com", ".haut.edu.cn"))
    }

    @Test
    fun `domainMatches 空串与只有一个点都回 false`() {
        assertFalse(CookiePick.domainMatches("", ".haut.edu.cn"))
        assertFalse(CookiePick.domainMatches("jwglxt.haut.edu.cn", ""))
        assertFalse(CookiePick.domainMatches("jwglxt.haut.edu.cn", "."))
        assertFalse(CookiePick.domainMatches("   ", "   "))
    }

    // ---------- 二、pathMatches ----------

    @Test
    fun `pathMatches 前缀命中`() {
        assertTrue(CookiePick.pathMatches("/jwglxt/xtgl/xxx", "/jwglxt"))
        assertTrue(CookiePick.pathMatches("/jwglxt", "/jwglxt"))
        assertTrue(CookiePick.pathMatches("/sso", "/sso"))
    }

    @Test
    fun `pathMatches 不命中别的路径`() {
        assertFalse(CookiePick.pathMatches("/sso", "/jwglxt"))
        assertFalse(CookiePick.pathMatches("/jwglxt", "/sso"))
        assertFalse(CookiePick.pathMatches("/xtgl", "/jwglxt"))
    }

    @Test
    fun `pathMatches 空值按根路径算`() {
        assertTrue(CookiePick.pathMatches("/jwglxt/xtgl", ""))
        assertTrue(CookiePick.pathMatches("/jwglxt/xtgl", "   "))
        assertTrue(CookiePick.pathMatches("", ""))
        assertFalse(CookiePick.pathMatches("", "/jwglxt"))
        // 畸形值少写前导斜杠时补一个，否则这条 Cookie 永远匹配不上
        assertTrue(CookiePick.pathMatches("jwglxt/xtgl", "jwglxt"))
        assertTrue(CookiePick.pathMatches("/jwglxt/xtgl", " jwglxt "))
    }

    @Test
    fun `pathMatches 根路径匹配本域一切路径`() {
        assertTrue(CookiePick.pathMatches("/anything/at/all", "/"))
        assertTrue(CookiePick.pathMatches("/", "/"))
    }

    // ---------- 三、pick 与 pickEntry ----------

    @Test
    fun `pathHint 决定同名 JSESSIONID 取哪一份`() {
        val headers = listOf(sso, jwglxt)
        assertEquals("jw-token", CookiePick.pick(headers, "JSESSIONID", "/jwglxt"))
        assertEquals("sso-token", CookiePick.pick(headers, "JSESSIONID", "/sso"))
        // 头里两条的先后顺序不该影响结果
        assertEquals("jw-token", CookiePick.pick(listOf(jwglxt, sso), "JSESSIONID", "/jwglxt"))
        assertEquals("sso-token", CookiePick.pick(listOf(jwglxt, sso), "JSESSIONID", "/sso"))
    }

    @Test
    fun `不给 pathHint 时取 path 最长的那一份`() {
        // /jwglxt 比 /sso 长，所以业务那份胜出（不是靠数组顺序）
        assertEquals("jw-token", CookiePick.pick(listOf(sso, jwglxt), "JSESSIONID"))
        assertEquals("jw-token", CookiePick.pick(listOf(jwglxt, sso), "JSESSIONID"))
        assertEquals("/jwglxt", CookiePick.pickEntry(listOf(sso, jwglxt), "JSESSIONID")?.path)
    }

    @Test
    fun `path 长度相同时取先出现的那一份`() {
        val a = "JSESSIONID=aaa; Path=/aaa"
        val b = "JSESSIONID=bbb; Path=/bbb"
        assertEquals("aaa", CookiePick.pick(listOf(a, b), "JSESSIONID"))
        assertEquals("bbb", CookiePick.pick(listOf(b, a), "JSESSIONID"))
        assertEquals("/aaa", CookiePick.pickEntry(listOf(a, b), "JSESSIONID")?.path)
        assertEquals("/bbb", CookiePick.pickEntry(listOf(b, a), "JSESSIONID")?.path)
        // 带 hint 但既不精确也不前缀时，回退也走同一条最长路径规则
        assertEquals("aaa", CookiePick.pick(listOf(a, b), "JSESSIONID", "/login"))
        assertEquals("bbb", CookiePick.pick(listOf(b, a), "JSESSIONID", "/login"))
    }

    @Test
    fun `精确匹配优先于前缀匹配`() {
        val deep = "JSESSIONID=deep-token; Path=/jwglxt/xtgl"
        // 更长的 /jwglxt/xtgl 在前在后，hint 为 /jwglxt 时都必须取精确的那份
        assertEquals("jw-token", CookiePick.pick(listOf(deep, jwglxt), "JSESSIONID", "/jwglxt"))
        assertEquals("jw-token", CookiePick.pick(listOf(jwglxt, deep), "JSESSIONID", "/jwglxt"))
    }

    @Test
    fun `前缀匹配能命中更深的路径`() {
        val deep = "JSESSIONID=deep-token; Path=/jwglxt/xtgl"
        assertEquals("deep-token", CookiePick.pick(listOf(sso, deep), "JSESSIONID", "/jwglxt"))
        assertEquals("/jwglxt/xtgl", CookiePick.pickEntry(listOf(sso, deep), "JSESSIONID", "/jwglxt")?.path)
    }

    @Test
    fun `都不匹配时回退到最长 path`() {
        val a = "JSESSIONID=aaa; Path=/sso"
        val b = "JSESSIONID=bbb; Path=/jwglxt/xtgl"
        assertEquals("bbb", CookiePick.pick(listOf(a, b), "JSESSIONID", "/login"))
        assertEquals("bbb", CookiePick.pick(listOf(b, a), "JSESSIONID", "/login"))
    }

    @Test
    fun `没有同名 Cookie 时回 null`() {
        assertNull(CookiePick.pick(listOf(sso, jwglxt), "CASTGC"))
        assertNull(CookiePick.pickEntry(listOf(sso, jwglxt), "CASTGC"))
        assertNull(CookiePick.pick(listOf("CASTGC=ticket; Path=/cas"), "JSESSIONID"))
        // Cookie 名区分大小写：jsessionid 不是 JSESSIONID
        assertNull(CookiePick.pick(listOf("jsessionid=lower; Path=/jwglxt"), "JSESSIONID"))
        assertNull(CookiePick.pick(emptyList(), ""))
    }

    @Test
    fun `没有 Path 属性时按根路径算`() {
        val e = CookiePick.pickEntry(listOf("JSESSIONID=nopath"), "JSESSIONID")
        assertEquals("/", e?.path)
        assertEquals("nopath", e?.value)
        assertEquals("nopath", CookiePick.pick(listOf("JSESSIONID=nopath"), "JSESSIONID", "/"))
        // hint 落在根路径之外时，回退规则把它保下来，而不是当成没取到
        assertEquals("nopath", CookiePick.pick(listOf("JSESSIONID=nopath"), "JSESSIONID", "/jwglxt"))
        // 只有属性没有 Path 也一样
        assertEquals("/", CookiePick.pickEntry(listOf("JSESSIONID=x; HttpOnly; Secure"), "JSESSIONID")?.path)
    }

    @Test
    fun `属性名大小写不敏感`() {
        assertEquals("jw-token", CookiePick.pick(listOf("JSESSIONID=jw-token; path=/jwglxt"), "JSESSIONID", "/jwglxt"))
        assertEquals("jw-token", CookiePick.pick(listOf("JSESSIONID=jw-token; PATH=/jwglxt"), "JSESSIONID", "/jwglxt"))
        assertEquals("jw-token", CookiePick.pick(listOf("JSESSIONID=jw-token; PaTh = /jwglxt"), "JSESSIONID", "/jwglxt"))
    }

    @Test
    fun `值里含等号要整段保留`() {
        assertEquals("a=b", CookiePick.pick(listOf("JSESSIONID=a=b; Path=/jwglxt"), "JSESSIONID", "/jwglxt"))
        assertEquals("YWJjZA==", CookiePick.pick(listOf("JSESSIONID=YWJjZA==; Path=/jwglxt"), "JSESSIONID"))
        assertEquals("YWJjZA==", CookiePick.pickEntry(listOf("JSESSIONID=YWJjZA==; Path=/jwglxt"), "JSESSIONID")?.value)
    }

    @Test
    fun `空数组空白条目与只有名字的条目都不抛异常`() {
        assertNull(CookiePick.pick(emptyList(), "JSESSIONID"))
        assertNull(CookiePick.pickEntry(emptyList(), "JSESSIONID", "/jwglxt"))
        val junk = listOf("", "   ", "; ; ;", "JSESSIONID", "=abc", "JSESSIONID=", "   ;; ", "JSESSIONID=; Path=/jwglxt")
        assertNull(CookiePick.pick(junk, "JSESSIONID"))
        assertNull(CookiePick.pickEntry(junk, "JSESSIONID", "/jwglxt"))
        // 垃圾里夹一条好的，好的照样要挑出来
        val mixed = junk + "JSESSIONID=good; Path=/jwglxt"
        assertEquals("good", CookiePick.pick(mixed, "JSESSIONID", "/jwglxt"))
        assertEquals("/jwglxt", CookiePick.pickEntry(mixed, "JSESSIONID", "/jwglxt")?.path)
    }

    @Test
    fun `空值的 Set-Cookie 当成删 Cookie 不当成值`() {
        assertNull(CookiePick.pick(listOf("JSESSIONID=; Path=/jwglxt; Max-Age=0; HttpOnly"), "JSESSIONID", "/jwglxt"))
        assertNull(CookiePick.pickEntry(listOf("JSESSIONID= ; Path=/jwglxt"), "JSESSIONID"))
        // 删旧的那条之后，新下发的那条仍然是唯一候选
        assertEquals(
            "fresh",
            CookiePick.pick(listOf("JSESSIONID=; Path=/jwglxt; Max-Age=0", "JSESSIONID=fresh; Path=/jwglxt"), "JSESSIONID", "/jwglxt"),
        )
    }

    @Test
    fun `pick 与 pickEntry 永远一致`() {
        val headers = listOf(sso, jwglxt, "CASTGC=ticket; Path=/sso", "   ", "JSESSIONID=; Path=/sso")
        for (hint in listOf(null, "/sso", "/jwglxt", "/login", "")) {
            assertEquals(CookiePick.pickEntry(headers, "JSESSIONID", hint)?.value, CookiePick.pick(headers, "JSESSIONID", hint))
            assertEquals(CookiePick.pickEntry(headers, "CASTGC", hint)?.value, CookiePick.pick(headers, "CASTGC", hint))
        }
    }

    @Test
    fun `pickEntry 认得 Domain 属性，没写就是空串`() {
        val e = CookiePick.pickEntry(listOf("JSESSIONID=jw; Domain=.haut.edu.cn; Path=/jwglxt"), "JSESSIONID")
        assertEquals(".haut.edu.cn", e?.domain)
        assertTrue(CookiePick.domainMatches("jwglxt.haut.edu.cn", e?.domain ?: ""))
        // 头里没写 Domain 时不编一个域出来，空串在 domainMatches 里谁都不匹配
        val bare = CookiePick.pickEntry(listOf("JSESSIONID=jw; Path=/jwglxt"), "JSESSIONID")
        assertEquals("", bare?.domain)
        assertFalse(CookiePick.domainMatches("jwglxt.haut.edu.cn", bare?.domain ?: ""))
    }

    // ---------- 四、sortForRequest 与 headerFor ----------

    @Test
    fun `sortForRequest 最长 path 在前`() {
        val entries = listOf(
            Entry("jwglxt.haut.edu.cn", "/", "root", "1"),
            Entry("jwglxt.haut.edu.cn", "/jwglxt/xtgl", "deep", "2"),
            Entry("jwglxt.haut.edu.cn", "/jwglxt", "mid", "3"),
        )
        val sorted = CookiePick.sortForRequest(entries, "jwglxt.haut.edu.cn", "/jwglxt/xtgl/xxx")
        assertEquals(listOf("deep", "mid", "root"), sorted.map { it.name })
    }

    @Test
    fun `sortForRequest 同长度按 name 升序`() {
        val entries = listOf(
            Entry(".haut.edu.cn", "/jwglxt", "zeta", "z"),
            Entry(".haut.edu.cn", "/jwglxt", "alpha", "a"),
        )
        assertEquals(listOf("alpha", "zeta"), CookiePick.sortForRequest(entries, "jwglxt.haut.edu.cn", "/jwglxt/x").map { it.name })
    }

    @Test
    fun `sortForRequest 过滤掉域与路径不匹配的条目`() {
        val entries = listOf(
            Entry(".haut.edu.cn", "/jwglxt", "keep", "1"),
            Entry(".other.edu.cn", "/jwglxt", "wrongDomain", "2"),
            Entry(".haut.edu.cn", "/sso", "wrongPath", "3"),
        )
        assertEquals(listOf("keep"), CookiePick.sortForRequest(entries, "jwglxt.haut.edu.cn", "/jwglxt/xtgl").map { it.name })
        assertEquals(listOf("wrongPath"), CookiePick.sortForRequest(entries, "sso.haut.edu.cn", "/sso").map { it.name })
        // 域是空串的条目谁都不匹配，不许当万能通配符
        assertEquals(emptyList<String>(), CookiePick.sortForRequest(listOf(Entry("", "/", "noDomain", "9")), "jwglxt.haut.edu.cn", "/").map { it.name })
    }

    @Test
    fun `sortForRequest 不看 expiresAt`() {
        val expired = Entry(".haut.edu.cn", "/jwglxt", "JSESSIONID", "old", expiresAt = 1L)
        val live = Entry(".haut.edu.cn", "/jwglxt", "JSESSIONID", "new", expiresAt = Long.MAX_VALUE)
        assertEquals(listOf("JSESSIONID", "JSESSIONID"), CookiePick.sortForRequest(listOf(expired, live), "jwglxt.haut.edu.cn", "/jwglxt").map { it.name })
        assertEquals("old", CookiePick.headerFor(listOf(expired), "jwglxt.haut.edu.cn", "/jwglxt")?.substringAfter('='))
    }

    @Test
    fun `headerFor 拼接顺序与 null 分支`() {
        assertNull(CookiePick.headerFor(emptyList(), "jwglxt.haut.edu.cn", "/jwglxt"))
        assertNull(CookiePick.headerFor(listOf(Entry(".other.edu.cn", "/", "a", "1")), "jwglxt.haut.edu.cn", "/"))
        assertNull(CookiePick.headerFor(listOf(Entry(".haut.edu.cn", "/sso", "a", "1")), "jwglxt.haut.edu.cn", "/jwglxt"))
        val entries = listOf(
            Entry(".haut.edu.cn", "/", "CASTGC", "ticket"),
            Entry(".haut.edu.cn", "/jwglxt", "JSESSIONID", "jw"),
        )
        assertEquals("JSESSIONID=jw; CASTGC=ticket", CookiePick.headerFor(entries, "jwglxt.haut.edu.cn", "/jwglxt/xtgl"))
    }

    @Test
    fun `headerFor 同名 Cookie 排最前的是最长匹配的那一份`() {
        val entries = listOf(
            Entry(".haut.edu.cn", "/sso", "JSESSIONID", "sso-token"),
            Entry(".haut.edu.cn", "/", "JSESSIONID", "root-token"),
            Entry(".haut.edu.cn", "/jwglxt", "JSESSIONID", "jw-token"),
        )
        // 业务请求：/sso 那条路径不匹配，剩下的两条里最长匹配的教务那份排在最前面 ——
        // 这正是「转两圈跳回登录页」要避免的
        assertEquals("JSESSIONID=jw-token; JSESSIONID=root-token", CookiePick.headerFor(entries, "jwglxt.haut.edu.cn", "/jwglxt/xtgl"))
        // 走 CAS 那条路时反过来：教务那份不该出现
        assertEquals("JSESSIONID=sso-token; JSESSIONID=root-token", CookiePick.headerFor(entries, "sso.haut.edu.cn", "/sso/cas"))
    }
}
