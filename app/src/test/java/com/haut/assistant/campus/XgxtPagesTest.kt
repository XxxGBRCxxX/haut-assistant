package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三个内嵌学校网页的地址与「只读」约定（2026-12-08）。
 *
 * 钉住的是**用户给的原样地址**：`*` 通配段、`#` 后面的前端路由、超星那串 enc 票，
 * 一个字符都不许在重构时被「顺手整理」掉 —— 换掉任意一段都会 404 或跳登录。
 */
class XgxtPagesTest {

    @Test
    fun `共三页 顺序固定`() {
        assertEquals(3, XgxtPages.ALL.size)
        assertEquals(listOf("leave", "discipline", "sports"), XgxtPages.ALL.map { it.key })
    }

    @Test
    fun `请假页地址原样保留通配段与前端路由`() {
        val u = XgxtPages.LEAVE.url
        assertTrue(u.startsWith("https://xgxt.haut.edu.cn/xsxt/sys/xsqjapp/*default/index.do"))
        assertTrue(u.endsWith("#/wdqj"))
    }

    @Test
    fun `违纪页地址原样保留`() {
        val u = XgxtPages.DISCIPLINE.url
        assertTrue(u.contains("/xsxt/sys/wjcf/*default/index.do"))
        assertTrue(u.endsWith("#/violate_examine"))
    }

    @Test
    fun `体育场地预约带齐超星那几个票`() {
        val u = XgxtPages.SPORTS.url
        assertTrue(u.startsWith("https://office.chaoxing.com/front/third/apps/reserve/item/index"))
        listOf(
            "reserveId=11781", "enc=ed4bbe621c1e2193178e837be67e4b05",
            "fidEnc=eec1ce5d85da99f1", "wfwEnc=BF82BCEA9C4CD636FD68DB40E6A81FD4",
            "appKey=hy32kN05tq1qZ27p", "code=OzYWUkKK"
        ).forEach { assertTrue("少了 $it", u.contains(it)) }
    }

    @Test
    fun `请假与违纪只读 场地预约带学习通 Cookie`() {
        assertTrue(XgxtPages.LEAVE.readOnly)
        assertTrue(XgxtPages.DISCIPLINE.readOnly)
        // 超星是别的域，必须带学习通那份，不是教务那份
        assertTrue(!XgxtPages.SPORTS.needJwCookie)
        assertTrue(XgxtPages.LEAVE.needJwCookie)
    }

    @Test
    fun `按 key 取页 认不出回 null`() {
        assertNotNull(XgxtPages.of("leave"))
        assertNull(XgxtPages.of("nope"))
    }

    @Test
    fun `只读页顶部写明不代提交`() {
        assertTrue(XgxtPages.LEAVE.banner.contains("不会替你提交"))
    }
}
