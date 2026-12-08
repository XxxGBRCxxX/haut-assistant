package com.haut.assistant.run

/**
 * 「一张位图 → 一条能跑的轨迹」的**纯逻辑**部分（零 android import）。
 *
 * 从 [RunPixelPath] 里抽出来的原因和滑块那次一样：那套逻辑原来长在吃 `Bitmap` 的对象里，
 * 只能装机验。现在输入是 `IntArray`（ARGB）+ 宽高，JVM 单测可以拿真图（比如校徽 PNG）跑。
 *
 * ## 判据
 * - 灰度 < [threshold] 且 alpha ≥ 32 的像素算「要跑的地方」；
 * - 透明像素一律当白（很多导出的 PNG 是透明底）；
 * - 按**行蛇形**排序（一行左→右、下一行右→左）连成一条折线：不会自我交叉太多次，
 *   跑起来是「来回描」，而且点的顺序天然连续，服务端只关心轨迹点连成的线。
 *
 * 输出归一化到 0..1（左上为原点），再交给 `ui.normalizedToLatLng` 映射到场地经纬度。
 */
object PixelTrace {

    /** 一条折线的默认采样上限：点太多会让上传体积暴涨（服务端每批 100 个点）。 */
    const val DEFAULT_MAX_POINTS = 900

    /** 灰度低于它算「深色」；白色背景大约 255。 */
    const val DEFAULT_THRESHOLD = 128

    /** 行采样步长的上限：再稀就看不出形状了（400 像素的图在 64 步长下只剩 7 列）。 */
    const val MAX_STEP = 64

    /** ARGB 像素里这个像素算不算「要跑的地方」。 */
    fun isDark(c: Int, threshold: Int = DEFAULT_THRESHOLD): Boolean {
        val a = (c ushr 24) and 0xFF
        if (a < 32) return false
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val gray = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
        return gray < threshold
    }

    /**
     * 位图 → 归一化点列。
     *
     * 步长从 2 开始，点数超过 [maxPoints] 就加 1 重算，直到点数够少或步长到 [MAX_STEP]。
     * 一次都没扫到深色像素时回**空表**（调用方据此说「这张图太淡/太白」，不拿假点凑数）。
     *
     * @return 归一化点列；图不合适或全白时是空表
     */
    fun fromArgb(
        argb: IntArray,
        w: Int,
        h: Int,
        maxPoints: Int = DEFAULT_MAX_POINTS,
        threshold: Int = DEFAULT_THRESHOLD
    ): List<Pair<Float, Float>> {
        if (w <= 0 || h <= 0 || argb.size < w * h) return emptyList()

        var step = 2
        var dark = 0
        while (true) {
            dark = 0
            var y = 0
            while (y < h) {
                var x = 0
                val row = y * w
                while (x < w) {
                    if (isDark(argb[row + x], threshold)) dark++
                    x += step
                }
                y += step
            }
            if (dark <= maxPoints || step >= MAX_STEP) break
            // 按「实际深色点数」的比例放大步长，而不是「+1 慢慢试」：
            // 一张全黑的 400×400 图在旧逻辑下会一路 +1 到 12 还留着 1156 个点，
            // 上传体积照样炸。这里用 sqrt(当前点数/上限) 一次跳到位，既快又不会留下上万个点。
            val ratio = Math.sqrt(dark.toDouble() / maxPoints.coerceAtLeast(1))
            val next = Math.max(step + 1, Math.ceil(step * ratio).toInt())
            step = next.coerceAtMost(MAX_STEP)
        }
        if (dark == 0) return emptyList()

        val pts = ArrayList<Pair<Float, Float>>(dark)
        var row = 0
        var y = 0
        while (y < h) {
            val base = y * w
            if (row % 2 == 0) {
                var x = 0
                while (x < w) {
                    if (isDark(argb[base + x], threshold)) pts.add(x.toFloat() / w to y.toFloat() / h)
                    x += step
                }
            } else {
                var x = w - 1
                while (x >= 0) {
                    if (isDark(argb[base + x], threshold)) pts.add(x.toFloat() / w to y.toFloat() / h)
                    x -= step
                }
            }
            row++
            y += step
        }
        // 行蛇形只是「初始顺序」：对细笔画（字母、图片轮廓）它会在行与行之间跳来跳去，
        // 画出来像一堆横线。再用最近邻把顺序理顺，让它变成**一笔一笔连着的线**。
        return nearestNeighbourOrder(pts)
    }

    /**
     * 最近邻排序：从「最左上」的点出发，每次走到还没去过的最近点。
     *
     * 用户 2026-10-27 的要求原话是「可用一条线将字母/文字连上」—— 行蛇形扫描做不到这一点：
     * 一个字的竖笔会被切成很多行内小段，段与段之间全靠长横线跳。最近邻贪心会让相邻点尽量挨着，
     * 画出来能看出笔画。
     *
     * 代价：O(n²)。n 上限 900，最坏 81 万次距离比较，Kotlin 里是毫秒级；
     * 而且只在「生成轨迹」时算一次，不在帧循环里。
     */
    fun nearestNeighbourOrder(points: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val n = points.size
        if (n <= 2) return points
        val used = BooleanArray(n)
        val out = ArrayList<Pair<Float, Float>>(n)
        // 起点选「y 最小的那批里 x 最小的」：字的第一笔通常从左上开始
        var start = 0
        var bestY = Float.MAX_VALUE
        var bestX = Float.MAX_VALUE
        for (i in 0 until n) {
            val (x, y) = points[i]
            if (y < bestY - 1e-6f || (Math.abs(y - bestY) <= 1e-6f && x < bestX)) {
                bestY = y
                bestX = x
                start = i
            }
        }
        var cur = start
        used[cur] = true
        out.add(points[cur])
        for (k in 1 until n) {
            val cx = points[cur].first
            val cy = points[cur].second
            var nextIdx = -1
            var bestD = Float.MAX_VALUE
            for (i in 0 until n) {
                if (used[i]) continue
                val dx = points[i].first - cx
                val dy = points[i].second - cy
                val d = dx * dx + dy * dy
                if (d < bestD) {
                    bestD = d
                    nextIdx = i
                }
            }
            if (nextIdx < 0) break
            used[nextIdx] = true
            out.add(points[nextIdx])
            cur = nextIdx
        }
        return out
    }
}
