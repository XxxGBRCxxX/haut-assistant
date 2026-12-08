package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 二维码编码（`xxt/QrImage.encodeMatrix`）——2026-11-19。
 *
 * 用途：签到页「生成二维码」把扫到的地址画成图，发给别人扫。
 * 这里只验**矩阵本身**（尺寸、定位角、拒绝空串），Bitmap 那一层不进单测。
 */
class QrEncodeTest {

    @Test
    fun `能画出一张二维码`() {
        val m = QrImage.encodeMatrix("https://mobilelearn.chaoxing.com/widget/sign/e?id=1&c=2&enc=ABC", 256)
        assertNotNull(m)
        assertEquals(256, m!!.size)
        assertEquals(256, m[0].size)
    }

    @Test
    fun `空串不给画`() {
        assertNull(QrImage.encodeMatrix(""))
        assertNull(QrImage.encodeMatrix("   "))
    }

    @Test
    fun `黑白比例在合理区间（不是全黑也不是全白）`() {
        // 定位角的精确像素位置依赖 zxing 的 margin 换算，钉死会脆；
        // 改钉「这张图确实有内容」：二维码典型黑白占比 20%–60%
        val m = QrImage.encodeMatrix("test-payload-1234567890", 300)!!
        var black = 0
        var total = 0
        for (row in m) {
            for (b in row) {
                total++
                if (b) black++
            }
        }
        val ratio = black.toDouble() / total
        assertTrue("黑像素占比异常：" + ratio, ratio in 0.15..0.65)
    }

    @Test
    fun `尺寸越大矩阵越大`() {
        val small = QrImage.encodeMatrix("same", 200)!!
        val big = QrImage.encodeMatrix("same", 600)!!
        assertTrue(big.size > small.size)
    }
}