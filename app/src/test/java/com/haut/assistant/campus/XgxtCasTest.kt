package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [XgxtCas.headerOf]：把 CookieJar 快照拼成请求头。
 *
 * 这一条最容易出「登上了却还是没权限」的鬼故事：多带了别的域、或者同名留了旧值。
 */
class XgxtCasTest {

    private fun line(domain: String, path: String, name: String, value: String) =
        listOf(domain, path, name, value).joinToString("\t")

    @Test
    fun keepsOnlyHautDomains() {
        val lines = listOf(
            line("xgxt.haut.edu.cn", "/", "_uid", "261070100612"),
            line("mapp.haut.edu.cn", "/", "CASTGC", "TGT-1"),
            line("passport2.chaoxing.com", "/", "JSESSIONID", "abc")
        )
        val h = XgxtCas.headerOf(lines)
        assertEquals("_uid=261070100612; CASTGC=TGT-1", h)
    }

    @Test
    fun laterValueWins() {
        val lines = listOf(
            line("xgxt.haut.edu.cn", "/", "JSESSIONID", "old"),
            line("xgxt.haut.edu.cn", "/xsxt", "JSESSIONID", "new")
        )
        assertEquals("JSESSIONID=new", XgxtCas.headerOf(lines))
    }

    @Test
    fun dropsMalformedLines() {
        val lines = listOf("garbage", line("xgxt.haut.edu.cn", "/", "", "x"))
        assertEquals("", XgxtCas.headerOf(lines))
    }

    @Test
    fun emptySnapshotIsEmptyHeader() {
        assertEquals("", XgxtCas.headerOf(emptyList()))
    }

    @Test
    fun evilSuffixIsNotOurs() {
        val lines = listOf(line("evil-haut.edu.cn", "/", "a", "1"))
        assertEquals("", XgxtCas.headerOf(lines))
    }
}
