package com.haut.assistant.ai

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * **相机预览帧的识别**（2026-12-02，D16 相机扫码）。
 *
 * 相机回调给的是 NV21（YUV420），前 `w*h` 字节就是亮度平面 —— 正好能直接喂给
 * zxing 的 `PlanarYUVLuminanceSource`，不用先转 Bitmap（省一次拷贝与一次分配）。
 *
 * 纯逻辑（零 android 依赖），单测用合成的亮度平面跑。
 */
object QrYuv {

    /**
     * @param data NV21 帧（至少要 `w*h` 字节）
     * @param rowStride 行跨度（相机常给 `w` 之外的跨度；小于 w 时按 w 处理）
     */
    fun decode(data: ByteArray, w: Int, h: Int, rowStride: Int = w): QrDecodeCore.Hit? {
        if (w <= 0 || h <= 0 || data.size < w * h) return null
        val stride = if (rowStride < w) w else rowStride
        val src = runCatching {
            PlanarYUVLuminanceSource(data, stride, h, 0, 0, w, h, false)
        }.getOrNull() ?: return null
        val bitmap = BinaryBitmap(HybridBinarizer(src))
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE, BarcodeFormat.CODE_128, BarcodeFormat.EAN_13
            )
        )
        val reader = MultiFormatReader().apply { setHints(hints) }
        return runCatching {
            val r = reader.decodeWithState(bitmap)
            if (r.text.isBlank()) null else QrDecodeCore.Hit(r.text, r.barcodeFormat.name)
        }.getOrNull()
    }
}
