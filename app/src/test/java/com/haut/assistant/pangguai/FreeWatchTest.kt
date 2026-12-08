package com.haut.assistant.pangguai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 胖乖空闲看守的纯逻辑（2026-12-08）。
 *
 * 只测不碰 Context 的那几支：状态解析、空闲判据、以及**文案不许出现「预约」**
 * （胖乖没有排队/保留能力，写成「已预约」会让人白跑一趟）。
 */
class FreeWatchTest {

    @Test
    fun `顶层有 deviceWorkStatus 时直接读`() {
        val o = JSONObject().put("deviceWorkStatus", 10)
        assertEquals(10, FreeWatch.statusOf(o))
    }

    @Test
    fun `字段在 data 里也能读到`() {
        val o = JSONObject().put("data", JSONObject().put("deviceWorkStatus", 21))
        assertEquals(21, FreeWatch.statusOf(o))
    }

    @Test
    fun `两处都没有时返回 null 而不是 0`() {
        assertNull(FreeWatch.statusOf(JSONObject()))
        assertNull(FreeWatch.statusOf(null))
    }

    @Test
    fun `字段不是数字时返回 null`() {
        assertNull(FreeWatch.statusOf(JSONObject().put("deviceWorkStatus", "空闲")))
    }

    @Test
    fun `负数不算合法状态`() {
        assertNull(FreeWatch.statusOf(JSONObject().put("deviceWorkStatus", -1)))
    }

    @Test
    fun `只有 10 算空闲`() {
        assertTrue(FreeWatch.isFree(10))
        assertFalse(FreeWatch.isFree(20))
        assertFalse(FreeWatch.isFree(21))
        assertFalse(FreeWatch.isFree(30))
        assertFalse(FreeWatch.isFree(null))
    }

    @Test
    fun `未知状态不许说成空闲`() {
        val line = FreeWatch.statusLine(99)
        assertTrue(line.contains("未知"))
        assertFalse(line.contains("空闲"))
    }

    @Test
    fun `查不到状态时说查不到`() {
        assertTrue(FreeWatch.statusLine(null).contains("查不到"))
    }

    @Test
    fun `有人用时说有人用`() {
        assertTrue(FreeWatch.statusLine(21).contains("有人用"))
        assertTrue(FreeWatch.statusLine(20).contains("有人用"))
        assertTrue(FreeWatch.statusLine(30).contains("有人用"))
    }

    @Test
    fun `文案里不许出现预约排队保留`() {
        val texts = listOf(
            FreeWatch.freeTitle("3号洗衣机"),
            FreeWatch.freeBody("3号洗衣机", "M123"),
            FreeWatch.watchHint("3号洗衣机"),
            FreeWatch.watchHint("")
        )
        for (t in texts) {
            assertFalse("不该出现「预约」：$t", t.contains("预约"))
            assertFalse("不该出现「排队」：$t", t.contains("排队"))
            assertFalse("不该出现「保留」：$t", t.contains("保留"))
        }
    }

    @Test
    fun `没名字时用设备编号顶上`() {
        val body = FreeWatch.freeBody("", "M777")
        assertTrue(body.contains("M777"))
    }
}
