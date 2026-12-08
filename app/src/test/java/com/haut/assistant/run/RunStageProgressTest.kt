package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 单次刷取的进度解析（`run/RunStageProgress.kt`）——2026-11-19。
 *
 * 核心要求：**没有数字的阶段不许编一个比例**（进度条撒谎比没有进度条更糟）。
 */
class RunStageProgressTest {

    @Test
    fun `从上传轨迹点那句话里取出比例`() {
        val f = RunStageProgress.fractionOf("正在上传轨迹点 120/338（第 30 秒处）")
        assertTrue("应约 0.355，实际 " + f, f != null && Math.abs(f - 120.0 / 338.0) < 1e-6)
    }

    @Test
    fun `没有数字的阶段回 null，不拿零冒充`() {
        assertNull(RunStageProgress.fractionOf("正在完赛结算…"))
        assertNull(RunStageProgress.fractionOf("正在检查今天是否已跑…"))
        assertNull(RunStageProgress.fractionOf(""))
    }

    @Test
    fun `写反的分数不认`() {
        // 338/120 → done > total，明显是解析错了，不许当 280%
        assertNull(RunStageProgress.fractionOf("上传 338/120"))
    }

    @Test
    fun `阶段名把数字剥掉`() {
        assertEquals("正在上传轨迹点", RunStageProgress.labelOf("正在上传轨迹点 120/338（第 30 秒处）"))
        assertEquals("正在上传步数分段…", RunStageProgress.labelOf("正在上传步数分段…"))
    }

    @Test
    fun `完整说明带百分比`() {
        val s = RunStageProgress.describe("正在上传轨迹点 120/338（第 30 秒处）")
        assertTrue(s, s.contains("正在上传轨迹点"))
        assertTrue(s, s.contains("%"))
    }

    @Test
    fun `没有比例时原样返回`() {
        assertEquals("正在完赛结算…", RunStageProgress.describe("正在完赛结算…"))
    }
}