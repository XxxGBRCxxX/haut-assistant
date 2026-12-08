package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 与「真正提交成功过」的记录对照（`run/SuccessSample.kt`）。
 *
 * 基准是三条真打服务端、服务器回 `status 1` 的记录（2005 米 / 672 秒 / 1671 步 / pace 335），
 * 以及一条自由跑七步全过并拿到奖励的记录。
 */
class SuccessSampleTest {

    @Test
    fun `finish 的 15 个字段一个都不能少`() {
        assertEquals(15, SuccessSample.FINISH_FIELDS.size)
        for (k in listOf("runRecordCode", "duration", "distance", "totalStep", "paceInterval",
            "alignType", "sportType", "status", "targetPoints", "runImgRecord", "timestamp")) {
            assertTrue("缺字段 $k", SuccessSample.FINISH_FIELDS.contains(k))
        }
    }

    @Test
    fun `pois 每个点 10 个字段`() {
        assertEquals(10, SuccessSample.POI_FIELDS.size)
        assertEquals(listOf("index", "lat", "lng", "accuracy", "collectTime", "createTime",
            "runTime", "satellites", "state", "offFenceDisM"), SuccessSample.POI_FIELDS)
    }

    @Test
    fun `paceList 只有 6 个字段（成功那次就是六个）`() {
        assertEquals(listOf("index", "startTime", "endTime", "time", "distance", "pace"), SuccessSample.PACE_FIELDS)
    }

    @Test
    fun `字段少一个会被报出来`() {
        val actual = SuccessSample.POI_FIELDS.toMutableList().apply { remove("state") }
        val d = SuccessSample.diffFields("pois", SuccessSample.POI_FIELDS, actual)
        assertTrue("没报缺字段：" + d, d.any { it.detail.contains("缺字段 state") })
    }

    @Test
    fun `字段多一个也会被报出来`() {
        val actual = SuccessSample.PACE_FIELDS + "startDistance"
        val d = SuccessSample.diffFields("pace", SuccessSample.PACE_FIELDS, actual)
        assertTrue("没报多字段：" + d, d.any { it.detail.contains("多字段 startDistance") })
    }

    @Test
    fun `字段完全一致就没有差异`() {
        assertTrue(SuccessSample.diffFields("finish", SuccessSample.FINISH_FIELDS, SuccessSample.FINISH_FIELDS).isEmpty())
    }

    @Test
    fun `成功那次的数值本身不报差异`() {
        val d = SuccessSample.diffNumbers(
            distanceM = 2005.0, durationS = 672, totalStep = 1671,
            paceInterval = 50, stepInterval = 60
        )
        assertTrue("成功样例自己反而被报差异：" + d, d.isEmpty())
    }

    @Test
    fun `差得离谱的数值会被报出来`() {
        val d = SuccessSample.diffNumbers(
            distanceM = 900.0, durationS = 300, totalStep = 400,
            paceInterval = 1000, stepInterval = 30
        )
        assertEquals(5, d.size)
        assertTrue(SuccessSample.describe(d).startsWith("与成功样例的差别 5 处"))
    }

    @Test
    fun `配速 335 正好落在默认区间的中间`() {
        val cfg = RunTrack.Config()
        assertTrue("默认下限高于 335：" + cfg.paceMinSec, cfg.paceMinSec <= 335)
        assertTrue("默认上限低于 335：" + cfg.paceMaxSec, cfg.paceMaxSec >= 335)
        // 区间要够宽，抖动才有地方表现（±10 秒）
        assertTrue("默认配速区间太窄", cfg.paceMaxSec - cfg.paceMinSec >= 10)
    }

    @Test
    fun `默认步幅区间能容纳成功那次的 1_20`() {
        val cfg = RunTrack.Config()
        val stride = SuccessSample.DISTANCE_M.toDouble() / SuccessSample.TOTAL_STEP
        assertTrue("成功那次步幅 $stride 不在默认区间内",
            stride in cfg.strideMinM..cfg.strideMaxM)
    }
}
