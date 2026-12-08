package com.haut.assistant.run

/**
 * 滑块缺口的**归一化互相关**匹配（纯逻辑，可单测）——2026-11-19 第四次重构。
 *
 * ## 算法来源
 * 照着 `Zolohacker/EasyRun` 的 `internal/protocol/captcha.go` 重写。
 * 它用 **归一化互相关（NCC）**，不是绝对差（SAD）：
 *
 * ```
 * score = Σ(t[i]-t̄)(b[i]-b̄) / sqrt(Σ(t[i]-t̄)² · Σ(b[i]-b̄)²)
 * ```
 *
 * ## 为什么 SAD 一直失败、NCC 能成
 * SAD 直接比「差的绝对值」，**照片整体亮度差一点就全盘皆输** ——
 * 滑块背景是照片（有明暗、有阴影），拼图块可能是另一张渲染图，
 * 两者的平均亮度本来就不同，SAD 于是处处很大，全被判成「不匹配」。
 *
 * NCC 先**减掉各自的均值、再除以各自的方差**，比的是「起伏的走向」，
 * 亮度整体偏移、对比度整体缩放都不影响结果。这就是它稳的原因。
 *
 * ## 三个跟它学的细节
 * 1. **模板按 alpha 裁到不透明区**（`cropAlpha`）—— 直接拿整张竖条去比会带进大片透明区；
 * 2. **积分图**算窗口和与平方和 —— 每个位置 4 次查表，不用重扫；
 * 3. **全扫步长 1** —— 图只有三百来像素宽，慢不到哪去，精度要紧。
 */
object SlideMatch {

    /** alpha 低于这个值算透明。 */
    private const val ALPHA_MIN = 128

    /**
     * NCC 的下限。
     *
     * EasyRun 用 `-1` 判断「一个候选都没有」，那太松了（随便一处 NCC 都接近 0）。
     * 实测正确位置 NCC 在 0.5~0.9，对不上的在 0.2 以下，取 **0.35** 当闸门。
     */
    private const val MIN_NCC = 0.35

    /** 不透明包围盒：`[x0, y0, x1, y1]`（含端点）。 */
    fun opaqueBox(px: IntArray, w: Int, h: Int): IntArray? {
        if (w <= 0 || h <= 0 || px.size < w * h) return null
        var x0 = Int.MAX_VALUE
        var y0 = Int.MAX_VALUE
        var x1 = -1
        var y1 = -1
        for (y in 0 until h) {
            val base = y * w
            for (x in 0 until w) {
                if (((px[base + x] ushr 24) and 0xFF) >= ALPHA_MIN) {
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    if (y > y1) y1 = y
                }
            }
        }
        if (x1 < 0) return null
        return intArrayOf(x0, y0, x1, y1)
    }

    /** 灰度（0..255）。 */
    private fun gray(p: Int): Int {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    /**
     * 找缺口。
     *
     * @return `[x, y, tw, th]`（块左上角在背景上的坐标 + 块宽高）；认不出来 null
     */
    fun find(bg: IntArray, bw: Int, bh: Int, pc: IntArray, pw: Int, ph: Int): IntArray? {
        if (bw < 20 || bh < 20 || pw < 8 || ph < 8) return null
        if (bg.size < bw * bh || pc.size < pw * ph) return null

        // ① 模板按 alpha 裁到不透明区
        val box = opaqueBox(pc, pw, ph) ?: return null
        val x0 = box[0]; val y0 = box[1]
        val tw = box[2] - box[0] + 1
        val th = box[3] - box[1] + 1
        if (tw < 8 || th < 8 || tw > bw || th > bh) return null

        // ② 模板灰度 + 去均值（centered）
        val count = tw * th
        val tpl = DoubleArray(count)
        var tplMean = 0.0
        for (ty in 0 until th) {
            for (tx in 0 until tw) {
                val v = gray(pc[(y0 + ty) * pw + (x0 + tx)]).toDouble()
                tpl[ty * tw + tx] = v
                tplMean += v
            }
        }
        tplMean /= count
        var tplVar = 0.0
        for (i in 0 until count) {
            tpl[i] -= tplMean
            tplVar += tpl[i] * tpl[i]
        }
        // 模板一片纯色（没有起伏）→ 无从来比
        if (tplVar < 1e-6) return null

        // ③ 背景灰度 + 积分图（含平方和）
        val bgGray = DoubleArray(bw * bh)
        for (i in 0 until bw * bh) bgGray[i] = gray(bg[i]).toDouble()
        val stride = bw + 1
        val integral = DoubleArray((bw + 1) * (bh + 1))
        val integralSq = DoubleArray((bw + 1) * (bh + 1))
        for (y in 0 until bh) {
            var row = 0.0
            var rowSq = 0.0
            for (x in 0 until bw) {
                val v = bgGray[y * bw + x]
                row += v
                rowSq += v * v
                val idx = (y + 1) * stride + x + 1
                integral[idx] = integral[idx - stride] + row
                integralSq[idx] = integralSq[idx - stride] + rowSq
            }
        }
        fun rectSum(table: DoubleArray, rx: Int, ry: Int, rw: Int, rh: Int): Double {
            val x1 = rx + rw
            val y1 = ry + rh
            return table[y1 * stride + x1] - table[ry * stride + x1] -
                table[y1 * stride + rx] + table[ry * stride + rx]
        }

        // ④ 全扫：算每个位置的 NCC
        var bestX = -1
        var bestY = -1
        var bestScore = -2.0
        for (y in 0..(bh - th)) {
            for (x in 0..(bw - tw)) {
                val sum = rectSum(integral, x, y, tw, th)
                val sumSq = rectSum(integralSq, x, y, tw, th)
                val mean = sum / count
                val variance = sumSq - count * mean * mean
                if (variance < 1e-6) continue
                var dot = 0.0
                for (ty in 0 until th) {
                    val bgBase = (y + ty) * bw + x
                    val tBase = ty * tw
                    for (tx in 0 until tw) {
                        dot += tpl[tBase + tx] * (bgGray[bgBase + tx] - mean)
                    }
                }
                val score = dot / Math.sqrt(tplVar * variance)
                if (score > bestScore) {
                    bestScore = score
                    bestX = x
                    bestY = y
                }
            }
        }
        if (bestX < 0) return null
        // ⑤ 相似度闸门：连 0.35 都不到，说明这张图对不上（宁可不提交）
        if (bestScore < MIN_NCC) return null
        return intArrayOf(bestX, bestY, tw, th)
    }
}