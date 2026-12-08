package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 签到子类型推断（`net/api/XxtKind.kt`）——**映射来自真账号实测**（2026-11-11，28 条活动）。
 */
class XxtKindTest {

    @Test
    fun `otherId 2 是扫码签到`() {
        assertEquals(Kind.QRCODE, XxtKind.of("2"))
        assertTrue(XxtKind.needsScan(XxtKind.of("2")))
    }

    @Test
    fun `otherId 4 是位置签到`() {
        assertEquals(Kind.LOCATION_SUBMIT, XxtKind.of("4"))
        assertFalse(XxtKind.needsScan(XxtKind.of("4")))
    }

    @Test
    fun `otherId 5 是签到码签到`() {
        assertEquals(Kind.CODE, XxtKind.of("5"))
    }

    @Test
    fun `otherId 认不出但服务端给了码，就当签到码签到`() {
        // 码是实打实的证据，比 otherId 更可信
        assertEquals(Kind.CODE, XxtKind.of("", "8899"))
        assertEquals(Kind.CODE, XxtKind.of("99", "8899"))
    }

    @Test
    fun `otherId 认不出又没码就回 null，不猜`() {
        assertNull(XxtKind.of(""))
        assertNull(XxtKind.of("99"))
        assertNull(XxtKind.of("   "))
    }

    @Test
    fun `号码前后的空格不影响`() {
        assertEquals(Kind.QRCODE, XxtKind.of(" 2 "))
    }

    // ────────── GoodSign 对照出来的两条（2026-11-11）──────────

    @Test
    fun `otherId 0 是普通签到，带 ifPhoto 才是拍照`() {
        // GoodSign 的 TaskDetail.java：case 0 里再按 ifPhoto 分普通/拍照
        assertEquals(Kind.NORMAL, XxtKind.of("0"))
        assertEquals(Kind.PHOTO_UPLOAD, XxtKind.of("0", ifPhoto = true))
    }

    @Test
    fun `otherId 3 是手势签到`() {
        assertEquals(Kind.GESTURE, XxtKind.of("3"))
    }

    @Test
    fun `ifRefreshEwm 非零才算十秒刷新`() {
        // README 那句「十秒一变」指的就是这一种 —— 原来它一直有字段可判
        assertTrue(XxtKind.refreshesQuickly("1"))
        assertTrue(XxtKind.refreshesQuickly("2"))
        assertTrue(!XxtKind.refreshesQuickly("0"))
        assertTrue(!XxtKind.refreshesQuickly(""))
        assertTrue(!XxtKind.refreshesQuickly("false"))
    }

    @Test
    fun `界面提示分三种，二维码那条要说清要扫码`() {
        assertTrue(XxtKind.note(Kind.QRCODE).contains("扫"))
        assertTrue(XxtKind.note(Kind.QRCODE).contains("enc"))
        assertTrue(XxtKind.note(Kind.LOCATION_SUBMIT).contains("位置"))
        assertTrue(XxtKind.note(Kind.CODE).contains("签到码"))
        assertTrue(XxtKind.note(null).isEmpty())
    }
}
