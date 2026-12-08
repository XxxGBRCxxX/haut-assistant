package com.haut.assistant.venue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `VenuePreset` 的判据：认得出就认，认不出就说认不出（2026-12-08）。 */
class VenuePresetTest {

    @Test
    fun `两个常去的馆都在预设里且号不同`() {
        assertEquals(2, VenuePreset.LIST.size)
        assertEquals(VenuePreset.ITEM_PINGPONG, VenuePreset.LIST[0].itemId)
        assertEquals(VenuePreset.ITEM_BADMINTON, VenuePreset.LIST[1].itemId)
        assertEquals("乒乓球馆", VenuePreset.LIST[0].name)
        assertEquals("羽毛球馆", VenuePreset.LIST[1].name)
    }

    @Test
    fun `of 认得出羽毛球馆`() {
        assertEquals("羽毛球馆", VenuePreset.of(VenuePreset.ITEM_BADMINTON)?.name)
        assertNull(VenuePreset.of(99999L))
    }

    @Test
    fun `labelOf 对不认识的号如实说自定义`() {
        assertTrue(VenuePreset.labelOf(88888L).contains("88888"))
        assertTrue(VenuePreset.labelOf(88888L).contains("自定义"))
    }

    @Test
    fun `完整分享链接能认出场地号与日期`() {
        val u = "https://office.chaoxing.com/front/third/apps/reserve/item/reserve?" +
            "reserveId=11781&itemId=17464&date=2026-12-09&fidEnc=abc"
        val l = VenuePreset.parse(u)
        assertNotNull(l)
        assertEquals(17464L, l!!.itemId)
        assertEquals(11781L, l.reserveId)
        assertEquals("2026-12-09", l.date)
        assertEquals("abc", l.fidEnc)
    }

    @Test
    fun `只有 id 时也认 但 itemId 优先`() {
        assertEquals(17463L, VenuePreset.parse("x?reserveId=11781&id=17463")?.itemId)
        assertEquals(17464L, VenuePreset.parse("x?id=999&itemId=17464")?.itemId)
    }

    @Test
    fun `没带的字段用默认值而不是空串`() {
        val l = VenuePreset.parse("x?itemId=17464")
        assertNotNull(l)
        assertEquals(VenueApi.DEFAULT_RESERVE_ID, l!!.reserveId)
        assertEquals(VenueApi.DEFAULT_RESERVE_ID_ENC, l.reserveIdEnc)
        assertEquals("", l.date)
    }

    @Test
    fun `日期不是 yyyy-MM-dd 就当没带`() {
        assertEquals("", VenuePreset.parse("x?itemId=17464&date=20261209")?.date)
    }

    @Test
    fun `认不出就回 null 不猜`() {
        assertNull(VenuePreset.parse(""))
        assertNull(VenuePreset.parse("https://office.chaoxing.com/front/web/venue/appoint"))
        assertNull(VenuePreset.parse("x?itemId=abc"))
        assertNull(VenuePreset.parse("x?itemId=0"))
    }

    @Test
    fun `空输入与错链接给不同的话`() {
        assertTrue(VenuePreset.parseHint("").contains("粘"))
        assertTrue(VenuePreset.parseHint("x?foo=1").contains("场地号"))
    }
}
