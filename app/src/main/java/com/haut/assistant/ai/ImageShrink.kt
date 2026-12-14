package com.haut.assistant.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream

/**
 * **上传前的图片压缩**（2026-12-01 用户要求「上传图片时自动压缩」）。
 *
 * ## 为什么要压
 * 手机相册里随手一张 4000×3000 的图是 3–8 MB，直接丢给 `/api/files/upload`：
 * ① 上传慢（4G 上十几秒）；② 容易被网关判成异常大包；③ 模型看图前还会再缩一次，白传。
 *
 * ## 怎么压
 * 1. **先按尺寸降采样**（`inSampleSize` 只用 2 的幂，这是 Android 的硬规定），
 *    长边压到 [MAX_EDGE] 以内；这一步比「先整张解出来再缩」省好几倍内存，图大时不会 OOM；
 * 2. 按 EXIF 把方向摆正（竖着拍的照片否则会横过来，模型看不出来、人也看着别扭）；
 * 3. 有透明通道的存 PNG（否则透明区域会变黑），其余存 JPEG（质量 [QUALITY]）；
 * 4. 仍然超过 [MAX_BYTES] 就把质量再降两档（90→75→60），再不行才缩尺寸。
 *
 * 认不出的图（不是图片、读不出来）一律返回 null —— 调用方照旧传原始字节。
 */
object ImageShrink {

    /** 长边上限：1600 像素足够模型看清板书 / 表格，也足够人自己回看。 */
    const val MAX_EDGE = 1600

    /** JPEG 质量（90 起步；超体积再降）。 */
    const val QUALITY = 90

    /** 压完还超过这个字节数就继续降质量。 */
    const val MAX_BYTES = 900 * 1024

    /**
     * 按尺寸算 `inSampleSize`（纯函数，单测钉得住）。
     *
     * 只用 2 的幂：Android 的 `inSampleSize` 对非 2 的幂会向下取整，算出来的值不可靠。
     */
    fun sampleSizeOf(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        val longSide = maxOf(width, height)
        if (longSide <= maxEdge) return 1
        var s = 1
        while (longSide / (s * 2) >= maxEdge) s *= 2
        return s
    }

    /** 这一份是不是图片（按 MIME 判；拿不到 MIME 就按扩展名）。 */
    fun looksLikeImage(mime: String?, name: String?): Boolean {
        val m = (mime ?: "").lowercase()
        if (m.startsWith("image/")) return true
        if (m.isNotEmpty()) return false
        val n = (name ?: "").lowercase()
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
            n.endsWith(".webp") || n.endsWith(".bmp") || n.endsWith(".heic")
    }

    /**
     * 压缩一张图。返回压好的字节；**读不出来 / 不是图就返回 null**（调用方用原字节）。
     */
    fun compress(ctx: Context, uri: Uri, name: String? = null): ByteArray? = runCatching {
        val cr = ctx.contentResolver
        // ① 只读图头：拿尺寸与 MIME
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        // 真实 MIME（MediaStore 给的 `getType` 偶尔是空的，这里用图头解出来的那个兜底）
        val mime = (bounds.outMimeType ?: runCatching { cr.getType(uri) }.getOrNull() ?: "").lowercase()
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeOf(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        var bmp: Bitmap = decoded

        // ② 长边再精确缩到 MAX_EDGE（降采样只到 2 的幂，剩下的零头靠 createScaledBitmap）
        val longSide = maxOf(bmp.width, bmp.height)
        if (longSide > MAX_EDGE) {
            val scale = MAX_EDGE.toFloat() / longSide
            val w = (bmp.width * scale).toInt().coerceAtLeast(1)
            val h = (bmp.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }

        // ③ 按 EXIF 摆正
        val rotated: Bitmap = runCatching {
            cr.openInputStream(uri)?.use { ins ->
                val exif = ExifInterface(ins)
                val deg = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
                if (deg == 0f) bmp else {
                    val m = Matrix().apply { postRotate(deg) }
                    val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    if (r !== bmp) bmp.recycle()
                    r
                }
            }
        }.getOrNull() ?: bmp

        // ④ 真有透明像素 → PNG，否则 JPEG（并逐档降质量）
        //
        // **2026-12-02 修**：以前用 `rotated.hasAlpha()` 判断，而 Android 对
        // `ARGB_8888` 位图**恒回 true**（它看的是"配置支不支持 alpha"，不是"像素里有没有透明"）。
        // 结果每张 JPEG 照片都被存成 PNG —— 压完比原图还大，用户要的「上传前压缩」等于没做。
        // 现在两步：① MIME 得是能带透明的格式（png/webp）；② 抽样确认真有半透明像素。
        val alphaCapable = (mime.startsWith("image/png") || mime.startsWith("image/webp") ||
            mime.startsWith("image/gif"))
        val hasAlpha = alphaCapable && hasTransparency(rotated)
        val out = ByteArrayOutputStream()
        if (hasAlpha) {
            rotated.compress(Bitmap.CompressFormat.PNG, 100, out)
        } else {
            var q = QUALITY
            rotated.compress(Bitmap.CompressFormat.JPEG, q, out)
            while (out.size() > MAX_BYTES && q > 55) {
                q -= 15
                out.reset()
                rotated.compress(Bitmap.CompressFormat.JPEG, q, out)
            }
        }
        rotated.recycle()
        out.toByteArray().takeIf { it.isNotEmpty() }
    }.getOrNull()

    /**
     * 图里**真有**半透明像素吗（每 [step] 个像素抽一个看 alpha）。
     *
     * 为什么不用 `hasAlpha()`：它只看 `Bitmap.Config`，`ARGB_8888` 恒 true。
     * 抽样而不是全量：1600×1600 全扫是 250 万次 `getPixel`，抽 1/64 已经能抓到
     * 「大片透明背景的贴图/图标」这种真需要 PNG 的情况；漏掉的零星透明像素会变白，
     * 但那是极端情况，比「所有照片都存成 PNG」划算得多。
     */
    private fun hasTransparency(bmp: Bitmap, step: Int = 8): Boolean {
        val s = step.coerceAtLeast(1)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                if ((bmp.getPixel(x, y) ushr 24) < 250) return true
                x += s
            }
            y += s
        }
        return false
    }

    /** 给人看的说明（上传状态里显示）：「2.4 MB → 320 KB」。 */
    fun sizeText(before: Int, after: Int): String {
        fun fmt(n: Int): String =
            if (n >= 1024 * 1024) String.format(java.util.Locale.ROOT, "%.1f MB", n / 1048576f)
            else (n / 1024).toString() + " KB"
        return fmt(before) + " → " + fmt(after)
    }
}
