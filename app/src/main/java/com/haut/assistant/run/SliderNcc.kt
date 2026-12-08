package com.haut.assistant.run

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 滑块缺口识别：**纯逻辑**（零 android import）的归一化互相关（NCC）模板匹配。
 *
 * ## 为什么从 [SdSlider] 里抽出来
 * 原来这套算法长在 `SdSlider` 里、吃 `android.graphics.Bitmap`，于是**只能在手机上验**：
 * 调一次要装 APK、要有真账号，改一个参数全靠猜。现在像素这一层单独拎出来，输入是
 * `IntArray`（ARGB）+ 宽高，JVM 单测就能拿真验证码图跑 —— 测试集是
 * `app/src/test/resources/captcha/` 那 8 张（2026-10-27 从 `captcha/get` 真拉下来的，
 * 每张的 x 都用 `captcha/check` **让服务端验真过**，所以参考答案不是我们自己的算法自证）。
 *
 * ## 算法
 * 1. **降采样**：底图宽 > [DEFAULT_MAX_W] 时按盒式平均缩到 320（逐像素 NCC 在 600×300 上
 *    要跑几分钟，实测手机上转圈 5 分钟），结果按比例还原；
 * 2. **取样点**：拼图里 alpha > [ALPHA_MIN] 的部分参与匹配，按**二维网格**取样、上限 [MAX_TAPS]；
 * 3. **NCC**：`ρ = (Σpg - n·mp·mg) / sqrt(Vp·Vg)`，对「整体提亮/压暗 + 增益」不敏感
 *    （缺口那块是压暗但纹理还在，幅值做差会被噪点带偏上百像素）；
 * 4. **先粗后细**：按 [COARSE_STEP] 步长扫一遍，取最好的 [REFINE_TOP_K] 个候选，
 *    再在候选附近逐像素细扫 —— 等效于全图逐像素，但便宜一个数量级。
 *
 * ## 试过但撤掉的两条（都真踩过，别再往回改）
 * - 把不透明像素压成一维列表、按「列表长度 ÷ 样点上限」线性抽样：步长与拼图宽度互质时
 *   会在图上形成斜向条纹，相关性被噪声主导（真位置只算出 0.40，好几张直接认不出）。
 *   **必须二维网格取样**；
 * - 用积分图按「窗内方差」剪掉平坦窗：缺口的方差恰好不大，真解被一起剪掉（4 张样本掉到 0.4）。
 *   两段式已经把窗口数压到全图逐像素的 1/15 左右，不值得为再快一点冒剪掉正确答案的风险。
 *
 * ## 判据
 * 相关度 < [MIN_SCORE] 就回 null（认不出）。**不瞎蒙一个位置** —— 蒙一个等于把用户拖到错的地方。
 */
object SliderNcc {

    /** 相关度下限：低于它就别拖，交给人工。 */
    const val MIN_SCORE = 0.6

    /** 底图缩到这个宽度再算（原图 600×300 逐像素太慢）。 */
    const val DEFAULT_MAX_W = 320

    /** 样点上限（拼图不透明像素超过这个数就隔点取）。 */
    const val MAX_TAPS = 600

    /** 拼图里算「不透明」的 alpha 阈值。 */
    const val ALPHA_MIN = 24

    /**
     * 识别结果。
     *
     * @param x 拼图左边缘在**原图**里的横坐标（滑块要拖到的位置）
     * @param y 纵向位置（原图）
     * @param score 相关度（−1…1，越大越像）
     * @param taps 参与匹配的样点数
     * @param windows 真正算过 NCC 的窗口数（粗扫 + 细化；性能出问题先看这个数）
     */
    data class Match(val x: Int, val y: Int, val score: Double, val taps: Int, val windows: Int)

    // ────────────────────────── 基础工具 ──────────────────────────

    /** ARGB → 灰度（BT.601 系数，与网页版一致）。 */
    fun grayOf(argb: IntArray, w: Int, h: Int): FloatArray {
        val n = min(argb.size, w * h)
        val g = FloatArray(n)
        for (i in 0 until n) {
            val c = argb[i]
            g[i] = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
        }
        return g
    }

    /**
     * 盒式平均缩放到宽 ≤ [maxW]。
     *
     * @return `Triple(像素, 宽, 高)`；不需要缩时原样返回（同一个数组，不做无谓拷贝）
     */
    fun scaleTo(argb: IntArray, w: Int, h: Int, maxW: Int = DEFAULT_MAX_W): Triple<IntArray, Int, Int> {
        if (w <= maxW || w <= 0 || h <= 0) return Triple(argb, w, h)
        val nw = maxW
        val nh = max(1, (h.toFloat() * maxW / w).roundToInt())
        val out = IntArray(nw * nh)
        val sx = w.toFloat() / nw
        val sy = h.toFloat() / nh
        for (y in 0 until nh) {
            val y0 = (y * sy).toInt().coerceIn(0, h - 1)
            val y1 = (((y + 1) * sy).toInt()).coerceIn(y0 + 1, h)
            for (x in 0 until nw) {
                val x0 = (x * sx).toInt().coerceIn(0, w - 1)
                val x1 = (((x + 1) * sx).toInt()).coerceIn(x0 + 1, w)
                var a = 0L
                var r = 0L
                var g = 0L
                var b = 0L
                var cnt = 0
                var yy = y0
                while (yy < y1) {
                    val row = yy * w
                    var xx = x0
                    while (xx < x1) {
                        val c = argb[row + xx]
                        a += (c ushr 24) and 0xFF
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        cnt++
                        xx++
                    }
                    yy++
                }
                if (cnt == 0) cnt = 1
                out[y * nw + x] =
                    (((a / cnt).toInt() and 0xFF) shl 24) or
                        (((r / cnt).toInt() and 0xFF) shl 16) or
                        (((g / cnt).toInt() and 0xFF) shl 8) or
                        ((b / cnt).toInt() and 0xFF)
            }
        }
        return Triple(out, nw, nh)
    }

    /** 拼图里 alpha > [alphaMin] 那块的包围盒 `[x, y, w, h]`；整张都透明时回 null。 */
    fun alphaBox(argb: IntArray, w: Int, h: Int, alphaMin: Int = ALPHA_MIN): IntArray? {
        var x0 = w
        var y0 = h
        var x1 = -1
        var y1 = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val a = (argb[row + x] ushr 24) and 0xFF
                if (a > alphaMin) {
                    if (x < x0) x0 = x
                    if (y < y0) y0 = y
                    if (x > x1) x1 = x
                    if (y > y1) y1 = y
                }
            }
        }
        if (x1 < x0 || y1 < y0) return null
        return intArrayOf(x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    }

    /** 取样与灰度结果（一次 `match` 内只算一次）。 */
    private class Prepared(
        val w: Int,
        val h: Int,
        val gray: FloatArray,
        val boxX: Int,
        val boxY: Int,
        val boxW: Int,
        val boxH: Int,
        val ox: IntArray,
        val oy: IntArray,
        val pv: FloatArray,
        val n: Int,
        val mp: Double,
        val vp: Double,
        /** 原图 / 缩放图的换算系数 */
        val invX: Float,
        val invY: Float
    )

    /** 降采样 + 取样 + 拼图侧统计量，一次算好。 */
    private fun prepare(
        bg: IntArray, bw: Int, bh: Int,
        piece: IntArray, pw: Int, ph: Int,
        maxW: Int
    ): Prepared? {
        if (bw < 16 || bh < 16 || pw < 4 || ph < 4) return null
        if (bg.size < bw * bh || piece.size < pw * ph) return null

        val bgS = scaleTo(bg, bw, bh, maxW)
        val pcS = scaleTo(piece, pw, ph, maxW)
        val w = bgS.second
        val h = bgS.third
        val pw2 = pcS.second
        val ph2 = pcS.third
        val pcPx = pcS.first

        val box = alphaBox(pcPx, pw2, ph2) ?: return null
        val bx = box[0]
        val by = box[1]
        val bwBox = box[2]
        val bhBox = box[3]
        // 注意：**不能要求「块比底图小」**。有的验证码下发的拼图是**整高**的（155/155、没有 alpha），
        // 外接框就等于整张拼图；这种图 y 方向本来只有一个位置，x 照样能定位。
        // 2026-10-27 的样本里 s02 就是这种，早先「bwBox>=w || bhBox>=h 就 return null」把它判成了认不出。
        if (bwBox < 6 || bhBox < 6) return null
        if (bwBox > w || bhBox > h) return null

        // 取样：**二维网格**（与网页版 slider.js 的 step 取样同形），步长按样点上限调
        val area = bwBox * bhBox
        var gstep = 1
        while (area / (gstep * gstep) > MAX_TAPS) gstep++
        val cap = MAX_TAPS + 8
        val ox = IntArray(cap)
        val oy = IntArray(cap)
        val pv = FloatArray(cap)
        var n = 0
        var gy = 0
        while (gy < bhBox && n < cap) {
            var gx = 0
            while (gx < bwBox && n < cap) {
                val p = pcPx[(by + gy) * pw2 + (bx + gx)]
                if (((p ushr 24) and 0xFF) > ALPHA_MIN) {
                    ox[n] = gx
                    oy[n] = gy
                    pv[n] = 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
                    n++
                }
                gx += gstep
            }
            gy += gstep
        }
        if (n < 24) return null

        var sp = 0.0
        var sp2 = 0.0
        for (i in 0 until n) {
            sp += pv[i]
            sp2 += pv[i].toDouble() * pv[i]
        }
        val mp = sp / n
        val vp = max(1e-6, sp2 - n * mp * mp)

        return Prepared(
            w = w, h = h, gray = grayOf(bgS.first, w, h),
            boxX = bx, boxY = by, boxW = bwBox, boxH = bhBox,
            ox = ox, oy = oy, pv = pv, n = n, mp = mp, vp = vp,
            invX = bw.toFloat() / w, invY = bh.toFloat() / h
        )
    }

    /** 在缩放图的 (xx, yy) 上算一次 NCC。 */
    private fun scoreOf(p: Prepared, xx: Int, yy: Int): Double {
        var sb = 0.0
        var sb2 = 0.0
        var spb = 0.0
        val w = p.w
        val g = p.gray
        for (i in 0 until p.n) {
            val v = g[(yy + p.oy[i]) * w + (xx + p.ox[i])]
            sb += v
            sb2 += v.toDouble() * v
            spb += v.toDouble() * p.pv[i]
        }
        val mb = sb / p.n
        val vb = sb2 - p.n * mb * mb
        if (vb <= 1e-6) return -1.0
        return (spb - p.n * p.mp * mb) / sqrt(p.vp * vb)
    }

    /**
     * **诊断用**：在 `(xx, yy)`（缩放图坐标）上算一次相关度，窗口越界或图不合适回 null。
     *
     * 单测拿它对照「已知答案处到底有多少分」，排查「是分数不够、还是候选筛选没找到」这类问题。
     * 生产路径只用 [match]，不要在这里加判断。
     */
    fun scoreAt(
        bg: IntArray, bw: Int, bh: Int,
        piece: IntArray, pw: Int, ph: Int,
        xx: Int, yy: Int, maxW: Int = DEFAULT_MAX_W
    ): Double? {
        val p = prepare(bg, bw, bh, piece, pw, ph, maxW) ?: return null
        if (xx < 0 || yy < 0) return null
        if (xx > p.w - p.boxW || yy > p.h - p.boxH) return null
        return scoreOf(p, xx, yy)
    }

    /**
     * 算术辅助：给出与 [match] 同一套取样下的「拼图外接框」。单测用来把参考坐标换算成窗口坐标。
     */
    fun boxOf(piece: IntArray, pw: Int, ph: Int, maxW: Int = DEFAULT_MAX_W): IntArray? {
        val pcS = scaleTo(piece, pw, ph, maxW)
        return alphaBox(pcS.first, pcS.second, pcS.third)
    }

    // ────────────────────────── 主入口 ──────────────────────────

    /**
     * 在 [bg] 里找 [piece] 的位置。
     *
     * @param gapY 上次识别的纵向位置（缩放图坐标）；非 null 时只在它 ±[band] 内搜（快很多）
     * @return 识别结果；相关度不够 / 图不合适时回 null（不猜）
     */
    fun match(
        bg: IntArray, bw: Int, bh: Int,
        piece: IntArray, pw: Int, ph: Int,
        gapY: Int? = null, band: Int = 34,
        maxW: Int = DEFAULT_MAX_W,
        minScore: Double = MIN_SCORE
    ): Match? {
        val p = prepare(bg, bw, bh, piece, pw, ph, maxW) ?: return null
        val yLo = if (gapY == null) 0 else max(0, gapY - band).coerceAtMost(p.h - p.boxH)
        val yHi = if (gapY == null) p.h - p.boxH else min(p.h - p.boxH, gapY + band)
        if (yHi < yLo) return null
        val xHi = p.w - p.boxW
        if (xHi < 0) return null

        // 穷举：每个位置逐像素算一次 NCC。
        //
        // 试过的两种「更快」的写法都**撤了**，因为它们在真实验证码上会漏掉正确答案：
        // ① 主图上步长 4 粗扫 + 邻域细化：拼图边缘硬、NCC 峰很窄，s05 的真位置 0.976 而
        //    步长 4 的邻居只有 0.4，候选里根本没有它（8 张里 4 张认不出）；
        // ② 半图穷举 + 主图细化：底图缩一半、拼图却按原尺寸参与比对（`scaleTo` 只缩宽度），
        //    两边尺度不一致，候选全是噪声，比 ① 还糟。
        // 现在靠「降到 320 宽 + 样点上限 600」把成本压住：真机上是几十毫秒量级，
        // 8 张样本在 JVM 上总计约 0.3 秒（单测里钉着窗口数上限，别改回两段式）。
        var best = Double.NEGATIVE_INFINITY
        var bestX = -1
        var bestY = -1
        var windows = 0
        var yy = yLo
        while (yy <= yHi) {
            var xx = 0
            while (xx <= xHi) {
                val sc = scoreOf(p, xx, yy)
                windows++
                if (sc > best) {
                    best = sc
                    bestX = xx
                    bestY = yy
                }
                xx++
            }
            yy++
        }
        if (bestX < 0) return null
        if (best < minScore) return null

        // 结果回到**原图**坐标：拼图不透明块的左上角对齐到 bestX 时，
        // 「拼图左边缘」= bestX − 块在拼图里的偏移（boxX）
        val outX = ((bestX - p.boxX) * p.invX).roundToInt()
        val outY = ((bestY - p.boxY) * p.invY).roundToInt()
        return Match(
            x = if (outX < 0) 0 else outX,
            y = if (outY < 0) 0 else outY,
            score = best,
            taps = p.n,
            windows = windows
        )
    }
}
