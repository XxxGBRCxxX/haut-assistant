package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 个人主页那一行登录状态的文案（[PlatformLoginText]）。
 *
 * 钉住四件事：
 * ① 三个小项的顺序固定、形状逐字是「教务系统 √ · 图书馆 √ · 智慧空间 √」；
 * ② 「没登录」「登录过期」「这次没问到」是**三句不同的话**，不许混着数、也不许混着画记号；
 * ③ 「能用」的含义是「刚才那次请求被服务端接受了」——**旧口径「已登录」不许再回来**
 *   （那是把「本机罐里有 Cookie」说成了「服务端认你」，2026-10-15 就是这么错的）；
 * ④ 所有给用户看的输出里**没有冒号**（工程硬约定：说明句不写冒号）。
 *
 * 旧的 `summary` 与 `hint`（「三处都登上了」那种说法）在 2026-10-16 连那张卡一起删了，
 * 这里也不再钉它们 —— 要钉的是新那一行。
 */
class PlatformLoginTextTest {

    private val all = listOf(
        PlatformLoginText.Level.IN,
        PlatformLoginText.Level.OUT,
        PlatformLoginText.Level.UNKNOWN,
        PlatformLoginText.Level.EXPIRED
    )

    /** 时间串里的冒号不算说明句的冒号；这里的文案本来没有时间，但断言按工程口径先抠一遍 */
    private fun noColon(text: String): Boolean =
        !text.replace(Regex("\\d{1,2}:\\d{2}"), "").contains(':') &&
            !text.contains('：')

    @Test
    fun `三行按教务 书目系统 智慧空间的固定顺序给`() {
        val lines = PlatformLoginText.lines(
            PlatformLoginText.Level.IN,
            PlatformLoginText.Level.OUT,
            PlatformLoginText.Level.UNKNOWN
        )
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith(PlatformLoginText.NAME_JWC))
        assertTrue(lines[1].startsWith(PlatformLoginText.NAME_OPAC))
        assertTrue(lines[2].startsWith(PlatformLoginText.NAME_WSLIB))
        assertEquals("教务系统 · 能用", lines[0])
        assertEquals("图书馆书目系统 · 没登录", lines[1])
        assertEquals("智慧空间 · 这次没问到", lines[2])
    }

    @Test
    fun `并排那一行的三个小项逐字是这样`() {
        val i = PlatformLoginText.Level.IN
        val o = PlatformLoginText.Level.OUT
        val u = PlatformLoginText.Level.UNKNOWN
        val e = PlatformLoginText.Level.EXPIRED
        // 全都能用：三个勾（**三个都用短名** —— 用户 2026-10-16 那张截图上第三项被切掉半颗字）
        assertEquals("教务 √ · 图书馆 √ · 智慧空间 √", PlatformLoginText.row(i, i, i))
        // 图书馆过期、智慧空间这次没问到（记号绝不能都画成叉）
        assertEquals("教务 √ · 图书馆 × · 智慧空间 ？", PlatformLoginText.row(i, e, u))
        // 教务还没验证、图书馆能用、智慧空间没登录
        assertEquals("教务 × · 图书馆 √ · 智慧空间 ×", PlatformLoginText.row(o, i, o))
        // 单项的形状（「图书馆」是短名 —— 并排三个小项用长名会把第三项挤出屏幕）
        assertEquals("图书馆 √", PlatformLoginText.item(PlatformLoginText.SHORT_OPAC, i))
        assertEquals("图书馆 ×", PlatformLoginText.item(PlatformLoginText.SHORT_OPAC, e))
        assertEquals("图书馆 ？", PlatformLoginText.item(PlatformLoginText.SHORT_OPAC, u))
        assertEquals("智慧空间 √", PlatformLoginText.item(PlatformLoginText.SHORT_WSLIB, i))
    }

    @Test
    fun `并排那一行只用短名，长名留给三行形式`() {
        val i = PlatformLoginText.Level.IN
        assertEquals("教务", PlatformLoginText.SHORT_JWC)
        assertEquals("图书馆", PlatformLoginText.SHORT_OPAC)
        assertEquals("智慧空间", PlatformLoginText.SHORT_WSLIB)
        val row = PlatformLoginText.row(i, i, i)
        // 「教务系统」四个字是徽标（教务会话有效）已经给出的上下文，小项里再写一遍是重复，
        // 而且会把第三项挤出去 —— 这正是用户 2026-10-16 截图里被切掉半颗「智」的原因
        assertFalse("并排那一行不许再写「教务系统」", row.contains("系统"))
        assertFalse("并排那一行不许出现「书目」", row.contains("书目"))
        // 长名还在：需要说全的三行形式照旧用它
        assertEquals("教务系统 · 能用", PlatformLoginText.lines(i, i, i)[0])
        assertEquals("图书馆书目系统 · 能用", PlatformLoginText.lines(i, i, i)[1])
    }

    @Test
    fun `能用说的是刚才那次请求被接受了，旧口径已登录不许回来`() {
        assertEquals("能用", PlatformLoginText.word(PlatformLoginText.Level.IN))
        assertEquals("没登录", PlatformLoginText.word(PlatformLoginText.Level.OUT))
        assertEquals("这次没问到", PlatformLoginText.word(PlatformLoginText.Level.UNKNOWN))
        assertEquals("登录过期", PlatformLoginText.word(PlatformLoginText.Level.EXPIRED))
        // 「已登录」是 2026-10-15 的错口径：罐里有 Cookie 就被说成服务端认了
        for (a in all) {
            val line = PlatformLoginText.line(PlatformLoginText.NAME_OPAC, a)
            assertFalse("这一行又用「已登录」把 Cookie 说成了登录状态 —— 「$line」", line.contains("已登录"))
        }
    }

    @Test
    fun `没问到与没登录、与过期是三种记号`() {
        val i = PlatformLoginText.Level.IN
        val o = PlatformLoginText.Level.OUT
        val u = PlatformLoginText.Level.UNKNOWN
        val e = PlatformLoginText.Level.EXPIRED
        assertEquals("√", PlatformLoginText.mark(i))
        assertEquals("×", PlatformLoginText.mark(o))
        assertEquals("×", PlatformLoginText.mark(e))
        assertEquals("？", PlatformLoginText.mark(u))
        // 「这次没问到」绝不能画成「没登录」那个记号：那是把不知道说成确定没有
        assertFalse(PlatformLoginText.mark(u) == PlatformLoginText.mark(o))
        assertFalse(PlatformLoginText.mark(u) == PlatformLoginText.mark(e))
    }

    @Test
    fun `没问到那一句要把网页外壳这条可能也说出来`() {
        val note = PlatformLoginText.note(
            PlatformLoginText.Level.IN,
            PlatformLoginText.Level.UNKNOWN,
            PlatformLoginText.Level.IN
        )
        assertTrue(note, note.contains("图书馆这次没问到"))
        // 三种可能都要写出来：用户 2026-10-16 那台手机上落的是第三种（服务器回的是网页外壳）
        assertTrue(note, note.contains("网络不通"))
        assertTrue(note, note.contains("服务器报错"))
        assertTrue("第三种可能是这次新补的", note.contains("或者它回的是一页网页而不是数据"))
        assertTrue(note, note.contains("不是没登录"))
        assertTrue(noColon(note))
    }

    @Test
    fun `那一行下面那句实话说了不是权威判定，也说了怎么再问`() {
        val i = PlatformLoginText.Level.IN
        val e = PlatformLoginText.Level.EXPIRED
        val u = PlatformLoginText.Level.UNKNOWN
        val note = PlatformLoginText.note(i, i, i)
        assertTrue(note, note.contains("不是平台的权威判定"))
        assertTrue(note, note.contains("再问一次"))
        // 过期的项要指路去图书馆那一页重新登一次
        val expired = PlatformLoginText.note(i, e, i)
        assertTrue(expired, expired.contains("登录过期"))
        assertTrue(expired, expired.contains("图书馆那一页重新登录"))
        // 没问到的那一项要说清「不是没登录」，别让用户白跑一趟
        val missed = PlatformLoginText.note(i, u, u)
        assertTrue(missed, missed.contains("图书馆、智慧空间这次没问到"))
        assertTrue(missed, missed.contains("不是没登录"))
        // 教务那一项的含义（它是本机记录 + 刚才那次请求），两种都照实说
        assertTrue(PlatformLoginText.note(i, i, i).contains("刚才那次教务请求被接受了"))
        assertTrue(PlatformLoginText.note(PlatformLoginText.Level.OUT, i, i).contains("课表"))
    }

    @Test
    fun `一行文案里没有冒号`() {
        for (a in all) for (b in all) for (c in all) {
            for (line in PlatformLoginText.lines(a, b, c)) {
                assertTrue("这一行里出现了冒号：" + line, noColon(line))
            }
            assertTrue(noColon(PlatformLoginText.row(a, b, c)))
            assertTrue(noColon(PlatformLoginText.note(a, b, c)))
            for (level in all) {
                assertTrue(noColon(PlatformLoginText.item(PlatformLoginText.SHORT_OPAC, level)))
                assertTrue(noColon(PlatformLoginText.word(level)))
            }
        }
    }

    @Test
    fun `平台名是界面上逐字那三个，并排那一行还有短名`() {
        assertEquals("教务系统", PlatformLoginText.NAME_JWC)
        assertEquals("图书馆书目系统", PlatformLoginText.NAME_OPAC)
        assertEquals("图书馆", PlatformLoginText.SHORT_OPAC)
        assertEquals("智慧空间", PlatformLoginText.NAME_WSLIB)
        assertFalse(PlatformLoginText.line(PlatformLoginText.NAME_JWC, PlatformLoginText.Level.OUT).contains('：'))
    }
}
