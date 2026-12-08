package com.haut.assistant.run

/**
 * 单线字形（stroke font）：A–Z、0–9 与几个符号，用**一笔一笔的折线**表示。
 *
 * ## 为什么不用「Canvas 画字再取像素」
 * 那条路（`RunPixelPath.fromText`）画出来的是**填充笔画**：一横有厚度，取像素后再按最近邻排序，
 * 得到的是「笔画内部一团来回折的线」—— 跑出来不像字，还容易自我交叉。用户 2026-10-27 说的
 * 「修复字转图算法」指的就是这个。
 *
 * 单线字形没有厚度：每个字符 = 若干段折线，段按书写顺序排列，**相邻字符之间用一条连线接上**，
 * 于是整串字就是一条不抬笔的路线 —— 正适合被跑出来。
 *
 * ## 约定
 * - 坐标归一化到 0..1，**左上角为原点**（y 向下，与画布一致）；
 * - 每个字符占一格，格宽由调用方决定；字形本身用 0..1 的局部坐标；
 * - 认不出的字符（中文、全角符号等）**跳过**并在结果里体现为「没画出点」，不猜。
 */
object StrokeFont {

    /** 字形：每个字符若干段，每段是一串点（局部 0..1）。 */
    private fun glyph(c: Char): List<List<Pair<Float, Float>>>? = when (c) {
        'A' -> listOf(
            listOf(0f to 1f, 0.5f to 0f, 1f to 1f),
            listOf(0.18f to 0.62f, 0.82f to 0.62f)
        )
        'B' -> listOf(
            listOf(0f to 1f, 0.72f to 1f, 0.86f to 0.82f, 0.72f to 0.52f, 0f to 0.52f),
            listOf(0f to 0.52f, 0.78f to 0.52f, 0.92f to 0.3f, 0.78f to 0f, 0f to 0f)
        )
        'C' -> listOf(listOf(0.95f to 0.18f, 0.7f to 0f, 0.2f to 0f, 0.02f to 0.35f, 0.02f to 0.65f, 0.2f to 1f, 0.7f to 1f, 0.95f to 0.82f))
        'D' -> listOf(listOf(0f to 1f, 0.6f to 1f, 0.92f to 0.72f, 0.92f to 0.28f, 0.6f to 0f, 0f to 0f))
        'E' -> listOf(
            listOf(0.95f to 1f, 0f to 1f, 0f to 0f, 0.95f to 0f),
            listOf(0f to 0.5f, 0.7f to 0.5f)
        )
        'F' -> listOf(
            listOf(0.95f to 1f, 0f to 1f, 0f to 0f),
            listOf(0f to 0.52f, 0.7f to 0.52f)
        )
        'G' -> listOf(listOf(0.95f to 0.18f, 0.7f to 0f, 0.2f to 0f, 0.02f to 0.35f, 0.02f to 0.65f, 0.2f to 1f, 0.7f to 1f, 0.95f to 0.8f, 0.95f to 0.55f, 0.6f to 0.55f))
        'H' -> listOf(
            // 笔画顺序按「少抬笔」排：竖 → 横 → 竖，两段跳转都很短
            listOf(0f to 0f, 0f to 1f),
            listOf(0f to 0.5f, 1f to 0.5f),
            listOf(1f to 0f, 1f to 1f)
        )
        'I' -> listOf(listOf(0.5f to 0f, 0.5f to 1f))
        'J' -> listOf(listOf(0.9f to 0f, 0.9f to 0.78f, 0.72f to 1f, 0.25f to 1f, 0.08f to 0.8f))
        'K' -> listOf(
            listOf(0f to 0f, 0f to 1f),
            listOf(0.95f to 0f, 0.05f to 0.55f),
            listOf(0.35f to 0.38f, 1f to 1f)
        )
        'L' -> listOf(listOf(0f to 0f, 0f to 1f, 0.95f to 1f))
        'M' -> listOf(listOf(0f to 1f, 0f to 0f, 0.5f to 0.55f, 1f to 0f, 1f to 1f))
        'N' -> listOf(listOf(0f to 1f, 0f to 0f, 1f to 1f, 1f to 0f))
        'O' -> listOf(listOf(0.2f to 0f, 0.7f to 0f, 1f to 0.3f, 1f to 0.7f, 0.7f to 1f, 0.2f to 1f, 0f to 0.7f, 0f to 0.3f, 0.2f to 0f))
        'P' -> listOf(listOf(0f to 1f, 0f to 0f, 0.78f to 0f, 0.95f to 0.24f, 0.78f to 0.5f, 0f to 0.5f))
        'Q' -> listOf(
            listOf(0.2f to 0f, 0.7f to 0f, 1f to 0.3f, 1f to 0.7f, 0.7f to 1f, 0.2f to 1f, 0f to 0.7f, 0f to 0.3f, 0.2f to 0f),
            listOf(0.62f to 0.42f, 1f to 1f)
        )
        'R' -> listOf(
            listOf(0f to 1f, 0f to 0f, 0.78f to 0f, 0.95f to 0.24f, 0.78f to 0.5f, 0f to 0.5f),
            listOf(0.4f to 0.5f, 1f to 1f)
        )
        'S' -> listOf(listOf(0.95f to 0.18f, 0.72f to 0f, 0.2f to 0f, 0.02f to 0.24f, 0.2f to 0.48f, 0.75f to 0.52f, 0.95f to 0.78f, 0.75f to 1f, 0.2f to 1f, 0f to 0.82f))
        'T' -> listOf(
            listOf(0f to 0f, 1f to 0f),
            listOf(0.5f to 0f, 0.5f to 1f)
        )
        'U' -> listOf(listOf(0f to 0f, 0f to 0.78f, 0.24f to 1f, 0.76f to 1f, 1f to 0.78f, 1f to 0f))
        'V' -> listOf(listOf(0f to 0f, 0.5f to 1f, 1f to 0f))
        'W' -> listOf(listOf(0f to 0f, 0.22f to 1f, 0.5f to 0.42f, 0.78f to 1f, 1f to 0f))
        'X' -> listOf(
            listOf(0f to 0f, 1f to 1f),
            listOf(1f to 0f, 0f to 1f)
        )
        'Y' -> listOf(
            listOf(0f to 0f, 0.5f to 0.5f, 1f to 0f),
            listOf(0.5f to 0.5f, 0.5f to 1f)
        )
        'Z' -> listOf(listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f))
        // 数字：七段数码管
        '0' -> listOf(listOf(0.15f to 1f, 0.15f to 0f, 0.85f to 0f, 0.85f to 1f, 0.15f to 1f))
        '1' -> listOf(listOf(0.3f to 0.2f, 0.55f to 0f, 0.55f to 1f))
        '2' -> listOf(listOf(0.15f to 0.15f, 0.5f to 0f, 0.85f to 0.15f, 0.85f to 0.42f, 0.15f to 1f, 0.85f to 1f))
        '3' -> listOf(listOf(0.15f to 0f, 0.85f to 0f, 0.5f to 0.45f, 0.85f to 0.55f, 0.85f to 0.85f, 0.5f to 1f, 0.15f to 0.9f))
        '4' -> listOf(listOf(0.7f to 1f, 0.7f to 0f, 0.1f to 0.7f, 0.9f to 0.7f))
        '5' -> listOf(listOf(0.85f to 0f, 0.2f to 0f, 0.15f to 0.45f, 0.6f to 0.4f, 0.85f to 0.62f, 0.7f to 1f, 0.2f to 0.95f))
        '6' -> listOf(listOf(0.8f to 0.08f, 0.4f to 0.05f, 0.15f to 0.45f, 0.15f to 0.85f, 0.4f to 1f, 0.75f to 0.95f, 0.85f to 0.65f, 0.6f to 0.45f, 0.2f to 0.5f))
        '7' -> listOf(listOf(0.15f to 0f, 0.85f to 0f, 0.4f to 1f))
        '8' -> listOf(listOf(0.5f to 0.45f, 0.18f to 0.28f, 0.3f to 0f, 0.7f to 0f, 0.82f to 0.28f, 0.5f to 0.45f, 0.18f to 0.68f, 0.3f to 1f, 0.7f to 1f, 0.82f to 0.68f, 0.5f to 0.45f))
        '9' -> listOf(listOf(0.85f to 0.55f, 0.45f to 0.5f, 0.2f to 0.7f, 0.3f to 0.98f, 0.65f to 1f, 0.85f to 0.72f, 0.85f to 0.3f, 0.6f to 0.02f, 0.2f to 0.06f))
        '-' -> listOf(listOf(0.2f to 0.5f, 0.8f to 0.5f))
        '.' -> listOf(listOf(0.45f to 0.95f, 0.55f to 0.95f))
        '/' -> listOf(listOf(0.2f to 1f, 0.8f to 0f))
        else -> null
    }

    /** 这个字符有没有字形。 */
    fun supports(c: Char): Boolean = glyph(c) != null

    /**
     * 把一串字符排成一条**连续的**归一化点列。
     *
     * @param text 只认 [supports] 为真的字符（大小写都行，内部转大写）；认不出的跳过
     * @param gap 字符之间的水平间隙（相对字宽）
     * @return 归一化点列（0..1，左上原点）；一个可画字符都没有时回空表
     */
    fun text(text: String, gap: Float = 0.28f): List<Pair<Float, Float>> {
        val chars = text.uppercase().filter { supports(it) }
        if (chars.isEmpty()) return emptyList()

        // 先算出每个字符的局部点，再按字格排布
        val cellW = 1f
        val n = chars.length
        val totalW = n * cellW + (n - 1) * gap
        // **x 与 y 用同一个分母**：只把 x 除以总宽会让字被纵向拉成细条
        // （ha_ut 那次现场就是 4 个字排开、每个字瘦成一根竖线）。
        // 这里统一除以总宽，于是点列是「宽 1、高 1/总宽」的扁条 —— 比例正确，
        // 后面交给 TrackSizing.normalizeAspect 等比铺满就行。
        val scale = if (totalW > 0f) totalW else 1f
        val out = ArrayList<Pair<Float, Float>>()

        var cursor = 0f
        var firstStroke = true
        for (c in chars) {
            val strokes = glyph(c) ?: continue
            for (stroke in strokes) {
                // 每段的起点：如果是「新的一段」且不是整串的第一笔，插入一个跳点把两段连起来
                val start = stroke.firstOrNull() ?: continue
                val startX = (cursor + start.first * cellW) / scale
                val startY = start.second / scale
                if (!firstStroke) {
                    // 连线：上一笔的终点 → 本笔起点（直接追加，折线自然连上）
                    out.add(startX to startY)
                }
                for (p in stroke) {
                    out.add((cursor + p.first * cellW) / scale to p.second / scale)
                }
                firstStroke = false
            }
            cursor += cellW + gap
        }
        return out
    }
}
