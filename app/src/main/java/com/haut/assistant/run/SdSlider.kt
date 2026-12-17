package com.haut.assistant.run

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64

/**
 * 滑块缺口识别的 **Android 外壳**：解码 / 下载 / 取像素，算法本体在
 * [SliderNcc]（纯逻辑、零 android import，可以用真实验证码图在 JVM 单测里跑）。
 *
 * 分工很明确：
 * - 这里只做「Bitmap ⇄ IntArray」这一件事，任何判断都不写在这里；
 * - 相关度下限、降采样宽度、样点上限、先粗后细的步长全在 [SliderNcc] 里，
 *   改算法不用碰这个文件，也就不会出现「网页版改了、手机端忘了改」。
 *
 * 判据：相关度 < [SliderNcc.MIN_SCORE] 回 null（认不出），交给用户自己拖 —— 不瞎蒙位置。
 */
object SdSlider {

    fun decode(b64: String): Bitmap? {
        if (b64.isBlank()) return null
        return try {
            val raw = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(raw, 0, raw.size)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 在 [bg] 里找 [piece] 的位置。
     *
     * @param gapY 上次识别的纵向位置（有就只在它 ±[band] 内搜，快很多）；null 表示整图搜
     * @return 识别结果；相关度不够或图不合适时回 null（不猜）
     */
    fun match(bgIn: Bitmap, pieceIn: Bitmap, gapY: Int? = null, band: Int = 34): SliderNcc.Match? =
        match(bgIn, pieceIn, gapY, band, SliderNcc.DEFAULT_MAX_W)

    /** 同上，另给降采样宽度（测试里用来对比「不同缩放下的稳定性」）。 */
    fun match(bgIn: Bitmap, pieceIn: Bitmap, gapY: Int?, band: Int, maxW: Int): SliderNcc.Match? {
        if (bgIn.width <= 0 || bgIn.height <= 0 || pieceIn.width <= 0 || pieceIn.height <= 0) return null
        val bgPx = IntArray(bgIn.width * bgIn.height)
        bgIn.getPixels(bgPx, 0, bgIn.width, 0, 0, bgIn.width, bgIn.height)
        val pcPx = IntArray(pieceIn.width * pieceIn.height)
        pieceIn.getPixels(pcPx, 0, pieceIn.width, 0, 0, pieceIn.width, pieceIn.height)
        return SliderNcc.match(
            bg = bgPx, bw = bgIn.width, bh = bgIn.height,
            piece = pcPx, pw = pieceIn.width, ph = pieceIn.height,
            gapY = gapY, band = band, maxW = maxW
        )
    }

    /** 下载一张图（8.7.9 下发的是 URL）。 */
    fun download(url: String): Bitmap? {
        if (url.isBlank()) return null
        return try {
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            conn.disconnect()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            null
        }
    }

    /** 便捷入口：两张图给 URL 时先下载再识别。 */
    fun solveUrls(bgUrl: String, pieceUrl: String): SliderNcc.Match? {
        val bg = download(bgUrl) ?: return null
        val pc = download(pieceUrl) ?: return null
        return match(bg, pc)
    }

    /** 便捷入口：直接从两张 base64 图算 x（识别不出回 null）。 */
    fun solveX(bgBase64: String, pieceBase64: String): SliderNcc.Match? {
        val bg = decode(bgBase64) ?: return null
        val pc = decode(pieceBase64) ?: return null
        return match(bg, pc)
    }

    /** 与「自动校园跑」页同一套模板匹配，返回缺口中心横坐标（不是拼图左边缘）。 */
    fun solveCenterX(bgIn: Bitmap, pieceIn: Bitmap): Double? {
        val bw = bgIn.width
        val bh = bgIn.height
        val pw = pieceIn.width
        val ph = pieceIn.height
        if (bw < 20 || bh < 20 || pw < 8 || ph < 8) return null
        val bg = IntArray(bw * bh)
        val pc = IntArray(pw * ph)
        bgIn.getPixels(bg, 0, bw, 0, 0, bw, bh)
        pieceIn.getPixels(pc, 0, pw, 0, 0, pw, ph)
        val r = SlideMatch.find(bg, bw, bh, pc, pw, ph) ?: return null
        return r[0].toDouble() + r[2] / 2.0
    }

    fun solveCenterX(bgBase64: String, pieceBase64: String): Double? {
        val bg = decode(bgBase64) ?: return null
        val pc = decode(pieceBase64) ?: return null
        return solveCenterX(bg, pc)
    }
}
