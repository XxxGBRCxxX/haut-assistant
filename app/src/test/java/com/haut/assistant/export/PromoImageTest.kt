package com.haut.assistant.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 介绍图的纯逻辑部分：功能清单、底部三行文案、折行与缩字号。
 *
 * 画布本身要在设备上跑（[PromoImage.build]），这里钉的是「算出来的东西」——
 * 字有没有画到画布外、长文案会不会叠字，全由这里的折行与缩字号决定，
 * 所以这两条必须能在 JVM 上跑。
 */
class PromoImageTest {

    /** 假的量字函数：一个字符固定占字号的一半宽。 */
    private val half = { s: String, size: Float -> s.length * size * 0.5f }

    /** 假的量字函数（只看串长，字号当 10 用）。 */
    private val ten = { s: String -> s.length * 10f }

    // ---------------------------------------------------------------- 清单与文案

    @Test
    fun `功能清单与第二章的条目对得上`() {
        val expected = listOf(
            "课表", "桌面小组件", "一键抢课", "成绩与学分", "教务信息",
            "全部课程", "校历", "学习统计", "上课提醒", "导出图片与 PDF", "多账号",
            "图书馆查书", "约座位", "预约助手", "校外也能查", "局域网传文件"
        )
        assertEquals(expected, PromoImage.features().map { it.title })
    }

    @Test
    fun `每一条都有图有名字有说明`() {
        val feats = PromoImage.features()
        assertEquals(16, feats.size)
        for (f in feats) {
            assertTrue(f.title.isNotBlank())
            assertTrue(f.desc.isNotBlank())
            assertTrue(f.emoji.isNotBlank())
        }
    }

    @Test
    fun `名字互不重复`() {
        val names = PromoImage.features().map { it.title }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun `不写营销话术`() {
        val banned = listOf("最好", "最强", "领先", "第一", "独家", "神器", "必备", "秒杀", "唯一", "完美")
        for (f in PromoImage.features()) {
            val all = f.title + f.desc
            for (b in banned) {
                assertFalse("介绍图上不该出现「" + b + "」：" + all, all.contains(b))
            }
        }
    }

    @Test
    fun `图上的文字里没有半角双引号`() {
        val quote = 34.toChar()
        val texts = PromoImage.features().flatMap { listOf(it.emoji, it.title, it.desc) } +
            PromoImage.footerLines("1.0.0", "2026-02-14")
        for (t in texts) {
            assertFalse("文案里出现了半角双引号：" + t, t.indexOf(quote) >= 0)
        }
    }

    @Test
    fun `页脚是三行且先写隐私再写非官方`() {
        val lines = PromoImage.footerLines("1.0.0", "2026-02-14")
        assertEquals(3, lines.size)
        assertEquals(PromoImage.PRIVACY_LINE, lines[0])
        assertEquals(PromoImage.UNOFFICIAL_LINE, lines[1])
        assertTrue(lines[0].contains("不经过第三方服务器"))
        assertTrue(lines[1].contains("不是学校官方软件"))
    }

    @Test
    fun `页脚最后一行同时写版本号与生成日期`() {
        val last = PromoImage.footerLines("1.0.0", "2026-02-14")[2]
        assertTrue(last.contains("1.0.0"))
        assertTrue(last.contains("2026-02-14"))
    }

    @Test
    fun `版本号为空时说未知版本而不是留一个空档`() {
        val v = PromoImage.versionLine("   ", "2026-02-14")
        assertTrue(v.contains("未知版本"))
        assertFalse(v.contains("版本  ·"))
    }

    @Test
    fun `没有日期时版本行不留一个孤零零的点`() {
        assertEquals("版本 1.0.0", PromoImage.versionLine("1.0.0", "   "))
    }

    @Test
    fun `生成日期是四位年两位月两位日`() {
        assertTrue(PromoImage.dateText(0L).matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }

    // ---------------------------------------------------------------- 折行

    @Test
    fun `放得下就一行`() {
        assertEquals(listOf("12345"), PromoImage.wrapByMeasure("12345", 100f, ten))
    }

    @Test
    fun `空串回一行空`() {
        assertEquals(listOf(""), PromoImage.wrapByMeasure("", 100f, ten))
    }

    @Test
    fun `超宽就断开而且一个字都不丢`() {
        val lines = PromoImage.wrapByMeasure("1234567890ab", 30f, ten)
        assertEquals(listOf("123", "456", "789", "0ab"), lines)
        assertEquals("1234567890ab", lines.joinToString(""))
    }

    @Test
    fun `英文在空格处断行不破词`() {
        assertEquals(listOf("abc", "def"), PromoImage.wrapByMeasure("abc def", 55f, ten))
    }

    @Test
    fun `串里的换行是强制换行`() {
        assertEquals(listOf("ab", "cd"), PromoImage.wrapByMeasure("ab\ncd", 999f, ten))
    }

    @Test
    fun `一个字比整行宽也不会卡住`() {
        assertEquals(listOf("中", "文", "中", "文"), PromoImage.wrapByMeasure("中文中文", 5f, ten))
    }

    @Test
    fun `行尾的空格不留在行里`() {
        assertEquals(listOf("1234"), PromoImage.wrapByMeasure("1234   ", 999f, ten))
    }

    // ---------------------------------------------------------------- 缩字号

    @Test
    fun `放得下时不缩字号`() {
        val fit = PromoImage.fitLines("12345", 100f, 20f, 10f, 1, half)
        assertEquals(20f, fit.size, 0.001f)
        assertEquals(listOf("12345"), fit.lines)
    }

    @Test
    fun `放不下就缩到刚好放得下`() {
        val fit = PromoImage.fitLines("1234567890", 50f, 20f, 8f, 1, half)
        assertEquals(10f, fit.size, 0.001f)
        assertEquals(listOf("1234567890"), fit.lines)
    }

    @Test
    fun `缩到下限还放不下就截断并加省略号`() {
        val fit = PromoImage.fitLines("1234567890", 50f, 20f, 20f, 1, half)
        assertEquals(20f, fit.size, 0.001f)
        assertEquals(listOf("1234…"), fit.lines)
    }

    @Test
    fun `任何一条说明都排得进两行且不越界`() {
        val maxWidth = 240f
        for (f in PromoImage.features()) {
            val fit = PromoImage.fitLines(f.desc, maxWidth, 24f, 18f, 2, half)
            assertTrue(fit.lines.size in 1..2)
            for (l in fit.lines) {
                assertTrue("这一行超宽了：" + l, l.length * fit.size * 0.5f <= maxWidth + 0.01f)
            }
        }
    }

    @Test
    fun `任何一个标题都排得进一行且不越界`() {
        val maxWidth = 240f
        for (f in PromoImage.features()) {
            val fit = PromoImage.fitLines(f.title, maxWidth, 34f, 24f, 1, half)
            assertEquals(1, fit.lines.size)
            assertTrue(fit.lines[0].length * fit.size * 0.5f <= maxWidth + 0.01f)
        }
    }

    @Test
    fun `空白文案回一行空而不是抛异常`() {
        val fit = PromoImage.fitLines("   ", 100f, 20f, 10f, 1, half)
        assertEquals(listOf(""), fit.lines)
    }

    // ------------------------------------------------------------------
    // 以下是这一批（介绍图文案精简）新增的用例，**原有用例一条都没改**。
    // ------------------------------------------------------------------

    @Test
    fun `每一条说明都是一句话说不完就是没想清楚`() {
        // 判断标准：一句能说完的事，不在同一段里再讲第二件。屏上每格最多两行，
        // 标点是最好的尺子 —— 多出一个句号，通常就是又塞了一件事进来。
        for (f in PromoImage.features()) {
            val stops = f.desc.count { it == '。' }
            assertTrue("「" + f.desc + "」出现了 " + stops + " 句，最多只能一句", stops <= 1)
        }
    }

    @Test
    fun `说明里不出现半角的冒号与感叹号`() {
        // 中文正文里一律用全角标点；半角「:」和「!」在 1080 宽的图上看着别扭。
        for (f in PromoImage.features()) {
            assertFalse("说明里有半角冒号：" + f.desc, f.desc.contains(':'))
            assertFalse("说明里有半角感叹号：" + f.desc, f.desc.contains('!'))
        }
    }

    @Test
    fun `说明顶多两行四十个字`() {
        // 三列格子每格 288 宽、左右各留 24 的边距，正文可用宽度约 240：汉字在 24 号字下
        // 每字约 12 宽，一行 20 个、两行 40 个。所以 40 个字是「排得进两行」的上限，
        // 这里钉住它，比上面那条按假量字算的宽度断言更早拦住啰嗦的说明。
        // （说明可能由两段字符串拼起来，这里比的是拼好之后的长度。）
        for (f in PromoImage.features()) {
            assertTrue("说明太长了（" + f.desc.length + " 字）：" + f.desc, f.desc.length <= 40)
        }
    }

    @Test
    fun `页脚第三行也带着版本号和生成日期`() {
        // 页脚三行是「隐私 / 非官方 / 版本+日期」，版本行上还有一个小分隔点；
        // 这一条与上面那几个页脚用例互为补充：那条钉格式，这条钉「版本与日期都得在」。
        val lines = PromoImage.footerLines("1.2.3", "2026-02-14")
        assertEquals(3, lines.size)
        assertTrue(lines[2].contains("1.2.3"))
        assertTrue(lines[2].contains("2026-02-14"))
        assertTrue(lines[2].contains("·"))
    }

    @Test
    fun `每格的名字都不超过十个字`() {
        // 格子标题栏只放得下一行，字号 34 起、放不下会缩到 24；名字太长就一定缩，
        // 缩过之后与旁边两格不一样高，看着乱。最长的一条是「导出图片与 PDF」（9 个字符），
        // 所以钉 10 —— 钉 8 会把它误伤，钉得比它松又没有意义。
        for (f in PromoImage.features()) {
            assertTrue("名字太长了（" + f.title.length + " 字）：" + f.title, f.title.length <= 10)
        }
    }

    @Test
    fun `介绍图的功能清单还是十六条`() {
        // 第二章那张表列的是十六条（图书馆这条线的那四格，加上 1.4.5 收尾新加的「局域网传文件」）。改条数就要连着
        // 改 README 与上面那条逐字断言的用例，所以在这里单独钉一条，让「多加了一格」在测试名上就看得出来。
        assertEquals(16, PromoImage.features().size)
    }

    @Test
    fun `介绍图的功能说明与设计母版脚本逐字一致`() {
        // design/intro/make_poster.py 出的是介绍图母版成品（design/intro/intro-poster.png），
        // 它里面那份 FEATURES 清单必须与这里逐字一致 —— 两边一起改，少改一边就红。
        // 脚本不在 app 模块里，单测读源码文本核对（同工程；Gradle 跑单测时工作目录
        // 可能是 app 模块、也可能是工程根，两条路径都试）。
        val candidates = listOf(File("../design/intro/make_poster.py"), File("design/intro/make_poster.py"))
        val hit = candidates.firstOrNull { it.isFile }
            ?: throw IllegalStateException("找不到母版脚本，试过：" + candidates.joinToString(" 与 "))
        val source = hit.readText()
        for (f in PromoImage.features()) {
            assertTrue("母版脚本里少了这一格：" + f.title, source.contains(f.title))
            assertTrue("母版脚本里少了这段说明：" + f.desc, source.contains(f.desc))
        }
        assertTrue("母版脚本里还留着「等页面直接看」这类旧说明", !source.contains("等页面直接看"))
    }
}
