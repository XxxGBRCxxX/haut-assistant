package com.haut.assistant.express

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「快递动了」的判据（2026-12-08）。
 *
 * 这一层错了的后果很具体：**消息中心被「在途」刷屏**（每查一次一条），
 * 或者**签收了却不提醒**。两种情况都在下面钉着。
 */
class ExpressNoticeTest {

    private fun result(stage: Stage, tail: String = "济南转运中心已发出"): ExpressResult =
        ExpressResult(
            carrier = Carrier.SF,
            number = "SF1234567890",
            stage = stage,
            tracks = listOf(Track("2026-12-08 09:00:00", tail)),
            platform = "快递100"
        )

    @Test
    fun `在途与揽收不打扰`() {
        assertFalse(ExpressNotice.worthy(Stage.IN_TRANSIT))
        assertFalse(ExpressNotice.worthy(Stage.PICKED))
        assertFalse(ExpressNotice.worthy(Stage.CREATED))
    }

    @Test
    fun `派送签收出问题都值得记`() {
        assertTrue(ExpressNotice.worthy(Stage.DELIVERING))
        assertTrue(ExpressNotice.worthy(Stage.DELIVERED))
        assertTrue(ExpressNotice.worthy(Stage.PROBLEM))
    }

    @Test
    fun `同一档不重复记`() {
        assertFalse(ExpressNotice.shouldNotify(Stage.DELIVERED, Stage.DELIVERED))
        assertFalse(ExpressNotice.shouldNotify(Stage.DELIVERING, Stage.DELIVERING))
    }

    @Test
    fun `从来没记过就记一次`() {
        assertTrue(ExpressNotice.shouldNotify(null, Stage.DELIVERING))
        assertTrue(ExpressNotice.shouldNotify(null, Stage.DELIVERED))
    }

    @Test
    fun `在途变化不记`() {
        assertFalse(ExpressNotice.shouldNotify(Stage.CREATED, Stage.IN_TRANSIT))
        assertFalse(ExpressNotice.shouldNotify(Stage.PICKED, Stage.IN_TRANSIT))
    }

    @Test
    fun `从在途变成签收要记`() {
        assertTrue(ExpressNotice.shouldNotify(Stage.IN_TRANSIT, Stage.DELIVERED))
    }

    @Test
    fun `标题按档位分得清`() {
        assertEquals("快递已签收", ExpressNotice.title(result(Stage.DELIVERED)))
        assertEquals("快递到派送点了", ExpressNotice.title(result(Stage.DELIVERING)))
        assertEquals("快递出问题了", ExpressNotice.title(result(Stage.PROBLEM)))
    }

    @Test
    fun `正文带单号与最新轨迹`() {
        val body = ExpressNotice.body(result(Stage.DELIVERING, "快件已到达菜鸟驿站"))
        assertTrue(body.contains("SF1234567890"))
        assertTrue(body.contains("菜鸟驿站"))
    }

    @Test
    fun `没有轨迹时正文只写单号`() {
        val r = ExpressResult(Carrier.SF, "SF1", Stage.DELIVERED, emptyList(), "快递100")
        val body = ExpressNotice.body(r)
        assertTrue(body.contains("SF1"))
        assertFalse(body.contains("："))
    }
}
