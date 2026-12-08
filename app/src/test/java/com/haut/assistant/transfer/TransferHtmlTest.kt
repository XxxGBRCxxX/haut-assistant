package com.haut.assistant.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TransferHtml] 的纯逻辑单测。
 *
 * 这一层出的是**别人的浏览器要跑的东西**，所以重点全在转义上：文件名是别的应用给回来的
 * 一串字符，里头出现 `<` 或 `&` 完全正常（也不排除有人故意造一个带标签的名字）。
 * 页面里只要有一处不过 [TransferHtml.escape]，那就是别人拿我们这台手机当跳板。
 *
 * 另外钉住「极简」这一条：页面里**不许出现脚本标签、不许出现外部地址**
 * （断网的机器也要画得出来，而且一张纯静态的页面没有什么可被注入的地方）。
 */
class TransferHtmlTest {

    /** 半角双引号的写法。本工程的 Kotlin 字符串里不写那个字符本身，所以用转义。 */
    private val quote = '\u0022'

    @Test
    fun `转义那五个字符`() {
        val raw = "&<>" + quote + "'"
        assertEquals("&amp;&lt;&gt;&quot;&#39;", TransferHtml.escape(raw))
    }

    @Test
    fun `转义不动中文与普通字符`() {
        assertEquals("中文 abc-1_2.txt", TransferHtml.escape("中文 abc-1_2.txt"))
    }

    @Test
    fun `和号先被换掉不会换出实体里的字母`() {
        // &lt; 这三个字符进、出去必须是 &amp;lt;（否则浏览器会把 lt; 当普通文字）
        assertEquals("&amp;lt;", TransferHtml.escape("&lt;"))
    }

    @Test
    fun `一个文件都没有时页面写清没有而不是画一个空列表`() {
        val page = TransferHtml.page(emptyList())
        assertTrue(page.contains(TransferHtml.EMPTY))
        assertTrue("不该画清单", !page.contains("<ul>"))
    }

    @Test
    fun `页面列出文件名与百分号编码过的链接`() {
        val page = TransferHtml.page(ShareList.build(listOf(ShareEntry("a b.txt", 2048L))))
        assertTrue(page.contains("href=&quot;/f/a%20b.txt&quot;"))
        assertTrue(page.contains("a b.txt"))
        assertTrue(page.contains("2.0 KB"))
    }

    @Test
    fun `文件名里的标签被转义掉`() {
        // 直接造一条没清洗过的名字：真实路径上 sanitize 会把尖括号换成下划线，
        // 但这一层**不许**指望上游，自己必须挡住。
        val bad = ShareEntry("<script>alert(1)</script>.jpg", 10L)
        val page = TransferHtml.page(listOf(bad))
        assertTrue("标签必须被转义", page.contains("&lt;script&gt;"))
        assertTrue("不许出现真的标签", !page.contains("<script"))
        assertTrue("链接里也不许", !page.contains("script%3E&quot;"))
    }

    @Test
    fun `页面里没有脚本与外链`() {
        val page = TransferHtml.page(ShareList.build(listOf(ShareEntry("a.txt", 1L))))
        assertTrue(!page.contains("<script"))
        assertTrue(!page.contains("http://"))
        assertTrue(!page.contains("https"))
        assertTrue(page.contains("charset=&quot;utf-8&quot;"))
    }

    @Test
    fun `页面上要写清只有同一个局域网打得开以及服务是临时的`() {
        val page = TransferHtml.page(ShareList.build(listOf(ShareEntry("a.txt", 1L))))
        assertTrue(page.contains(TransferHtml.escape(TransferText.SAME_LAN)))
        assertTrue(page.contains(TransferHtml.escape(TransferText.TEMPORARY)))
    }

    @Test
    fun `每个文件一行而且顺序与名单一致`() {
        val page = TransferHtml.page(
            ShareList.build(listOf(ShareEntry("a.txt", 1L), ShareEntry("b.txt", 2L)))
        )
        val first = page.indexOf("a.txt")
        val second = page.indexOf("b.txt")
        assertTrue(first >= 0 && second > first)
        assertTrue(page.contains("2 个文件"))
    }
}
