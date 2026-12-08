package com.haut.assistant.exam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ExamPlan] 的纯逻辑单测。
 *
 * 这些用例钉的是**判据**，不是文案的每个字：第一次检查为什么不报新的、
 * 表头为什么不算一条考试、指纹怎么压平 —— 这几条错了，用户收到的就是
 * 「装完应用先被刷一屏」或者「明明多了考场却没通知」。
 */
class ExamPlanTest {

    private val headers = listOf("考试名称", "考试时间", "考场")

    private fun row(vararg cells: String): List<String> = cells.toList()

    // ── items：什么算一条考试 ────────────────────────────────────────────────

    @Test
    fun `表头那一行不算一条考试`() {
        val items = ExamPlan.items(
            headers,
            listOf(
                row("考试名称", "考试时间", "考场"),
                row("高等数学", "2027-01-12 10:25", "莲4号教学楼136")
            ),
            emptyList()
        )
        assertEquals(1, items.size)
        assertEquals("高等数学", items[0].text.substringBefore(" · "))
    }

    @Test
    fun `空行不算一条考试`() {
        val items = ExamPlan.items(
            headers,
            listOf(row(""), row("   ", ""), row("大学英语", "2027-01-13 14:00", "莲5-201")),
            emptyList()
        )
        assertEquals(1, items.size)
    }

    @Test
    fun `同一行重复出现只留一条`() {
        val items = ExamPlan.items(
            headers,
            listOf(
                row("大学英语", "2027-01-13 14:00", "莲5-201"),
                row("大学英语", "2027-01-13 14:00", "莲5-201")
            ),
            emptyList()
        )
        assertEquals(1, items.size)
    }

    @Test
    fun `一行里的换行与多余空格都压平`() {
        val items = ExamPlan.items(
            headers,
            listOf(row("无机及分析\n化学", "2027-01-14   08:30", " 莲4-101 ")),
            emptyList()
        )
        assertEquals(1, items.size)
        assertEquals("无机及分析 化学 · 2027-01-14 08:30 · 莲4-101", items[0].text)
        // 指纹里用不可见分隔符，正文里用「·」，两者不许混
        assertTrue(items[0].key.contains('\u0001'))
        assertTrue(!items[0].key.contains(" · "))
    }

    /**
     * 段落**绝不能**折算成考试。
     *
     * 2026-10-15 真账号上验出来的坑：教务那页直接 GET 回来的是查询表单，
     * 表单里 21 个学年、3 个学期的 option 会变成几条段落。老实现把段落当考试，
     * 于是「0 条考试」被报成「有 4 条」，页面上还给用户列了三个下拉框的选项。
     */
    @Test
    fun `rows 一条都没有时不去拿段落凑数`() {
        val items = ExamPlan.items(
            headers,
            emptyList(),
            listOf("考试周：第 20 周", "高等数学 2027-01-12 10:25 莲4-136", "  ")
        )
        assertEquals(0, items.size)
    }

    @Test
    fun `没有考试时那一行说明要说清是教务还没排考`() {
        val note = ExamPlan.noteText(checked = true, fresh = 0, total = 0, why = "")
        assertTrue("没排考的说法里要提这一学期：$note", note.contains("这一学期"))
        assertTrue("不能把 0 条说成「有 0 条，没有新的」：$note", !note.contains("没有新的"))
        assertTrue("不许出现半角双引号", !note.contains("\""))
    }

    // ── check：第一次不报新的 ────────────────────────────────────────────────

    @Test
    fun `第一次检查一条新的都不报`() {
        val now = listOf(
            ExamPlan.Item("a", "A"),
            ExamPlan.Item("b", "B")
        )
        val c = ExamPlan.check(null, now)
        assertTrue(c.first)
        assertEquals(0, c.fresh.size)
        assertEquals(2, c.total)
    }

    @Test
    fun `第二次检查只报多出来的那几条`() {
        val now = listOf(
            ExamPlan.Item("a", "A"),
            ExamPlan.Item("b", "B"),
            ExamPlan.Item("c", "C")
        )
        val c = ExamPlan.check(setOf("a", "b"), now)
        assertTrue(!c.first)
        assertEquals(listOf("c"), c.fresh.map { it.key })
        assertEquals(3, c.total)
    }

    @Test
    fun `一条都没少也没多时不报新的`() {
        val now = listOf(ExamPlan.Item("a", "A"), ExamPlan.Item("b", "B"))
        val c = ExamPlan.check(setOf("a", "b"), now)
        assertEquals(0, c.fresh.size)
        assertEquals(2, c.total)
    }

    // ── encode / decode：空串与「一条都没有」是两件事 ────────────────────────

    @Test
    fun `编码解码往返一致`() {
        val items = listOf(ExamPlan.Item("a\u0001b", "A"), ExamPlan.Item("c", "C"))
        val text = ExamPlan.encode(items)
        assertEquals(setOf("a\u0001b", "c"), ExamPlan.decode(text))
    }

    @Test
    fun `空串解码成 null 而不是空集合`() {
        assertNull(ExamPlan.decode(""))
        assertNull(ExamPlan.decode("   "))
        // 检查过、当时一条都没有 —— 这是空集合，与 null 完全不同
        assertNotNull(ExamPlan.decode("a"))
        assertEquals(1, ExamPlan.decode("a")!!.size)
    }

    // ── seenBefore：查没查过看时刻，不看指纹串 ──────────────────────────────

    @Test
    fun `从没查过（时刻是 0）参照集合是 null`() {
        assertNull(ExamPlan.seenBefore("", 0L))
        // 就算偏好里莫名其妙留着指纹，没有时刻也当没查过（宁可只记一次）
        assertNull(ExamPlan.seenBefore("a\u0001b", 0L))
    }

    @Test
    fun `查过但一条都没有时参照集合是空集合`() {
        assertEquals(emptySet<String>(), ExamPlan.seenBefore("", 1700000000000L))
        assertEquals(emptySet<String>(), ExamPlan.seenBefore("   ", 1700000000000L))
        assertEquals(setOf("a", "b"), ExamPlan.seenBefore("a\nb", 1700000000000L))
    }

    /**
     * 真实场景：装完之后教务才排出第一条考试，那一条**必须**通知。
     *
     * 老写法只解码指纹串，0 条时指纹串是空串 ⇒ 被当成第一次检查 ⇒ 只记下来不通知。
     */
    @Test
    fun `零条之后出现的第一条要算新的`() {
        val seen = ExamPlan.seenBefore("", 1700000000000L)
        val now = listOf(ExamPlan.Item("高等数学\u00012027-01-12", "高等数学 · 2027-01-12"))
        val check = ExamPlan.check(seen, now)
        assertEquals(false, check.first)
        assertEquals(1, check.fresh.size)
        assertTrue(ExamPlan.bodyText(check.fresh, check.total).contains("高等数学"))
    }

    // ── 文案 ────────────────────────────────────────────────────────────────

    @Test
    fun `标题按几条说话`() {
        assertEquals("教务出了 1 条新的考试安排", ExamPlan.titleText(1))
        assertEquals("教务出了 3 条新的考试安排", ExamPlan.titleText(3))
    }

    @Test
    fun `正文最多列三条 多的只报个数`() {
        val fresh = (1..5).map { ExamPlan.Item("k$it", "第 $it 门") }
        val body = ExamPlan.bodyText(fresh, total = 12)
        assertTrue(body.startsWith("第 1 门；第 2 门；第 3 门"))
        assertTrue(body.contains("另有 2 条"))
        assertTrue(body.contains("一共 12 条"))
        assertTrue(body.contains("个人主页 → 考试安排"))
    }

    @Test
    fun `没有新的时正文是空串`() {
        assertEquals("", ExamPlan.bodyText(emptyList(), total = 4))
    }

    @Test
    fun `一行说明分三种说法`() {
        assertTrue(ExamPlan.noteText(false, 0, 0, "还没有登录教务账号").contains("还没有登录"))
        assertTrue(ExamPlan.noteText(true, 0, 6, "").contains("没有新的"))
        assertTrue(ExamPlan.noteText(true, 2, 8, "").contains("2 条新的"))
    }
}
