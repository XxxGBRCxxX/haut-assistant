package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortalTextTest {
    @Test fun `parses portal broadcasts and resolves image`() {
        val json = """{"success":true,"obj":{"list":[{"pcBroadcastId":1,"pcBroadcastTitle":"公告","pcBroadcastUrl":"https://www.haut.edu.cn/","pcBroadcastImage":"/2022/a.png"}]}}"""
        val list = PortalText.broadcasts(json)
        assertEquals(1, list.size)
        assertEquals("公告", list[0].title)
        assertEquals("https://portal.haut.edu.cn/2022/a.png", list[0].image)
    }

    @Test fun `parses portal apps from object array and hotApp wrapper`() {
        val flat = """{"success":true,"obj":[{"appOrSystemName":"全景工大","appOrSystemUrl":"http://720yun.com/t/x","appOrSystemBelongSystemName":"校园建设","appOrSystemIntroduction":"看校园","appOrSystemLoginFlag":0}]}"""
        val a = PortalText.apps(flat)
        assertEquals(1, a.size); assertEquals("全景工大", a[0].name); assertTrue(!a[0].login)
        val hot = """{"success":true,"obj":{"appOrSystemList":[{"appOrSystemName":"图书馆","appOrSystemUrl":"http://lib.haut.edu.cn","appOrSystemLoginFlag":1}]}}"""
        val b = PortalText.apps(hot)
        assertEquals("图书馆", b[0].name); assertTrue(b[0].login)
    }

    @Test fun `parses disclosure items with date and section`() {
        val html = """<a href="info/1265/11145.htm">2026-09-10 2025年度河南工业大学部门决算公开说明</a><a href="info/1266/6445.htm">2024-10-31 河南工业大学2023-2024学年信息公开工作报告</a><a href="xxgk.htm">首页</a>"""
        val list = PortalText.disclosure(html)
        assertEquals(2, list.size)
        assertEquals("财务、资产及收费", list[0].section)
        assertEquals("2026-09-10", list[0].date)
        assertTrue(list[0].title.contains("部门决算"))
        assertEquals("年度报告", list[1].section)
    }
}

