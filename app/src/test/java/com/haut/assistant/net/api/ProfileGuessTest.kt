package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ProfileGuess] 的纯逻辑单测。
 *
 * 这里**不碰 android、不碰网络**，喂进去的是一段段教务 HTML。教务页面上这些形态
 * （标题里带名字、表格里对不齐、一句话里嵌着学院名）在真机上很难凑齐，
 * 只能一条条摆出来钉住。
 *
 * 测试名一律用反引号包中文，**不写半角斜杠**（JVM 的测试名里 `/` 是非法字符）。
 * 半角双引号在正文里也不写，需要时用 `\u0022` 拼出来（工程约定：Kotlin 字符串里
 * 不许出现半角双引号）。
 */
class ProfileGuessTest {

    // ------------------------------------------------------------ 策略 A 标题元素

    @Test
    fun `策略A 标题里的中文姓名被认出`() {
        assertEquals("张三", ProfileGuess.nameOf("<h2>张三</h2>"))
    }

    @Test
    fun `策略A 张同学这种带后缀的原样返回`() {
        // 规格给 A 的判据只有四条（去括号、长度 2..8、全是汉字、不含关键词），
        // 「张同学」四条全过，所以它就是一个名字。这一层**故意不剥「同学」后缀**：
        // 剥完只剩「张」一个字，反而会被长度判据挡掉，等于凭空多出一条规格没写的规则。
        assertEquals("张同学", ProfileGuess.nameOf("<h2>张同学</h2>"))
    }

    @Test
    fun `策略A 全角括号里的别名要去掉`() {
        assertEquals("张三", ProfileGuess.nameOf("<h2>张三（曾用名）</h2>"))
    }

    @Test
    fun `策略A 半角括号里的别名也要去掉`() {
        assertEquals("张三", ProfileGuess.nameOf("<h2>张三(别名)</h2>"))
    }

    @Test
    fun `策略A 标题被关键词挡掉之后落到策略C`() {
        val html = "<h1>欢迎使用</h1><table><tr><td>姓名</td><td>李四</td></tr></table>"
        assertEquals("李四", ProfileGuess.nameOf(html))
    }

    @Test
    fun `策略A 两个字的栏目名也挡得住`() {
        assertEquals("", ProfileGuess.nameOf("<h2>首页</h2>"))
    }

    @Test
    fun `长度只有一的中文不算名字`() {
        assertFalse(ProfileGuess.looksLikeName("张"))
        assertEquals("", ProfileGuess.nameOf("<h2>张</h2>"))
    }

    @Test
    fun `长度九的中文不算名字`() {
        assertFalse(ProfileGuess.looksLikeName("张三李四王赵钱孙周"))
        assertEquals("", ProfileGuess.nameOf("<h2>张三李四王赵钱孙周</h2>"))
    }

    @Test
    fun `含数字的标题不算名字`() {
        assertFalse(ProfileGuess.looksLikeName("张三3"))
        assertEquals("", ProfileGuess.nameOf("<h2>张三3</h2>"))
    }

    @Test
    fun `含字母的标题不算名字`() {
        assertFalse(ProfileGuess.looksLikeName("Zhang三"))
        assertEquals("", ProfileGuess.nameOf("<h2>Zhangsan</h2>"))
    }

    @Test
    fun `策略A 认 media-heading 这个类`() {
        assertEquals("王五", ProfileGuess.nameOf("<div class=media-heading>王五</div>"))
    }

    @Test
    fun `策略A 认 xhxm 这个类`() {
        assertEquals("郑九", ProfileGuess.nameOf("<span class=xhxm>郑九</span>"))
    }

    @Test
    fun `策略A 属性带半角双引号也认`() {
        val html = "<div class=\u0022panel-title\u0022>赵六</div>"
        assertEquals("赵六", ProfileGuess.nameOf(html))
    }

    @Test
    fun `策略A 类名排在多个类名的中间也认`() {
        assertEquals("孙七", ProfileGuess.nameOf("<div class='panel-body user-name'>孙七</div>"))
    }

    @Test
    fun `策略A 不会把 username 当成 name 这个类`() {
        assertEquals("", ProfileGuess.nameOf("<div class=username>周八</div>"))
    }

    // ------------------------------------------------------------ 策略 B 含学院的段落

    @Test
    fun `策略B 含学院的段落命中`() {
        val html = "<p>张三，信息科学与工程学院，计算机 2101 班</p>"
        assertEquals("信息科学与工程学院", ProfileGuess.collegeOf(html))
    }

    @Test
    fun `策略B 竖线与斜线都能切`() {
        assertEquals("信息科学与工程学院", ProfileGuess.collegeOf("<li>河南工业大学/信息科学与工程学院</li>"))
    }

    @Test
    fun `策略B 点号也能切`() {
        assertEquals("信息科学与工程学院", ProfileGuess.collegeOf("<p>河南工业大学.信息科学与工程学院</p>"))
    }

    @Test
    fun `策略B 子元素不多时照样命中`() {
        // 段落里有一对标签（2 个，没过 3 那一道闸），去掉标签之后正好拼出「信息科学学院」。
        assertEquals("信息科学学院", ProfileGuess.collegeOf("<div>信息科学<a>学院</a></div>"))
    }

    @Test
    fun `策略B 子元素超过三个就跳过`() {
        // 把「学院」两个字拆在标签两边，策略 D 也就读不到了（D 要连续的两个汉字），
        // 于是回空串只可能是 B 的「子元素过多」那一条在起作用。
        val html = "<div><b>1</b><i>2</i><b>3</b><i>4</i>信息科学<a>院</a></div>"
        assertEquals("", ProfileGuess.collegeOf(html))
    }

    @Test
    fun `策略B 文本超过两百字就跳过`() {
        val html = "<div>" + "x".repeat(210) + "信息科学学<a>院</a></div>"
        assertEquals("", ProfileGuess.collegeOf(html))
    }

    @Test
    fun `学部结尾的学院名也认`() {
        // 这一条走的是 D：B 的闸门要求文本里含「学院」二字，只有「学部」时进不去 B。
        assertEquals("河南工业大学信息科学与工程学部", ProfileGuess.collegeOf("河南工业大学信息科学与工程学部"))
    }

    // ------------------------------------------------------------ 策略 C td 与 th 配对

    @Test
    fun `策略C 全角冒号的姓名也认`() {
        val html = "<table><tr><td>姓名：</td><td>张三</td></tr></table>"
        assertEquals("张三", ProfileGuess.nameOf(html))
    }

    @Test
    fun `策略C 半角冒号的姓名也认`() {
        val html = "<table><tr><td>姓名:</td><td>张三</td></tr></table>"
        assertEquals("张三", ProfileGuess.nameOf(html))
    }

    @Test
    fun `策略C 名字这个标签也认`() {
        assertEquals("张三", ProfileGuess.nameOf("<tr><td>名字</td><td>张三</td></tr>"))
    }

    @Test
    fun `策略C 认 th 而不只是 td`() {
        assertEquals("张三", ProfileGuess.nameOf("<tr><th>姓名</th><td>张三</td></tr>"))
    }

    @Test
    fun `策略C 学院名称`() {
        val html = "<tr><td>学院名称</td><td>信息科学与工程学院</td></tr>"
        assertEquals("信息科学与工程学院", ProfileGuess.collegeOf(html))
    }

    @Test
    fun `策略C 院系也认`() {
        assertEquals("外国语学院", ProfileGuess.collegeOf("<tr><td>院系</td><td>外国语学院</td></tr>"))
    }

    @Test
    fun `策略C 一行里并排两组键值都能读`() {
        val html = "<tr><td>姓名</td><td>张三</td><td>学院</td><td>信息科学与工程学院</td></tr>"
        assertEquals(
            ProfileGuess.Found(name = "张三", college = "信息科学与工程学院"),
            ProfileGuess.fromHtml(html)
        )
    }

    @Test
    fun `策略C 单元格里带标签也能读出文字`() {
        assertEquals("张三", ProfileGuess.nameOf("<tr><td>姓名</td><td><b>张三</b></td></tr>"))
    }

    @Test
    fun `策略C 后一格是空的就当没读到`() {
        assertEquals("", ProfileGuess.nameOf("<tr><td>姓名</td><td></td></tr>"))
    }

    // ------------------------------------------------------------ 策略 D 正则兜底

    @Test
    fun `策略D 姓名兜底命中`() {
        assertEquals("王五", ProfileGuess.nameOf("姓名：王五"))
    }

    @Test
    fun `策略D 姓名兜底能跨过标签`() {
        // 没有 tr，所以 C 读不到；D 的 [^汉字]{0,10} 正好跨过 姓名 与 值 之间那串标签。
        assertEquals("冯十", ProfileGuess.nameOf("<td>姓名</td><td>冯十</td>"))
    }

    @Test
    fun `策略D 学院兜底命中`() {
        assertEquals("河南工业大学信息科学与工程学院", ProfileGuess.collegeOf("河南工业大学信息科学与工程学院"))
    }

    @Test
    fun `策略D 两条兜底互不干扰`() {
        val f = ProfileGuess.fromHtml("姓名：陈十一<br>所在院系：信息科学与工程学院")
        assertEquals("陈十一", f.name)
        assertEquals("信息科学与工程学院", f.college)
    }

    // ------------------------------------------------------------ 某某 同学 那条兜底

    @Test
    fun `classmateName 姓名与同学之间有空格也认`() {
        assertEquals("张三", ProfileGuess.classmateName("<div>张三 同学</div>"))
    }

    @Test
    fun `classmateName 姓名与同学贴在一起也认`() {
        assertEquals("张三", ProfileGuess.classmateName("<div>张三同学</div>"))
    }

    @Test
    fun `classmateName 招呼语会被剪掉`() {
        assertEquals("张三", ProfileGuess.classmateName("<div>欢迎张三同学</div>"))
    }

    @Test
    fun `classmateName 左边还是汉字时宁可不认`() {
        // 「王老师说张三同学很棒」里，真正的名字被夹在一长串连续中文里，
        // 纯字符串分不出「说」是上一个词还是名字的一部分 —— 宁可回空串也不报「说张三」。
        assertEquals("", ProfileGuess.classmateName("<div>王老师说张三同学很棒</div>"))
    }

    @Test
    fun `classmateName 剪完什么都不剩就回空`() {
        assertEquals("", ProfileGuess.classmateName("<div>欢迎同学</div>"))
    }

    @Test
    fun `classmateName 没有同学两个字就回空`() {
        assertEquals("", ProfileGuess.classmateName("<div>李四</div>"))
    }

    @Test
    fun `classmateName 空串回空`() {
        assertEquals("", ProfileGuess.classmateName(""))
    }

    // ------------------------------------------------------------ merge

    @Test
    fun `merge 老值全空时用新值`() {
        val r = ProfileGuess.merge(ProfileGuess.Found(), ProfileGuess.Found("张三", "信息科学与工程学院"))
        assertEquals(ProfileGuess.Found("张三", "信息科学与工程学院"), r)
    }

    @Test
    fun `merge 老值部分有时只补缺的那个`() {
        val r = ProfileGuess.merge(ProfileGuess.Found(name = "张三"), ProfileGuess.Found("李四", "外国语学院"))
        assertEquals(ProfileGuess.Found("张三", "外国语学院"), r)
    }

    @Test
    fun `merge 老值全有时一个字都不覆盖`() {
        val r = ProfileGuess.merge(
            ProfileGuess.Found("张三", "信息科学与工程学院"),
            ProfileGuess.Found("李四", "外国语学院")
        )
        assertEquals(ProfileGuess.Found("张三", "信息科学与工程学院"), r)
    }

    @Test
    fun `merge 一个空格不算已存在的值`() {
        val r = ProfileGuess.merge(ProfileGuess.Found(" ", ""), ProfileGuess.Found("张三", ""))
        assertEquals("张三", r.name)
    }

    // ------------------------------------------------------------ fromHtml

    @Test
    fun `fromHtml 两样都拿到`() {
        val f = ProfileGuess.fromHtml("<h2>张三</h2><p>信息科学与工程学院</p>")
        assertEquals("张三", f.name)
        assertEquals("信息科学与工程学院", f.college)
        assertFalse(f.isEmpty)
    }

    @Test
    fun `fromHtml 只拿到一样时不算全空`() {
        val f = ProfileGuess.fromHtml("<h2>张三</h2>")
        assertEquals("张三", f.name)
        assertEquals("", f.college)
        assertFalse(f.isEmpty)
    }

    @Test
    fun `fromHtml 空串回空且不抛异常`() {
        val f = ProfileGuess.fromHtml("")
        assertTrue(f.isEmpty)
        assertEquals(ProfileGuess.Found(), f)
    }

    @Test
    fun `fromHtml 不是 HTML 的一段话回空`() {
        val f = ProfileGuess.fromHtml("今天天气不错，上课别迟到。")
        assertTrue(f.isEmpty)
    }

    @Test
    fun `Found 两个字段都空才算空`() {
        assertTrue(ProfileGuess.Found().isEmpty)
        assertFalse(ProfileGuess.Found(college = "外国语学院").isEmpty)
    }

    @Test
    fun `nameOf 的顺序是 A 先于 C`() {
        val html = "<h2>张三</h2><tr><td>姓名</td><td>李四</td></tr>"
        assertEquals("张三", ProfileGuess.nameOf(html))
    }

    @Test
    fun `collegeOf 的顺序是 B 先于 C`() {
        val html = "<p>信息科学与工程学院</p><tr><td>学院</td><td>外国语学院</td></tr>"
        assertEquals("信息科学与工程学院", ProfileGuess.collegeOf(html))
    }

    // ------------------------------------------------------------ stripBrackets

    @Test
    fun `stripBrackets 全角圆括号`() {
        assertEquals("张三", ProfileGuess.stripBrackets("张三（别名）"))
    }

    @Test
    fun `stripBrackets 半角圆括号`() {
        assertEquals("张三", ProfileGuess.stripBrackets("张三(别名)"))
    }

    @Test
    fun `stripBrackets 方括号`() {
        assertEquals("张三", ProfileGuess.stripBrackets("张三[别名]"))
    }

    @Test
    fun `stripBrackets 黑方括号`() {
        assertEquals("张三", ProfileGuess.stripBrackets("张三【别名】"))
    }

    @Test
    fun `stripBrackets 嵌套括号一起去掉`() {
        assertEquals("张三", ProfileGuess.stripBrackets("张三（别名[小名]）"))
    }

    @Test
    fun `stripBrackets 没闭合的左括号一直去掉结尾`() {
        assertEquals("张三", ProfileGuess.stripBrackets("张三（别名"))
    }

    @Test
    fun `stripBrackets 没有括号时只做 trim`() {
        assertEquals("张三", ProfileGuess.stripBrackets("  张三  "))
    }

    @Test
    fun `stripBrackets 中间那段去掉以后两边的字留着`() {
        assertEquals("张三李四", ProfileGuess.stripBrackets("张三（别名）李四"))
    }

    @Test
    fun `stripBrackets 空串回空`() {
        assertEquals("", ProfileGuess.stripBrackets(""))
    }

    // ------------------------------------------------------------ looksLikeName

    @Test
    fun `looksLikeName 正例`() {
        assertTrue(ProfileGuess.looksLikeName("张三"))
        assertTrue(ProfileGuess.looksLikeName("欧阳修"))
        assertTrue(ProfileGuess.looksLikeName("司马相如"))
        assertTrue(ProfileGuess.looksLikeName("  张三  "))
    }

    @Test
    fun `looksLikeName 关键词反例`() {
        assertFalse(ProfileGuess.looksLikeName("欢迎光临"))
        assertFalse(ProfileGuess.looksLikeName("教务系统"))
        assertFalse(ProfileGuess.looksLikeName("最近登录"))
        assertFalse(ProfileGuess.looksLikeName("通知公告"))
    }

    @Test
    fun `looksLikeName 非中文与括号反例`() {
        assertFalse(ProfileGuess.looksLikeName(""))
        assertFalse(ProfileGuess.looksLikeName("张三（别名）"))
        assertFalse(ProfileGuess.looksLikeName("张 三"))
        assertFalse(ProfileGuess.looksLikeName("2021级张三"))
    }
}
