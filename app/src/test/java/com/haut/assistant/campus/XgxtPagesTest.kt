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
    fun `全部校内页 顺序固定`() {
        assertEquals(
            listOf(
                "leave", "holiday", "discipline", "honor",
                "jw-msg", "jw-info", "jw-plan", "jw-warn", "jw-grad",
                "jw-choose", "jw-score", "jw-exam", "jw-rank", "jw-book",
                "sports",
                "platform-itest", "platform-unipus",
                "sg-jbxx", "sg-grhx", "sg-gzzm",
                "portal-home", "xxgk",
                "lib-reader-home", "lib-reader-cert", "lib-reader-lend",
                "lib-reader-expiring", "lib-reader-hist", "lib-reader-violation"
            ),
            XgxtPages.ALL.map { it.key }
        )
    }

    @Test
    fun `学工个人档案与图书馆读者地址原样保留`() {
        assertTrue(XgxtPages.PERSONAL_BASIC.url.endsWith("/jbxxapp/*default/index.do#/wdxx"))
        assertTrue(XgxtPages.PERSONAL_HONOR.url.endsWith("/grhxapp/*default/index.do#/grhxx"))
        assertTrue(XgxtPages.PERSONAL_WORK.url.endsWith("/xggzptapp/*default/index.do?min=1#/gzzm"))
        XgxtPages.LIB_LIST.forEach { assertTrue(it.title, it.url.startsWith("https://libspace.haut.edu.cn/space/reader/")) }
        assertTrue(XgxtPages.PORTAL.url == "https://portal.haut.edu.cn/portal-pc/index.html")
        assertTrue(XgxtPages.XXGK.url == "https://xzbgs.haut.edu.cn/xxgk.htm")
        assertTrue(XgxtPages.LIB_LIST.all { it.readOnly })
    }

    @Test
    fun `教务每页都带 gnmkdm 模块码 换了就无权限`() {
        XgxtPages.JW_LIST.forEach { p ->
            assertTrue(p.title + " 不是教务地址", p.url.startsWith("https://jwglxt.haut.edu.cn/jwglxt/"))
        }
        // 「教务消息」是用户给的那条唯一不带模块码的地址（`?flag=1`），其余九页都得带
        assertEquals("https://jwglxt.haut.edu.cn/jwglxt/xtgl/index_cxDbsy.html?flag=1", XgxtPages.JW_MSG.url)
        XgxtPages.JW_LIST.filter { it.key != "jw-msg" }.forEach { p ->
            assertTrue(p.title + " 少了 gnmkdm", p.url.contains("gnmkdm=N"))
        }
    }

    @Test
    fun `学工四页都在 xgxt 同一套 CAS 下 都只读`() {
        XgxtPages.XGXT_LIST.forEach { p ->
            assertTrue(p.title, p.url.startsWith("https://xgxt.haut.edu.cn/xsxt/sys/"))
            assertTrue(p.title, p.readOnly)
            assertTrue(p.title, p.needJwCookie)
        }
    }

    @Test
    fun `离校与荣誉的地址原样保留`() {
        assertTrue(XgxtPages.HOLIDAY.url.endsWith("/jjrlfxapp/*default/index.do#/register"))
        assertTrue(XgxtPages.HONOR.url.endsWith("/rychapp/*default/index.do#/apply"))
    }

    @Test
    fun `每页标题与说明都不为空 且 key 不重复`() {
        XgxtPages.ALL.forEach { p ->
            assertTrue(p.title.isNotBlank())
            assertTrue(p.note.isNotBlank())
        }
        assertEquals(XgxtPages.ALL.size, XgxtPages.ALL.map { it.key }.toSet().size)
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
