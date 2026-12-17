package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学工系统「角色切换」的纯逻辑测试（2026-12-14）。
 *
 * 解析素材按真页面 / 真回包的形状写的（APPID/APPNAME 就是 HTML 里那种写法，
 * `HEADER.dropMenu[0].id` 就是 getAppConfig 回包的结构），值全是假数据。
 */
class XgxtRoleTest {

    @Test
    fun `从应用首页里抠出 APPID 与 APPNAME`() {
        val html = "var WIS_CONFIG = {\n APPID: \"4810000000000001\",\n APPNAME:\"xsqjapp\",\n ROOT_PATH: \"/xsxt\"\n};"
        assertEquals("4810000000000001" to "xsqjapp", XgxtRole.appOf(html))
    }

    @Test
    fun `引号与空格写法变体也认`() {
        val html = "{\"APPID\":'1618458266377936', \"APPNAME\" : 'wjcf'}"
        assertEquals("1618458266377936" to "wjcf", XgxtRole.appOf(html))
    }

    @Test
    fun `缺 APPID 或 APPNAME 回 null 不猜`() {
        assertNull(XgxtRole.appOf("APPID: \"1\", ROOT_PATH: \"/xsxt\""))
        assertNull(XgxtRole.appOf("APPNAME:\"xsqjapp\""))
        assertNull(XgxtRole.appOf(""))
        assertNull(XgxtRole.appOf("<html>登录</html>"))
    }

    @Test
    fun `从 getAppConfig 回包里取角色 id`() {
        val cfg = "{\"APP_ID\":\"4810000000000001\",\"HEADER\":{\"dropMenu\":[{\"active\":true,\"text\":\"学生端\",\"id\":\"f0000000000000000000000000000001\"}]}}"
        assertEquals("f0000000000000000000000000000001", XgxtRole.roleIdOf(cfg))
    }

    @Test
    fun `角色回包缺失或坏掉回 null`() {
        assertNull(XgxtRole.roleIdOf(null))
        assertNull(XgxtRole.roleIdOf(""))
        assertNull(XgxtRole.roleIdOf("not json"))
        assertNull(XgxtRole.roleIdOf("{\"HEADER\":{}}"))
        assertNull(XgxtRole.roleIdOf("{\"HEADER\":{\"dropMenu\":[]}}"))
        assertNull(XgxtRole.roleIdOf("{\"HEADER\":{\"dropMenu\":[{\"id\":\"  \"}]}}"))
    }

    @Test
    fun `配置地址与切角色地址的形状`() {
        assertEquals(
            "https://xgxt.haut.edu.cn/xsxt/sys/swpubapp/indexmenu/getAppConfig.do?appId=APPID&appName=xsqjapp",
            XgxtRole.configUrl("APPID", "xsqjapp")
        )
        assertEquals(
            "https://xgxt.haut.edu.cn/xsxt/sys/funauthapp/api/changeAppRole/xsqjapp/ROLE.do",
            XgxtRole.roleUrl("xsqjapp", "ROLE")
        )
    }

    @Test
    fun `切角色是否成功看 success 布尔`() {
        assertTrue(XgxtRole.isSuccess("{\"success\":true}"))
        assertTrue(XgxtRole.isSuccess("{ \"success\" : true }"))
        assertFalse(XgxtRole.isSuccess("{\"success\":false}"))
        assertFalse(XgxtRole.isSuccess("{\"success\":\"true\"}"))
        assertFalse(XgxtRole.isSuccess("<html>403</html>"))
        assertFalse(XgxtRole.isSuccess(null))
    }

    @Test
    fun `学工登录终点判据要域名与会话 Cookie 两条都成立`() {
        assertTrue(XgxtCas.landedOk("https://xgxt.haut.edu.cn/xsxt/sys/wjcf/*default/index.do", true))
        assertTrue(XgxtCas.landedOk("https://xgxt.haut.edu.cn/xsxt/sys/wjcf/*default/index.do#/violate_examine", true))
        // 域名对但没有 xgxt 自己的会话 Cookie：不算登上
        assertFalse(XgxtCas.landedOk("https://xgxt.haut.edu.cn/xsxt/sys/wjcf/*default/index.do", false))
        // 图书馆域名不算学工登上了（LibCas 默认判据把它当成成功的由来）
        assertFalse(XgxtCas.landedOk("https://libspace.haut.edu.cn/meta-local/opac/cas/rosetta", true))
        // 名字里带后缀的别家域不算
        assertFalse(XgxtCas.landedOk("https://evil-haut.edu.cn/xsxt", true))
        assertFalse(XgxtCas.landedOk("https://xgxt.haut.edu.cn.evil.com/xsxt", true))
    }
}
