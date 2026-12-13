package com.haut.assistant.venue

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 探测默认地址（2026-12-13）。
 *
 * 用户截图里 `/front/web/venue/appoint` 在超星那边是 404 —— 用它当默认值，
 * 每次「探一下」都只会得到一句「这个地址在超星那边是 404」，白跑。
 * 默认值必须就是**应用里那条能打开的预约链接**（带 enc / wfwEnc / code）。
 */
class VenueProbeDefaultTest {

    @Test
    fun `默认探测地址就是应用里那条预约链接`() {
        assertEquals(com.haut.assistant.campus.XgxtPages.SPORTS.url, VenueClient.DEFAULT_URL)
    }

    @Test
    fun `默认地址能过得了地址校验`() {
        assertEquals(VenueClient.DEFAULT_URL, VenueGrab.normalizeUrl(VenueClient.DEFAULT_URL))
    }

    @Test
    fun `默认地址不是那条 404 的路径`() {
        assertEquals(false, VenueClient.DEFAULT_URL.contains("/front/web/venue/appoint"))
    }
}
