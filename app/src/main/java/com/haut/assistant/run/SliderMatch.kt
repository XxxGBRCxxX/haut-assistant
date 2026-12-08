package com.haut.assistant.run

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 滑块缺口识别（自动过验证码）。
 *
 * **2026-10-23 重写**：上一版用「固定 y + 灰度绝对差」，真机上出现 `score=74.9` 的误匹配 ——
 * 因为拼图块在背景里的**纵向位置未知**，把 piece 自己的 y 当成背景的 y，稍微偏一点就全错。
 *
 * 现在照网页版（`07-shandong-run/public/slider.js`，那张真图已验过服务器判 true）的做法：
 *   1. 按 alpha>24 取拼图块的外接框；
 *   2. 在框内按 2 像素步长采样灰度（跳过透明像素）；
 *   3. **x 与 y 都搜**，用**归一化互相关（NCC）**评分 —— 缺口那块是「压暗但纹理还在」，
 *      亮度差会被带偏，NCC 对整体提亮/压暗不敏感；
 *   4. 取相关度最高的位置，`score < 0.6` 判为不可信（宁可让用户手动拖，也不拿猜的坐标去消耗失败次数）。
 *
 * 性能：验证码背景通常 ~340×160、拼图 ~50×50，采样点约 600，y×x 约 160×290 ——
 * 一百万量级的乘加，放在 IO 线程里 1~2 秒内完成。
 */
object SliderMatch {

    /** 命中结果：[x] 是拼图块左边缘在底图里的横坐标（= 需要拖的位移）。 */
    data class Hit(val x: Int, val y: Int, val score: Double) {
        val confident: Boolean get() = score >= MIN_SCORE
    }

    private const val MIN_SCORE = 0.6
    private const val ALPHA_THRESHOLD = 24
    private const val SAMPLE_STEP = 2

    private class Box(val x0: Int, val y0: Int, val w: Int, val h: Int)

    private fun alphaBox(bitmap: Bitmap): Box? {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val a = (px[row + x] ushr 24) and 0xFF
                if (a > ALPHA_THRESHOLD) {
                    if (x < x0) x0 = x
                    if (y < y0) y0 = y
                    if (x > x1) x1 = x
                    if (y > y1) y1 = y
                }
            }
        }
        if (x1 < x0 || y1 < y0) return null
        return Box(x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    }

    private fun gray(bitmap: Bitmap): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val out = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            out[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }
        return out
    }

    fun matchX(bg: Bitmap, piece: Bitmap): Hit? {
        val box = alphaBox(piece) ?: return null
        val pw = piece.width
        val px = IntArray(pw * piece.height)
        piece.getPixels(px, 0, pw, 0, 0, pw, piece.height)

        // 采样（x / y 相对框左上角；灰度值另存）
        val sx = ArrayList<Int>()
        val sy = ArrayList<Int>()
        val sv = ArrayList<Float>()
        var yy = 0
        while (yy < box.h) {
            var xx = 0
            while (xx < box.w) {
                val si = (yy + box.y0) * pw + (xx + box.x0)
                val a = (px[si] ushr 24) and 0xFF
                if (a > ALPHA_THRESHOLD) {
                    val c = px[si]
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    sx.add(xx); sy.add(yy)
                    sv.add(0.299f * r + 0.587f * g + 0.114f * b)
                }
                xx += SAMPLE_STEP
            }
            yy += SAMPLE_STEP
        }
        val n = sx.size
        if (n < 30) return null

        var sp = 0.0
        var sp2 = 0.0
        for (v in sv) { sp += v; sp2 += v.toDouble() * v }
        val mp = sp / n
        val vp = max(1e-6, sp2 - n * mp * mp)

        val bgW = bg.width
        val bgH = bg.height
        if (box.w > bgW || box.h > bgH) return null
        val bgG = gray(bg)

        var best = -2.0
        var bestX = -1
        var bestY = -1
        val maxX = bgW - box.w
        val maxY = bgH - box.h
        for (Y in 0..maxY) {
            for (X in 0..maxX) {
                var sb = 0.0
                var sb2 = 0.0
                var spb = 0.0
                for (i in 0 until n) {
                    val v = bgG[(Y + sy[i]) * bgW + (X + sx[i])]
                    sb += v
                    sb2 += v.toDouble() * v
                    spb += v * sv[i]
                }
                val mb = sb / n
                val vb = sb2 - n * mb * mb
                val score = (spb - n * mp * mb) / sqrt(vp * max(1e-6, vb))
                if (score > best) {
                    best = score
                    bestX = X
                    bestY = Y
                }
            }
        }
        if (bestX < 0) return null
        // 和网页版一致：返回的是「拼图块左边缘」的坐标（扣掉框的偏移）
        return Hit(bestX - box.x0, bestY - box.y0, best)
    }

    /** 调试用：把命中位置画出来（不参与业务）。 */
    fun preview(bg: Bitmap, piece: Bitmap, hit: Hit): Bitmap {
        val out = bg.copy(Bitmap.Config.ARGB_8888, true)
        val box = alphaBox(piece) ?: return out
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 4f
            color = android.graphics.Color.RED
        }
        val left = hit.x.toFloat()
        val top = (hit.y + box.y0).toFloat()
        canvas.drawRect(
            left, top,
            min(out.width - 1, hit.x + box.w).toFloat(),
            min(out.height - 1, hit.y + box.h).toFloat(),
            paint
        )
        return out
    }
}
