package com.haut.assistant.xxt

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.io.InputStream

/**
 * 从图片里解二维码（2026-11-11）。
 *
 * ## 为什么需要它
 * 二维码签到的 `enc` 服务端**不下发**（5.26.0 实证），只能扫码。而「扫」不一定要用相机：
 * 用户已经拍了照、或者从相册里选一张，**App 自己解**比让他开相机再对准省事得多 ——
 * 尤其是坐在后排拍的照片，人眼看着糊，程序反而能解（`jsqr` 在这四张 810×1440 的照片上全部成功）。
 *
 * ## 用 zxing core（本来就在依赖里）
 * `com.google.zxing:core` 是图书馆二维码**编码**用的，它同样带解码器（`MultiFormatReader`）。
 * Android 运行时 `BitmapFactory` 能解 JPEG/PNG → 转成 zxing 要的亮度数组 → 解。
 *
 * **注意**：这段代码**不能**放进 JVM 单元测试跑 —— Android SDK 的 `java.awt` 是裁剪过的，
 * 而 `BitmapFactory` 也只在运行时存在。所以这里不做单测，改成「拿真图跑一次」验证（见文档）。
 *
 * ## 实测：缩略图救不回来（2026-11-11）
 * 用户发来一张聊天截图，里面的教室照片是 **150px 缩略图**，二维码约 40px。
 * 我拿 jsqr 试了 1×/2×/4×/6× 四种倍率，**全部解不出** —— 模块只有一两像素，
 * 二值化之后就糊了，信息已经丢了。所以界面上要建议用户「点开原图」或「直接对着屏幕扫」，
 * 而不是让他反复试同一张缩略图。
 *
 * ## 解不出来时
 * 回 null，调用方说「这张图里没认出二维码」并建议重拍/放大 —— **不猜 enc**。
 */
object QrImage {

    /** 从字节流解（相册/相机给的 `content://` 都先读成流）。 */
    fun decode(stream: InputStream): String? {
        val bytes = runCatching { stream.readBytes() }.getOrNull() ?: return null
        return decode(bytes)
    }

    /** 从图片字节解。 */
    fun decode(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val bmp = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        }.getOrNull() ?: return null
        return decode(bmp)
    }

    /**
     * 从位图解。多试两种规格：原图、以及缩小一半（大图直接喂 zxing 又慢又容易失败）。
     */
    fun decode(bitmap: Bitmap): String? {
        decodeOnce(bitmap)?.let { return it }

        // 大图：缩一半往往更好解（照片里码只占一小块，整帧喂进去又慢又容易失败）
        if (bitmap.width > 1600) {
            val half = runCatching {
                Bitmap.createScaledBitmap(bitmap, bitmap.width / 2, bitmap.height / 2, true)
            }.getOrNull()
            if (half != null && half !== bitmap) {
                decodeOnce(half)?.let { return it }
            }
        }

        // 小图：放大再试（2026-11-11 加的）。
        // 缩略图里二维码的模块可能只有一两个像素，放大不能凭空造出信息，
        // 但能让 zxing 的局部自适应二值化有更多像素可用 —— 300px 的截图放大三倍常常就解出来了。
        if (bitmap.width < 900) {
            for (times in intArrayOf(2, 3)) {
                val big = runCatching {
                    Bitmap.createScaledBitmap(
                        bitmap,
                        bitmap.width * times,
                        bitmap.height * times,
                        true
                    )
                }.getOrNull() ?: continue
                decodeOnce(big)?.let { return it }
            }
        }
        return null
    }

    private fun decodeOnce(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader()
        return try {
            reader.setHints(
                mapOf(
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.QR_CODE),
                )
            )
            reader.decode(binary).text
        } catch (t: Throwable) {
            null
        } finally {
            reader.reset()
        }
    }

    /**
     * 一张图 → （活动号, enc, c）三件套；解不出或认不出就返回 null。
     *
     * 这是界面上「选图/拍照签到」那条路的唯一出口，把「解码 + 提取」收在一起。
     */
    fun readSign(bitmap: Bitmap): SignQr? {
        val text = decode(bitmap) ?: return null
        val enc = QrEnc.extract(text)
        if (enc.isBlank()) return null
        return SignQr(
            activeId = QrEnc.activeIdOf(text),
            enc = enc,
            candidate = QrEnc.candidateOf(text),
            raw = text
        )
    }

    /** 扫码读到的东西。 */
    data class SignQr(
        /** 活动号（扫码 URL 里的 `id=`） */
        val activeId: String,
        /** 32 位 hex */
        val enc: String,
        /** 扫码 URL 里的 `c`（与 enc 成对变化，用途未知） */
        val candidate: String,
        /** 二维码原文（排查时看） */
        val raw: String
    )

    /**
     * 把一段文字画成二维码（**纯计算，返回矩阵**，不碰 Android 的 Bitmap）。
     *
     * ## 为什么单独拆出来
     * 「生成二维码图片」这个功能要能单测：矩阵对不对（尺寸、找定位角）、
     * 能不能被同一个解码器读回来 —— 这些不需要 Android 就能验。
     *
     * ## 用到的地方
     * 签到页的「生成二维码」按钮：把扫到的 `widget/sign/e?id=..&c=..&enc=..` 画成图，
     * 发给别人扫。**注意 enc 会过期**（实测 81 分钟后签不上），所以这是「有效期内共享」，
     * 不是「永久有效」。
     *
     * @param text 要编码的文字（二维码原文）
     * @param size 边长（像素，默认 512；太小扫不出，太大占内存）
     * @return 行优先的布尔矩阵（true = 黑），编码失败回 null
     */
    fun encodeMatrix(text: String, size: Int = 512): Array<BooleanArray>? {
        if (text.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8",
                // 二维码标准要求四周留白，不留白扫不出来
                com.google.zxing.EncodeHintType.MARGIN to 2
            )
            val matrix = com.google.zxing.qrcode.QRCodeWriter()
                .encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, hints)
            Array(matrix.height) { y ->
                BooleanArray(matrix.width) { x -> matrix.get(x, y) }
            }
        }.getOrNull()
    }

    /** 矩阵 → Android Bitmap（只在 UI 层调，不进单测）。 */
    fun toBitmap(m: Array<BooleanArray>): Bitmap? {
        val h = m.size
        if (h == 0) return null
        val w = m[0].size
        if (w == 0) return null
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                px[y * w + x] = if (m[y][x]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            it.setPixels(px, 0, w, 0, 0, w, h)
        }
    }
}
