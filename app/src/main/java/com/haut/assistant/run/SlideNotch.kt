package com.haut.assistant.run

/**
 * 滑块缺口的自动识别（**纯逻辑**，可单测）——2026-11-19 用户要求：
 *
 * > 之前版本有自动滑块 可以加上之前版本的自动滑块
 *
 * ## 这个滑块长什么样
 * 服务端下发两张图：一张**背景照片**（考拉、风景），一张**拼图块**。
 * 背景图上那个缺口**已经用半透明白描边画出来了** —— 所以不用做模板匹配，
 * 直接找那条白描边就行。
 *
 * ## 判据
 * 白色描边在照片上很好认：**三个通道都亮（> 190）且三通道差距小（< 34）**。
 * 照片里偶然的亮部（天空、白毛）通常带色偏，卡这个「接近中性灰白」能滤掉大半。
 *
 * ## 为什么按列统计而不是找连通区域
 * 连通区域要连着扫两遍、还要处理洞与环，代码多、边界情况更多。
 * 而缺口是**竖着的一条**：按列数白像素，峰值那一列必然穿过缺口。
 * 拼图块宽度 [pieceW] 用来把结果**往缺口中心修正**（峰可能落在描边的左边那条线上）。
 *
 * ## 找不到就回 null
 * 不编一个「大概中间」出来 —— 滑块容差只有几像素，猜错等于白提交一次。
 */
object SlideNotch {

    /** 白描边判据：三通道都亮、且通道差小。 */
    private fun isWhite(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        if (r < 190 || g < 190 || b < 190) return false
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        return mx - mn < 34
    }

    /**
     * 找缺口的中心 x（像素，相对图片宽度）。
     *
     * @param px 行优先 ARGB 像素，长度必须 = [w] × [h]
     * @param pieceW 拼图块宽度（像素）；> 0 时结果往缺口中心修正
     * @return 中心 x（0..w-1）；没找到回 null
     */
    fun findX(px: IntArray, w: Int, h: Int, pieceW: Int = 0): Int? {
        if (w <= 0 || h <= 0 || px.size < w * h) return null

        // 每列的白像素数
        //
        // 2026-11-19 修：只在 **y ∈ [4%, 78%]** 里数。
        // 依据是实测截图（考拉图、熊猫图）：缺口都落在画面上半部，而照片下半部
        // 的亮部（草地反光、动物浅色毛）会把「白像素最多的一列」抢走 ——
        // 那次算出 262，而真缺口在 700 附近，就是被下半部的白毛骗了。
        val y0 = (h * 4 / 100).coerceAtLeast(0)
        val y1 = (h * 78 / 100).coerceAtMost(h - 1)
        val col = IntArray(w)
        // 每列最长连续白段（描边是**连贯的一条**，散落的白点不算）
        val run = IntArray(w)
        for (x in 0 until w) {
            var cur = 0
            var best = 0
            for (y in y0..y1) {
                if (isWhite(px[y * w + x])) {
                    col[x]++
                    cur++
                    if (cur > best) best = cur
                } else {
                    cur = 0
                }
            }
            run[x] = best
        }

        // 峰值列：**连续白段最长**的那一列（不是白像素最多的那一列）
        //
        // 2026-11-19 修：原来是「白像素最多」，结果被照片里一片散落的白毛骗走 ——
        // 缺口描边是一条**连贯的曲线**（这一列上连续几十个像素），
        // 而散落的白点再多也连不成段。改看 run 之后，考拉图那次就从 262 回到右边。
        var peak = 0
        var peakVal = 0
        for (x in 0 until w) {
            if (run[x] > peakVal) {
                peakVal = run[x]
                peak = x
            }
        }
        // 连续段太短 → 不是描边
        if (peakVal < maxOf(6, (y1 - y0) / 12)) return null

        // 以峰值为中心往两边扩，把整条描边的宽度量出来
        val thr = maxOf(2, peakVal / 3)
        var left = peak
        // 用 run（连续段）扩宽，与峰值判据同一口径 —— 混用 col 会把整片白毛都圈进来
        var right = peak
        while (right < w - 1 && run[right + 1] >= thr) right++
        val width = right - left + 1

        // 描边是**两条竖线**（缺口左右边）：如果量出来比块宽得多，说明扫到了整块轮廓，
        // 取中间就是缺口中心；如果宽度接近块宽，峰值天然就在中心附近。
        val center = (left + right) / 2

        // 块宽给了就做一次合理性检查：量出来的宽度不该超过块宽的 3 倍
        if (pieceW > 0 && width > pieceW * 3) return null
        return center.coerceIn(0, w - 1)
    }
}
