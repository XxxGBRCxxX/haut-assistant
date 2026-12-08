package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 水电折线图的转换逻辑。
 *
 * 重点钉住两件事：
 * 1. **服务器给的空值/怪值不许被当成 0** —— 0 度是「那天真没用」，跟「没数据」是两回事
 * 2. 少画了几天，note 里要说出来
 */
class WaterChartTest {

    private fun rows(vararg pairs: Pair<String, String>) = pairs.toList()

    // ── parseKwh ──

    @Test
    fun `普通小数能解析`() {
        assertEquals(1.23, WaterChart.parseKwh("1.23")!!, 1e-9)
    }

    @Test
    fun `带度字能解析`() {
        assertEquals(1.23, WaterChart.parseKwh("1.23度")!!, 1e-9)
    }

    @Test
    fun `带 kWh 也能解析`() {
        assertEquals(2.5, WaterChart.parseKwh("2.5kWh")!!, 1e-9)
    }

    @Test
    fun `整数能解析`() {
        assertEquals(0.0, WaterChart.parseKwh("0")!!, 1e-9)
        assertEquals(7.0, WaterChart.parseKwh("7")!!, 1e-9)
    }

    @Test
    fun `空串回 null 而不是零`() {
        assertNull(WaterChart.parseKwh(""))
        assertNull(WaterChart.parseKwh("   "))
        assertNull(WaterChart.parseKwh(null))
    }

    @Test
    fun `认不出的回 null`() {
        assertNull(WaterChart.parseKwh("--"))
        assertNull(WaterChart.parseKwh("暂无"))
        assertNull(WaterChart.parseKwh("N/A"))
    }

    @Test
    fun `负数回 null`() {
        // 服务器出错会给 -1 之类；用电量不可能是负数
        assertNull(WaterChart.parseKwh("-1"))
        assertNull(WaterChart.parseKwh("-0.5"))
    }

    // ── shortLabel ──

    @Test
    fun `完整日期收成月日`() {
        assertEquals("07-08", WaterChart.shortLabel("2026-07-08"))
        assertEquals("07-08", WaterChart.shortLabel("2026/07/08"))
    }

    @Test
    fun `个位数月份补零`() {
        assertEquals("07-08", WaterChart.shortLabel("2026-7-8"))
    }

    @Test
    fun `已经是短标签就原样`() {
        assertEquals("07-08", WaterChart.shortLabel("07-08"))
        assertEquals("7月", WaterChart.shortLabel("7月"))
    }

    @Test
    fun `空标签回问号`() {
        assertEquals("?", WaterChart.shortLabel(""))
    }

    // ── trimKwh ──

    @Test
    fun `多余的小数位收掉`() {
        assertEquals("1.23", WaterChart.trimKwh(1.234))
        assertEquals("1.24", WaterChart.trimKwh(1.235))
    }

    @Test
    fun `整数不带小数点`() {
        assertEquals("2", WaterChart.trimKwh(2.0))
        assertEquals("0", WaterChart.trimKwh(0.0))
    }

    // ── series ──

    @Test
    fun `正常数据点数对得上`() {
        val s = WaterChart.series(
            rows("2026-07-08" to "1.23", "2026-07-09" to "0.98", "2026-07-10" to "2.00"),
            "近 7 天用电"
        )
        assertEquals(3, s.points.size)
        assertEquals("近 7 天用电", s.name)
        assertEquals(WaterChart.UNIT_KWH, s.unit)
        assertEquals("07-08", s.points[0].label)
        assertEquals(1.23f, s.points[0].value, 1e-4f)
        assertEquals("1.23", s.points[0].valueText)
    }

    @Test
    fun `坏数据被跳过且 note 里说明`() {
        val s = WaterChart.series(
            rows("2026-07-08" to "1.23", "2026-07-09" to "", "2026-07-10" to "--"),
            "近 7 天用电"
        )
        assertEquals(1, s.points.size)
        assertTrue("note 要说清少了几条，实际：" + s.note, s.note.contains("2"))
        assertTrue(s.note.contains("没画进曲线"))
    }

    @Test
    fun `全是坏数据时点数为空但 note 仍然说实话`() {
        val s = WaterChart.series(rows("a" to "", "b" to "--"), "近 7 天用电")
        assertEquals(0, s.points.size)
        assertTrue(s.note.contains("2"))
    }

    @Test
    fun `note 里写明单位是度不是钱`() {
        val s = WaterChart.series(rows("2026-07-08" to "1.23"), "近 7 天用电")
        assertTrue("note 必须说清单位是度，实际：" + s.note, s.note.contains("度"))
        assertTrue("note 要提醒电价另算，实际：" + s.note, s.note.contains("电价"))
    }

    @Test
    fun `detail 那句话带原始日期`() {
        val s = WaterChart.series(rows("2026-07-08" to "1.23"), "近 7 天用电")
        assertEquals("2026-07-08：1.23 度", s.points[0].detail)
    }

    // ── emptyHint ──

    @Test
    fun `空提示要说清是服务器没给`() {
        assertTrue(WaterChart.emptyHint(true).contains("服务器"))
        assertTrue(WaterChart.emptyHint(false).contains("服务器"))
    }

    @Test
    fun `两个空提示不一样`() {
        assertTrue(WaterChart.emptyHint(true) != WaterChart.emptyHint(false))
    }
}
