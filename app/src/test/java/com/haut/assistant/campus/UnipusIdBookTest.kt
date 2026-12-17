package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「最近进过的课程」小本子（2026-12-14，Alpha 9.78.12）。
 *
 * 这份测试守三件事：
 * 1. **坏记录一律丢**：解不出来的行不许变成 ID 拿去请求（宁可少一门课，也不发一个假 ID）；
 * 2. **新的在前、旧的封顶**：进第二门课不许把第一门覆盖掉，但也不能无限长；
 * 3. **同一个 ID 不重复**：再进一次只是提到最前。
 */
class UnipusIdBookTest {

    private val a = "20001217658"
    private val b = "20001219999"
    private val c = "20001220000"

    @Test
    fun encode_then_parse_round_trips() {
        val raw = UnipusIdBook.encode(listOf(UnipusIdBook.Entry(a, 1000L), UnipusIdBook.Entry(b, 2000L)))
        assertEquals(listOf(b, a), UnipusIdBook.ids(raw))
        val back = UnipusIdBook.parse(raw)
        assertEquals(2, back.size)
        assertEquals(2000L, back[0].at)
        assertEquals(b, back[0].id)
    }

    @Test
    fun junk_lines_are_dropped_not_guessed() {
        val raw = listOf(
            "",                                   // 空行
            "20001217658",                        // 没有时间戳
            "20001217658|not-a-number",           // 时间戳坏了
            "abc|1000",                           // ID 不是数字
            "1|1000",                             // ID 太短（筛选值那类）
            "20001217658|1000",                   // 唯一条好记录
            "20001217658|2000"                    // 重复，只留第一条
        ).joinToString("\n")
        val list = UnipusIdBook.parse(raw)
        assertEquals(1, list.size)
        assertEquals(a, list[0].id)
        assertEquals(1000L, list[0].at)
    }

    @Test
    fun add_puts_new_one_first_and_moves_repeat_to_front() {
        var raw = UnipusIdBook.add("", a, 1000L)
        assertEquals(listOf(a), UnipusIdBook.ids(raw))

        raw = UnipusIdBook.add(raw, b, 2000L)
        assertEquals(listOf(b, a), UnipusIdBook.ids(raw))

        // 再进一次 a：不许出现两条 a，且 a 要回到最前
        raw = UnipusIdBook.add(raw, a, 3000L)
        assertEquals(listOf(a, b), UnipusIdBook.ids(raw))
        assertEquals(3000L, UnipusIdBook.parse(raw)[0].at)
    }

    @Test
    fun add_refuses_a_non_digit_id() {
        val raw = UnipusIdBook.add("", "course-v2:Unipus+nhce+202609", 1000L)
        assertEquals("", raw)
    }

    @Test
    fun old_entries_fall_off_the_cap() {
        var raw = ""
        repeat(UnipusIdBook.MAX + 3) { i ->
            raw = UnipusIdBook.add(raw, "2000121" + (1000 + i), 1000L + i)
        }
        val ids = UnipusIdBook.ids(raw)
        assertEquals(UnipusIdBook.MAX, ids.size)
        // 最新的在最前，最旧的（第三轮之前那些）已经被挤掉
        assertEquals("2000121" + (1000 + UnipusIdBook.MAX + 2), ids.first())
        assertTrue("最旧的应当被挤掉", ids.none { it == "2000121" + 1000 })
    }

    @Test
    fun remove_takes_one_out_and_keeps_the_rest() {
        var raw = UnipusIdBook.add(UnipusIdBook.add("", a, 1000L), b, 2000L)
        raw = UnipusIdBook.remove(raw, b)
        assertEquals(listOf(a), UnipusIdBook.ids(raw))
        // 删不存在的 ID 不报错、不改别的
        assertEquals(listOf(a), UnipusIdBook.ids(UnipusIdBook.remove(raw, c)))
    }

    @Test
    fun latest_returns_blank_on_empty_book() {
        assertEquals("", UnipusIdBook.latest(""))
        assertEquals("", UnipusIdBook.latest("garbage"))
        val raw = UnipusIdBook.add("", a, 1000L)
        assertEquals(a, UnipusIdBook.latest(raw))
    }
}
