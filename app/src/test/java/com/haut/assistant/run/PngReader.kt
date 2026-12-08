package com.haut.assistant.run

import java.util.zip.InflaterInputStream

/**
 * 单元测试用的**极简 PNG 解码器**（纯 JVM，不碰 `android.graphics`，也不用 `javax.imageio`）。
 *
 * ## 为什么要自己写
 * `app` 模块的单测跑在 Android 的 JDK 轮廓上：`java.awt.image` / `javax.imageio` **不存在**，
 * 而 `BitmapFactory` 在单测里是空壳（`unitTests.returnDefaultValues = true` 只会返回 null）。
 * 想在单测里拿真实验证码图跑算法，就只能自己解 PNG。
 *
 * ## 支持范围（刚好覆盖 `captcha/get` 下发的图）
 * - **8 位深**、**非隔行**、颜色类型 2（RGB）与 6（RGBA）；
 * - 五种行过滤（0 None / 1 Sub / 2 Up / 3 Average / 4 Paeth）全部实现；
 * - 其它位深或隔行图**直接抛异常**，不静默给出一张错图 —— 样本集换了格式应当炸在这里，
 *   而不是让算法在错数据上「看起来能跑」。
 *
 * 输出统一是 ARGB（`IntArray`），与 `Bitmap.getPixels` 的口径一致，所以喂给
 * [SliderNcc] 的输入与真机上完全一样。
 */
object PngReader {

    data class Image(val argb: IntArray, val width: Int, val height: Int)

    private val SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    fun read(bytes: ByteArray): Image {
        require(bytes.size > 8) { "不是 PNG：文件太短" }
        for (i in SIGNATURE.indices) {
            require(bytes[i] == SIGNATURE[i]) { "不是 PNG：签名不对" }
        }

        var pos = 8
        var width = 0
        var height = 0
        var colorType = -1
        var bitDepth = -1
        var interlace = 0
        val idat = java.io.ByteArrayOutputStream()

        while (pos + 8 <= bytes.size) {
            val len = beInt(bytes, pos)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            val dataStart = pos + 8
            require(len >= 0 && dataStart + len <= bytes.size) { "PNG 段声明长度越界：" + type }
            when (type) {
                "IHDR" -> {
                    width = beInt(bytes, dataStart)
                    height = beInt(bytes, dataStart + 4)
                    bitDepth = bytes[dataStart + 8].toInt() and 0xFF
                    colorType = bytes[dataStart + 9].toInt() and 0xFF
                    interlace = bytes[dataStart + 12].toInt() and 0xFF
                }
                "IDAT" -> idat.write(bytes, dataStart, len)
                "IEND" -> {
                    pos = bytes.size
                    break
                }
            }
            pos = dataStart + len + 4
        }

        require(width > 0 && height > 0) { "PNG 没读到 IHDR" }
        require(bitDepth == 8) { "只支持 8 位深 PNG，这张是 " + bitDepth + " 位" }
        require(colorType == 2 || colorType == 6) { "只支持 RGB / RGBA 的 PNG，这张 colorType=" + colorType }
        require(interlace == 0) { "不支持隔行 PNG" }

        val bpp = if (colorType == 6) 4 else 3
        val stride = width * bpp
        val raw = InflaterInputStream(idat.toByteArray().inputStream()).use { it.readBytes() }
        require(raw.size >= height * (stride + 1)) {
            "PNG 数据不够：要 " + (height * (stride + 1)) + " 字节，解出来 " + raw.size
        }

        val out = IntArray(width * height)
        var prev = ByteArray(stride)
        var cur = ByteArray(stride)
        var src = 0
        for (y in 0 until height) {
            val filter = raw[src++].toInt() and 0xFF
            System.arraycopy(raw, src, cur, 0, stride)
            src += stride
            unfilter(filter, cur, prev, bpp)
            var x = 0
            var o = y * width
            while (x < width) {
                val i = x * bpp
                val r = cur[i].toInt() and 0xFF
                val g = cur[i + 1].toInt() and 0xFF
                val b = cur[i + 2].toInt() and 0xFF
                val a = if (bpp == 4) (cur[i + 3].toInt() and 0xFF) else 0xFF
                out[o] = (a shl 24) or (r shl 16) or (g shl 8) or b
                x++
                o++
            }
            val t = prev
            prev = cur
            cur = t
        }
        return Image(out, width, height)
    }

    private fun unfilter(filter: Int, cur: ByteArray, prev: ByteArray, bpp: Int) {
        val n = cur.size
        when (filter) {
            0 -> Unit
            1 -> for (i in bpp until n) {
                cur[i] = (cur[i] + cur[i - bpp]).toByte()
            }
            2 -> for (i in 0 until n) {
                cur[i] = (cur[i] + prev[i]).toByte()
            }
            3 -> for (i in 0 until n) {
                val left = if (i >= bpp) cur[i - bpp].toInt() and 0xFF else 0
                val up = prev[i].toInt() and 0xFF
                cur[i] = (cur[i] + ((left + up) shr 1)).toByte()
            }
            4 -> for (i in 0 until n) {
                val a = if (i >= bpp) cur[i - bpp].toInt() and 0xFF else 0
                val b = prev[i].toInt() and 0xFF
                val c = if (i >= bpp) prev[i - bpp].toInt() and 0xFF else 0
                cur[i] = (cur[i] + paeth(a, b, c)).toByte()
            }
            else -> throw IllegalArgumentException("未知的 PNG 行过滤类型：" + filter)
        }
    }

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = Math.abs(p - a)
        val pb = Math.abs(p - b)
        val pc = Math.abs(p - c)
        return when {
            pa <= pb && pa <= pc -> a
            pb <= pc -> b
            else -> c
        }
    }

    private fun beInt(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or
            ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or
            (b[at + 3].toInt() and 0xFF)
}
