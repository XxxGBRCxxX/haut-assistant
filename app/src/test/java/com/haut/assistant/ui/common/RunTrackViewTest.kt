package com.haut.assistant.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跑步页上的时间与配速格式化。
 *
 * 这两处算法不难，但**错了会误导人**：
 * 配速多算一倍、时长少一个小时，用户照着这个数字去提交，报上去的数据就跟界面对不上。
 * 所以把边界钉住。
 */
class RunTrackViewTest {

    // ── clockOf ──

    @Test
    fun `不足一小时只显示分秒`() {
        assertEquals("0 分 00 秒", clockOf(0))
        assertEquals("1 分 00 秒", clockOf(60))
        assertEquals("3 分 30 秒", clockOf(210))
        assertEquals("59 分 59 秒", clockOf(3599))
    }

    @Test
    fun `满一小时带小时`() {
        assertEquals("1 时 00 分 00 秒", clockOf(3600))
        assertEquals("1 时 01 分 01 秒", clockOf(3661))
        assertEquals("2 时 30 分 00 秒", clockOf(9000))
    }

    @Test
    fun `秒数补零`() {
        // 5 秒要写成 05 秒，不能写成 5
        assertEquals("0 分 05 秒", clockOf(5))
        assertTrue(clockOf(3665).contains("05"))
    }

    @Test
    fun `负数当零处理 不显示负时长`() {
        assertEquals("0 分 00 秒", clockOf(-1))
        assertEquals("0 分 00 秒", clockOf(-999))
    }

    // ── paceOf ──

    @Test
    fun `整公里配速`() {
        // 1000 米走 360 秒 = 6 分 00 秒 / 公里
        assertEquals("6 分 00 秒 / 公里", paceOf(360, 1000.0))
    }

    @Test
    fun `两公里的配速按每公里算`() {
        // 2000 米 720 秒 = 每公里 360 秒 = 6 分 00 秒
        assertEquals("6 分 00 秒 / 公里", paceOf(720, 2000.0))
    }

    @Test
    fun `配速带零头`() {
        // 1000 米 390 秒 = 6 分 30 秒
        assertEquals("6 分 30 秒 / 公里", paceOf(390, 1000.0))
    }

    @Test
    fun `距离太短说算不出来 不编一个数`() {
        // 距离不到 1 米时除出来是个天文数字，宁可说算不出来
        assertTrue(paceOf(300, 0.0).contains("算不出来"))
        assertTrue(paceOf(300, 0.5).contains("算不出来"))
        assertTrue(paceOf(300, 1.0).contains("算不出来"))
    }

    @Test
    fun `刚好超过一米就能算`() {
        val s = paceOf(300, 2.0)
        assertTrue("超过 1 米就该算出来，实际：" + s, !s.contains("算不出来"))
    }

    @Test
    fun `配速单位写清楚是每公里`() {
        assertTrue(paceOf(360, 1000.0).endsWith("/ 公里"))
    }

    // ── 两个函数的配合 ──

    @Test
    fun `时长与配速自洽`() {
        // 3 公里、6 分配速 = 1080 秒 = 18 分
        val sec = 1080
        val meters = 3000.0
        assertEquals("18 分 00 秒", clockOf(sec))
        assertEquals("6 分 00 秒 / 公里", paceOf(sec, meters))
    }
}
