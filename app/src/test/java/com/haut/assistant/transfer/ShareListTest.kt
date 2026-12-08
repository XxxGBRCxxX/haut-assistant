package com.haut.assistant.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ShareList] 的纯逻辑单测。这些都是普通 JVM 用例：不碰 Android、不出网、不开端口。
 *
 * 四组
 *   1. **名字清洗**：提供方给回来的怪名字（带路径、带控制字符、超长、只有点）
 *      必须变成能写进界面与 HTTP 头的东西，而且**不许把两个不同的名字洗成同一个**。
 *   2. **名单构建**：条数与顺序**一一对应**（平台层就是靠这个把名字与 Uri 对上），
 *      重名只改名不丢条，比对按大小写不敏感（FAT/exFAT 上会互相覆盖）。
 *   3. **查找**：整串相等才命中 —— 这一条是白名单本身，目录穿越就死在这里。
 *   4. **与「名字」有关的那两个常量**：替身名与长度上限。
 *
 * 注意：测试名用反引号包起来写中文，**不许带半角斜杠**（JVM 会拒绝那种名字）。
 */
class ShareListTest {

    // ---------------------------------------------------------------- 一、名字清洗

    @Test
    fun `清洗只留最后一段路径`() {
        assertEquals("b.txt", ShareList.sanitize("a/b/c/b.txt"))
        assertEquals("b.txt", ShareList.sanitize("a\\b\\b.txt"))
        assertEquals("passwd", ShareList.sanitize("../../etc/passwd"))
    }

    @Test
    fun `清洗把路径分隔符与控制字符处理掉`() {
        // 这类字符换成下划线（不删，删了会让两个名字撞车）
        assertEquals("a_b.txt", ShareList.sanitize("a:b.txt"))
        // 星号与问号各换一个下划线，原来那个下划线还在，所以是三个
        assertEquals("a___b.txt", ShareList.sanitize("a*?_b.txt"))
        // 控制字符直接删
        assertEquals("ab.txt", ShareList.sanitize("a\u0001b.txt"))
    }

    @Test
    fun `两个名字只差一个非法字符时会洗成同一个但名单会把后一个改名`() {
        // 清洗本身是有损的（冒号与星号都变成下划线），所以这里**不许**假装它保得住区别；
        // 真正保证「两条都还在」的是 build 的去重那一步。
        val built = ShareList.build(
            listOf(
                ShareEntry("报告:第一版.docx", 1L),
                ShareEntry("报告*第一版.docx", 2L)
            )
        )
        assertEquals(2, built.size)
        assertEquals("报告_第一版.docx", built[0].name)
        assertEquals("报告_第一版 (2).docx", built[1].name)
    }

    @Test
    fun `空名字与只有点的名字回落到替身名`() {
        assertEquals(ShareList.FALLBACK_NAME, ShareList.sanitize(""))
        assertEquals(ShareList.FALLBACK_NAME, ShareList.sanitize(null))
        assertEquals(ShareList.FALLBACK_NAME, ShareList.sanitize("."))
        assertEquals(ShareList.FALLBACK_NAME, ShareList.sanitize(".."))
        assertEquals(ShareList.FALLBACK_NAME, ShareList.sanitize("   "))
        assertEquals(ShareList.FALLBACK_NAME, ShareList.sanitize("a/.."))
    }

    @Test
    fun `开头的点要留着因为它是一个正常文件名的开头`() {
        assertEquals(".gitignore", ShareList.sanitize(".gitignore"))
    }

    @Test
    fun `结尾的点要去掉`() {
        assertEquals("a.txt", ShareList.sanitize("a.txt..."))
    }

    @Test
    fun `太长的名字截断之后还留着扩展名`() {
        val long = "x".repeat(200) + ".docx"
        val name = ShareList.sanitize(long)
        assertEquals(ShareList.MAX_NAME_LENGTH, name.length)
        assertTrue("扩展名要留住", name.endsWith(".docx"))
    }

    // ---------------------------------------------------------------- 二、名单构建

    @Test
    fun `构建名单时条数与顺序与入参一一对应`() {
        val picked = listOf(
            ShareEntry("a.txt", 1L),
            ShareEntry("b/c.txt", 2L),
            ShareEntry("d.txt", 3L)
        )
        val built = ShareList.build(picked)
        assertEquals(3, built.size)
        assertEquals(listOf("a.txt", "c.txt", "d.txt"), built.map { it.name })
        assertEquals(listOf(1L, 2L, 3L), built.map { it.size })
    }

    @Test
    fun `重名时后一条被改名而不是被丢掉`() {
        val built = ShareList.build(
            listOf(
                ShareEntry("a.txt", 1L),
                ShareEntry("a.txt", 2L),
                ShareEntry("a.txt", 3L)
            )
        )
        assertEquals(3, built.size)
        assertEquals(listOf("a.txt", "a (2).txt", "a (3).txt"), built.map { it.name })
    }

    @Test
    fun `重名比对不区分大小写因为外置存储会互相覆盖`() {
        val built = ShareList.build(listOf(ShareEntry("A.JPG", 1L), ShareEntry("a.jpg", 2L)))
        assertEquals(2, built.size)
        assertEquals("A.JPG", built[0].name)
        assertEquals("a (2).jpg", built[1].name)
    }

    // ---------------------------------------------------------------- 三、查找

    @Test
    fun `查找要整串相等`() {
        val list = ShareList.build(listOf(ShareEntry("a.txt", 10L), ShareEntry("b c.txt", 20L)))
        assertEquals(10L, ShareList.find(list, "a.txt")?.size)
        assertEquals(20L, ShareList.find(list, "b c.txt")?.size)
    }

    @Test
    fun `查找不认大小写不一样的名字`() {
        val list = ShareList.build(listOf(ShareEntry("a.txt", 10L)))
        assertNull(ShareList.find(list, "A.TXT"))
    }

    @Test
    fun `查不到的名字回 null`() {
        val list = ShareList.build(listOf(ShareEntry("a.txt", 10L)))
        assertNull(ShareList.find(list, ""))
        assertNull(ShareList.find(list, null))
        assertNull(ShareList.find(list, "b.txt"))
        assertNull(ShareList.find(list, " a.txt "))
        assertNull(ShareList.find(emptyList(), "a.txt"))
    }

    @Test
    fun `目录穿越那几种写法一个都不命中白名单`() {
        val list = ShareList.build(listOf(ShareEntry("a.txt", 10L)))
        val request = TransferHttp.target("GET /f/..%2F..%2Fdata%2Fdata%2Fcom.haut.assistant%2Fb.txt HTTP/1.1")
        assertTrue(request is TransferHttp.Target.File)
        val name = (request as TransferHttp.Target.File).name
        // 解出来确实是那个穿越串 —— 然后死在白名单这一关，而不是死在某个过滤规则上
        assertEquals("../../data/data/com.haut.assistant/b.txt", name)
        assertNull(ShareList.find(list, name))
    }

    // ---------------------------------------------------------------- 四、常量

    @Test
    fun `替身名与长度上限是定死的`() {
        assertEquals("未命名文件", ShareList.FALLBACK_NAME)
        assertEquals(80, ShareList.MAX_NAME_LENGTH)
    }
}
