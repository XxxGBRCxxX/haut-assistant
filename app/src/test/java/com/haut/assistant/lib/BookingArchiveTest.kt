package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本机删除预约记录的账本（离线，纯 JVM）。
 *
 * 这里钉住三件事：
 * 1. 账本的行格式 —— 认不出的行整条丢（与 `DownloadDone` 一个口径：认不出不猜）、
 *    空行丢、去重、保持出现顺序，而且 [BookingArchive.encode] 写下去的东西
 *    [BookingArchive.parse] 一定读得回来（两把尺不一样就会出现「删了、下次又回来」）；
 * 2. [BookingArchive.add] 的「最新删的排最前、超上限丢最老」；
 * 3. **能不能删**的判据 —— 状态码与结束时刻两样都要看，认不出的一律不给删。
 *
 * 「现在」一律传固定值：东八区 2026-10-15 18:00 = `1_792_058_400_000` 毫秒。
 * 算法是 `SeatReminderTest` 钉住的 2026-10-15 13:13 = `1_792_041_180_000`，
 * 再加 4 小时 47 分。**写死毫秒数而不是现算**，是为了让「按本机时区换算」这种错
 * 也一起被抓住（CI 机器时区不是东八区时，现算会把它盖过去）。
 */
class BookingArchiveTest {

    /** 判据里的「现在」：东八区 2026-10-15 18:00 */
    private val now = 1_792_058_400_000L

    /** 结束时刻在「现在」之前（17:00） */
    private val endPast = "2026-10-15 17:00:00"

    /** 结束时刻正好是「现在」（18:00） */
    private val endNow = "2026-10-15 18:00:00"

    /** 结束时刻在「现在」之后（20:00） */
    private val endFuture = "2026-10-15 20:00:00"

    /** 一条预约记录。**命名参数一个不少**，免得以后 [SeatJson.Booking] 加字段时这里悄悄错位。 */
    private fun booking(id: String, status: String, end: String, descr: String = "") =
        SeatJson.Booking(
            id = id,
            what = "三层东书库南区 03桌 B座",
            where = "三层东书库南区",
            start = "2026-10-15 16:00:00",
            end = end,
            status = status,
            signIn = "2026-10-15 16:01:00",
            isRoom = false,
            descr = descr
        )

    // ------------------------------------------------------------ parse

    @Test
    fun `parse 空串与只有空白的串都回空表`() {
        assertEquals(emptyList<String>(), BookingArchive.parse(""))
        assertEquals(emptyList<String>(), BookingArchive.parse("   "))
        assertEquals(emptyList<String>(), BookingArchive.parse("\n\n\n"))
    }

    @Test
    fun `parse 空行丢掉只留 id`() {
        assertEquals(listOf("1", "2"), BookingArchive.parse("1\n\n2\n"))
        assertEquals(listOf("1", "2"), BookingArchive.parse("\n1\n  \n2\n"))
    }

    @Test
    fun `parse 去重并保持第一次出现的位置`() {
        assertEquals(listOf("2", "1", "3"), BookingArchive.parse("2\n1\n2\n3\n1"))
    }

    @Test
    fun `parse 把前后的空白收掉`() {
        assertEquals(listOf("1", "2"), BookingArchive.parse("  1  \n\t2\t\n"))
    }

    @Test
    fun `parse 认不出的行整条丢掉`() {
        // 中间夹空白的整行不是 id：多半是两行粘在一起、或界面把整行记录当成了 id
        assertEquals(listOf("1", "3"), BookingArchive.parse("1\n12 34\n3"))
        assertEquals(emptyList<String>(), BookingArchive.parse("12 34"))
        assertEquals(listOf("1"), BookingArchive.parse("1\n12 34\n \n\t\n"))
    }

    // ------------------------------------------------------------ encode

    @Test
    fun `encode 空表回空串`() {
        assertEquals("", BookingArchive.encode(emptyList()))
        assertEquals("", BookingArchive.encode(listOf("", "   ")))
    }

    @Test
    fun `encode 一行一条并且 parse 能原样读回来`() {
        val ids = listOf("2026101512345", "8", "17")
        assertEquals("2026101512345\n8\n17", BookingArchive.encode(ids))
        assertEquals(ids, BookingArchive.parse(BookingArchive.encode(ids)))
        assertEquals(emptyList<String>(), BookingArchive.parse(BookingArchive.encode(emptyList())))
    }

    @Test
    fun `encode 会把认不出的与重复的滤掉`() {
        assertEquals("1\n2", BookingArchive.encode(listOf("1", " 1 ", "2", "", "12 34")))
    }

    // ------------------------------------------------------------ add

    @Test
    fun `add 新的一条排最前`() {
        assertEquals(listOf("3", "2", "1"), BookingArchive.add(listOf("2", "1"), "3"))
        assertEquals(listOf("9"), BookingArchive.add(emptyList(), "9"))
    }

    @Test
    fun `add 已经在里面就挪到最前不重复`() {
        assertEquals(listOf("1", "3", "2"), BookingArchive.add(listOf("3", "1", "2"), "1"))
        assertEquals(listOf("1"), BookingArchive.add(listOf("1"), "1"))
    }

    @Test
    fun `add 空 id 原样回`() {
        assertEquals(listOf("2", "1"), BookingArchive.add(listOf("2", "1"), ""))
        assertEquals(listOf("2", "1"), BookingArchive.add(listOf("2", "1"), "   "))
    }

    @Test
    fun `add 认不出的 id 不落账`() {
        assertEquals(listOf("2"), BookingArchive.add(listOf("2"), "12 34"))
    }

    @Test
    fun `add 超过上限丢最老`() {
        assertEquals(200, BookingArchive.MAX)
        val full = (1..BookingArchive.MAX).map { it.toString() }
        val added = BookingArchive.add(full, "9999")
        assertEquals(BookingArchive.MAX, added.size)
        assertEquals("9999", added.first())
        assertTrue(added.contains("1"))
        assertFalse(added.contains(BookingArchive.MAX.toString()))
        assertEquals(added.size, added.toSet().size)
    }

    // ------------------------------------------------------------ remove 与 has

    @Test
    fun `remove 摘掉一条`() {
        assertEquals(listOf("3", "1"), BookingArchive.remove(listOf("3", "2", "1"), "2"))
    }

    @Test
    fun `remove 不在里面就原样回`() {
        assertEquals(listOf("3", "1"), BookingArchive.remove(listOf("3", "1"), "9"))
    }

    @Test
    fun `remove 空 id 原样回`() {
        assertEquals(listOf("3", "1"), BookingArchive.remove(listOf("3", "1"), ""))
        assertEquals(listOf("3", "1"), BookingArchive.remove(listOf("3", "1"), "  "))
    }

    @Test
    fun `has 认得出来`() {
        assertTrue(BookingArchive.has(listOf("3", "1"), "1"))
        assertTrue(BookingArchive.has(listOf(" 1 "), "1"))
        assertFalse(BookingArchive.has(listOf("3", "1"), "2"))
        assertFalse(BookingArchive.has(emptyList(), "1"))
    }

    @Test
    fun `has 认不出的 id 一律回 false`() {
        assertFalse(BookingArchive.has(listOf("1"), ""))
        assertFalse(BookingArchive.has(listOf("1"), "   "))
        assertFalse(BookingArchive.has(listOf("1"), "12 34"))
    }

    // ------------------------------------------------------------ isActive

    @Test
    fun `isActive 认得的状态码分两堆`() {
        assertTrue(BookingArchive.isActive("1"))
        assertTrue(BookingArchive.isActive("2"))
        assertTrue(BookingArchive.isActive("3"))
        assertTrue(BookingArchive.isActive("4"))
        assertTrue(BookingArchive.isActive("1000"))
        assertTrue(BookingArchive.isActive(" 1 "))
        assertFalse(BookingArchive.isActive("5"))
        assertFalse(BookingArchive.isActive("6"))
    }

    @Test
    fun `isActive 认不出的状态一律当成还活着`() {
        // 兜底只能往不给删那边倒：把还活着的预约判成结束、让用户删掉，是看不见的错
        assertTrue(BookingArchive.isActive("7"))
        assertTrue(BookingArchive.isActive(""))
        assertTrue(BookingArchive.isActive("99"))
    }

    // ------------------------------------------------------------ canDelete

    @Test
    fun `canDelete 用完了的真能删`() {
        assertTrue(BookingArchive.canDelete(booking("1", "6", endPast), now))
        assertTrue(BookingArchive.canDelete(booking("2", "1", endPast), now))
        assertTrue(BookingArchive.canDelete(booking("3", "1000", endPast), now))
    }

    @Test
    fun `canDelete 已预约还没到结束时刻不给删`() {
        assertFalse(BookingArchive.canDelete(booking("1", "1", endFuture), now))
    }

    @Test
    fun `canDelete 已签到但还没到结束时刻不给删`() {
        // 签过了不等于用完了：上午签的到、晚上才闭馆，这条现在还在进行中
        assertFalse(BookingArchive.canDelete(booking("1", "1000", endFuture), now))
        assertFalse(BookingArchive.canDelete(booking("2", "2", endFuture), now))
        assertFalse(BookingArchive.canDelete(booking("3", "3", endFuture), now))
        assertFalse(BookingArchive.canDelete(booking("4", "4", endFuture), now))
    }

    @Test
    fun `canDelete 状态认不出就不给删`() {
        assertFalse(BookingArchive.canDelete(booking("1", "7", endPast), now))
        assertFalse(BookingArchive.canDelete(booking("2", "", endPast), now))
        // 平台自己写的那句 descr 不算判据：写着「正常签退」但状态码认不出，照样不给删
        assertFalse(BookingArchive.canDelete(booking("3", "7", endPast, "正常签退"), now))
    }

    @Test
    fun `canDelete 结束时刻认不出就不给删`() {
        assertFalse(BookingArchive.canDelete(booking("1", "6", ""), now))
        assertFalse(BookingArchive.canDelete(booking("2", "6", "18:00"), now))
        assertFalse(BookingArchive.canDelete(booking("3", "6", "2026/10/15 18:00"), now))
        assertFalse(BookingArchive.canDelete(booking("4", "5", "  "), now))
    }

    @Test
    fun `canDelete 正好到结束时刻就算结束`() {
        // 边界与 SeatReminder.upcoming 那条 startAt > now 一个口径：等于 now 不算「还没到」
        assertTrue(BookingArchive.canDelete(booking("1", "1", endNow), now))
    }

    @Test
    fun `canDelete 已取消的不用等到结束时刻`() {
        // 取消了的预约不再是「已经约上」，时段没到也已经收场了
        assertTrue(BookingArchive.canDelete(booking("1", "5", endFuture), now))
        assertTrue(BookingArchive.canDelete(booking("2", "5", endPast), now))
    }

    // ------------------------------------------------------------ split

    @Test
    fun `split 两边都保持传入顺序`() {
        val all = listOf(
            booking("1", "6", endPast),
            booking("2", "1", endFuture),
            booking("3", "6", endPast),
            booking("4", "5", endPast)
        )
        val (visible, gone) = BookingArchive.split(all, listOf("3", "1"))
        assertEquals(listOf("2", "4"), visible.map { it.id })
        assertEquals(listOf("1", "3"), gone.map { it.id })
    }

    @Test
    fun `split 没删过时左边是全部`() {
        val all = listOf(booking("1", "6", endPast), booking("2", "1", endFuture))
        val (visible, gone) = BookingArchive.split(all, emptyList())
        assertEquals(listOf("1", "2"), visible.map { it.id })
        assertTrue(gone.isEmpty())
    }

    @Test
    fun `split 认不出的 id 永远不会被藏起来`() {
        val all = listOf(booking("1", "6", endPast), booking("12 34", "6", endPast))
        val (visible, gone) = BookingArchive.split(all, listOf("1", "12 34"))
        assertEquals(listOf("12 34"), visible.map { it.id })
        assertEquals(listOf("1"), gone.map { it.id })
    }

    // ------------------------------------------------------------ 文案

    @Test
    fun `hiddenTitle 零条与若干条`() {
        assertEquals("没有已删除的记录", BookingArchive.hiddenTitle(0))
        assertEquals("没有已删除的记录", BookingArchive.hiddenTitle(-1))
        assertEquals("已删除的记录（1 条）", BookingArchive.hiddenTitle(1))
        assertEquals("已删除的记录（3 条）", BookingArchive.hiddenTitle(3))
    }
}
