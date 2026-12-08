package com.haut.assistant.lib

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * 把一段文本画成二维码。
 *
 * ## 为什么自己画
 * 图书馆的「电子版二维码」接口（`/opac/bibs/{bibId}/qr`）回的是**纯文本**
 * （题名、责任者、馆藏位置那一串），图要客户端自己生成 —— 前端也是这么干的。
 * 不引第三方 App、也不跳系统浏览器，省得用户回来找不到这一页。
 *
 * 用的是 zxing 的核心库（只有一个编码器，没有 Activity/相机那一堆）。
 */
object QrImage {

    /** 画不出来（空串、编码器抛错）回 null，让界面照实说「没画出来」 */
    fun bitmap(text: String, size: Int = 640): Bitmap? {
        val t = text.trim()
        if (t.isEmpty()) return null
        return runCatching { build(t, size) }.getOrNull()
    }

    private fun build(text: String, size: Int): Bitmap {
        val hints = HashMap<EncodeHintType, Any>()
        hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        // 边上留一指宽：贴在页面上时不会与卡片边撞在一起
        hints[EncodeHintType.MARGIN] = 1
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val row = y * size
            for (x in 0 until size) {
                px[row + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}
