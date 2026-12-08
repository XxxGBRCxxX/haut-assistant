package com.haut.assistant.ai

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * **二维码 / 条码的识别**（2026-12-02，D16 的「识别」半边）。
 *
 * 只做「给一张图 → 回里面的字符串」，不碰相机（相机页要权限与预览，单独做）。
 * 用工程里已有的 `zxing:core`（纯 Java，可在 JVM 单测里跑）。
 *
 * 纯逻辑：输入是宽高与 ARGB 像素数组，零 android 依赖。
 */
object QrDecodeCore {

    data class Hit(val text: String, val format: String)

    /**
     * 识别一张位图里的第一个码。
     *
     * @param pixels ARGB_8888 的像素（`Bitmap.getPixels` 拿到的那个）
     * @return 认不出回 null（不猜、不编）
     */
    fun decode(width: Int, height: Int, pixels: IntArray): Hit? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val source = runCatching { RGBLuminanceSource(width, height, pixels) }.getOrNull() ?: return null
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            // 统一按 UTF-8 解（不然中文会被当成 ISO-8859-1 解出乱码）
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39,
                BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.DATA_MATRIX
            )
        )
        val reader = MultiFormatReader().apply { setHints(hints) }
        return runCatching {
            val r = reader.decodeWithState(bitmap)
            if (r.text.isBlank()) null else Hit(r.text, r.barcodeFormat.name)
        }.getOrNull()
    }

    /** 生成一张二维码的模块矩阵（供单测与工具画图用）。 */
    fun encode(text: String, size: Int = 512): com.google.zxing.common.BitMatrix? {
        if (text.isBlank()) return null
        return runCatching {
            com.google.zxing.qrcode.QRCodeWriter().encode(
                text, BarcodeFormat.QR_CODE, size.coerceIn(64, 2048), size.coerceIn(64, 2048),
                mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8")
            )
        }.getOrNull()
    }

    /** 把模块矩阵摊成 ARGB 像素（黑 0xFF000000 / 白 0xFFFFFFFF）。 */
    fun pixelsOf(m: com.google.zxing.common.BitMatrix): IntArray {
        val w = m.width
        val h = m.height
        val out = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        for (y in 0 until h) for (x in 0 until w) {
            if (m.get(x, y)) out[y * w + x] = 0xFF000000.toInt()
        }
        return out
    }
}
