package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 教务首页那份菜单（`clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','个人课表查询','null')`）。
 *
 * ## 为什么要它
 *
 * 2026-10-13 拿真账号量出来的事实：这个账号的**学籍页老路径已经 404 了**
 * （`/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051` 回的是「系统维护页面」），
 * 而教务首页的菜单里写着这一届真正能打开的地址
 * （`/xsxxxggl/xsgrxxwh_cxXsGrxx.html`，`gnmkdm=N100801`）。
 * 也就是说「这一项在哪儿」不能写死在代码里，得问菜单。
 *
 * 下面的片段是从真首页里逐字抄下来的（只截了需要的几行）。
 */
class MenuIndexTest {

    private companion object {
        /** 真首页上的一小段（逐字抄的，含 `clickMenu` 的四种写法） */
        const val MENU = """
            <div class="nav-content">
              <a href="javascript:void(0)" onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','个人课表查询','null')">个人课表查询</a>
              <a href="javascript:void(0)" onclick="clickMenu('N305005','/cjcx/cjcx_cxDgXscj.html','学生成绩查询','null')">学生成绩查询</a>
              <a href="javascript:void(0)" onclick="clickMenu('N358105','/kwgl/kscx_cxXsksxxIndex.html','考试信息查询','null')">考试信息查询</a>
              <a href="javascript:void(0)" onclick="clickMenu('N100801','/xsxxxggl/xsgrxxwh_cxXsGrxx.html','查询个人信息','null')">查询个人信息</a>
              <a href="javascript:void(0)" onclick="clickMenu('N305516','/xyyjjk/xyyjclcx_cxXyyjclcxxsIndex.html','学业预警处理查询','null')">学业预警处理查询</a>
            </div>
        """

        /** 另一种长相：菜单里没有 `clickMenu`，就是普通链接（`gnmkdm` 直接写在 href 上） */
        const val ANCHOR_STYLE = """
            <li><a href="/jwglxt/xsxk/xsxk_cxXhxkIndex.html?gnmkdm=N253511">公选课学分</a></li>
        """
    }

    @Test
    fun readsEveryClickMenuEntry() {
        val items = MenuIndex.parse(MENU)
        assertEquals(5, items.size)
        assertEquals("N2151", items[0].gnmkdm)
        assertEquals("/kbcx/xskbcx_cxXskbcxIndex.html", items[0].path)
        assertEquals("个人课表查询", items[0].label)
    }

    /** 真首页里既有单引号又有双引号（还有空格），两种都要认 */
    @Test
    fun readsDoubleQuotedFormToo() {
        val html = """<a onclick='clickMenu( "N100801" , "/xsxxxggl/xsgrxxwh_cxXsGrxx.html" , "查询个人信息" )'>"""
        val items = MenuIndex.parse(html)
        assertEquals(1, items.size)
        assertEquals("/xsxxxggl/xsgrxxwh_cxXsGrxx.html", items[0].path)
    }

    /** 没有 `clickMenu` 的部署：退回「普通链接 + href 上带 gnmkdm」那种长相 */
    @Test
    fun fallsBackToPlainAnchors() {
        val items = MenuIndex.parse(ANCHOR_STYLE)
        assertEquals(1, items.size)
        assertEquals("N253511", items[0].gnmkdm)
        assertEquals("/jwglxt/xsxk/xsxk_cxXhxkIndex.html", items[0].path)
        assertEquals("公选课学分", items[0].label)
    }

    /** 关键词匹配：**先精确、后包含**，这样最贴切的那一项不会被更长的名字抢走 */
    @Test
    fun keywordsPreferExactMatch() {
        val items = MenuIndex.parse(MENU)
        val exact = MenuIndex.findByKeywords(items, "学生成绩查询")
        assertEquals("/cjcx/cjcx_cxDgXscj.html", exact?.path)

        // 「个人信息」在真菜单里写作「查询个人信息」——包含匹配要能兜住
        val contained = MenuIndex.findByKeywords(items, "个人信息", "学籍信息")
        assertEquals("/xsxxxggl/xsgrxxwh_cxXsGrxx.html", contained?.path)
    }

    /** 一个都没命中就回 null（调用方据此说「这个账号没有这一项」，**不许瞎猜地址**） */
    @Test
    fun noMatchIsNull() {
        val items = MenuIndex.parse(MENU)
        assertNull(MenuIndex.findByKeywords(items, "旷课预警"))
        assertTrue(MenuIndex.parse("").isEmpty())
    }

    /** 拼出真正能打开的地址：绝对路径 + `gnmkdm`（教务认这个参数） */
    @Test
    fun buildsRequestPath() {
        val item = MenuIndex.parse(MENU)[0]
        assertEquals("/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151", MenuIndex.requestPath(item))
    }

    /** 菜单里偶尔给的是相对写法或已带 `/jwglxt`，两种都要规整成同一条地址 */
    @Test
    fun requestPathIsNormalized() {
        assertEquals(
            "/jwglxt/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005",
            MenuIndex.requestPath(MenuIndex.Item("N305005", "cjcx/cjcx_cxDgXscj.html", "学生成绩查询"))
        )
        assertEquals(
            "/jwglxt/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005",
            MenuIndex.requestPath(MenuIndex.Item("N305005", "/jwglxt/cjcx/cjcx_cxDgXscj.html", "学生成绩查询"))
        )
    }

    /**
     * 「考试安排」这一项在班里有两套写法，必须落在**同一条地址**上。
     *
     * [InfoPages.EXAM_PATH] 里写死的是 2026 级那个账号的路径；菜单里这一项的真名是
     * 「考试信息查询」，别的年级 / 学院给的 `gnmkdm` 可能不同，所以它同时进了
     * [InfoPages.ALIASES] —— 真用起来是拿别名去菜单里换。两条路必须殊途同归：
     * 换出来的地址与写死的常量逐字相同，否则「个人主页 → 考试安排」和
     * 「教务 → 教务里的页面」会拉到两个不同的页面（甚至一个有内容一个打不开）。
     *
     * 注意别名表与换出来的地址都是**不带 QUERY 前缀、不带学年学期**的那条真路径
     * （前缀是「怎么取这一页」，[InfoApi.fetchQuery] 解析时才拆）。
     */
    @Test
    fun examAliasResolvesToTheRegisteredPath() {
        val items = MenuIndex.parse(MENU)
        val alias = InfoPages.ALIASES.getValue(InfoPages.EXAM_PATH)
        val item = MenuIndex.findByKeywords(items, *alias.split("|").toTypedArray())
            ?: throw AssertionError("别名「$alias」在菜单片段里一条都没命中")
        assertEquals("/kwgl/kscx_cxXsksxxIndex.html", item.path)
        assertEquals("N358105", item.gnmkdm)
        assertEquals(InfoPages.EXAM_PATH, MenuIndex.requestPath(item))
    }
}
