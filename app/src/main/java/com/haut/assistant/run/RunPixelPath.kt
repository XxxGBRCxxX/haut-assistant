package com.haut.assistant.run

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * 把「黑白图 / 文字」变成一条可跑的轨迹。
 *
 * 思路：先得到一张黑白图（文字就用 Canvas 画出来），再把**深色像素**取出来，
 * 按行蛇形排序连成一条折线 —— 这样跑出来的轨迹就是那个字/那张图的形状。
 *
 * 为什么是蛇形而不是最近邻：
 *  · 最近邻要算 O(n²)，手机上一次几万点会卡；
 *  · 蛇形（逐行、左右往返）得到的折线**不会自我交叉太多**，跑起来像"来回描"，
 *    而且顺序天然连续，服务端只关心轨迹点连成的线。
 *
 * 归一化输出（0..1，左上为原点），再交给
 * [com.haut.assistant.ui.normalizedToLatLng] 映射到场地经纬度。
 */
object RunPixelPath {

    /** 一根折线的默认采样上限：太多点会让上传体积暴涨（服务端每批 100 个点）。 */
    const val DEFAULT_MAX_POINTS = 900

    /**
     * 文字 → 归一化点列。
     *
     * ## 字号必须按文字实际宽度算（2026-10-27 修的）
     * 以前写死 `textSize = sizePx * 0.55`：四个字母在 320 的画布上量出来约 460 像素宽，
     * 左右各被裁掉七十多像素 —— 「HAUT」被削掉头尾（用户看到的「显示不全」）。
     * 现在先按基准字号量一遍宽度，再按 `min(宽, 高)` 缩放，留 10% 边距；
     * 缩放比例由纯逻辑 [fitTextScale] 算，单测能钉住。
     *
     * @param text 要写的字（建议 ≤8 个字符，太多会糊成一团）
     * @param sizePx 画布边长（越大越精细，取 320 足够）
     */
    fun fromText(text: String, sizePx: Int = 320, maxPoints: Int = DEFAULT_MAX_POINTS): List<Pair<Float, Float>> {
        // 先用**单线字形**（StrokeFont）：一笔一笔、字符之间有连线，跑出来就是那串字。
        // 这是 2026-10-27 那次「字转图算法」修复的正解 —— Canvas 光栅化出来的笔画有厚度，
        // 取像素后按最近邻排序会变成「笔画内部一团来回折的线」，看着不像字还容易自交。
        val stroke = StrokeFont.text(text)
        if (stroke.size >= 2) return stroke

        // 兜底：含中文等 StrokeFont 不认识的字符时，仍走 Canvas 光栅化（能画出个大概轮廓）
        if (text.isBlank() || sizePx <= 0) return emptyList()
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val baseSize = sizePx * 0.55f
        val paint = Paint().apply {
            color = Color.BLACK
            isAntiAlias = true
            textSize = baseSize
            textAlign = Paint.Align.CENTER
        }
        val measured = try {
            paint.measureText(text)
        } catch (e: Exception) {
            0f
        }
        val scale = fitTextScale(measured, baseSize, sizePx.toFloat(), pad = 0.10f)
        paint.textSize = baseSize * scale
        // 居中绘制（基线调到中间偏下，视觉上才在正中）
        canvas.drawText(text, sizePx / 2f, sizePx / 2f + paint.textSize * 0.35f, paint)
        return fromBitmap(bmp, maxPoints)
    }

    /**
     * 按「量出来的宽度」算字号缩放比（纯逻辑，可单测）。
     *
     * @param measuredWidth 基准字号下量到的文字宽度（像素）；量不到（≤0）时回 1
     * @param baseSize 基准字号
     * @param canvasSize 画布边长
     * @param pad 左右各留多少比例（0.1 = 10%）
     * @return 缩放比：`baseSize * 结果` 就是最终字号；极大或极小时都会夹住，不让字变成一条线
     */
    fun fitTextScale(
        measuredWidth: Float,
        baseSize: Float,
        canvasSize: Float,
        pad: Float = 0.10f
    ): Float {
        if (!measuredWidth.isFinite() || measuredWidth <= 0f) return 1f
        if (!canvasSize.isFinite() || canvasSize <= 0f) return 1f
        if (!baseSize.isFinite() || baseSize <= 0f) return 1f
        val usable = canvasSize * (1f - 2f * pad.coerceIn(0f, 0.45f))
        if (usable <= 1f) return 0.1f
        // 宽度与「一行高度」都要放得下：高度上限用 0.85 的画布（给人眼留白）
        val byWidth = usable / measuredWidth
        val byHeight = (canvasSize * 0.85f) / (baseSize * 1.25f)
        return Math.min(byWidth, byHeight).coerceIn(0.08f, 3f)
    }

    /**
     * 黑白图 → 归一化点列。
     *
     * 判据：像素灰度 < [threshold] 视为「要跑的地方」。
     * 透明像素（alpha < 32）一律当白 —— 画板导出的 PNG 常常是透明底。
     */
    fun fromBitmap(
        bmp: Bitmap,
        maxPoints: Int = DEFAULT_MAX_POINTS,
        threshold: Int = 128
    ): List<Pair<Float, Float>> {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return emptyList()
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        // 行采样步长：先粗后细，保证点数不超过 maxPoints
        var step = 2
        var dark = 0
        while (true) {
            dark = 0
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    if (isDark(px[y * w + x], threshold)) dark++
                    x += step
                }
                y += step
            }
            if (dark <= maxPoints || step >= 12) break
            step++
        }
        if (dark == 0) return emptyList()

        val pts = ArrayList<Pair<Float, Float>>(dark)
        var row = 0
        var y = 0
        while (y < h) {
            if (row % 2 == 0) {
                var x = 0
                while (x < w) {
                    if (isDark(px[y * w + x], threshold)) {
                        pts.add(x.toFloat() / w to y.toFloat() / h)
                    }
                    x += step
                }
            } else {
                var x = w - 1
                while (x >= 0) {
                    if (isDark(px[y * w + x], threshold)) {
                        pts.add(x.toFloat() / w to y.toFloat() / h)
                    }
                    x -= step
                }
            }
            row++
            y += step
        }
        return pts
    }

    private fun isDark(c: Int, threshold: Int): Boolean {
        val a = (c ushr 24) and 0xFF
        if (a < 32) return false
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val gray = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
        return gray < threshold
    }
}
