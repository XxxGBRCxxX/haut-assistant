package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 二维码签到的 enc 提取（`xxt/QrEnc.kt`）。
 *
 * 样本取自学通扫码后常见的几种地址形态；**认不出时必须回空串**，
 * 不许拿 activeId 冒充 enc（拿错值去签只会得到一句含糊的失败）。
 */
class QrEncTest {

    @Test
    fun `从 stuSignajax 地址里挑出 enc`() {
        val url = "https://mobilelearn.chaoxing.com/pptSign/stuSignajax?activeId=1793687497000&enc=a1b2c3d4e5f60718"
        assertEquals("a1b2c3d4e5f60718", QrEnc.extract(url))
        assertEquals("1793687497000", QrEnc.activeIdOf(url))
    }

    @Test
    fun `从 efficientSign 地址里挑出 enc`() {
        val url = "https://mobilelearn.chaoxing.com/widget/sign/efficientSign?activeId=123456&enc=ZZ99yyXX88ww77vv"
        assertEquals("ZZ99yyXX88ww77vv", QrEnc.extract(url))
    }

    @Test
    fun `从 JSON 里挑出 enc`() {
        assertEquals("AB12CD34EF567890", QrEnc.extract("""{"enc":"AB12CD34EF567890","activeId":"1234"}"""))
    }

    @Test
    fun `整串就是 enc 值时直接认`() {
        assertEquals("a1b2c3d4e5f60718", QrEnc.extract("a1b2c3d4e5f60718"))
        assertEquals("ABCDEF0123456789", QrEnc.extract("  ABCDEF0123456789  "))
    }

    @Test
    fun `纯数字不当 enc`() {
        // 17 位纯数字是 activeId 的形状，不是 enc
        assertEquals("", QrEnc.extract("1793687497000"))
    }

    @Test
    fun `路径里的 enc 也认`() {
        assertEquals("a1b2c3d4", QrEnc.extract("https://mobilelearn.chaoxing.com/enca1b2c3d4/page"))
    }

    @Test
    fun `认不出就回空串，不瞎猜`() {
        assertEquals("", QrEnc.extract(""))
        assertEquals("", QrEnc.extract("随便一段话"))
        assertEquals("", QrEnc.extract("https://mobilelearn.chaoxing.com/widget/sign/index"))
    }

    @Test
    fun `activeId 只认四位以上的数字`() {
        assertEquals("", QrEnc.activeIdOf("activeId=12"))
        assertEquals("1793687497000", QrEnc.activeIdOf("activeId=1793687497000"))
    }

    // ────────── 真实扫码 URL（2026-11-11 从教室大屏照片里解出来的，逐字）──────────

    private val realScan = "https://mobilelearn.chaoxing.com/widget/sign/e" +
        "?id=2000180021958&c=519814&enc=0E6DE1D130FED1A16FD2D1A41B2642F0" +
        "&DB_STRATEGY=PRIMARY_KEY&STRATEGY_PARA=id"

    @Test
    fun `真实扫码地址里能捞出 enc`() {
        assertEquals("0E6DE1D130FED1A16FD2D1A41B2642F0", QrEnc.extract(realScan))
    }

    @Test
    fun `真实扫码地址里活动号藏在 id 而不是 activeId`() {
        // 这条是 2026-11-11 抓到的真 bug：早先只认 activeId=，扫码这条路活动号永远填不进去
        assertEquals("2000180021958", QrEnc.activeIdOf(realScan))
    }

    @Test
    fun `真实扫码地址里还能认出 c`() {
        assertEquals("519814", QrEnc.candidateOf(realScan))
        assertEquals("", QrEnc.candidateOf("https://x/y?id=1&enc=ABC"))
    }

    @Test
    fun `四张照片的 enc 都是 32 位大写 hex`() {
        // 四组真实样本（同一活动、不同时刻）——形态固定，值每次都变
        val encs = listOf(
            "0E6DE1D130FED1A16FD2D1A41B2642F0",
            "0E4294AAEB58B85C955A09A4FE737145",
            "EE95C370E938ACCE8F2FADDD03F275C0",
            "7F9A62C86857E961FC68E1ECD32B2A49"
        )
        for (e in encs) {
            assertEquals("不是 32 位：" + e, 32, e.length)
            assertTrue("不是大写 hex：" + e, e.all { it in '0'..'9' || it in 'A'..'F' })
            assertTrue("同一活动两次的 enc 不该相同", encs.toSet().size == 4)
        }
    }

    @Test
    fun `界面那句判断分三种`() {
        assertTrue(QrEnc.describe("").isEmpty())
        assertTrue(QrEnc.describe("a1b2c3d4e5f60718").contains("已认出"))
        assertTrue(QrEnc.describe("随便一段话").contains("没认出"))
    }

    @Test
    fun `enc 里带百分号编码会被解出来`() {
        // 少数页面把 enc 转义过（+ / = 那类）
        assertEquals("ab+cd/ef==", QrEnc.extract("?enc=ab%2Bcd%2Fef%3D%3D"))
    }
}
